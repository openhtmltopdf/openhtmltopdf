/*
 * {{{ header & license
 * Copyright (c) 2005 Wisconsin Court System
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public License
 * as published by the Free Software Foundation; either version 2.1
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA 02111-1307, USA.
 * }}}
 */
package com.openhtmltopdf.layout;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.stream.Stream;

import com.openhtmltopdf.css.style.CssContext;
import com.openhtmltopdf.css.style.derived.RectPropertySet;
import com.openhtmltopdf.render.BlockBox;
import com.openhtmltopdf.render.Box;
import com.openhtmltopdf.render.LineBox;

/**
 * A class that manages all floated boxes in a given block formatting context.
 * It is responsible for positioning floats and calculating clearance for
 * non-floated (block) boxes.
 */
public class FloatManager {
    public enum FloatDirection {
        LEFT,
        RIGHT;
    }

    /* Lazily created for performance. */
    private List<BoxOffset> _leftFloats = Collections.emptyList();
    private List<BoxOffset> _rightFloats = Collections.emptyList();

    private final Box _master;

    public FloatManager(Box master) {
        this._master = master;
    }

    private List<BoxOffset> getAddableFloats(FloatDirection direction) {
        if (getFloats(direction).isEmpty()) {
            setFloats(direction, new ArrayList<>());
        }

        return getFloats(direction);
    }

    private void setFloats(FloatDirection direction, List<BoxOffset> list) {
        if (direction == FloatDirection.LEFT) {
            _leftFloats = list;
        } else {
            assert direction == FloatDirection.RIGHT;
            _rightFloats = list;
        }
    }

    public void floatBox(LayoutContext c, Layer layer, BlockFormattingContext bfc, BlockBox box) {
        if (box.getStyle().isFloatedLeft()) {
            position(c, bfc, box, FloatDirection.LEFT);
            save(box, layer, bfc, FloatDirection.LEFT);
        } else if (box.getStyle().isFloatedRight()) {
            position(c, bfc, box, FloatDirection.RIGHT);
            save(box, layer, bfc, FloatDirection.RIGHT);
        }
    }

    public void clear(CssContext cssCtx, BlockFormattingContext bfc, Box box) {
        if (box.getStyle().isClearLeft()) {
            moveClear(cssCtx, bfc, box, getFloats(FloatDirection.LEFT));
        }
        if (box.getStyle().isClearRight()) {
            moveClear(cssCtx, bfc, box, getFloats(FloatDirection.RIGHT));
        }
    }

    private void save(
            BlockBox current,
            Layer layer,
            BlockFormattingContext bfc,
            FloatDirection direction) {

        Point p = bfc.getOffset();
        getAddableFloats(direction).add(new BoxOffset(current, p.x, p.y));
        layer.addFloat(current, bfc);

        current.getFloatedBoxData().setManager(this);
        current.calcCanvasLocation();
        current.calcChildLocations();
    }

    /**
     * Places a float as high as it fits and then as far to its side as possible (CSS 2.1, 9.5.1),
     * but not above an earlier float, and below those it clears.
     */
    private void position(CssContext cssCtx, BlockFormattingContext bfc,
                          BlockBox current, FloatDirection direction) {
        List<Rectangle> left = getMarginEdges(cssCtx, FloatDirection.LEFT);
        List<Rectangle> right = getMarginEdges(cssCtx, FloatDirection.RIGHT);

        // In the coordinates of the block formatting context, as the floats.
        Point offset = bfc.getOffset();
        int containerLeft = -offset.x;
        int containerRight = containerLeft + current.getContainingBlock().getContentWidth();
        int width = current.getWidth();
        int height = Math.max(1, current.getHeight());

        int y = current.getY() - offset.y;
        // Every float is at or below the ones before it, so the last one is the lowest.
        if (!left.isEmpty()) {
            y = Math.max(y, left.get(left.size() - 1).y);
        }
        if (!right.isEmpty()) {
            y = Math.max(y, right.get(right.size() - 1).y);
        }
        if (current.getStyle().isClearLeft()) {
            y = Math.max(y, findLowestY(left, y));
        }
        if (current.getStyle().isClearRight()) {
            y = Math.max(y, findLowestY(right, y));
        }

        while (true) {
            int top = y;
            left.removeIf(bounds -> bounds.y + bounds.height <= top);
            right.removeIf(bounds -> bounds.y + bounds.height <= top);

            int leftEdge = containerLeft;
            int rightEdge = Integer.MAX_VALUE;
            // The next place to try is where the first of the floats beside this one ends.
            int next = Integer.MAX_VALUE;
            for (Rectangle bounds : left) {
                if (bounds.y < top + height) {
                    leftEdge = Math.max(leftEdge, bounds.x + bounds.width);
                }
                next = Math.min(next, bounds.y + bounds.height);
            }
            for (Rectangle bounds : right) {
                if (bounds.y < top + height) {
                    rightEdge = Math.min(rightEdge, bounds.x);
                }
                next = Math.min(next, bounds.y + bounds.height);
            }

            // A float wider than its containing block may run out of it, but only from the
            // edge of the block and not into a float on the other side.
            int x;
            boolean fits;
            if (direction == FloatDirection.LEFT) {
                x = leftEdge;
                fits = x + width <= rightEdge && (x == containerLeft || x + width <= containerRight);
            } else {
                int end = Math.min(rightEdge, containerRight);
                x = end - width;
                boolean besideLeft = leftEdge > containerLeft;
                fits = (!besideLeft || x >= leftEdge) && (end == containerRight || x >= containerLeft);
            }

            if (fits || next == Integer.MAX_VALUE) {
                current.setX(x + offset.x);
                current.setY(y + offset.y);
                return;
            }
            y = next;
        }
    }

