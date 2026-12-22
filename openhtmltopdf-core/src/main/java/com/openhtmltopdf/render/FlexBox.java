package com.openhtmltopdf.render;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.openhtmltopdf.css.constants.CSSName;
import com.openhtmltopdf.css.constants.IdentValue;
import com.openhtmltopdf.css.newmatch.CascadedStyle;
import com.openhtmltopdf.css.sheet.PropertyDeclaration;
import com.openhtmltopdf.css.style.CalculatedStyle;
import com.openhtmltopdf.css.style.CssContext;
import com.openhtmltopdf.css.style.derived.BorderPropertySet;
import com.openhtmltopdf.css.style.derived.RectPropertySet;
import com.openhtmltopdf.layout.BlockBoxing;
import com.openhtmltopdf.layout.Layer;
import com.openhtmltopdf.layout.LayoutContext;
import com.openhtmltopdf.layout.LayoutState;
import com.openhtmltopdf.layout.Styleable;
import com.openhtmltopdf.newtable.TableBox;

/**
 * A flex container, CSS Flexible Box Layout.
 * <br><br>
 * An item is laid out once, at its final width. Aligning, stretching and flexing the
 * heights of a column then only move boxes and set heights, so the work does not
 * multiply with the nesting depth. Only a line moved to the next page is laid out again.
 * <br><br>
 * What follows from this: a percentage height does not see a height that comes from
 * stretching or flexing. Images and other replaced elements keep their size, they do not
 * grow, shrink or stretch. Columns do not wrap, and <code>order</code> is not supported,
 * as it would also change the reading order of a tagged PDF.
 */
public class FlexBox extends BlockBox {

    /** An item of the container and where it was placed, relative to the content box. */
    private static class Item {
        final BlockBox box;
        /** The position of the margin box, without that of position: relative. */
        int x;
        int y;

        Item(BlockBox box) {
            this.box = box;
        }

        /** The height of the margin box. */
        int height() {
            return box.getHeight();
        }
    }

    private static class Line {
        final List<Item> items = new ArrayList<>();
        int y;
        int height;
        /** How far below the top of the line the baselines of aligned items are. */
        int ascent;
    }

    /** The items sized along the main axis, content box sizes. */
    private static class MainSizes {
        final double[] base;
        final double[] min;
        final double[] max;
        final double[] grow;
        final double[] shrink;

        MainSizes(int size) {
            base = new double[size];
            min = new double[size];
            max = new double[size];
            grow = new double[size];
            shrink = new double[size];
        }

        double hypothetical(int i) {
            return FlexLengths.limit(Math.max(min[i], Math.min(max[i], base[i])), FlexLengths.MAX_SIZE);
        }
    }

    /** From the top. One line for a column. */
    private List<Line> _lines = Collections.emptyList();

    private int _inlineBaseline = 0;

    @Override
    public BlockBox copyOf() {
        FlexBox result = new FlexBox();
        result.setStyle(getStyle());
        result.setElement(getElement());
        return result;
    }

    /**
     * The style of a child of a flex container: its display becomes a block-level one,
     * and float and clear do not apply. A child out of flow is not an item.
     */
    public static CalculatedStyle blockify(CalculatedStyle style) {
        if (style.isAbsolute() || style.isFixed() || style.isRunning() || style.isFootnote()) {
            return style;
        }

        IdentValue display = style.getIdent(CSSName.DISPLAY);
        IdentValue blockLevel;
        if (style.isInlineTable()) {
            blockLevel = IdentValue.TABLE;
        } else if (style.isInlineFlex()) {
            blockLevel = IdentValue.FLEX;
        } else if (style.isFlex() || style.isTable() || style.isListItem()) {
            blockLevel = display;
        } else {
            blockLevel = IdentValue.BLOCK;
        }

        if (blockLevel == display && !style.isFloated() && !style.isCleared()) {
            return style;
        }

        return style.overrideStyle(CascadedStyle.createLayoutStyle(new PropertyDeclaration[] {
                CascadedStyle.createLayoutPropertyDeclaration(CSSName.DISPLAY, blockLevel),
                CascadedStyle.createLayoutPropertyDeclaration(CSSName.FLOAT, IdentValue.NONE),
                CascadedStyle.createLayoutPropertyDeclaration(CSSName.CLEAR, IdentValue.NONE) }));
    }

    private boolean isColumn() {
        IdentValue direction = getStyle().getIdent(CSSName.FLEX_DIRECTION);
        return direction == IdentValue.COLUMN || direction == IdentValue.COLUMN_REVERSE;
    }

    private boolean isReverse() {
        IdentValue direction = getStyle().getIdent(CSSName.FLEX_DIRECTION);
        return direction == IdentValue.ROW_REVERSE || direction == IdentValue.COLUMN_REVERSE;
    }

    private boolean isRtl() {
        return getStyle().getDirection() == IdentValue.RTL;
    }

    private boolean isWrap() {
        return !getStyle().isIdent(CSSName.FLEX_WRAP, IdentValue.NOWRAP);
    }

    private boolean isWrapReverse() {
        return getStyle().isIdent(CSSName.FLEX_WRAP, IdentValue.WRAP_REVERSE);
    }

    private int getColumnGap(CssContext c) {
        return getStyle().isIdent(CSSName.COLUMN_GAP, IdentValue.NORMAL) ? 0 :
            (int) Math.max(0, getStyle().getFloatPropertyProportionalWidth(
                    CSSName.COLUMN_GAP, getContentWidth(), c));
    }

    private int getRowGap(CssContext c) {
        return getStyle().isIdent(CSSName.ROW_GAP, IdentValue.NORMAL) ? 0 :
            (int) Math.max(0, getStyle().getFloatPropertyProportionalHeight(
                    CSSName.ROW_GAP, Math.max(0, getCSSHeight(c)), c));
    }

