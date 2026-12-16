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

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import org.w3c.dom.Element;

import com.openhtmltopdf.css.newmatch.Matcher;
import com.openhtmltopdf.layout.LayoutContext;
import com.openhtmltopdf.render.BlockBox;
import com.openhtmltopdf.render.Box;
import com.openhtmltopdf.render.RenderingContext;

public class TableSectionBox extends BlockBox {
    private final List<RowData> _grid = new ArrayList<>();

    private boolean _needCellWidthCalc;
    private boolean _needCellRecalc;

    private boolean _footer;
    private boolean _header;

    private boolean _capturedOriginalAbsY;
    private int _originalAbsY;

    // Height of header rows hidden on the first fragment (e.g. a brought-forward
    // row via :-fs-first-fragment). It is subtracted from the section's flow
    // height so page 1's body starts higher and fits one more row, but kept in
    // getReservedHeight() for the space reserved at continuation-page tops and
    // for repositioning the full header there.
    private int _firstFragmentReservation;
    
    public TableSectionBox() {
    }
    
    @Override
    public BlockBox copyOf() {
        TableSectionBox result = new TableSectionBox();
        result.setStyle(getStyle());
        result.setElement(getElement());
        
        return result;
    }
    
    public List<RowData> getGrid() {
        return _grid;
    }

    public void extendGridToColumnCount(int columnCount) {
        for (RowData row : _grid) {
            row.extendToColumnCount(columnCount);
        }
    }
    
    public void splitColumn(int pos) {
        for (RowData row : _grid) {
            row.splitColumn(pos);
        }
    }
    
    public void recalcCells(LayoutContext c) {
        int cRow = 0;
        _grid.clear();
        ensureChildren(c);

        int rowCount = 0;
        for (Iterator<TableRowBox> i = getChildIteratorOfType(TableRowBox.class); i.hasNext(); i.next()) {
            rowCount++;
        }

        for (Iterator<TableRowBox> i = getChildIteratorOfType(TableRowBox.class); i.hasNext(); cRow++) {
            TableRowBox row = i.next();
            row.ensureChildren(c);
            for (Iterator<TableCellBox> j = row.getChildIteratorOfType(TableCellBox.class); j.hasNext(); ) {
                TableCellBox cell = j.next();
                addCell(row, cell, cRow, rowCount);
            }
        }
    }
    
    public void calcBorders(LayoutContext c) {
        ensureChildren(c);
        
        for (Iterator<TableRowBox> i = getChildIteratorOfType(TableRowBox.class); i.hasNext(); ) {
            TableRowBox row = i.next();
            row.ensureChildren(c);
            for (Iterator<TableCellBox> j = row.getChildIteratorOfType(TableCellBox.class); j.hasNext(); ) {
                TableCellBox cell = j.next();
                cell.calcCollapsedBorder(c);
            }
        }
    }
    
    public TableCellBox cellAt(int row, int col) {
        if (row >= _grid.size()) return null;
        RowData rowData = _grid.get(row);
        if (col >= rowData.getRow().size()) return null;
        return rowData.getRow().get(col);
    }
    
    private void setCellAt(int row, int col, TableCellBox cell) {
        _grid.get(row).getRow().set(col, cell);
    }
    
    private void ensureRows(int numRows) {
        int nRows = _grid.size();
        int nCols = getTable().numEffCols();
        
        while (nRows < numRows) {
            RowData row = new RowData();
            row.extendToColumnCount(nCols);
            _grid.add(row);
            nRows++;
        }
    }
    
    @Override
    public boolean isPageBreakNeededBecauseOfMinHeight(LayoutContext c) {
        boolean needed = super.isPageBreakNeededBecauseOfMinHeight(c);

        if (needed && !isHeader() && !isFooter()
                && getTable().getFirstBodyRow() != null
                && getTable().getFirstBodyRow().getParent() == this) {
            // -fs-page-break-min-height inherits, so a reserve declared on the table also
            // applies to its sections. When it pushes the first BODY section to the next page,
            // the whole table has to move, or the header section is left behind on a page
            // with no rows -- a repeated header for a paginated table, the only copy of it
            // otherwise. Issue #162.
            getTable().setNeedPageClear(true);
        }

        return needed;
    }

    public TableBox getTable() {
        return (TableBox)getParent();
    }
    
    @Override
    protected void layoutChildren(LayoutContext c, int contentStart) {
        if (isNeedCellRecalc()) {
            recalcCells(c);
            setNeedCellRecalc(false);
        }
        
        if (isNeedCellWidthCalc()) {
            setCellWidths(c);
            setNeedCellWidthCalc(false);
        }
        
        super.layoutChildren(c, contentStart);
    }
    
    private void addCell(TableRowBox row, TableCellBox cell, int cRow, int rowCount) {
        // A rowspan never reaches past the section's last row, as in browsers: the
        // grid gets no rows that no row box fills.
        int rSpan = Math.max(1, Math.min(cell.getStyle().getRowSpan(), rowCount - cRow));
        int cSpan = cell.getStyle().getColSpan();
        
        List<ColumnData> columns = getTable().getColumns();
        int nCols = columns.size();
        int cCol = 0;
        
        ensureRows(cRow + rSpan);
        
        while ( cCol < nCols && cellAt(cRow, cCol) != null) {
            cCol++;
        }
        
        int col = cCol;
        TableCellBox set = cell;
        while (cSpan > 0) {
            int currentSpan;
            if (cCol >= getTable().getColumns().size()) {
                // Past the end of the grid: one column for the rest of the span, as
                // WebKit does, not one per spanned column (colspan="1000").
                getTable().appendColumn(cSpan);
            }
            ColumnData cData = columns.get(cCol);
            if (cSpan < cData.getSpan()) {
                getTable().splitColumn(cCol, cSpan);
            }
            cData = columns.get(cCol);
            currentSpan = cData.getSpan();
            
            int r = 0;
            while (r < rSpan) {
                if (cellAt(cRow + r, cCol) == null) {
                    setCellAt(cRow + r, cCol, set);
                }
                r++;
            }
            cCol++;
            cSpan -= currentSpan;
            set = TableCellBox.SPANNING_CELL;
        }
        
        cell.setRow(cRow);
        cell.setCol(getTable().effColToCol(col));
    }

