/*
 * {{{ header & license
 * Copyright (c) 2004, 2005 Joshua Marinacci, Torbjoern Gannholm
 * Copyright (c) 2005 Wisconsin Court System
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public License
 * as published by the Free Software Foundation; either version 2.1
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA 02111-1307, USA.
 * }}}
 */
package com.openhtmltopdf.layout;

import java.util.List;

import com.openhtmltopdf.css.constants.CSSName;
import com.openhtmltopdf.layout.LayoutContext.BlockBoxingState;
import com.openhtmltopdf.render.BlockBox;
import com.openhtmltopdf.render.LineBox;
import com.openhtmltopdf.render.MarkerData;

/**
 * Contains utility methods to layout floated and absolute content.
 *
 * XXX Could/should be folded into BlockBox
 */
public class LayoutUtil {

    public static void layoutAbsolute(
            LayoutContext c, LineBox currentLine, BlockBox box) {
        MarkerData markerData = c.getCurrentMarkerData();
        c.setCurrentMarkerData(null);

        if (box.getStyle().isFixed()) {
            box.setContainingBlock(c.getRootLayer().getMaster().getContainingBlock());
        } else {
            box.setContainingBlock(c.getLayer().getMaster());
        }
        box.setStaticEquivalent(currentLine);

        // If printing, don't layout until we know where its going
        if (! c.isPrint()) {
            box.layout(c);
        } else {
            c.pushLayer(box);
            c.getLayer().setRequiresLayout(true);
            c.popLayer();
        }

        c.setCurrentMarkerData(markerData);
    }

    public static FloatLayoutResult layoutFloated(
            final LayoutContext c, LineBox currentLine, BlockBox block,
            int avail, List<FloatLayoutResult> pendingFloats) {
        FloatLayoutResult result = new FloatLayoutResult();

        MarkerData markerData = c.getCurrentMarkerData();
        c.setCurrentMarkerData(null);

        block.setContainingBlock(currentLine.getParent());
        block.setContainingLayer(currentLine.getContainingLayer());
        block.setStaticEquivalent(currentLine);

        if (pendingFloats != null) {
            block.setY(currentLine.getY() + block.getFloatedBoxData().getMarginFromSibling());
        } else {
            block.setY(currentLine.getY() + currentLine.getHeight());
        }

        block.calcInitialFloatedCanvasLocation(c);

        int initialY = block.getY();

        boolean mayBePending = pendingFloats != null && currentLine.isContainsContent();

        if (mayBePending && !c.isLayingOutOnce()) {
            // If the float moves below the line, this layout only told its width and
            // is thrown away. So nested floats and inline-blocks are laid out once
            // here; only if that left out a layout, the float is laid out again.
            LayoutState state = c.copyStateForRelayout();
            BlockBoxingState boxingState = c.getBlockBoxingState();
            int skipped = c.getSkippedRelayouts();

            c.setLayingOutOnce(true);
            try {
                block.layout(c);
            } finally {
                c.setLayingOutOnce(false);
            }

            if (c.getSkippedRelayouts() != skipped && !isPending(block, avail, pendingFloats) &&
                c.takeLayoutRetry()) {
                block.reset(c);
                c.restoreStateForRelayout(state);
                c.setBlockBoxingState(boxingState);
                block.setContainingLayer(currentLine.getContainingLayer());
                block.setY(initialY);
                block.calcInitialFloatedCanvasLocation(c);
                block.layout(c);
            }
        } else {
            block.layout(c);
        }

        boolean pending = mayBePending && isPending(block, avail, pendingFloats);

        if (pending && c.isLayingOutOnce()) {
            // Nested in a float or inline-block laid out again: keep this layout and
            // only move the float below the line, see layoutPendingFloat.
            c.countSkippedRelayout();
            result.setPending(true);
            result.setLaidOut(true);
        } else {
            c.getBlockFormattingContext().floatBox(c, block);

            if (pending) {
                block.reset(c);
                result.setPending(true);
            } else {
                if (c.isPrint()) {
                    positionFloatOnPage(c, currentLine, block, initialY != block.getY());
                    c.getRootLayer().ensureHasPage(c, block);
                }
            }
        }

        result.setBlock(block);
        c.setCurrentMarkerData(markerData);

        return result;
    }