    @Override
    public void ensureChildren(LayoutContext c) {
        super.ensureChildren(c);
        for (int i = 0; i < getChildCount(); i++) {
            ((BlockBox) getChild(i)).setFlexItem(true);
        }
    }

    /**
     * Whether a child is only the anonymous block around boxes out of flow, such as those
     * with position: absolute. It is not an item, so it takes no gap and no space.
     */
    private static boolean isOutOfFlow(BlockBox child) {
        if (!child.isAnonymous() || child.getInlineContent() == null) {
            return false;
        }
        for (Styleable content : child.getInlineContent()) {
            CalculatedStyle style = content.getStyle();
            boolean outOfFlow = style.isAbsolute() || style.isFixed() || style.isRunning();
            boolean space = content instanceof InlineBox && ((InlineBox) content).getFootnoteBody() == null &&
                    ((InlineBox) content).getText().trim().isEmpty() && style.isInline();
            if (!outOfFlow && !space) {
                return false;
            }
        }
        return true;
    }

    private List<Item> getItems() {
        List<Item> result = new ArrayList<>(getChildCount());
        for (int i = 0; i < getChildCount(); i++) {
            BlockBox child = (BlockBox) getChild(i);
            if (!isOutOfFlow(child)) {
                result.add(new Item(child));
            }
        }
        return result;
    }

    @Override
    protected void calcMinMaxWidthBlockChildren(LayoutContext c) {
        ensureChildren(c);
        List<Item> items = getItems();
        double gaps = (double) Math.max(0, items.size() - 1) * getColumnGap(c);
        double sumMin = gaps;
        double sumMax = gaps;
        double largestMin = 0;
        double largestMax = 0;

        for (Item item : items) {
            item.box.calcMinMaxWidth(c);
            double min = calcWidthContribution(c, item.box, item.box.getMinWidth());
            double max = calcWidthContribution(c, item.box, item.box.getMaxWidth());
            sumMin += min;
            sumMax += max;
            largestMin = Math.max(largestMin, min);
            largestMax = Math.max(largestMax, max);
        }

        double min = isColumn() || isWrap() ? largestMin : sumMin;
        double max = isColumn() ? largestMax : sumMax;
        setMinWidth(getMinWidth() + (int) FlexLengths.limit(min, FlexLengths.MAX_SIZE));
        setMaxWidth(getMaxWidth() + (int) FlexLengths.limit(max, FlexLengths.MAX_SIZE));
    }

    /**
     * What an item adds to the min-content or max-content width of the container, CSS
     * Flexbox 9.9.3: its flex base size is the most when it does not grow, and the least
     * when it does not shrink.
     * @param width the min-content or max-content width of the item, margins included.
     */
    private double calcWidthContribution(LayoutContext c, BlockBox box, int width) {
        CalculatedStyle style = box.getStyle();
        if (isColumn() || box.isReplaced() || box.isAnonymous()) {
            return width;
        }

        boolean definiteBasis = isSize(style, CSSName.FLEX_BASIS) && style.hasAbsoluteUnit(CSSName.FLEX_BASIS);
        boolean definiteWidth = isSize(style, CSSName.WIDTH) && style.hasAbsoluteUnit(CSSName.WIDTH);
        if (definiteWidth && style.isIdent(CSSName.FLEX_BASIS, IdentValue.AUTO)) {
            return width;
        }

        int mbp = box.getHorizontalMBP(c);
        double inBox = getInBox(c, box, true);
        double contentMin = getContentMinWidth(c, box) - mbp;
        double base;
        if (definiteBasis) {
            base = style.getFloatPropertyProportionalWidth(CSSName.FLEX_BASIS, 0, c) - inBox;
        } else if (style.isIdent(CSSName.FLEX_BASIS, IdentValue.MIN_CONTENT)) {
            base = contentMin;
        } else {
            base = getContentMaxWidth(c, box) - mbp;
        }

        double result = width - mbp;
        if (style.asFloat(CSSName.FLEX_GROW) == 0) {
            result = Math.min(result, base);
        }
        if (style.asFloat(CSSName.FLEX_SHRINK) == 0) {
            result = Math.max(result, base);
        }

        if (!style.isMaxWidthNone() && style.hasAbsoluteUnit(CSSName.MAX_WIDTH)) {
            double max = style.getMaxWidth(c, 0) - inBox;
            result = Math.min(result, max);
            contentMin = Math.min(contentMin, max);
        }
        if (!style.isIdent(CSSName.MIN_WIDTH, IdentValue.AUTO)) {
            if (style.hasAbsoluteUnit(CSSName.MIN_WIDTH)) {
                result = Math.max(result, style.getMinWidth(c, 0) - inBox);
            }
        } else if (style.isIdent(CSSName.OVERFLOW, IdentValue.VISIBLE) || box instanceof TableBox) {
            result = Math.max(result, definiteWidth && !(box instanceof TableBox) ?
                    Math.min(contentMin, getSpecifiedWidth(c, box)) : contentMin);
        }
        return Math.max(0, result) + mbp;
    }

    private static int getContentMinWidth(LayoutContext c, BlockBox box) {
        return box instanceof TableBox ?
                ((TableBox) box).calcCellsMinWidth(c) : box.calcContentMinMaxWidth(c)[0];
    }

    private static int getContentMaxWidth(LayoutContext c, BlockBox box) {
        return box instanceof TableBox ? box.getMaxWidth() : box.calcContentMinMaxWidth(c)[1];
    }

