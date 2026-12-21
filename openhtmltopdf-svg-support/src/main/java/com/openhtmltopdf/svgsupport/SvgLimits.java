package com.openhtmltopdf.svgsupport;

import java.awt.BasicStroke;
import java.awt.Paint;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.PathIterator;
import java.awt.image.renderable.RenderableImage;
import java.lang.reflect.Field;
import java.text.AttributedCharacterIterator;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

import org.apache.batik.bridge.TextNode;
import org.apache.batik.gvt.CompositeGraphicsNode;
import org.apache.batik.gvt.CompositeShapePainter;
import org.apache.batik.gvt.FillShapePainter;
import org.apache.batik.gvt.GraphicsNode;
import org.apache.batik.gvt.ImageNode;
import org.apache.batik.gvt.Marker;
import org.apache.batik.gvt.MarkerShapePainter;
import org.apache.batik.gvt.PatternPaint;
import org.apache.batik.gvt.ProxyGraphicsNode;
import org.apache.batik.gvt.ShapeNode;
import org.apache.batik.gvt.ShapePainter;
import org.apache.batik.gvt.StrokeShapePainter;
import org.apache.batik.gvt.filter.GraphicsNodeRable;
import org.apache.batik.gvt.text.GVTAttributedCharacterIterator;
import org.apache.batik.gvt.text.TextPaintInfo;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import com.openhtmltopdf.util.LogMessageId;
import com.openhtmltopdf.util.XRLog;

/**
 * Guards against SVGs that are small to write but that Batik expands into far more work
 * than their size suggests.
 */
final class SvgLimits {
    // Elements <use> may add by copying; a doubling chain of 15 levels is about this many,
    // and Batik needs a few KB per copy.
    static final long MAX_USE_COPIES = 100_000;

    // Nesting of elements and <use> references followed; far beyond any real drawing.
    private static final int MAX_USE_DEPTH = 1_000;

    // Dashes per SVG; Batik keeps an outline of every dash, about 100 bytes each.
    private static final double MAX_DASHES = 200_000;

    private static final AttributedCharacterIterator.Attribute PAINT_INFO =
            GVTAttributedCharacterIterator.TextAttribute.PAINT_INFO;

    private static final Field PATTERN_CONTENT = patternContentField();

    private static final String XLINK_NS = "http://www.w3.org/1999/xlink";
    private static final String XML_NS = "http://www.w3.org/XML/1998/namespace";

    private SvgLimits() {
    }

