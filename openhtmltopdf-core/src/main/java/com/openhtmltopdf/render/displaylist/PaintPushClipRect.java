package com.openhtmltopdf.render.displaylist;

import java.awt.Shape;

public final class PaintPushClipRect implements DisplayListOperation {
	private final Shape clipBox;
	
	public PaintPushClipRect(Shape clipBox) {
		this.clipBox = clipBox;
	}
	
	public Shape getClipBox() {
		return this.clipBox;
	}
}