    @Override
    protected void layoutChildren(LayoutContext c, int contentStart) {
        setState(Box.CHILDREN_FLUX);
        ensureChildren(c);

        _lines = Collections.emptyList();

        if (getChildCount() > 0) {
            if (isColumn()) {
                layoutColumn(c, contentStart);
            } else {
                layoutRow(c, contentStart);
            }
        }

        setState(Box.DONE);
    }

    @Override
    protected void calcLayoutHeight(
            LayoutContext c, BorderPropertySet border, RectPropertySet margin, RectPropertySet padding) {
        // The height is still that of the content box, with height, min-height and
        // max-height applied.
        useHeight(c, getHeight(), !isAutoHeight());
        super.calcLayoutHeight(c, border, margin, padding);

        int baseline = calcAlignmentBaseline(c);
        _inlineBaseline = baseline == NO_BASELINE ? getHeight() : baseline - getAbsY();
    }

    /**
     * Places the items, already laid out, in a content box of the given height.
     */
    private void useHeight(LayoutContext c, int height, boolean definite) {
        if (_lines.isEmpty()) {
            return;
        }
        if (isColumn()) {
            flexColumn(c, height, definite);
        } else {
            alignLines(c, height);
        }
    }

    /* Rows */

    private void layoutRow(LayoutContext c, int contentStart) {
        for (int i = 0; i < getChildCount(); i++) {
            BlockBox child = (BlockBox) getChild(i);
            if (isOutOfFlow(child)) {
                layoutBox(c, child, 0, contentStart);
            }
        }

        List<Item> items = getItems();
        if (items.isEmpty()) {
            return;
        }

        _lines = createLines(c, items);
        if (isWrapReverse()) {
            Collections.reverse(_lines);
        }

        int rowGap = getRowGap(c);
        int y = contentStart;
        for (int i = 0; i < _lines.size(); i++) {
            Line line = _lines.get(i);
            line.y = i == 0 ? y : y + truncateGap(c, getAbsY() + getTy() + y, rowGap);
            layoutLine(c, line, i == 0 ? null : _lines.get(i - 1));
            y = line.y + line.height;
        }
        setHeight(Math.max(getHeight(), y));
    }

    /**
     * A gap ends at a page break inside it, and there is none at the top of a page.
     * @param absY where the gap starts.
     */
    static int truncateGap(LayoutContext c, int absY, int gap) {
        if (gap == 0 || !c.isPrint() || !c.isPageBreaksAllowed()) {
            return gap;
        }
        PageBox page = c.getRootLayer().getFirstPage(c, absY);
        if (page == null) {
            return gap;
        }
        if (page.getPageNo() > 0 && absY <= page.getTop() + c.getExtraSpaceTop()) {
            return page.getTop() + c.getExtraSpaceTop() - absY;
        }
        int bottom = page.getBottom(c) - c.getExtraSpaceBottom();
        return absY + gap >= bottom ? page.getBottom() + c.getExtraSpaceTop() - absY : gap;
    }

    private List<Line> createLines(LayoutContext c, List<Item> items) {
        int gap = getColumnGap(c);
        MainSizes sizes = new MainSizes(items.size());
        for (int i = 0; i < items.size(); i++) {
            measureWidth(c, items.get(i).box, sizes, i);
        }

        List<Line> lines = new ArrayList<>();
        int start = 0;
        double used = 0;
        for (int i = 0; i < items.size(); i++) {
            double width = sizes.hypothetical(i) + items.get(i).box.getHorizontalMBP(c);
            // One unit of tolerance for percentages such as 33.33%.
            if (i > start && isWrap() && used + gap + width > getContentWidth() + 1) {
                lines.add(createLine(c, items, sizes, start, i, gap));
                start = i;
                used = 0;
            }
            used += (i > start ? gap : 0) + width;
        }
        lines.add(createLine(c, items, sizes, start, items.size(), gap));
        return lines;
    }

    /**
     * Sizes the items of a line, and places them along it.
     */
    private Line createLine(LayoutContext c, List<Item> items, MainSizes all, int from, int to, int gap) {
        Line line = new Line();
        MainSizes sizes = new MainSizes(to - from);
        double space = getContentWidth() - gap * (to - from - 1);

        for (int i = from; i < to; i++) {
            Item item = items.get(i);
            line.items.add(item);
            space -= item.box.getHorizontalMBP(c);
            sizes.base[i - from] = all.base[i];
            sizes.min[i - from] = all.min[i];
            sizes.max[i - from] = all.max[i];
            sizes.grow[i - from] = all.grow[i];
            sizes.shrink[i - from] = all.shrink[i];
        }

        int[] widths = FlexLengths.resolve(space, sizes.base, sizes.min, sizes.max, sizes.grow, sizes.shrink);

        int free = (int) Math.round(space);
        int autoMargins = 0;
        for (int i = 0; i < widths.length; i++) {
            BlockBox box = line.items.get(i).box;
            free -= widths[i];
            autoMargins += box.getStyle().isAutoLeftMargin() ? 1 : 0;
            autoMargins += box.getStyle().isAutoRightMargin() ? 1 : 0;
            if (!box.isReplaced()) {
                box.setFlexContentWidth(widths[i]);
            }
        }

        // The end of the text direction is on the left in a right to left container.
        boolean fromRight = isRtl() != isReverse();
        double autoMargin = autoMargins > 0 && free > 0 ? (double) free / autoMargins : 0;
        IdentValue justify = justifyRow(fromRight);
        double[] distribution = distribute(
                autoMargin > 0 ? IdentValue.FLEX_START : justify, free, widths.length);
        if (free < 0 && isReverse() &&
            (justify == IdentValue.SPACE_AROUND || justify == IdentValue.SPACE_EVENLY)) {
            // Too long a line starts at the start of the text direction then.
            distribution[0] = free;
        }

        double x = distribution[0];
        for (int i = 0; i < widths.length; i++) {
            Item item = line.items.get(i);
            CalculatedStyle style = item.box.getStyle();
            int width = widths[i] + item.box.getHorizontalMBP(c);
            boolean autoBefore = fromRight ? style.isAutoRightMargin() : style.isAutoLeftMargin();
            boolean autoAfter = fromRight ? style.isAutoLeftMargin() : style.isAutoRightMargin();

            x += autoBefore ? autoMargin : 0;
            int left = (int) Math.round(x);
            item.x = fromRight ? getContentWidth() - left - width : left;
            x += width + (autoAfter ? autoMargin : 0) + gap + distribution[1];
        }

        return line;
    }

