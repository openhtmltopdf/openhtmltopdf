package com.openhtmltopdf.svgsupport;

import static org.apache.batik.gvt.text.GVTAttributedCharacterIterator.TextAttribute.PAINT_INFO;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Paint;
import java.awt.geom.AffineTransform;
import java.text.AttributedCharacterIterator;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import org.apache.batik.gvt.CompositeGraphicsNode;
import org.apache.batik.gvt.CompositeShapePainter;
import org.apache.batik.gvt.FillShapePainter;
import org.apache.batik.gvt.GraphicsNode;
import org.apache.batik.gvt.ShapeNode;
import org.apache.batik.gvt.ShapePainter;
import org.apache.batik.gvt.StrokeShapePainter;
import org.apache.batik.bridge.TextNode;
import org.apache.batik.gvt.text.TextPaintInfo;

/**
 * Prepares nodes with an opacity for the output as PDF.
 * <p>
 * Batik draws such a node into a bitmap first. Where a node paints with a single
 * color, that color can take the opacity instead, with the same result. The node then stays
 * vector art.
 */
final class SvgOpacity {
    private SvgOpacity() {
    }

    static void moveIntoColors(GraphicsNode root) {
        // A work list, so that a deep tree can not overflow the stack.
        ArrayDeque<GraphicsNode> todo = new ArrayDeque<>();
        todo.push(root);

        while (!todo.isEmpty()) {
            GraphicsNode node = todo.pop();

            if (isOpacity(node.getComposite()) && moveDown(node, ((AlphaComposite) node.getComposite()).getAlpha())) {
                node.setComposite(null);
            }

            if (node.getClip() != null && node.getParent() != null &&
                (isOpacity(node.getComposite()) || node.getFilter() != null || node.getMask() != null)) {
                moveClipToWrapper(node);
            }

            if (node instanceof CompositeGraphicsNode) {
                CompositeGraphicsNode group = (CompositeGraphicsNode) node;
                for (int i = 0; i < group.size(); i++) {
                    todo.push((GraphicsNode) group.get(i));
                }
            }
        }
    }

    /**
     * Batik does not dispose the graphics it creates for the clip of a node that it draws
     * into a bitmap, and the PDF graphics then refuses to draw what follows. So the clip
     * goes to a group around the node.
     */
    @SuppressWarnings("unchecked")
    private static void moveClipToWrapper(GraphicsNode node) {
        CompositeGraphicsNode parent = node.getParent();
        int index = parent.indexOf(node);
        CompositeGraphicsNode wrapper = new CompositeGraphicsNode();

        parent.set(index, wrapper);
        if (node.getTransform() != null) {
            wrapper.setTransform(node.getTransform());
            node.setTransform(new AffineTransform());
        }
        wrapper.setClip(node.getClip());
        node.setClip(null);
        wrapper.add(node);
    }

    private static boolean isOpacity(Composite composite) {
        return composite instanceof AlphaComposite &&
                ((AlphaComposite) composite).getRule() == AlphaComposite.SRC_OVER &&
                ((AlphaComposite) composite).getAlpha() < 1f;
    }

    private static boolean moveDown(GraphicsNode node, float opacity) {
        if (node.getFilter() != null || node.getMask() != null) {
            return false;
        } else if (node instanceof CompositeGraphicsNode) {
            return moveToOnlyChild((CompositeGraphicsNode) node, opacity);
        } else if (node instanceof ShapeNode) {
            return moveToShape(((ShapeNode) node).getShapePainter(), opacity);
        } else if (node instanceof TextNode) {
            return moveToText((TextNode) node, opacity);
        } else {
            return false;
        }
    }

    /** Several children may overlap, and must not show through each other. */
    private static boolean moveToOnlyChild(CompositeGraphicsNode group, float opacity) {
        if (group.size() != 1) {
            return false;
        }

        GraphicsNode child = (GraphicsNode) group.get(0);
        Composite composite = child.getComposite();

        if (isOpacity(composite)) {
            opacity *= ((AlphaComposite) composite).getAlpha();
        } else if (composite != null && !AlphaComposite.SrcOver.equals(composite)) {
            return false;
        }

        child.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, opacity));
        return true;
    }

    /**
     * A shape with a fill and a stroke is left alone: the stroke covers a part of the fill.
     * So is one with markers.
     */
    private static boolean moveToShape(ShapePainter painter, float opacity) {
        FillShapePainter fill = null;
        StrokeShapePainter stroke = null;
        ArrayDeque<ShapePainter> todo = new ArrayDeque<>();
        if (painter != null) {
            todo.push(painter);
        }

        while (!todo.isEmpty()) {
            ShapePainter next = todo.pop();
            if (next instanceof CompositeShapePainter) {
                CompositeShapePainter composite = (CompositeShapePainter) next;
                for (int i = 0; i < composite.getShapePainterCount(); i++) {
                    todo.push(composite.getShapePainter(i));
                }
            } else if (next instanceof FillShapePainter) {
                if (((FillShapePainter) next).getPaint() != null) {
                    if (fill != null) {
                        return false;
                    }
                    fill = (FillShapePainter) next;
                }
            } else if (next instanceof StrokeShapePainter) {
                StrokeShapePainter painted = (StrokeShapePainter) next;
                if (painted.getPaint() != null && painted.getStroke() != null) {
                    if (stroke != null) {
                        return false;
                    }
                    stroke = painted;
                }
            } else {
                return false;
            }
        }

        if (fill != null && stroke == null && isPlainColor(fill.getPaint())) {
            fill.setPaint(withOpacity((Color) fill.getPaint(), opacity));
            return true;
        } else if (stroke != null && fill == null && isPlainColor(stroke.getPaint())) {
            stroke.setPaint(withOpacity((Color) stroke.getPaint(), opacity));
            return true;
        }
        return false;
    }

    private static boolean moveToText(TextNode text, float opacity) {
        AttributedCharacterIterator aci = text.getAttributedCharacterIterator();
        if (aci == null) {
            return false;
        }

        Set<TextPaintInfo> infos = Collections.newSetFromMap(new IdentityHashMap<>());

        for (int i = aci.getBeginIndex(); i < aci.getEndIndex(); i = aci.getRunLimit(PAINT_INFO)) {
            aci.setIndex(i);
            Object attribute = aci.getAttribute(PAINT_INFO);
            if (!(attribute instanceof TextPaintInfo)) {
                return false;
            }

            TextPaintInfo info = (TextPaintInfo) attribute;
            if (!isPlainColor(info.fillPaint) || info.composite != null && !AlphaComposite.SrcOver.equals(info.composite) ||
                info.strokePaint != null ||
                info.underlinePaint != null || info.underlineStrokePaint != null ||
                info.overlinePaint != null || info.overlineStrokePaint != null ||
                info.strikethroughPaint != null || info.strikethroughStrokePaint != null) {
                return false;
            }
            infos.add(info);
        }

        for (TextPaintInfo info : infos) {
            info.fillPaint = withOpacity((Color) info.fillPaint, opacity);
        }
        return !infos.isEmpty();
    }

    private static boolean isPlainColor(Paint paint) {
        return paint != null && paint.getClass() == Color.class;
    }

    private static Color withOpacity(Color color, float opacity) {
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), Math.round(color.getAlpha() * opacity));
    }
}