    private static boolean isPending(BlockBox block, int avail, List<FloatLayoutResult> pendingFloats) {
        return pendingFloats.size() > 0 || block.getWidth() > avail;
    }

    /**
     * Places a pending float below the line it was deferred from. A float that kept
     * its layout is only moved, else it is laid out here.
     */
    public static void layoutPendingFloat(
            final LayoutContext c, LineBox currentLine, FloatLayoutResult pending, int avail) {
        BlockBox block = pending.getBlock();

        if (!pending.isLaidOut()) {
            layoutFloated(c, currentLine, block, avail, null);
            return;
        }

        block.setStaticEquivalent(currentLine);
        block.setY(currentLine.getY() + currentLine.getHeight());
        block.calcInitialFloatedCanvasLocation(c);

        int initialY = block.getY();

        c.getBlockFormattingContext().floatBox(c, block);

        if (c.isPrint()) {
            positionFloatOnPage(c, currentLine, block, initialY != block.getY());
            c.getRootLayer().ensureHasPage(c, block);
        }
    }

    private static void positionFloatOnPage(
            final LayoutContext c, LineBox currentLine, BlockBox block,
            boolean movedVertically) {
        if (block.getStyle().isForcePageBreakBefore() || block.isPageBreakNeededBecauseOfMinHeight(c)) {
            block.forcePageBreakBefore(c, block.getStyle().getIdent(CSSName.BREAK_BEFORE), false);
            block.calcCanvasLocation();
            resetAndFloatBlock(c, currentLine, block);
        } else if (block.getStyle().isAvoidPageBreakInside() && block.crossesPageBreak(c)) {
            if (c.isLayingOutOnce() || !c.takeLayoutRetry()) {
                // Nested in a float or inline-block laid out again: no retries, as these
                // would multiply with each level of nesting. Likewise once the run's
                // retry budget is used up.
                c.countSkippedRelayout();
                return;
            }

            int clearDelta = block.forcePageBreakBefore(c, block.getStyle().getIdent(CSSName.BREAK_BEFORE), false);

            block.calcCanvasLocation();
            layoutAndFloatBlockAgain(c, currentLine, block);

            if (block.crossesPageBreak(c)) {
                block.setY(block.getY() - clearDelta);
                block.calcCanvasLocation();
                layoutAndFloatBlockAgain(c, currentLine, block);
            }
        } else if (movedVertically) {
            if (c.isLayingOutOnce() || !c.takeLayoutRetry()) {
                // Already moved, with its content, by floatBox.
                c.countSkippedRelayout();
                return;
            }
            layoutAndFloatBlockAgain(c, currentLine, block);
        }
    }

    /**
     * Lays out a float again at its new position. Floats and inline-blocks nested
     * inside are laid out once: laying them out again too, at every level, made the
     * work grow exponentially with the nesting depth.
     */
    private static void resetAndFloatBlock(final LayoutContext c, LineBox currentLine, BlockBox block) {
        if (c.isLayingOutOnce() || !c.takeLayoutRetry()) {
            // Keep the layout, only follow the move.
            c.countSkippedRelayout();
            block.getFloatedBoxData().getManager().removeFloat(block);
            block.getFloatedBoxData().getDrawingLayer().removeFloat(block);
            c.getBlockFormattingContext().floatBox(c, block);
            return;
        }

        layoutAndFloatBlockAgain(c, currentLine, block);
    }

    /**
     * {@link #resetAndFloatBlock} once the caller has decided to lay the float out again.
     */
    private static void layoutAndFloatBlockAgain(final LayoutContext c, LineBox currentLine, BlockBox block) {
        block.reset(c);
        block.setContainingLayer(currentLine.getContainingLayer());
        c.setLayingOutOnce(true);
        try {
            block.layout(c);
        } finally {
            c.setLayingOutOnce(false);
        }
        c.getBlockFormattingContext().floatBox(c, block);
    }
}