    /**
     * justify-content of a row in terms of flex-start and flex-end.
     */
    private IdentValue justifyRow(boolean fromRight) {
        IdentValue value = getStyle().getIdent(CSSName.JUSTIFY_CONTENT);
        if (value == IdentValue.START || value == IdentValue.END) {
            return (value == IdentValue.START) == isReverse() ? IdentValue.FLEX_END : IdentValue.FLEX_START;
        } else if (value == IdentValue.LEFT || value == IdentValue.RIGHT) {
            return (value == IdentValue.LEFT) == fromRight ? IdentValue.FLEX_END : IdentValue.FLEX_START;
        }
        return value;
    }

    /**
     * @return the space before the first and the additional space between two of count
     * boxes that leave the given free space.
     */
    private static double[] distribute(IdentValue value, double free, int count) {
        if (value == IdentValue.FLEX_END || value == IdentValue.END) {
            return new double[] { free, 0 };
        } else if (value == IdentValue.CENTER) {
            return new double[] { free / 2, 0 };
        } else if (free > 0) {
            if (value == IdentValue.SPACE_BETWEEN && count > 1) {
                return new double[] { 0, free / (count - 1) };
            } else if (value == IdentValue.SPACE_AROUND) {
                return new double[] { free / count / 2, free / count };
            } else if (value == IdentValue.SPACE_EVENLY) {
                return new double[] { free / (count + 1), free / (count + 1) };
            }
        }
        return new double[] { 0, 0 };
    }

    private static boolean isSize(CalculatedStyle style, CSSName name) {
        return !(style.valueByName(name) instanceof IdentValue);
    }

    private void measureWidth(LayoutContext c, BlockBox box, MainSizes sizes, int i) {
        CalculatedStyle style = box.getStyle();
        box.calcMinMaxWidth(c);
        int mbp = box.getHorizontalMBP(c);

        if (box.isReplaced()) {
            // Replaced elements keep their size.
            sizes.base[i] = sizes.min[i] = sizes.max[i] = Math.max(0, box.getMaxWidth() - mbp);
            return;
        }

        int container = getContentWidth();
        double inBox = getInBox(c, box, true);
        double specified = getSpecifiedWidth(c, box);
        double content = Math.max(0, getContentMaxWidth(c, box) - mbp);
        double contentMin = Math.max(0, getContentMinWidth(c, box) - mbp);

        IdentValue basis = isSize(style, CSSName.FLEX_BASIS) ?
                null : style.getIdent(CSSName.FLEX_BASIS);
        if (basis == null) {
            sizes.base[i] = Math.max(0, style.getFloatPropertyProportionalWidth(
                    CSSName.FLEX_BASIS, container, c) - inBox);
        } else if (basis == IdentValue.AUTO && specified >= 0) {
            sizes.base[i] = specified;
        } else if (basis == IdentValue.MIN_CONTENT ||
                   (basis == IdentValue.AUTO && style.getIntrinsicWidth() == IdentValue.MIN_CONTENT)) {
            sizes.base[i] = contentMin;
        } else {
            sizes.base[i] = content;
        }

        sizes.grow[i] = style.asFloat(CSSName.FLEX_GROW);
        sizes.shrink[i] = style.asFloat(CSSName.FLEX_SHRINK);
        sizes.max[i] = style.isMaxWidthNone() ?
                Double.POSITIVE_INFINITY : Math.max(0, style.getMaxWidth(c, container) - inBox);

        if (!style.isIdent(CSSName.MIN_WIDTH, IdentValue.AUTO)) {
            sizes.min[i] = Math.max(0, style.getMinWidth(c, container) - inBox);
        } else if (style.isIdent(CSSName.OVERFLOW, IdentValue.VISIBLE) || box instanceof TableBox) {
            // The automatic minimum size, CSS Flexbox 4.5.
            double min = Math.min(sizes.max[i], contentMin);
            sizes.min[i] = specified >= 0 && !(box instanceof TableBox) ? Math.min(min, specified) : min;
        }
    }

    /**
     * What box-sizing: border-box includes in a width or height.
     */
    private static double getInBox(CssContext c, BlockBox box, boolean horizontal) {
        if (box.isAnonymous() || !box.getStyle().isBorderBox()) {
            return 0;
        }
        BorderPropertySet border = box.getBorder(c);
        RectPropertySet padding = box.getPadding(c);
        return horizontal ?
                (int) border.left() + (int) padding.left() + (int) padding.right() + (int) border.right() :
                (int) border.top() + (int) padding.top() + (int) padding.bottom() + (int) border.bottom();
    }

    /**
     * @return the width of the content box from the width property, or -1.
     */
    private double getSpecifiedWidth(CssContext c, BlockBox box) {
        CalculatedStyle style = box.getStyle();
        if (box.isAnonymous() || style.isAutoWidth() || style.getIntrinsicWidth() != null) {
            return -1;
        }
        return Math.max(0, style.getFloatPropertyProportionalWidth(CSSName.WIDTH, getContentWidth(), c) -
                getInBox(c, box, true));
    }