    private static Field patternContentField() {
        try {
            Field field = Class.forName("org.apache.batik.bridge.SVGPatternElementBridge$PatternGraphicsNode").getDeclaredField("pcn");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /**
     * Whether the document, with every &lt;use&gt; replaced by a copy of what it refers
     * to, has too many elements to build. Copies are counted per referenced element once,
     * so a doubling chain is counted in linear time. References to other documents are
     * counted while Batik builds, see {@link SVGImageExtension.UseBudget}.
     */
    static boolean hasTooManyUseCopies(Element root) {
        Map<String, List<Element>> ids = new HashMap<>();
        long elements = collectIds(root, ids);
        long expanded = new UseCounter(ids, elements + MAX_USE_COPIES).count(root);

        if (expanded < 0 || expanded - elements > MAX_USE_COPIES) {
            XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.GENERAL_MESSAGE,
                    "SVG not drawn: its <use> references copy more than " + MAX_USE_COPIES + " elements or nest too deeply.");
            return true;
        }
        return false;
    }

    /** The elements in the subtree, counting no further than just past {@link #MAX_USE_COPIES}. */
    static long countElements(Element root) {
        long elements = 0;
        ArrayDeque<Element> todo = new ArrayDeque<>();
        todo.push(root);
        while (!todo.isEmpty() && elements <= MAX_USE_COPIES) {
            Element e = todo.pop();
            elements++;
            for (Node child = e.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (child instanceof Element) {
                    todo.push((Element) child);
                }
            }
        }
        return elements;
    }

    /**
     * Every element with an id or xml:id, by id. Where ids repeat, all are kept: which
     * one a reference finds is up to Batik, so each is counted as if it were the one.
     */
    private static long collectIds(Element root, Map<String, List<Element>> ids) {
        long elements = 0;
        ArrayDeque<Element> todo = new ArrayDeque<>();
        todo.push(root);
        while (!todo.isEmpty()) {
            Element e = todo.pop();
            elements++;
            addId(ids, e.getAttribute("id"), e);
            addId(ids, e.getAttributeNS(XML_NS, "id"), e);
            for (Node child = e.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (child instanceof Element) {
                    todo.push((Element) child);
                }
            }
        }
        return elements;
    }

    private static void addId(Map<String, List<Element>> ids, String id, Element e) {
        if (id != null && !id.isEmpty()) {
            List<Element> list = ids.computeIfAbsent(id, k -> new ArrayList<>(1));
            if (!list.contains(e)) {
                list.add(e);
            }
        }
    }

    /**
     * Counts with a stack of its own, so a deep document can not overflow the stack of
     * the render thread.
     */
    private static final class UseCounter {
        private final Map<String, List<Element>> ids;
        private final long ceiling;
        private final Map<Element, Long> counted = new IdentityHashMap<>();
        private final Set<Element> inProgress = Collections.newSetFromMap(new IdentityHashMap<>());

        UseCounter(Map<String, List<Element>> ids, long ceiling) {
            this.ids = ids;
            this.ceiling = ceiling;
        }

        /** An element being counted: what it depends on and what is summed so far. */
        private static final class Frame {
            final Element element;
            final List<Element> parts = new ArrayList<>();
            // The first parts are children, which add up; the rest are the possible
            // targets of a use, of which the largest counts.
            int children;
            int next;
            long total = 1;
            long largestTarget;

            Frame(Element element) {
                this.element = element;
            }
        }

        /** Elements in the subtree with uses expanded, or -1 once over the limit. */
        long count(Element root) {
            ArrayDeque<Frame> stack = new ArrayDeque<>();
            stack.push(open(root));
            long result = 0;
            while (!stack.isEmpty()) {
                Frame frame = stack.peek();
                if (frame.total < 0 || frame.next == frame.parts.size()) {
                    stack.pop();
                    long total = frame.total < 0 ? -1 : add(frame.total, frame.largestTarget);
                    inProgress.remove(frame.element);
                    counted.put(frame.element, total);
                    if (stack.isEmpty()) {
                        result = total;
                    } else {
                        collect(stack.peek(), total);
                    }
                    continue;
                }

                Element part = frame.parts.get(frame.next);
                Long known = counted.get(part);
                if (known != null) {
                    collect(frame, known);
                } else if (inProgress.contains(part)) {
                    // A reference cycle; Batik reports it, it does not expand it.
                    collect(frame, 0);
                } else if (stack.size() > MAX_USE_DEPTH) {
                    collect(frame, -1);
                } else {
                    stack.push(open(part));
                }
            }
            return result;
        }

        private Frame open(Element e) {
            inProgress.add(e);
            Frame frame = new Frame(e);
            for (Node child = e.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (child instanceof Element) {
                    frame.parts.add((Element) child);
                }
            }
            frame.children = frame.parts.size();
            if ("use".equals(e.getLocalName())) {
                frame.parts.addAll(targets(e));
            }
            return frame;
        }

        /** Adds the count of the frame's next part. */
        private void collect(Frame frame, long count) {
            if (count < 0) {
                frame.total = -1;
            } else if (frame.next < frame.children) {
                frame.total = add(frame.total, count);
            } else {
                frame.largestTarget = Math.max(frame.largestTarget, count);
            }
            frame.next++;
        }

        private long add(long total, long more) {
            if (total < 0 || more < 0 || total + more > ceiling) {
                return -1;
            }
            return total + more;
        }

        private List<Element> targets(Element use) {
            String href = use.getAttributeNS(XLINK_NS, "href");
            if (href.isEmpty()) {
                href = use.getAttribute("href");
            }
            List<Element> targets = href.startsWith("#") ? ids.get(href.substring(1)) : null;
            return targets != null ? targets : Collections.<Element>emptyList();
        }
    }

    /**
     * Draws dashed strokes solid where the dashes would be too many to outline, eg. a
     * dash far shorter than a pixel along a long path.
     */
    static void limitDashes(GraphicsNode root) {
        new DashLimiter().visit(root);
    }

    /**
     * Walks the graphics tree with a work list of its own, so a deep tree can not
     * overflow the stack. Besides the children of groups, it follows what is painted
     * as part of a node: masks, the images and sources of filters, markers and the
     * contents of patterns, also those that fill or stroke text.
     */
    private static final class DashLimiter {
        private final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        private final ArrayDeque<Object> todo = new ArrayDeque<>();
        private double dashes;
        private boolean logged;

        void visit(GraphicsNode root) {
            add(root);
            while (!todo.isEmpty()) {
                Object next = todo.pop();
                if (next instanceof GraphicsNode) {
                    visitNode((GraphicsNode) next);
                } else if (next instanceof ShapePainter) {
                    visitPainter((ShapePainter) next);
                } else if (next instanceof RenderableImage) {
                    visitFilter((RenderableImage) next);
                }
            }
        }

        private void add(Object o) {
            if (o != null && seen.add(o)) {
                todo.push(o);
            }
        }

        private void visitNode(GraphicsNode node) {
            if (node.getMask() != null) {
                add(node.getMask().getMaskNode());
            }
            add(node.getFilter());

            if (node instanceof CompositeGraphicsNode) {
                CompositeGraphicsNode composite = (CompositeGraphicsNode) node;
                for (int i = 0; i < composite.size(); i++) {
                    add(composite.get(i));
                }
            } else if (node instanceof ShapeNode) {
                add(((ShapeNode) node).getShapePainter());
            } else if (node instanceof ImageNode) {
                add(((ImageNode) node).getImage());
            } else if (node instanceof ProxyGraphicsNode) {
                add(((ProxyGraphicsNode) node).getSource());
            } else if (node instanceof TextNode) {
                limit((TextNode) node);
            }
        }

        private void visitFilter(RenderableImage filter) {
            if (filter instanceof GraphicsNodeRable) {
                add(((GraphicsNodeRable) filter).getGraphicsNode());
            }
            List<?> sources = filter.getSources();
            if (sources != null) {
                for (Object source : sources) {
                    add(source);
                }
            }
        }

        private void visitPainter(ShapePainter painter) {
            if (painter instanceof CompositeShapePainter) {
                CompositeShapePainter composite = (CompositeShapePainter) painter;
                for (int i = 0; i < composite.getShapePainterCount(); i++) {
                    add(composite.getShapePainter(i));
                }
            } else if (painter instanceof StrokeShapePainter) {
                StrokeShapePainter stroke = (StrokeShapePainter) painter;
                addPaint(stroke.getPaint());
                limit(stroke);
            } else if (painter instanceof MarkerShapePainter) {
                MarkerShapePainter markers = (MarkerShapePainter) painter;
                addMarker(markers.getStartMarker());
                addMarker(markers.getMiddleMarker());
                addMarker(markers.getEndMarker());
            } else if (painter instanceof FillShapePainter) {
                addPaint(((FillShapePainter) painter).getPaint());
            }
        }

        private void addMarker(Marker marker) {
            if (marker != null) {
                add(marker.getMarkerNode());
            }
        }

        private void addPaint(Paint paint) {
            if (paint instanceof PatternPaint) {
                GraphicsNode node = ((PatternPaint) paint).getGraphicsNode();
                add(node);
                // Batik wraps the content of the pattern in a node of its own that does
                // not give it out.
                if (node != null && PATTERN_CONTENT != null && PATTERN_CONTENT.getDeclaringClass().isInstance(node)) {
                    try {
                        add(PATTERN_CONTENT.get(node));
                    } catch (IllegalAccessException | RuntimeException e) {
                        // Left as it is.
                    }
                }
            }
        }

        private void limit(StrokeShapePainter painter) {
            if (painter.getShape() != null && isDashed(painter.getStroke())) {
                painter.setStroke(limit(painter.getStroke(), outlineLength(painter.getShape())));
            }
        }

        /** Text strokes its glyph outlines and decoration lines with the strokes of its runs. */
        private void limit(TextNode text) {
            AttributedCharacterIterator aci = text.getAttributedCharacterIterator();
            if (aci == null) {
                return;
            }

            List<TextPaintInfo> infos = new ArrayList<>();
            for (int i = aci.getBeginIndex(); i < aci.getEndIndex(); i = aci.getRunLimit(PAINT_INFO)) {
                aci.setIndex(i);
                Object info = aci.getAttribute(PAINT_INFO);
                if (info instanceof TextPaintInfo && seen.add(info)) {
                    TextPaintInfo tpi = (TextPaintInfo) info;
                    addPaint(tpi.fillPaint);
                    addPaint(tpi.strokePaint);
                    addPaint(tpi.underlinePaint);
                    addPaint(tpi.underlineStrokePaint);
                    addPaint(tpi.overlinePaint);
                    addPaint(tpi.overlineStrokePaint);
                    addPaint(tpi.strikethroughPaint);
                    addPaint(tpi.strikethroughStrokePaint);
                    if (isDashed(tpi.strokeStroke) || isDashed(tpi.underlineStroke)
                            || isDashed(tpi.overlineStroke) || isDashed(tpi.strikethroughStroke)) {
                        infos.add(tpi);
                    }
                }
            }
            if (infos.isEmpty() || text.getOutline() == null) {
                return;
            }

            // The outline of all the glyphs is longer than any one run or decoration line.
            double length = outlineLength(text.getOutline());
            for (TextPaintInfo tpi : infos) {
                tpi.strokeStroke = limit(tpi.strokeStroke, length);
                tpi.underlineStroke = limit(tpi.underlineStroke, length);
                tpi.overlineStroke = limit(tpi.overlineStroke, length);
                tpi.strikethroughStroke = limit(tpi.strikethroughStroke, length);
            }
        }

        private static boolean isDashed(Stroke stroke) {
            return stroke instanceof BasicStroke && ((BasicStroke) stroke).getDashArray() != null;
        }

        /**
         * The stroke as it is, or solid if its dashes along the given length would take the
         * SVG over the budget.
         */
        private Stroke limit(Stroke s, double length) {
            if (!isDashed(s)) {
                return s;
            }
            BasicStroke stroke = (BasicStroke) s;

            float[] dash = stroke.getDashArray();
            double period = 0;
            for (float d : dash) {
                period += d;
            }
            // Each round of the pattern draws every other entry; an odd count swaps on
            // and off, so then two rounds draw each entry once.
            double perPeriod = dash.length % 2 == 1 ? dash.length : dash.length / 2;
            if (dash.length % 2 == 1) {
                period *= 2;
            }
            double count = period > 0 ? length / period * perPeriod : Double.POSITIVE_INFINITY;

            if (dashes + count <= MAX_DASHES) {
                dashes += count;
                return stroke;
            }
            if (!logged) {
                logged = true;
                XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.GENERAL_MESSAGE,
                        "SVG dash pattern too fine for its path, drawing the stroke solid.");
            }
            return new BasicStroke(stroke.getLineWidth(), stroke.getEndCap(), stroke.getLineJoin(), stroke.getMiterLimit());
        }

        /**
         * The length of the shape's outline through its control points, which is at least
         * as long as the outline itself.
         */
        private static double outlineLength(Shape shape) {
            double length = 0;
            double[] c = new double[6];
            double startX = 0, startY = 0, x = 0, y = 0;
            for (PathIterator it = shape.getPathIterator(null); !it.isDone(); it.next()) {
                int type = it.currentSegment(c);
                int points = type == PathIterator.SEG_CUBICTO ? 3 : type == PathIterator.SEG_QUADTO ? 2 : 1;
                if (type == PathIterator.SEG_MOVETO) {
                    startX = x = c[0];
                    startY = y = c[1];
                } else if (type == PathIterator.SEG_CLOSE) {
                    length += Math.hypot(startX - x, startY - y);
                    x = startX;
                    y = startY;
                } else {
                    for (int i = 0; i < points; i++) {
                        length += Math.hypot(c[2 * i] - x, c[2 * i + 1] - y);
                        x = c[2 * i];
                        y = c[2 * i + 1];
                    }
                }
            }
            return length;
        }
    }
}
