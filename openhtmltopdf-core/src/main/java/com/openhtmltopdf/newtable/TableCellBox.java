/*
 * {{{ header & license
 * Copyright (c) 2007 Wisconsin Court System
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
package com.openhtmltopdf.newtable;

import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.Path2D;
import java.util.List;
import java.util.Set;

import com.openhtmltopdf.css.constants.CSSName;
import com.openhtmltopdf.css.constants.IdentValue;
import com.openhtmltopdf.css.parser.FSColor;
import com.openhtmltopdf.css.parser.FSRGBColor;
import com.openhtmltopdf.css.style.CalculatedStyle;
import com.openhtmltopdf.css.style.CssContext;
import com.openhtmltopdf.css.style.Length;
import com.openhtmltopdf.css.style.derived.BorderPropertySet;
import com.openhtmltopdf.css.style.derived.RectPropertySet;
import com.openhtmltopdf.layout.CollapsedBorderSide;
import com.openhtmltopdf.layout.FloatManager;
import com.openhtmltopdf.layout.LayoutContext;
import com.openhtmltopdf.render.BlockBox;
import com.openhtmltopdf.render.BorderPainter;
import com.openhtmltopdf.render.Box;
import com.openhtmltopdf.render.ContentLimit;
import com.openhtmltopdf.render.ContentLimitContainer;
import com.openhtmltopdf.render.PageBox;
import com.openhtmltopdf.render.RenderingContext;

public class TableCellBox extends BlockBox {
    public static final TableCellBox SPANNING_CELL = new TableCellBox();
    
    private int _row;
    private int _col;
    
    private TableBox _table;
    private TableSectionBox _section;
    
    private BorderPropertySet _collapsedLayoutBorder;
    private BorderPropertySet _collapsedPaintingBorder;
    
    private CollapsedBorderValue _collapsedBorderTop;
    private CollapsedBorderValue _collapsedBorderRight;
    private CollapsedBorderValue _collapsedBorderBottom;
    private CollapsedBorderValue _collapsedBorderLeft;
    
    // 'double', 'solid', 'dashed', 'dotted', 'ridge', 'outset', 'groove', and the lowest: 'inset'. 
    private static final int[] BORDER_PRIORITIES = new int[IdentValue.getIdentCount()];
    
    static {
        BORDER_PRIORITIES[IdentValue.DOUBLE.FS_ID] = 1;
        BORDER_PRIORITIES[IdentValue.SOLID.FS_ID] = 2;
        BORDER_PRIORITIES[IdentValue.DASHED.FS_ID] = 3;
        BORDER_PRIORITIES[IdentValue.DOTTED.FS_ID] = 4;
        BORDER_PRIORITIES[IdentValue.RIDGE.FS_ID] = 5;
        BORDER_PRIORITIES[IdentValue.OUTSET.FS_ID] = 6;
        BORDER_PRIORITIES[IdentValue.GROOVE.FS_ID] = 7;
        BORDER_PRIORITIES[IdentValue.INSET.FS_ID] = 8;
    }
    
    private static final int BCELL = 10;
    private static final int BROW = 9;
    private static final int BROWGROUP = 8;
    private static final int BCOL = 7;
    private static final int BTABLE = 6;
    
    public TableCellBox() {
    }
    
    @Override
    public BlockBox copyOf() {
        TableCellBox result = new TableCellBox();
        result.setStyle(getStyle());
        result.setElement(getElement());
        
        return result;
    }
    
    @Override
    public BorderPropertySet getBorder(CssContext cssCtx) {
        if (getTable().getStyle().isCollapseBorders()) {
            // Should always be non-null, but might not be if layout code crashed
            return _collapsedLayoutBorder == null ? 
                    BorderPropertySet.EMPTY_BORDER : _collapsedLayoutBorder;
        } else {
            return super.getBorder(cssCtx);
        }
    }
    
    public void calcCollapsedBorder(CssContext c) {
        CollapsedBorderValue top = collapsedTopBorder(c);
        CollapsedBorderValue right = collapsedRightBorder(c);
        CollapsedBorderValue bottom = collapsedBottomBorder(c);
        CollapsedBorderValue left = collapsedLeftBorder(c);

        boolean allowBevel = getStyle().isIdent(CSSName.FS_BORDER_RENDERING, IdentValue.AUTO);

        _collapsedPaintingBorder = new BorderPropertySet(allowBevel, top, right, bottom, left);

        // Give the extra pixel to top and left.
        top.setWidth((top.width()+1)/2);
        right.setWidth(right.width()/2);
        bottom.setWidth(bottom.width()/2);
        left.setWidth((left.width()+1)/2);

        _collapsedLayoutBorder = new BorderPropertySet(allowBevel, top, right, bottom, left);

        _collapsedBorderTop = top;
        _collapsedBorderRight = right;
        _collapsedBorderBottom = bottom;
        _collapsedBorderLeft = left;
    }

    public int getCol() {
        return _col;
    }

    public void setCol(int col) {
        _col = col;
    }

    public int getRow() {
        return _row;
    }

    public void setRow(int row) {
        _row = row;
    }
    
    @Override
    public void layout(LayoutContext c) {
        super.layout(c);
    }
    
    public TableBox getTable() {
        // cell -> row -> section -> table
        if (_table == null) {
            _table = (TableBox)getParent().getParent().getParent();
        }
        return _table;
    }
    
    public TableSectionBox getSection() {
        if (_section == null) {
            _section = (TableSectionBox)getParent().getParent();
        }
        return _section;
    }
    
    public Length getOuterStyleWidth(CssContext c) {
        Length result = getStyle().asLength(c, CSSName.WIDTH);
        if (result.isVariable() || result.isPercent()) {
            return result;
        }
        
        int bordersAndPadding = 0;
        BorderPropertySet border = getBorder(c);
        bordersAndPadding += (int)border.left() + (int)border.right();
        
        RectPropertySet padding = getPadding(c);
        bordersAndPadding += (int)padding.left() + (int)padding.right();
        
        result.setValue(result.value() + bordersAndPadding);
        
        return result;
    }
    
    public Length getOuterStyleOrColWidth(CssContext c) {
        Length result = getOuterStyleWidth(c);
        if (getStyle().getColSpan() > 1 || ! result.isVariable()) {
            return result;
        }
        TableColumn col = getTable().colElement(getCol());
        if (col != null) {
            // XXX Need to add in collapsed borders from cell (if collapsing borders)
            result = col.getStyle().asLength(c, CSSName.WIDTH);
        }
        return result;
    }
    
    public void setLayoutWidth(LayoutContext c, int width) {
        calcDimensions(c);
        
        setContentWidth(width - getLeftMBP() - getRightMBP());
    }
    
    @Override
    public boolean isAutoHeight() {
        return getStyle().isAutoHeight() || ! getStyle().hasAbsoluteUnit(CSSName.HEIGHT);
    }
    
    @Override
    public int calcBaseline(LayoutContext c) {
        int result = super.calcBaseline(c);
        if (result != NO_BASELINE) {
            return result;
        } else {
            Rectangle contentArea = getContentAreaEdge(getAbsX(), getAbsY(), c);
            return (int)contentArea.getY();
        }
    }
    
    public int calcBlockBaseline(LayoutContext c) {
        return super.calcBaseline(c);
    }
    
    public void moveContent(LayoutContext c, final int deltaY) {
        for (int i = 0; i < getChildCount(); i++) {
            Box b = getChild(i);
            b.setY(b.getY() + deltaY);
        }
        
        getPersistentBFC().getFloatManager().performFloatOperation(
                new FloatManager.FloatOperation() {
                    public void operate(Box floater) {
                        floater.setY(floater.getY() + deltaY);
                    }
                });
        
        calcChildLocations();
    }

    public boolean isPageBreaksChange(LayoutContext c, int posDeltaY) {
        if (! c.isPageBreaksAllowed()) {
            return false;
        }

        PageBox page = c.getRootLayer().getFirstPage(c, this);

        if (page == null) {
            return false;
        }

        int bottomEdge = getAbsY() + getChildrenHeight();

        int pageUsableBottom = page.getBottom(c) - c.getExtraSpaceBottom();

        return (bottomEdge >= pageUsableBottom ||
                    bottomEdge + posDeltaY >= pageUsableBottom);
    }

    public IdentValue getVerticalAlign() {
        IdentValue val = getStyle().getIdent(CSSName.VERTICAL_ALIGN);
        
        if (val == IdentValue.TOP || val == IdentValue.MIDDLE || val == IdentValue.BOTTOM) {
            return val;
        } else {
            return IdentValue.BASELINE;
        }
    }

    private boolean isPaintBackgroundsAndBorders() {
        boolean showEmpty = getStyle().isShowEmptyCells();
        // XXX Not quite right, but good enough for now 
        // (e.g. absolute boxes will be counted as content here when the spec 
        // says the cell should be treated as empty).  
        return showEmpty || getChildrenContentType() != BlockBox.ContentType.EMPTY;
    }

    @Override
    public void paintBackground(RenderingContext c) {
        if (isPaintBackgroundsAndBorders() && getStyle().isVisible(c, this)) {
            Rectangle bounds;
            if (c.isPrint() && getTable().getStyle().isPaginateTable()) {
                bounds = getContentLimitedBorderEdge(c);
                bounds = adjustBoundsToAvoidTheadOverlap(c, bounds);
                bounds = extendCollapsedSlicedEdges(c, bounds);
            } else {
                bounds = getPaintingBorderEdge(c);    
            }
            
            if (bounds != null && bounds.height > 0) {
                paintBackgroundStack(c, bounds);
            }
        }
    }

    /**
     * Gets the bottom Y position of the thead section in the table.
     *
     * @param table The table containing the thead
     * @return the absolute Y position of thead's bottom, or -1 if no thead found
     */
    private int getTheadBottom(TableBox table) {
        for (int i = 0; i < table.getChildCount(); i++) {
            Box child = table.getChild(i);
            if (child instanceof TableSectionBox) {
                TableSectionBox tableSection = (TableSectionBox) child;
                if (tableSection.isHeader()) {
                    return tableSection.getAbsY() + tableSection.getHeight();
                }
            }
        }
        return -1;
    }

    /**
     * Adjusts the bounds of a body rowspan cell on continuation pages to avoid overlapping
     * with thead. For rowspan cells that span multiple pages, this ensures the cell's
     * rendering starts after the thead section on subsequent pages.
     *
     * @return adjusted bounds that don't overlap with thead, or the original bounds if no adjustment needed
     */
    private Rectangle adjustBoundsToAvoidTheadOverlap(RenderingContext c, Rectangle bounds) {
        // Only adjust for rowspan cells on subsequent pages
        if (bounds == null || getStyle().getRowSpan() <= 1) {
            return bounds;
        }

        // A cell of the header (or the footer) is repositioned for every page it repeats
        // on, so its bounds are already page local and never content limited. A header
        // cell spanning the header rows starts at the top of the header, which would
        // otherwise be clipped away as an overlap with the header itself.
        TableSectionBox section = getSection();
        if (section.isHeader() || section.isFooter()) {
            return bounds;
        }

        ContentLimitContainer contentLimitContainer = ((TableRowBox)getParent()).getContentLimitContainer();
        if (contentLimitContainer == null || c.getPageNo() <= contentLimitContainer.getInitialPageNo()) {
            return bounds;
        }

        // This is a continuation page - check for thead overlap
        int theadBottom = getTheadBottom(getTable());
        if (theadBottom != -1 && bounds.y < theadBottom) {
            // Adjust bounds to start after thead
            int overlap = theadBottom - bounds.y;
            bounds = new Rectangle(bounds); // Create a copy to avoid modifying original
            bounds.y = theadBottom;
            bounds.height = Math.max(0, bounds.height - overlap);
        }

        return bounds;
    }

    private void paintBackgroundStack(RenderingContext c, Rectangle bounds) {
        Rectangle imageContainer;
        
        // The backgrounds are painted inside the border, so a side that a page
        // break cuts off must not keep its border width either.
        int sides = isPaginatedPrint(c) ? getFragmentBorderSides(c) : BorderPainter.ALL;
        boolean slicedTop = (sides & BorderPainter.TOP) == 0;
        boolean slicedBottom = (sides & BorderPainter.BOTTOM) == 0;
        BorderPropertySet border = getStyle().getBorder(c).withoutVerticalSides(slicedTop, slicedBottom);
        TableColumn column = getTable().colElement(getCol());
        if (column != null) {
            c.getOutputDevice().paintBackground(
                    c, column.getStyle(), 
                    bounds, getTable().getColumnBounds(c, getCol()),
                    border);
        }
        
        Box row = getParent();
        Box section = row.getParent();
        
        CalculatedStyle tableStyle = getTable().getStyle();
        
        CalculatedStyle sectionStyle = section.getStyle();
        
        imageContainer = section.getPaintingBorderEdge(c);
        imageContainer.y += tableStyle.getBorderVSpacing(c);
        imageContainer.height -= tableStyle.getBorderVSpacing(c);
        imageContainer.x += tableStyle.getBorderHSpacing(c);
        imageContainer.width -= 2*tableStyle.getBorderHSpacing(c);
        
        c.getOutputDevice().paintBackground(c, sectionStyle, bounds, imageContainer, border);
        
        CalculatedStyle rowStyle = row.getStyle();
        
        imageContainer = row.getPaintingBorderEdge(c);
        imageContainer.x += tableStyle.getBorderHSpacing(c);
        imageContainer.width -= 2*tableStyle.getBorderHSpacing(c);
        
        c.getOutputDevice().paintBackground(c, rowStyle, bounds, imageContainer, border);
        
        BorderPropertySet cellBorder = _collapsedLayoutBorder != null ?
                _collapsedLayoutBorder.withoutVerticalSides(slicedTop, slicedBottom) : border;

        c.getOutputDevice().paintBackground(c, getStyle(), bounds, getPaintingBorderEdge(c), cellBorder);
    }
    
    @Override
    public void paintBorder(RenderingContext c) {
        if (isPaintBackgroundsAndBorders() && ! hasCollapsedPaintingBorder()) {
            // Collapsed table borders are painted separately
            if (c.isPrint() && getTable().getStyle().isPaginateTable() && getStyle().isVisible(c, this)) {
                Rectangle bounds = getContentLimitedBorderEdge(c);
                bounds = adjustBoundsToAvoidTheadOverlap(c, bounds);
                if (bounds != null && bounds.height > 0) {
                    c.getOutputDevice().paintBorder(c, getStyle(), bounds, getFragmentBorderSides(c));
                }
            } else {
                super.paintBorder(c);
            }
        }
    }
    
    public void paintCollapsedBorder(RenderingContext c, int side) {
        if (!isCollapsedSidePainted(c, side)) {
            return;
        }
        c.getOutputDevice().paintCollapsedBorder(
                c, getCollapsedPaintingBorder(), getCollapsedBorderBounds(c), side);
    }

    private boolean isCollapsedSidePainted(RenderingContext c, int side) {
        return !isPaginatedPrint(c) || (getFragmentBorderSides(c) & side) != 0;
    }

    /**
     * Paints collapsed border sides in the given order. A translucent border is
     * painted as Chrome does: each edge once, though neighbouring cells both
     * have it, and twice where a horizontal and a vertical edge cross. So
     * consecutive solid sides of one translucent colour are filled as plain
     * rectangles in two shapes, one for the horizontal and one for the
     * vertical sides. Opaque sides are painted one by one as before; painting
     * them twice changes nothing.
     */
    public static void paintCollapsedBorders(RenderingContext c, List<CollapsedBorderSide> borders) {
        Path2D horizontal = null;
        Path2D vertical = null;
        FSColor runColor = null;

        for (CollapsedBorderSide border : borders) {
            TableCellBox cell = border.getCell();
            int side = border.getSide();

            if (!cell.isCollapsedSidePainted(c, side)) {
                continue;
            }

            BorderPropertySet painting = cell.getCollapsedPaintingBorder();
            FSColor color = BorderPainter.getSideColor(painting, side);
            Shape shape = isTranslucent(color) ?
                    BorderPainter.getSolidSideRect(cell.getCollapsedBorderBounds(c), side, painting) : null;

            if (shape == null || (horizontal != null && !color.equals(runColor))) {
                fillCollapsedBorders(c, horizontal, vertical, runColor);
                horizontal = null;
                vertical = null;
            }

            if (shape == null) {
                cell.paintCollapsedBorder(c, side);
                continue;
            }

            if (horizontal == null) {
                horizontal = new Path2D.Float(Path2D.WIND_NON_ZERO);
                vertical = new Path2D.Float(Path2D.WIND_NON_ZERO);
                runColor = color;
            }

            boolean isHorizontal = side == BorderPainter.TOP || side == BorderPainter.BOTTOM;
            (isHorizontal ? horizontal : vertical).append(shape, false);
        }

        fillCollapsedBorders(c, horizontal, vertical, runColor);
    }

    private static boolean isTranslucent(FSColor color) {
        return color instanceof FSRGBColor && ((FSRGBColor) color).getAlpha() < 1f;
    }

    private static void fillCollapsedBorders(RenderingContext c, Path2D horizontal, Path2D vertical, FSColor color) {
        if (horizontal == null) {
            return;
        }

        c.getOutputDevice().setColor(color);

        for (Path2D sides : new Path2D[] { horizontal, vertical }) {
            if (sides.getCurrentPoint() != null) {
                c.getOutputDevice().fill(sides);
            }
        }
    }

    /**
     * In the collapsing border model the borders of the rows beside a page break
     * reach half their width past the grid line. A sliced fragment's background
     * does the same, so that it ends flush with them.
     */
    private Rectangle extendCollapsedSlicedEdges(RenderingContext c, Rectangle bounds) {
        if (bounds == null || !hasCollapsedPaintingBorder()) {
            return bounds;
        }
        int sides = getFragmentBorderSides(c);
        BorderPropertySet border = getCollapsedPaintingBorder();
        if ((sides & BorderPainter.TOP) == 0) {
            int extra = (int) border.top() / 2;
            bounds.y -= extra;
            bounds.height += extra;
        }
        if ((sides & BorderPainter.BOTTOM) == 0) {
            bounds.height += ((int) border.bottom() + 1) / 2;
        }
        return bounds;
    }

    private boolean isPaginatedPrint(RenderingContext c) {
        return c.isPrint() && getTable().getStyle().isPaginateTable();
    }

    /**
     * The border sides of the cell's fragment on the current page. As for other
     * boxes, a page break that splits the cell leaves its edge at the break
     * without a border, as Chrome does (box-decoration-break: slice). With
     * collapsing borders, an edge that meets a repeated header or footer is
     * shared with it rather than cut off, so it keeps its border.
     */
    private int getFragmentBorderSides(RenderingContext c) {
        int sides = getBorderSides();
        TableSectionBox section = getSection();
        PageBox page = c.getPage();
        if (section.isHeader() || section.isFooter() || page == null) {
            return sides;
        }
        TableBox table = getTable();
        boolean collapse = table.getStyle().isCollapseBorders();
        Rectangle edge = getPaintingBorderEdge(c);
        if (edge.y < page.getTop()
                && !(collapse && isRepeatedOnPage(table, 0, true, page))) {
            sides &= ~BorderPainter.TOP;
        }
        if (edge.y + edge.height > page.getBottom()
                && !(collapse && isRepeatedOnPage(table, table.getChildCount() - 1, false, page))) {
            sides &= ~BorderPainter.BOTTOM;
        }
        return sides;
    }

    /** Whether the table's header (or footer) section is at child index on the page. */
    private static boolean isRepeatedOnPage(TableBox table, int index, boolean header, PageBox page) {
        if (index < 0 || index >= table.getChildCount()) {
            return false;
        }
        TableSectionBox section = (TableSectionBox) table.getChild(index);
        if (header ? !section.isHeader() : !section.isFooter()) {
            return false;
        }
        return section.getAbsY() >= page.getTop() && section.getAbsY() < page.getBottom();
    }
    
    private Rectangle getContentLimitedBorderEdge(RenderingContext c) {
        Rectangle result = getPaintingBorderEdge(c);
        
        TableSectionBox section = getSection();
        if (section.isHeader() || section.isFooter()) {
            return result;
        }
        
        ContentLimitContainer contentLimitContainer = ((TableRowBox)getParent()).getContentLimitContainer();

        // Null when the row was never page break analyzed, which happens when the table was laid
        // out with pagination off (for example inside a multi-column container) but is painted
        // with it on. Such a table doesn't straddle a page break, so the plain border edge holds.
        if (contentLimitContainer == null) {
            return result;
        }
        if (getStyle().getRowSpan() > 1) {
            return getRowSpanContentLimitedBorderEdge(c, result, contentLimitContainer);
        }

        ContentLimit limit = contentLimitContainer.getContentLimit(c.getPageNo());

        if (limit == null) {
            return null;
        } else {
            if (limit.getTop() == ContentLimit.UNDEFINED || 
                    limit.getBottom() == ContentLimit.UNDEFINED) {
                return result;
            }

            int top;
            if (c.getPageNo() == contentLimitContainer.getInitialPageNo()) {
                top = result.y;
            } else {
                top = limit.getTop() - ((TableRowBox)getParent()).getExtraSpaceTop();
            }
            
            int bottom;
            if (c.getPageNo() == contentLimitContainer.getLastPageNo()) {
                bottom = result.y + result.height;
            } else {
                int maxBottom = limit.getBottom() + ((TableRowBox)getParent()).getExtraSpaceBottom();
                bottom = Math.min(result.y + result.height, maxBottom);
            }
            
            result.y = top;
            result.height = bottom - top;
            
            return result;
        }
    }  
    
    /** The fragment's border edge, from the first covered row on the page to the last. */
    private Rectangle getRowSpanContentLimitedBorderEdge(
            RenderingContext c, Rectangle result, ContentLimitContainer contentLimitContainer) {
        int pageNo = c.getPageNo();
        if (pageNo < contentLimitContainer.getInitialPageNo()
                || pageNo > contentLimitContainer.getLastPageNo()) {
            return null;
        }
        boolean topFromRows = pageNo != contentLimitContainer.getInitialPageNo();
        boolean bottomFromRows = pageNo != contentLimitContainer.getLastPageNo();
        int top = topFromRows ? Integer.MAX_VALUE : result.y;
        int bottom = bottomFromRows ? Integer.MIN_VALUE : result.y + result.height;
        Box coveredRow = getParent();
        for (int i = 0, rowSpan = getStyle().getRowSpan(); i < rowSpan && coveredRow != null;
                i++, coveredRow = coveredRow.getNextSibling()) {
            if (!(coveredRow instanceof TableRowBox)) {
                continue;
            }
            TableRowBox spannedRow = (TableRowBox) coveredRow;
            ContentLimitContainer spannedContainer = spannedRow.getContentLimitContainer();
            if (spannedContainer == null) {
                continue;
            }
            ContentLimit spannedLimit = spannedContainer.getContentLimit(pageNo);
            if (spannedLimit == null) {
                continue;
            }
            if (topFromRows && spannedLimit.getTop() != ContentLimit.UNDEFINED) {
                int rowTop = spannedRow.getAbsY();
                int spannedTop = spannedLimit.getTop() == rowTop ?
                        rowTop :
                        spannedLimit.getTop() - spannedRow.getExtraSpaceTop();
                top = Math.min(top, spannedTop);
            }
            if (bottomFromRows && spannedLimit.getBottom() != ContentLimit.UNDEFINED) {
                int rowBottom = spannedRow.getAbsY() + spannedRow.getHeight();
                // A break between rows ends at the row's bottom edge; a break
                // inside it ends below its content, after the padding and border.
                int spannedBottom = spannedLimit.getBottom() == rowBottom ?
                        rowBottom :
                        spannedLimit.getBottom() + spannedRow.getExtraSpaceBottom();
                bottom = Math.max(bottom, spannedBottom);
            }
        }
        if (top == Integer.MAX_VALUE) {
            top = result.y;
        }
        if (bottom == Integer.MIN_VALUE) {
            bottom = result.y + result.height;
        }
        int height = Math.min(result.y + result.height, bottom) - top;
        result.y = top;
        result.height = height;
        return result;
    }

    public Rectangle getChildrenClipEdge(RenderingContext c) {
        if (c.isPrint() && getTable().getStyle().isPaginateTable()) {
            Rectangle bounds = getContentLimitedBorderEdge(c);
            if (bounds != null) {
                BorderPropertySet border = getBorder(c);
                RectPropertySet padding = getPadding(c);
                bounds.y += (int)border.top() + (int)padding.top();
                bounds.height -= (int)border.height() + (int)padding.height();
                return bounds;
            }
        } 
        
        return super.getChildrenClipEdge(c);
    }
    
    @Override
    protected boolean isFixedWidthAdvisoryOnly() {
        return getTable().getStyle().isIdent(CSSName.TABLE_LAYOUT, IdentValue.AUTO);
    }
    
    @Override
    protected boolean isSkipWhenCollapsingMargins() {
        return true;
    } 

    // The following rules apply for resolving conflicts and figuring out which
    // border
    // to use.
    // (1) Borders with the 'border-style' of 'hidden' take precedence over all
    // other conflicting
    // borders. Any border with this value suppresses all borders at this
    // location.
    // (2) Borders with a style of 'none' have the lowest priority. Only if the
    // border properties of all
    // the elements meeting at this edge are 'none' will the border be omitted
    // (but note that 'none' is
    // the default value for the border style.)
    // (3) If none of the styles are 'hidden' and at least one of them is not
    // 'none', then narrow borders
    // are discarded in favor of wider ones. If several have the same
    // 'border-width' then styles are preferred
    // in this order: 'double', 'solid', 'dashed', 'dotted', 'ridge', 'outset',
    // 'groove', and the lowest: 'inset'.
    // (4) If border styles differ only in color, then a style set on a cell
    // wins over one on a row,
    // which wins over a row group, column, column group and, lastly, table. It
    // is undefined which color
    // is used when two elements of the same type disagree.
    public static CollapsedBorderValue compareBorders(
            CollapsedBorderValue border1, CollapsedBorderValue border2, boolean returnNullOnEqual) {
        // Sanity check the values passed in.  If either is null, return the other.
        if (!border2.defined()) {
            return border1;
        }
        
        if (!border1.defined()) {
            return border2;
        }
        
        // Rule #1 above.
        if (border1.style() == IdentValue.HIDDEN)
        {
            return border1;
        }
        if (border2.style() == IdentValue.HIDDEN)
        {
            return border2;
        }

        // Rule #2 above. A style of 'none' has lowest priority and always loses
        // to any other border.
        if (border2.style() == IdentValue.NONE) {
            return border1;
        }

        if (border1.style() == IdentValue.NONE) {
            return border2;
        }

        // The first part of rule #3 above. Wider borders win.
        if (border1.width() != border2.width()) {
            return border1.width() > border2.width() ? border1 : border2;
        }

        // The borders have equal width. Sort by border style.
        if (border1.style() != border2.style()) {
            return BORDER_PRIORITIES[border1.style().FS_ID] > 
                BORDER_PRIORITIES[border2.style().FS_ID] ? border1 : border2;
        }

        // The border have the same width and style. Rely on precedence (cell
        // over row over row group, etc.)
        if (returnNullOnEqual && border1.precedence() == border2.precedence()) {
            return null;
        } else {
            return border1.precedence() >= border2.precedence() ? border1 : border2;    
        } 
    }
    
    private static CollapsedBorderValue compareBorders(
            CollapsedBorderValue border1, CollapsedBorderValue border2) {
        return compareBorders(border1, border2, false);
    }
    
    /**
     * The collapsed border on the physical left and right of this cell. In an RTL
     * table the first column is on the right (CSS 2.1, 17.5), so the left border
     * is the one at the end of the row and the logical sides map to the opposite
     * physical sides of every box involved.
     */
    private CollapsedBorderValue collapsedLeftBorder(CssContext c) {
        return isRtlTable() ? collapsedEndBorder(c, true) : collapsedStartBorder(c, false);
    }

    private CollapsedBorderValue collapsedRightBorder(CssContext c) {
        return isRtlTable() ? collapsedStartBorder(c, true) : collapsedEndBorder(c, false);
    }

    private boolean isRtlTable() {
        return getTable().isRtl();
    }

    /**
     * The border on the start side of a box: left, or right in an RTL table.
     */
    private static CollapsedBorderValue startSide(boolean rtl, BorderPropertySet border, int precedence) {
        return rtl ? CollapsedBorderValue.borderRight(border, precedence)
                   : CollapsedBorderValue.borderLeft(border, precedence);
    }

    /**
     * The border on the end side of a box: right, or left in an RTL table.
     */
    private static CollapsedBorderValue endSide(boolean rtl, BorderPropertySet border, int precedence) {
        return rtl ? CollapsedBorderValue.borderLeft(border, precedence)
                   : CollapsedBorderValue.borderRight(border, precedence);
    }

    private CollapsedBorderValue collapsedStartBorder(CssContext c, boolean rtl) {
        BorderPropertySet border = getStyle().getBorder(c);
        // For the start border, we need to check, in order of precedence:
        // (1) Our start border.
        CollapsedBorderValue result = startSide(rtl, border, BCELL);

        // (2) The previous cell's end border.
        TableCellBox prevCell = getTable().cellLeft(this);
        if (prevCell != null) {
            result = compareBorders(
                    result, endSide(rtl, prevCell.getStyle().getBorder(c), BCELL));
            if (result.hidden()) {
                return result;
            }
        } else if (getCol() == 0) {
            // (3) Our row's start border.
            result = compareBorders(
                    result, startSide(rtl, getParent().getStyle().getDeclaredBorder(c), BROW));
            if (result.hidden()) {
                return result;
            }

            // (4) Our row group's start border.
            result = compareBorders(
                    result, startSide(rtl, getSection().getStyle().getDeclaredBorder(c), BROWGROUP));
            if (result.hidden()) {
                return result;
            }
        }

        // (5) Our column's start border.
        TableColumn colElt = getTable().colElement(getCol());
        if (colElt != null) {
            result = compareBorders(
                    result, startSide(rtl, colElt.getStyle().getBorder(c), BCOL));
            if (result.hidden()) {
                return result;
            }
        }

        // (6) The previous column's end border.
        if (getCol() > 0) {
            colElt = getTable().colElement(getCol() - 1);
            if (colElt != null) {
                result = compareBorders(
                        result, endSide(rtl, colElt.getStyle().getBorder(c), BCOL));
                if (result.hidden()) {
                    return result;
                }
            }
        }

        if (getCol() == 0) {
            // (7) The table's start border.
            result = compareBorders(
                    result, startSide(rtl, getTable().getStyle().getBorder(c), BTABLE));
            if (result.hidden()) {
                return result;
            }
        }

        return result;
    }
    
    private CollapsedBorderValue collapsedEndBorder(CssContext c, boolean rtl) {
        TableBox tableElt = getTable();
        boolean inLastColumn = false;
        int effCol = tableElt.colToEffCol(getCol() + getStyle().getColSpan() - 1);
        if (effCol == tableElt.numEffCols() - 1) {
            inLastColumn = true;
        }

        // For the end border, we need to check, in order of precedence:
        // (1) Our end border.
        CollapsedBorderValue result = 
            endSide(rtl, getStyle().getBorder(c), BCELL);

        // (2) The next cell's start border.
        if (!inLastColumn) {
            TableCellBox nextCell = tableElt.cellRight(this);
            if (nextCell != null) {
                result = compareBorders(result, 
                        startSide(rtl, nextCell.getStyle().getBorder(c), BCELL));
                if (result.hidden()) {
                    return result;
                }
            }
        } else {
            // (3) Our row's end border.
            result = compareBorders(result, 
                    endSide(rtl, getParent().getStyle().getDeclaredBorder(c), BROW));
            if (result.hidden()) {
                return result;
            }

            // (4) Our row group's end border.
            result = compareBorders(result, 
                    endSide(rtl, getSection().getStyle().getDeclaredBorder(c), BROWGROUP));
            if (result.hidden()) {
                return result;
            }
        }

        // (5) Our column's end border.
        TableColumn colElt = getTable().colElement(getCol() + getStyle().getColSpan() - 1);
        if (colElt != null) {
            result = compareBorders(result, 
                    endSide(rtl, colElt.getStyle().getBorder(c), BCOL));
            if (result.hidden()) {
                return result;
            }
        }

        // (6) The next column's start border.
        if (!inLastColumn) {
            colElt = tableElt.colElement(getCol() + getStyle().getColSpan());
            if (colElt != null) {
                result = compareBorders(result, 
                        startSide(rtl, colElt.getStyle().getBorder(c), BCOL));
                if (result.hidden()) {
                    return result;
                }
            }
        } else {
            // (7) The table's end border.
            result = compareBorders(result, 
                    endSide(rtl, tableElt.getStyle().getBorder(c), BTABLE));
            if (result.hidden()) {
                return result;
            }
        }

        return result;
    }
    
    private CollapsedBorderValue collapsedTopBorder(CssContext c) {
        // For border top, we need to check, in order of precedence:
        // (1) Our top border.
        CollapsedBorderValue result = 
            CollapsedBorderValue.borderTop(getStyle().getBorder(c), BCELL);

        TableCellBox prevCell = getTable().cellAbove(this);
        if (prevCell != null) {
            // (2) A previous cell's bottom border.
            result = compareBorders(result, 
                        CollapsedBorderValue.borderBottom(prevCell.getStyle().getBorder(c), BCELL));
            if (result.hidden()) {
                return result;
            }
        }

        // (3) Our row's top border.
        result = compareBorders(result, 
                    CollapsedBorderValue.borderTop(getParent().getStyle().getDeclaredBorder(c), BROW));
        if (result.hidden()) {
            return result;
        }

        // (4) The previous row's bottom border.
        if (prevCell != null) {
            TableRowBox prevRow = null;
            if (prevCell.getSection() == getSection()) {
                prevRow = (TableRowBox) getParent().getPreviousSibling();
            } else {
                prevRow = prevCell.getSection().getLastRow();
            }

            if (prevRow != null) {
                result = compareBorders(result, 
                            CollapsedBorderValue.borderBottom(prevRow.getStyle().getDeclaredBorder(c), BROW));
                if (result.hidden()) {
                    return result;
                }
            }
        }

        // Now check row groups.
        TableSectionBox currSection = getSection();
        if (getRow() == 0) {
            // (5) Our row group's top border.
            result = compareBorders(result, 
                        CollapsedBorderValue.borderTop(currSection.getStyle().getDeclaredBorder(c), BROWGROUP));
            if (result.hidden()) {
                return result;
            }

            // (6) Previous row group's bottom border.
            currSection = getTable().sectionAbove(currSection, false);
            if (currSection != null) {
                result = compareBorders(result, 
                            CollapsedBorderValue.borderBottom(currSection.getStyle().getDeclaredBorder(c), BROWGROUP));
                if (result.hidden()) {
                    return result;
                }
            }
        }

        if (currSection == null) {
            // (8) Our column's top border.
            TableColumn colElt = getTable().colElement(getCol());
            if (colElt != null) {
                result = compareBorders(result, 
                            CollapsedBorderValue.borderTop(colElt.getStyle().getBorder(c), BCOL));
                if (result.hidden()) {
                    return result;
                }
            }

            // (9) The table's top border.
            result = compareBorders(result, 
                        CollapsedBorderValue.borderTop(getTable().getStyle().getBorder(c), BTABLE));
            if (result.hidden()) {
                return result;
            }
        }

        return result;
    }

    private CollapsedBorderValue collapsedBottomBorder(CssContext c) {
        // For border top, we need to check, in order of precedence:
        // (1) Our bottom border.
        CollapsedBorderValue result = 
            CollapsedBorderValue.borderBottom(getStyle().getBorder(c), BCELL);

        TableCellBox nextCell = getTable().cellBelow(this);
        if (nextCell != null) {
            // (2) A following cell's top border.
            result = compareBorders(result, 
                        CollapsedBorderValue.borderTop(nextCell.getStyle().getBorder(c), BCELL));
            if (result.hidden()) {
                return result;
            }
        }

        // (3) Our row's bottom border. (FIXME: Deal with rowspan!)
        result = compareBorders(result, 
                    CollapsedBorderValue.borderBottom(getParent().getStyle().getDeclaredBorder(c), BROW));
        if (result.hidden()) {
            return result;
        }

        // (4) The next row's top border.
        if (nextCell != null) {
            result = compareBorders(result, 
                        CollapsedBorderValue.borderTop(nextCell.getParent().getStyle().getDeclaredBorder(c), BROW));
            if (result.hidden()) {
                return result;
            }
        }

        // Now check row groups.
        TableSectionBox currSection = getSection();
        if (getRow() + getStyle().getRowSpan() >= currSection.numRows()) {
            // (5) Our row group's bottom border.
            result = compareBorders(result, 
                        CollapsedBorderValue.borderBottom(currSection.getStyle().getDeclaredBorder(c), BROWGROUP));
            if (result.hidden()) {
                return result;
            }

            // (6) Following row group's top border.
            currSection = getTable().sectionBelow(currSection, false);
            if (currSection != null) {
                result = compareBorders(result, 
                            CollapsedBorderValue.borderTop(currSection.getStyle().getDeclaredBorder(c), BROWGROUP));
                if (result.hidden()) {
                    return result;
                }
            }
        }

        if (currSection == null) {
            // (8) Our column's bottom border.
            TableColumn colElt = getTable().colElement(getCol());
            if (colElt != null) {
                result = compareBorders(result, 
                            CollapsedBorderValue.borderBottom(colElt.getStyle().getBorder(c), BCOL));
                if (result.hidden()) {
                    return result;
                }
            }

            // (9) The table's bottom border.
            result = compareBorders(result, 
                        CollapsedBorderValue.borderBottom(getTable().getStyle().getBorder(c), BTABLE));
            if (result.hidden()) {
                return result;
            }
        }

        return result;
    }
    
    private Rectangle getCollapsedBorderBounds(CssContext c) {
        BorderPropertySet border = getCollapsedPaintingBorder();
        Rectangle bounds;

        // Use content-limited border edge for paginated tables to prevent borders
        // from extending beyond table boundaries when spanning multiple pages
        if (
            c instanceof RenderingContext && ((RenderingContext) c).isPrint() &&
            getTable() != null && getTable().getStyle() != null &&
            getTable().getStyle().isPaginateTable()
        ) {
            bounds = getContentLimitedBorderEdge((RenderingContext) c);
            bounds = adjustBoundsToAvoidTheadOverlap((RenderingContext) c, bounds);

            if (bounds == null) {
                bounds = getPaintingBorderEdge(c);
            }
        } else {
            bounds = getPaintingBorderEdge(c);
        }

        bounds.x -= (int) border.left() / 2;
        bounds.y -= (int) border.top() / 2;
        bounds.width += (int) border.left() / 2 + ((int) border.right() + 1) / 2;
        bounds.height += (int) border.top() / 2 + ((int) border.bottom() + 1) / 2;
        
        return bounds;
    }

    @Override
    public Rectangle getPaintingClipEdge(CssContext c) {
        if (hasCollapsedPaintingBorder()) {
            return getCollapsedBorderBounds(c);
        } else {
            return super.getPaintingClipEdge(c);
        }
    }
    
    public boolean hasCollapsedPaintingBorder() {
        return _collapsedPaintingBorder != null;
    }
    
    protected BorderPropertySet getCollapsedPaintingBorder() {
        return _collapsedPaintingBorder;
    }

    public CollapsedBorderValue getCollapsedBorderBottom() {
        return _collapsedBorderBottom;
    }

    public CollapsedBorderValue getCollapsedBorderLeft() {
        return _collapsedBorderLeft;
    }

    public CollapsedBorderValue getCollapsedBorderRight() {
        return _collapsedBorderRight;
    }

    public CollapsedBorderValue getCollapsedBorderTop() {
        return _collapsedBorderTop;
    }
    
    public void addCollapsedBorders(Set<CollapsedBorderValue> all, List<CollapsedBorderSide> borders) {
        if (_collapsedBorderTop.exists() && !all.contains(_collapsedBorderTop)) {
            all.add(_collapsedBorderTop);
            borders.add(new CollapsedBorderSide(this, BorderPainter.TOP));
        }
        
        if (_collapsedBorderRight.exists() && !all.contains(_collapsedBorderRight)) {
            all.add(_collapsedBorderRight);
            borders.add(new CollapsedBorderSide(this, BorderPainter.RIGHT));
        }
        
        if (_collapsedBorderBottom.exists() && !all.contains(_collapsedBorderBottom)) {
            all.add(_collapsedBorderBottom);
            borders.add(new CollapsedBorderSide(this, BorderPainter.BOTTOM));
        }
        
        if (_collapsedBorderLeft.exists() && !all.contains(_collapsedBorderLeft)) {
            all.add(_collapsedBorderLeft);
            borders.add(new CollapsedBorderSide(this, BorderPainter.LEFT));
        }
    }
    
    // Treat height as if it specifies border height (i.e. 
    // box-sizing: border-box in CSS3).  There doesn't seem to be any
    // justification in the spec for this, but everybody does it 
    // (in standards mode) so I guess we will too
    @Override
    protected int getCSSHeight(CssContext c) {
        if (getStyle().isAutoHeight()) {
            return -1;
        } else {
            int result = (int)getStyle().getFloatPropertyProportionalWidth(
                    CSSName.HEIGHT, getContainingBlock().getContentWidth(), c);
            
            BorderPropertySet border = getBorder(c);
            result -= (int)border.top() + (int)border.bottom();
            
            RectPropertySet padding = getPadding(c);
            result -= (int)padding.top() + (int)padding.bottom();
            
            return result >= 0 ? result : -1;
        }
    }
    
    @Override
    protected boolean isAllowHeightToShrink() {
        return false;
    } 
    
    public boolean isNeedsClipOnPaint(RenderingContext c) {
        boolean result = super.isNeedsClipOnPaint(c);
        if (result) {
            return result;
        }
        
        if (!c.isPrint() || !getTable().getStyle().isPaginateTable()) {
            return false;
        }

        ContentLimitContainer contentLimitContainer = ((TableRowBox)getParent()).getContentLimitContainer();

        return contentLimitContainer != null && contentLimitContainer.isContainsMultiplePages();
    }
}