    /**
     * Lays out the items of a line. A line of which nothing fits on the page, or with an
     * item that must not break, moves to the next page as a whole.
     */
    private void layoutLine(LayoutContext c, Line line, Line previous) {
        boolean paged = c.isPrint() && c.isPageBreaksAllowed();
        LayoutState state = paged ? c.copyStateForRelayout() : null;
        BlockBox first = line.items.get(0).box;

        if (paged) {
            IdentValue forced = getForcedBreakBefore(line, previous);
            if (forced != null) {
                line.y += moveToNextPage(c, first, line.y, forced);
            }
        }

        layoutItems(c, line);

        if (paged && c.getPageClearRetryDepth() < LayoutContext.MAX_NESTED_LAYOUT_RETRIES &&
            isLineToMove(c, line)) {

            if (previous == null && isMovedByParent()) {
                // Move the container with its first line.
                setNeedPageClear(true);
            } else if (c.takeLayoutRetry()) {
                c.setPageClearRetryDepth(c.getPageClearRetryDepth() + 1);
                try {
                    c.restoreStateForRelayout(state);
                    for (Item item : line.items) {
                        item.box.reset(c);
                    }
                    line.y += moveToNextPage(c, first, line.y, IdentValue.AUTO);
                    layoutItems(c, line);
                } finally {
                    c.setPageClearRetryDepth(c.getPageClearRetryDepth() - 1);
                }
            }
        }
    }

    /** Whether the parent lays this box out again on the next page when it asks for it. */
    private boolean isMovedByParent() {
        return isFlexItem() || (getStyle().isFlex() && getStyle().isNeedAutoMarginResolution() && !isRoot() &&
                getParent() != null);
    }

    private static IdentValue getForcedBreakBefore(Line line, Line previous) {
        for (Item item : line.items) {
            if (item.box.getStyle().isForcePageBreakBefore()) {
                return item.box.getStyle().getIdent(CSSName.BREAK_BEFORE);
            }
        }
        if (previous != null) {
            for (Item item : previous.items) {
                if (item.box.getStyle().isForcePageBreakAfter()) {
                    return item.box.getStyle().getIdent(CSSName.BREAK_AFTER);
                }
            }
        }
        return null;
    }

    /**
     * @return how far down the next page starts from y.
     */
    private static int moveToNextPage(LayoutContext c, BlockBox box, int y, IdentValue pageBreak) {
        box.setY(y);
        box.calcCanvasLocation();
        return box.forcePageBreakBefore(c, pageBreak, false);
    }

    private void layoutItems(LayoutContext c, Line line) {
        int bottom = 0;
        for (Item item : line.items) {
            item.y = line.y;
            item.box.setNeedPageClear(false);
            int movedDown = layoutBox(c, item.box, item.x, item.y);
            // Below the header of a table repeated on this page.
            item.y += movedDown;
            bottom = Math.max(bottom, item.y - line.y + item.height());
        }

        int ascent = 0;
        for (Item item : line.items) {
            if (isBaselineAligned(item)) {
                ascent = Math.max(ascent, getAscent(c, item));
            }
        }
        for (Item item : line.items) {
            if (isBaselineAligned(item)) {
                bottom = Math.max(bottom, ascent - getAscent(c, item) + item.height());
            }
        }

        line.ascent = ascent;
        line.height = bottom;
    }

    /**
     * @return how far below the given position the box started.
     */
    private int layoutBox(LayoutContext c, BlockBox box, int x, int y) {
        box.setX(x);
        box.setY(y);
        box.initContainingLayer(c);
        box.calcCanvasLocation();

        c.translate(x, y);
        int relativeX = 0;
        int relativeY = 0;
        if (box.getStyle().isRelative()) {
            relativeX = box.positionRelative(c).width;
            relativeY = box.getRelativeOffset().height;
            c.translate(relativeX, relativeY);
            box.calcCanvasLocation();
        }

        box.layout(c);
        c.translate(-box.getX(), -box.getY());

        if (c.isPrint()) {
            c.getRootLayer().ensureHasPage(c, box);
        }
        return box.getY() - y - relativeY;
    }

    private boolean isLineToMove(LayoutContext c, Line line) {
        int top = getAbsY() + getTy() + line.y;
        PageBox page = c.getRootLayer().getFirstPage(c, top);
        int start = previousContentTop(line, top);
        if (page == null || start <= page.getTop() + c.getExtraSpaceTop()) {
            return false;
        }

        int bottom = page.getBottom(c) - c.getExtraSpaceBottom();
        boolean text = false;
        boolean textFits = false;

        for (Item item : line.items) {
            if (item.box.isNeedPageClear()) {
                return true;
            }
            if ((item.box.getStyle().isAvoidPageBreakInside() || item.box.isReplaced()) &&
                top + item.height() > bottom) {
                return true;
            }
            int baseline = item.box.calcBaseline(c);
            if (baseline != NO_BASELINE) {
                text = true;
                textFits |= baseline < bottom;
            }
        }
        return text && !textFits;
    }

    /**
     * Where the content before a break above the line would end: the top of the container
     * for its first line, as the container moves with it.
     */
    private int previousContentTop(Line line, int top) {
        return line == _lines.get(0) ? getAbsY() : top;
    }

    /* The cross axis of rows */

    private IdentValue getAlign(BlockBox box) {
        IdentValue align = box.isAnonymous() ?
                IdentValue.AUTO : box.getStyle().getIdent(CSSName.ALIGN_SELF);
        if (align == IdentValue.AUTO) {
            align = getStyle().getIdent(CSSName.ALIGN_ITEMS);
        }
        return align == IdentValue.NORMAL ? IdentValue.STRETCH : align;
    }