    private List<Rectangle> getMarginEdges(CssContext cssCtx, FloatDirection direction) {
        List<Rectangle> result = new ArrayList<>(getFloats(direction).size());
        for (BoxOffset floater : getFloats(direction)) {
            result.add(floater.getBox().getMarginEdge(cssCtx, -floater.getX(), -floater.getY()));
        }
        return result;
    }

    private static int findLowestY(List<Rectangle> floats, int min) {
        int result = min;
        for (Rectangle bounds : floats) {
            result = Math.max(result, bounds.y + bounds.height);
        }
        return result;
    }

    public List<BoxOffset> getFloats(FloatDirection direction) {
        return direction == FloatDirection.LEFT ? _leftFloats : _rightFloats;
    }

    public Stream<BoxOffset> getFloatStream(FloatDirection direction) {
        return getFloats(direction).stream();
    }

    private int findLowestY(CssContext cssCtx, List<BoxOffset> floats) {
        return floats
               .stream()
               .map(floater -> floater.getBox().getMarginEdge(cssCtx, -floater.getX(), -floater.getY()))
               .mapToInt(bounds -> bounds.y + bounds.height)
               .max()
               .orElse(0);
    }

    public int getClearDelta(CssContext cssCtx, int bfcRelativeY) {
        int lowestLeftY = findLowestY(cssCtx, getFloats(FloatDirection.LEFT));
        int lowestRightY = findLowestY(cssCtx, getFloats(FloatDirection.RIGHT));

        int lowestY = Math.max(lowestLeftY, lowestRightY);

        return lowestY - bfcRelativeY;
    }

    private void moveClear(CssContext cssCtx, BlockFormattingContext bfc,
                           Box current, List<BoxOffset> floats) {
        if (floats.isEmpty()) {
            return;
        }

        // Translate from box coords to BFC coords
        Point offset = bfc.getOffset();
        Rectangle bounds = current.getBorderEdge(
                current.getX()-offset.x, current.getY()-offset.y, cssCtx);

        int y = findLowestY(cssCtx, floats);

        if (bounds.y < y) {
            // Translate bottom margin edge of lowest float back to box coords
            // and set the box's border edge to that value
            bounds.y = y;

            bounds.translate(offset.x, offset.y);

            current.setY(bounds.y - (int)current.getMargin(cssCtx).top());
        }
    }

    public void removeFloat(BlockBox floater) {
        removeFloat(floater, getFloats(FloatDirection.LEFT));
        removeFloat(floater, getFloats(FloatDirection.RIGHT));
    }

    private void removeFloat(BlockBox floater, List<BoxOffset> floats) {
        for (Iterator<BoxOffset> i = floats.iterator(); i.hasNext();) {
            BoxOffset boxOffset = i.next();
            if (boxOffset.getBox().equals(floater)) {
                i.remove();
                floater.getFloatedBoxData().setManager(null);
            }
        }
    }

    public void calcFloatLocations() {
        calcFloatLocations(getFloats(FloatDirection.LEFT));
        calcFloatLocations(getFloats(FloatDirection.RIGHT));
    }

    private void calcFloatLocations(List<BoxOffset> floats) {
        for (BoxOffset boxOffset : floats) {
            boxOffset.getBox().calcCanvasLocation();
            boxOffset.getBox().calcChildLocations();
        }
    }

    private void applyLineHeightHack(CssContext cssCtx, Box line, Rectangle bounds) {
        // this is a hack to deal with lines w/o width or height. is this valid?
        // possibly, since the line doesn't know how long it should be until it's already
        // done float adjustments
        if (line.getHeight() == 0) {
            bounds.height = (int)line.getStyle().getLineHeight(cssCtx);
        }
    }

    public int getNextLineBoxDelta(CssContext cssCtx, BlockFormattingContext bfc,
            LineBox line, int containingBlockContentWidth) {
        BoxDistance left = getFloatDistance(cssCtx, bfc, line, containingBlockContentWidth, getFloats(FloatDirection.LEFT), FloatDirection.LEFT);
        BoxDistance right = getFloatDistance(cssCtx, bfc, line, containingBlockContentWidth, getFloats(FloatDirection.RIGHT), FloatDirection.RIGHT);

        int leftDelta = left.getBox() != null ? calcDelta(cssCtx, line, left) : 0;
        int rightDelta = right.getBox() != null ? calcDelta(cssCtx, line, right) : 0;

        return Math.max(leftDelta, rightDelta);
    }

