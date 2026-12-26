package com.openhtmltopdf.render;

public class FlowingColumnBox extends BlockBox {
    private final Box parent;
    private int _colWidth;

    public FlowingColumnBox(Box parent) {
        this.parent = parent;
    }

    @Override
    public int getWidth() {
        return this._colWidth;
    }

    @Override
    public int getContentWidth() {
        return this._colWidth;
    }

    @Override
    public Box getParent() {
        return parent;
    }

    /**
     * The column box is all there is in its container as far as layout goes: the boxes
     * next to it are a copy of its content and never laid out.
     */
    @Override
    protected BlockBox getNextCollapsableSibling(MarginCollapseResult collapsedMargin) {
        return null;
    }

    public void setColumnWidth(int columnWidth) {
        this._colWidth = columnWidth;
    }
}