    private static boolean isAutoVerticalMargin(BlockBox box) {
        return isAutoMargin(box, CSSName.MARGIN_TOP) || isAutoMargin(box, CSSName.MARGIN_BOTTOM);
    }

    private static boolean isAutoMargin(BlockBox box, CSSName side) {
        return !box.isAnonymous() && box.getStyle().isIdent(side, IdentValue.AUTO);
    }

    private boolean isBaselineAligned(Item item) {
        return getAlign(item.box) == IdentValue.BASELINE && !isAutoVerticalMargin(item.box);
    }

    private static int getAscent(LayoutContext c, Item item) {
        int baseline = item.box instanceof FlexBox ?
                ((FlexBox) item.box).calcAlignmentBaseline(c) : item.box.calcBaseline(c);
        // Without a baseline that of the item is its bottom border edge.
        return baseline == NO_BASELINE ?
                item.height() - (int) item.box.getMargin(c).bottom() : baseline - item.box.getAbsY();
    }

    /**
     * Places lines and items in a content box of the given height.
     */
    private void alignLines(LayoutContext c, int height) {
        Line last = _lines.get(_lines.size() - 1);
        double free = height - (last.y + last.height);
        double[] distribution = { 0, 0 };
        double grow = 0;

        if (!isWrap()) {
            // The only line is as high as the container.
            grow = free;
        } else if (free != 0) {
            IdentValue align = getStyle().getIdent(CSSName.ALIGN_CONTENT);
            if (align == IdentValue.NORMAL || align == IdentValue.STRETCH) {
                grow = Math.max(0, free / _lines.size());
                align = IdentValue.FLEX_START;
            }
            if (isWrapReverse()) {
                if (align == IdentValue.SPACE_BETWEEN && (free < 0 || _lines.size() == 1)) {
                    align = IdentValue.FLEX_START;
                }
                align = align == IdentValue.FLEX_START ? IdentValue.FLEX_END :
                        align == IdentValue.FLEX_END ? IdentValue.FLEX_START : align;
            }
            distribution = distribute(align, free - grow * _lines.size(), _lines.size());
        }

        for (int i = 0; i < _lines.size(); i++) {
            Line line = _lines.get(i);
            int y = line.y + (int) Math.round(distribution[0] + i * (distribution[1] + grow));
            int lineHeight = line.height + (int) Math.round(grow);
            for (Item item : line.items) {
                alignInLine(c, line, item, y, lineHeight);
            }
        }
    }

    private void alignInLine(LayoutContext c, Line line, Item item, int y, int lineHeight) {
        IdentValue align = getAlign(item.box);
        boolean stretch = align == IdentValue.STRETCH;

        if (stretch && !isAutoVerticalMargin(item.box) && !item.box.isReplaced() &&
            !(item.box instanceof TableBox) &&
            (item.box.isAnonymous() || item.box.getStyle().isAutoHeight())) {
            double[] limits = getHeightLimits(c, item.box);
            int mbp = item.box.getVerticalMBP(c);
            double content = Math.max(limits[0], Math.min(limits[1], lineHeight - (item.y - line.y) - mbp));
            setItemHeight(c, item, (int) Math.max(0, content) + mbp);
        }

        int free = lineHeight - item.height();
        int offset;
        if (isAutoVerticalMargin(item.box)) {
            boolean top = isAutoMargin(item.box, CSSName.MARGIN_TOP);
            boolean bottom = isAutoMargin(item.box, CSSName.MARGIN_BOTTOM);
            offset = free <= 0 || !top ? 0 : bottom ? free / 2 : free;
        } else if (align == IdentValue.CENTER) {
            offset = free / 2;
        } else if (align == IdentValue.BASELINE) {
            offset = line.ascent - getAscent(c, item);
        } else if (align == IdentValue.END || align == IdentValue.SELF_END ||
                   align == (isWrapReverse() ? IdentValue.FLEX_START : IdentValue.FLEX_END) ||
                   (stretch && isWrapReverse())) {
            offset = free;
        } else {
            offset = 0;
        }

        moveItem(c, item, y + offset);
    }

    /* Columns */

    private void layoutColumn(LayoutContext c, int contentStart) {
        int gap = getRowGap(c);
        Line line = new Line();
        line.items.addAll(getItems());
        if (isReverse()) {
            Collections.reverse(line.items);
        }

        for (int i = 0; i < line.items.size(); i++) {
            BlockBox box = line.items.get(i).box;
            int width = calcColumnItemWidth(c, box);
            if (!box.isReplaced()) {
                box.setFlexContentWidth(width);
            }
            box.setFlexColumnPosition(
                    alignInColumn(box, getContentWidth() - width - box.getHorizontalMBP(c)), i == 0 ? 0 : gap);
        }

        // Block layout does the page breaks between and inside the items. The children are
        // in visual order only meanwhile, as painting and tagging need the document's.
        if (isReverse()) {
            reverseChildren();
        }
        try {
            BlockBoxing.layoutContent(c, this, contentStart);
        } finally {
            if (isReverse()) {
                reverseChildren();
            }
        }

        for (Item item : line.items) {
            item.x = item.box.getX();
            item.y = item.box.getY();
            if (item.box.getRelativeOffset() != null) {
                item.y -= item.box.getRelativeOffset().height;
            }
        }

        if (!line.items.isEmpty()) {
            _lines = Collections.singletonList(line);
            if (isAutoHeight()) {
                int height = calcColumnHeight(c, line);
                if (height > getHeight() && !isAcrossPages(c, height)) {
                    // Items are higher than their content from flex-basis.
                    setHeight(height);
                }
            }
        }
    }

    private void reverseChildren() {
        List<Box> children = new ArrayList<>(getChildren());
        Collections.reverse(children);
        removeAllChildren();
        for (Box child : children) {
            addChild(child);
        }
    }