    private int calcDelta(CssContext cssCtx, LineBox line, BoxDistance boxDistance) {
        BlockBox floated = boxDistance.getBox();

        Rectangle rect = floated.getBorderEdge(floated.getAbsX(), floated.getAbsY(), cssCtx);
        RectPropertySet margin = floated.getMargin(cssCtx);

        // NOTE: This was not taking account of margins and thus was not clearing properly.
        // See: https://github.com/danfickle/openhtmltopdf/pull/618
        int bottom = (int) Math.ceil(rect.y + rect.height + margin.bottom());

        return bottom - line.getAbsY();
    }

    public int getLeftFloatDistance(CssContext cssCtx, BlockFormattingContext bfc,
            LineBox line, int containingBlockContentWidth) {
        return getFloatDistance(cssCtx, bfc, line, containingBlockContentWidth, getFloats(FloatDirection.LEFT), FloatDirection.LEFT).getDistance();
    }

    public int getRightFloatDistance(CssContext cssCtx, BlockFormattingContext bfc,
            LineBox line, int containingBlockContentWidth) {
        return getFloatDistance(cssCtx, bfc, line, containingBlockContentWidth, getFloats(FloatDirection.RIGHT), FloatDirection.RIGHT).getDistance();
    }

    private BoxDistance getFloatDistance(
            CssContext cssCtx,
            BlockFormattingContext bfc,
            LineBox line,
            int containingBlockContentWidth,
            List<BoxOffset> floatsList,
            FloatDirection direction) {

        if (floatsList.isEmpty()) {
            return new BoxDistance(null, 0);
        }

        Point offset = bfc.getOffset();
        Rectangle lineBounds = line.getMarginEdge(cssCtx, -offset.x, -offset.y);
        lineBounds.width = containingBlockContentWidth;

        int farthestOver = direction == FloatDirection.LEFT ? lineBounds.x : lineBounds.x + lineBounds.width;

        applyLineHeightHack(cssCtx, line, lineBounds);

        BlockBox farthestOverBox = null;

        for (BoxOffset floater : floatsList) {
            Rectangle fr = floater.getBox().getMarginEdge(cssCtx, -floater.getX(), -floater.getY());

            if (lineBounds.intersects(fr)) {
                if (direction == FloatDirection.LEFT && fr.x + fr.width > farthestOver) {
                    farthestOver = fr.x + fr.width;
                } else if (direction == FloatDirection.RIGHT && fr.x < farthestOver) {
                    farthestOver = fr.x;
                }

                farthestOverBox = floater.getBox();
            }
        }

        if (direction == FloatDirection.LEFT) {
            return new BoxDistance(farthestOverBox, farthestOver - lineBounds.x);
        } else {
            return new BoxDistance(farthestOverBox, lineBounds.x + lineBounds.width - farthestOver);
        }
    }

    public Box getMaster() {
        return _master;
    }

    public Point getOffset(BlockBox floater) {
        // FIXME inefficient (but probably doesn't matter)
        return getOffset(floater, 
                        getFloatStream(floater.getStyle().isFloatedLeft() ? FloatDirection.LEFT : FloatDirection.RIGHT));
    }

    private Point getOffset(BlockBox floater, Stream<BoxOffset> floats) {
        return floats.filter(boxOffset -> boxOffset.getBox().equals(floater))
                     .findFirst()
                     .map(boxOffset -> new Point(boxOffset.getX(), boxOffset.getY()))
                     .orElse(null);
    }

    private void performFloatOperation(FloatOperation op, List<BoxOffset> floats) {
        for (BoxOffset boxOffset : floats) {
            BlockBox box = boxOffset.getBox();

            box.setAbsX(box.getX() + getMaster().getAbsX() - boxOffset.getX());
            box.setAbsY(box.getY() + getMaster().getAbsY() - boxOffset.getY());

            op.operate(box);
        }
    }

    public void performFloatOperation(FloatOperation op) {
        performFloatOperation(op, getFloats(FloatDirection.LEFT));
        performFloatOperation(op, getFloats(FloatDirection.RIGHT));
    }

    public static class BoxOffset {
        private final BlockBox _box;
        private final int _x;
        private final int _y;

        public BoxOffset(BlockBox box, int x, int y) {
            _box = box;
            _x = x;
            _y = y;
        }

        public BlockBox getBox() {
            return _box;
        }

        public int getX() {
            return _x;
        }

        public int getY() {
            return _y;
        }
    }

    private static class BoxDistance {
        private final BlockBox _box;
        private final int _distance;

        public BoxDistance(BlockBox box, int distance) {
            _box = box;
            _distance = distance;
        }

        BlockBox getBox() {
            return _box;
        }

        int getDistance() {
            return _distance;
        }

        @Override
        public String toString() {
            return "BoxDistance [_box=" + _box + ", _distance=" + _distance + "]";
        }
    }

    @FunctionalInterface
    public interface FloatOperation {
        public void operate(Box floater);
    }
}