    @Override
    public void reset(LayoutContext c) {
        super.reset(c);
        _grid.clear();
        setNeedCellWidthCalc(true);
        setNeedCellRecalc(true);
        setCapturedOriginalAbsY(false);
    }
    
    void setCellWidths(LayoutContext c)
    {
        int[] columnPos = getTable().getColumnPos();
        boolean rtl = getTable().isRtl();
        
        for (RowData row : _grid) {
            List<TableCellBox> cols = row.getRow();
            int hspacing = getTable().getStyle().getBorderHSpacing(c);
            
            for (int j = 0; j < cols.size(); j++) {
                TableCellBox cell = cols.get(j);
                
                if (cell == null || cell == TableCellBox.SPANNING_CELL) {
                    continue;
                }
                
                int endCol = j;
                int cspan = cell.getStyle().getColSpan();
                while (cspan > 0 && endCol < cols.size()) {
                    cspan -= getTable().spanOfEffCol(endCol);
                    endCol++;
                }
                
                int w = columnPos[endCol] - columnPos[j] - hspacing;
                cell.setLayoutWidth(c, w);
                // In an RTL table the first column is on the right (CSS 2.1, 17.5):
                // mirror the cell within the span from the first spacing to the last cell.
                cell.setX(rtl ?
                        columnPos[columnPos.length - 1] + hspacing - columnPos[endCol] :
                        columnPos[j] + hspacing);
            }
        }
    }
    
    @Override
    public boolean isAutoHeight() {
        // FIXME Should properly handle absolute heights (%s resolve to auto)
        return true;
    }
    
    public int numRows() { 
        return _grid.size(); 
    }
    
    @Override
    protected boolean isSkipWhenCollapsingMargins() {
        return true;
    }
    
    @Override
    public void paintBorder(RenderingContext c) {
        // row groups never have borders
    }
    
    @Override
    public void paintBackground(RenderingContext c) {
        // painted at the cell level
    }
    
    public TableRowBox getLastRow() {
        if (getChildCount() > 0) {
            return (TableRowBox)getChild(getChildCount()-1);
        } else {
            return null;
        }
    }

    boolean isNeedCellWidthCalc() {
        return _needCellWidthCalc;
    }

    void setNeedCellWidthCalc(boolean needCellWidthCalc) {
        _needCellWidthCalc = needCellWidthCalc;
    }

    private boolean isNeedCellRecalc() {
        return _needCellRecalc;
    }

    private void setNeedCellRecalc(boolean needCellRecalc) {
        _needCellRecalc = needCellRecalc;
    }
    
    @Override
    public void layout(LayoutContext c, int contentStart) {
        boolean running = c.isPrint() && (isHeader() || isFooter()) && getTable().getStyle().isPaginateTable();

        if (running) {
            c.setNoPageBreak(c.getNoPageBreak()+1);
        }

        super.layout(c, contentStart);

        _firstFragmentReservation = running && isHeader() ? firstFragmentHiddenHeight(c) : 0;
        if (_firstFragmentReservation > 0) {
            // Let the body flow up over the space the hidden row would occupy on
            // the first fragment; getReservedHeight() keeps the full height.
            setHeight(getHeight() - _firstFragmentReservation);
        }

        if (running) {
            c.setNoPageBreak(c.getNoPageBreak()-1);
        }
    }

    /**
     * Total height of this section's rows that are hidden on the first fragment
     * ({@link Matcher#HIDE_ON_FIRST_FRAGMENT}). Such a row still needs to appear
     * on continuation pages, so its height is reserved, not removed outright.
     */
    private int firstFragmentHiddenHeight(LayoutContext c) {
        int hidden = 0;
        for (int i = 0; i < getChildCount(); i++) {
            Box row = getChild(i);
            Element el = row.getElement();
            if (el == null) {
                continue;
            }
            if ((c.getSharedContext().getCss().getFragmentHide(el) & Matcher.HIDE_ON_FIRST_FRAGMENT) != 0) {
                hidden += row.getHeight();
            }
        }
        return hidden;
    }

    /**
     * The section's full height including any first-fragment-hidden rows: the
     * space to reserve at continuation-page tops and to reposition the repeated
     * header from. {@link #getHeight()} is the (possibly smaller) flow height.
     */
    public int getReservedHeight() {
        return getHeight() + _firstFragmentReservation;
    }

    public boolean isFooter() {
        return _footer;
    }

    public void setFooter(boolean footer) {
        _footer = footer;
    }

    public boolean isHeader() {
        return _header;
    }

    public void setHeader(boolean header) {
        _header = header;
    }

    public boolean isCapturedOriginalAbsY() {
        return _capturedOriginalAbsY;
    }

    public void setCapturedOriginalAbsY(boolean capturedOriginalAbsY) {
        _capturedOriginalAbsY = capturedOriginalAbsY;
    }

    public int getOriginalAbsY() {
        return _originalAbsY;
    }

    public void setOriginalAbsY(int originalAbsY) {
        _originalAbsY = originalAbsY;
    }
    
    @Override
    public void setNeedPageClear(boolean needPageClear) {
        if (needPageClear && isHeader()) {
            getTable().setNeedPageClear(true);
        } else {
            super.setNeedPageClear(needPageClear);
        }
    }
}