    /**
     * @return the width of the content box.
     */
    private int calcColumnItemWidth(LayoutContext c, BlockBox box) {
        CalculatedStyle style = box.getStyle();
        box.calcMinMaxWidth(c);
        int mbp = box.getHorizontalMBP(c);
        if (box.isReplaced()) {
            return box.getMaxWidth() - mbp;
        }

        int available = getContentWidth() - mbp;
        double width = getSpecifiedWidth(c, box);
        if (width < 0) {
            boolean stretch = getAlign(box) == IdentValue.STRETCH &&
                    style.getIntrinsicWidth() == null &&
                    !style.isAutoLeftMargin() && !style.isAutoRightMargin();
            int min = box.getMinWidth() - mbp;
            int max = box.getMaxWidth() - mbp;
            if (stretch) {
                width = available;
            } else if (style.getIntrinsicWidth() == IdentValue.MIN_CONTENT) {
                width = min;
            } else if (style.getIntrinsicWidth() == IdentValue.MAX_CONTENT) {
                width = max;
            } else {
                width = Math.min(Math.max(min, available), max);
            }
        }

        double inBox = getInBox(c, box, true);
        if (!style.isMaxWidthNone()) {
            width = Math.min(width, style.getMaxWidth(c, getContentWidth()) - inBox);
        }
        width = Math.max(width, style.getMinWidth(c, getContentWidth()) - inBox);
        return (int) Math.max(0, width);
    }

    /**
     * @return the left edge of an item that leaves the given free space beside it.
     */
    private int alignInColumn(BlockBox box, int free) {
        boolean autoLeft = box.getStyle().isAutoLeftMargin();
        boolean autoRight = box.getStyle().isAutoRightMargin();
        if ((autoLeft || autoRight) && free > 0) {
            return !autoLeft ? 0 : autoRight ? free / 2 : free;
        }

        IdentValue align = getAlign(box);
        if (align == IdentValue.CENTER) {
            return free / 2;
        }
        boolean end = align == IdentValue.FLEX_END || align == IdentValue.END || align == IdentValue.SELF_END;
        boolean right = align == IdentValue.SELF_START || align == IdentValue.SELF_END ?
                box.getStyle().getDirection() == IdentValue.RTL : isRtl();
        return end != right ? free : 0;
    }

    /**
     * @return the least and the largest height of the content box from min-height and
     * max-height.
     */
    private double[] getHeightLimits(CssContext c, BlockBox box) {
        CalculatedStyle style = box.getStyle();
        double inBox = getInBox(c, box, false);
        int container = Math.max(0, getCSSHeight(c));
        double max = style.isMaxHeightNone() ?
                Double.POSITIVE_INFINITY : Math.max(0, style.getMaxHeight(c, container) - inBox);
        return new double[] { Math.max(0, style.getMinHeight(c, container) - inBox), max };
    }

    /**
     * @param container the height that percentages refer to, or -1 when there is none.
     */
    private MainSizes measureHeights(LayoutContext c, List<Item> items, int container) {
        MainSizes sizes = new MainSizes(items.size());
        for (int i = 0; i < items.size(); i++) {
            BlockBox box = items.get(i).box;
            CalculatedStyle style = box.getStyle();
            int mbp = box.getVerticalMBP(c);

            if (box.isReplaced() || box instanceof TableBox) {
                sizes.base[i] = sizes.min[i] = sizes.max[i] = Math.max(0, items.get(i).height() - mbp);
                continue;
            }

            double inBox = getInBox(c, box, false);
            double content = Math.max(0, box.getChildrenHeight() - mbp);
            int cssHeight = box.getCSSHeight(c);
            double specified = cssHeight == -1 ? -1 : Math.max(0, cssHeight - inBox);

            boolean definiteBasis = isSize(style, CSSName.FLEX_BASIS) &&
                    (container >= 0 || style.hasAbsoluteUnit(CSSName.FLEX_BASIS));
            if (definiteBasis) {
                sizes.base[i] = Math.max(0, style.getFloatPropertyProportionalHeight(
                        CSSName.FLEX_BASIS, Math.max(0, container), c) - inBox);
            } else if (specified >= 0 && style.isIdent(CSSName.FLEX_BASIS, IdentValue.AUTO)) {
                sizes.base[i] = specified;
            } else {
                sizes.base[i] = content;
            }

            sizes.grow[i] = style.asFloat(CSSName.FLEX_GROW);
            sizes.shrink[i] = style.asFloat(CSSName.FLEX_SHRINK);

            double[] limits = getHeightLimits(c, box);
            sizes.min[i] = limits[0];
            sizes.max[i] = limits[1];
            if (style.isIdent(CSSName.MIN_HEIGHT, IdentValue.AUTO) &&
                style.isIdent(CSSName.OVERFLOW, IdentValue.VISIBLE)) {
                sizes.min[i] = Math.min(limits[1], specified >= 0 ? Math.min(specified, content) : content);
            }
        }
        return sizes;
    }

    private int calcColumnHeight(LayoutContext c, Line line) {
        MainSizes sizes = measureHeights(c, line.items, -1);
        double height = getRowGap(c) * (line.items.size() - 1);
        for (int i = 0; i < line.items.size(); i++) {
            height += sizes.hypothetical(i) + line.items.get(i).box.getVerticalMBP(c);
        }
        return (int) Math.round(height);
    }

    /**
     * Whether a content box of the given height does not fit on the page it starts on.
     */
    private boolean isAcrossPages(LayoutContext c, int height) {
        int top = getAbsY() + getTy();
        return c.isPrint() && c.isPageBreaksAllowed() && isAcrossPages(c, top, top + height);
    }

