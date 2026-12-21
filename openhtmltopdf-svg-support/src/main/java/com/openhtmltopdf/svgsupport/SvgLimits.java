package com.openhtmltopdf.svgsupport;

import java.awt.BasicStroke;
import java.awt.Paint;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.PathIterator;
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
import org.apache.batik.gvt.filter.MaskRable8Bit;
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
    private static final long MAX_USE_COPIES = 100_000;

    // Nesting of elements and <use> references followed; far beyond any real drawing.
    private static final int MAX_USE_DEPTH = 1_000;

    // Dashes per SVG; Batik keeps an outline of every dash, about 100 bytes each.
    private static final double MAX_DASHES = 200_000;

    private static final AttributedCharacterIterator.Attribute PAINT_INFO =
            GVTAttributedCharacterIterator.TextAttribute.PAINT_INFO;

    private static final String XLINK_NS = "http://www.w3.org/1999/xlink";

    private SvgLimits() {
    }

    /**
     * Whether the document, with every &lt;use&gt; replaced by a copy of what it refers
     * to, has too many elements to build. Copies are counted per referenced element once,
     * so a doubling chain is counted in linear time.
     */
    static boolean hasTooManyUseCopies(Element root) {
        Map<String, Element> ids = new HashMap<>();
        long elements = collectIds(root, ids);
        UseCounter counter = new UseCounter(ids, elements + MAX_USE_COPIES);
        long expanded = counter.count(root, 0);

        if (expanded < 0 || expanded - elements > MAX_USE_COPIES) {
            XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.GENERAL_MESSAGE,
                    "SVG not drawn: its <use> references copy more than " + MAX_USE_COPIES + " elements or nest too deeply.");
            return true;
        }
        return false;
    }

    private static long collectIds(Element root, Map<String, Element> ids) {
        long elements = 0;
        ArrayDeque<Element> todo = new ArrayDeque<>();
        todo.push(root);
        while (!todo.isEmpty()) {
            Element e = todo.pop();
            elements++;
            String id = e.getAttribute("id");
            if (!id.isEmpty()) {
                // First one wins, as with getElementById.
                ids.putIfAbsent(id, e);
            }
            for (Node child = e.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (child instanceof Element) {
                    todo.push((Element) child);
                }
            }
        }
        return elements;
    }

    private static final class UseCounter {
        private final Map<String, Element> ids;
        private final long ceiling;
        private final Map<Element, Long> counted = new IdentityHashMap<>();
        private final Set<Element> inProgress = Collections.newSetFromMap(new IdentityHashMap<>());

        UseCounter(Map<String, Element> ids, long ceiling) {
            this.ids = ids;
            this.ceiling = ceiling;
        }

        /** Elements in the subtree with uses expanded, or -1 once over the limit. */
        long count(Element e, int depth) {
            Long known = counted.get(e);
            if (known != null) {
                return known;
            }
            if (depth > MAX_USE_DEPTH) {
                return -1;
            }
            if (!inProgress.add(e)) {
                // A reference cycle; Batik reports it, it does not expand it.
                return 0;
            }

            long total = 1;
            for (Node child = e.getFirstChild(); child != null && total >= 0; child = child.getNextSibling()) {
                if (child instanceof Element) {
                    total = add(total, count((Element) child, depth + 1));
                }
            }

            if (total >= 0 && "use".equals(e.getLocalName())) {
                Element target = target(e);
                if (target != null) {
                    total = add(total, count(target, depth + 1));
                }
            }

            inProgress.remove(e);
            counted.put(e, total);
            return total;
        }

        private long add(long total, long more) {
            if (total < 0 || more < 0 || total + more > ceiling) {
                return -1;
            }
            return total + more;
        }

        private Element target(Element use) {
            String href = use.getAttributeNS(XLINK_NS, "href");
            if (href.isEmpty()) {
                href = use.getAttribute("href");
            }
            return href.startsWith("#") ? ids.get(href.substring(1)) : null;
        }
    }

    /**
     * Draws dashed strokes solid where the dashes would be too many to outline, eg. a
     * dash far shorter than a pixel along a long path.
     */
    static void limitDashes(GraphicsNode root) {
        new DashLimiter().visit(root);
    }

    private static final class DashLimiter {
        private final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        private double dashes;
        private boolean logged;

        void visit(GraphicsNode node) {
            if (node == null || !seen.add(node)) {
                return;
            }

            if (node.getMask() instanceof MaskRable8Bit) {
                visit(((MaskRable8Bit) node.getMask()).getMaskNode());
            }

            if (node instanceof CompositeGraphicsNode) {
                CompositeGraphicsNode composite = (CompositeGraphicsNode) node;
                for (int i = 0; i < composite.size(); i++) {
                    visit((GraphicsNode) composite.get(i));
                }
            } else if (node instanceof ShapeNode) {
                visit(((ShapeNode) node).getShapePainter());
            } else if (node instanceof ImageNode) {
                visit(((ImageNode) node).getImage());
            } else if (node instanceof ProxyGraphicsNode) {
                visit(((ProxyGraphicsNode) node).getSource());
            } else if (node instanceof TextNode) {
                limit((TextNode) node);
            }
        }

        private void visit(ShapePainter painter) {
            if (painter == null || !seen.add(painter)) {
                return;
            }

            if (painter instanceof CompositeShapePainter) {
                CompositeShapePainter composite = (CompositeShapePainter) painter;
                for (int i = 0; i < composite.getShapePainterCount(); i++) {
                    visit(composite.getShapePainter(i));
                }
            } else if (painter instanceof StrokeShapePainter) {
                StrokeShapePainter stroke = (StrokeShapePainter) painter;
                visitPaint(stroke.getPaint());
                limit(stroke);
            } else if (painter instanceof MarkerShapePainter) {
                MarkerShapePainter markers = (MarkerShapePainter) painter;
                visit(markers.getStartMarker());
                visit(markers.getMiddleMarker());
                visit(markers.getEndMarker());
            } else if (painter instanceof FillShapePainter) {
                visitPaint(((FillShapePainter) painter).getPaint());
            }
        }

        private void visit(Marker marker) {
            if (marker != null) {
                visit(marker.getMarkerNode());
            }
        }

        private void visitPaint(Paint paint) {
            if (paint instanceof PatternPaint) {
                visit(((PatternPaint) paint).getGraphicsNode());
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

            double period = 0;
            for (float d : stroke.getDashArray()) {
                period += d;
            }
            double count = period > 0 ? length / period : Double.POSITIVE_INFINITY;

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