    private static boolean isAcrossPages(LayoutContext c, int top, int bottom) {
        if (top < 0) {
            return false;
        }
        PageBox page = c.getRootLayer().getFirstPage(c, top);
        return page == null || bottom > page.getBottom(c) - c.getExtraSpaceBottom();
    }

    /**
     * Flexes and justifies the items of a column in a content box of the given height.
     * A column over several pages stays as block layout broke it.
     */
    private void flexColumn(LayoutContext c, int height, boolean definite) {
        List<Item> items = _lines.get(0).items;
        Item last = items.get(items.size() - 1);
        if (isAcrossPages(c, Math.max(height, last.y + last.height()))) {
            return;
        }

        int gap = getRowGap(c);
        MainSizes sizes = measureHeights(c, items, definite ? height : -1);
        double space = height - gap * (items.size() - 1);
        for (Item item : items) {
            space -= item.box.getVerticalMBP(c);
        }

        int[] heights = FlexLengths.resolve(space, sizes.base, sizes.min, sizes.max, sizes.grow, sizes.shrink);

        int free = (int) Math.round(space);
        int autoMargins = 0;
        for (int i = 0; i < heights.length; i++) {
            BlockBox box = items.get(i).box;
            free -= heights[i];
            autoMargins += isAutoMargin(box, CSSName.MARGIN_TOP) ? 1 : 0;
            autoMargins += isAutoMargin(box, CSSName.MARGIN_BOTTOM) ? 1 : 0;
        }

        IdentValue justify = getStyle().getIdent(CSSName.JUSTIFY_CONTENT);
        if (isReverse()) {
            // The items are in visual order, but flex-start is at the bottom.
            if (justify == IdentValue.FLEX_END) {
                justify = IdentValue.FLEX_START;
            } else if (justify == IdentValue.FLEX_START || justify == IdentValue.NORMAL ||
                       justify == IdentValue.STRETCH ||
                       (justify == IdentValue.SPACE_BETWEEN && (free <= 0 || items.size() == 1))) {
                justify = IdentValue.FLEX_END;
            }
        }

        double autoMargin = autoMargins > 0 && free > 0 ? (double) free / autoMargins : 0;
        double[] distribution = distribute(
                autoMargin > 0 ? IdentValue.FLEX_START : justify, free, items.size());

        double y = distribution[0];
        for (int i = 0; i < heights.length; i++) {
            Item item = items.get(i);
            y += isAutoMargin(item.box, CSSName.MARGIN_TOP) ? autoMargin : 0;
            setItemHeight(c, item, heights[i] + item.box.getVerticalMBP(c));
            moveItem(c, item, (int) Math.round(y));
            y += item.height() + gap + distribution[1] +
                 (isAutoMargin(item.box, CSSName.MARGIN_BOTTOM) ? autoMargin : 0);
        }
    }

    /* Moving and resizing items that are laid out */

    private static void setItemHeight(LayoutContext c, Item item, int height) {
        BlockBox box = item.box;
        if (height == box.getHeight()) {
            return;
        }
        box.setHeight(height);

        if (box instanceof FlexBox) {
            FlexBox container = (FlexBox) box;
            container.useHeight(c, height - box.getVerticalMBP(c), true);
        }

        if (box.getLayer() != null) {
            // Boxes positioned from the bottom of this one, or at a percentage of its
            // height, were placed at its old height.
            for (Layer layer : box.getLayer().getChildren()) {
                BlockBox positioned = layer.getMaster();
                CalculatedStyle style = positioned.getStyle();
                boolean fromHeight = !style.isBottomAuto() ||
                        (!style.isTopAuto() && !style.hasAbsoluteUnit(CSSName.TOP));
                if (!layer.isForDeletion() && style.isAbsolute() &&
                    positioned.getContainingBlock() == box && fromHeight) {
                    positioned.positionAbsolute(c, POSITION_VERTICALLY);
                }
            }
        }
    }

    /**
     * Moves an item to y, unless a page break is involved: its lines were placed around
     * the page breaks where it was laid out, so it stays there.
     */
    private static void moveItem(LayoutContext c, Item item, int y) {
        int moved = y - item.y;
        if (moved == 0) {
            return;
        }

        if (c.isPrint() && c.isPageBreaksAllowed()) {
            int top = item.box.getAbsY();
            int bottom = top + item.height();
            if (isAcrossPages(c, top, bottom) || isAcrossPages(c, top + moved, bottom + moved)) {
                return;
            }
        }

        item.y = y;
        item.box.setY(item.box.getY() + moved);
        item.box.calcCanvasLocation();
        item.box.calcChildLocations();
    }

    /* Baselines */

    /**
     * The baseline of the first line: that of the items aligned to it if there are any,
     * else of its first item.
     */
    @Override
    public int calcBaseline(LayoutContext c) {
        return _lines.isEmpty() ? NO_BASELINE : getBaselineItem().box.calcBaseline(c);
    }

    /**
     * Like {@link #calcBaseline(LayoutContext)}, but an item without text has a baseline
     * too, its bottom border edge.
     */
    private int calcAlignmentBaseline(LayoutContext c) {
        if (_lines.isEmpty()) {
            return NO_BASELINE;
        }
        Item item = getBaselineItem();
        return item.box.getAbsY() + getAscent(c, item);
    }

    private Item getBaselineItem() {
        List<Item> items = _lines.get(isWrapReverse() && !isColumn() ? _lines.size() - 1 : 0).items;
        Item first = items.get(0);
        if (!isColumn()) {
            for (Item item : items) {
                if (isBaselineAligned(item)) {
                    first = item;
                    break;
                }
            }
        }
        return first;
    }

    @Override
    public int calcInlineBaseline(CssContext c) {
        return _inlineBaseline;
    }
}
