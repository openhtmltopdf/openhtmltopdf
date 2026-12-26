package com.openhtmltopdf.svgsupport;

import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.font.FontRenderContext;
import java.io.File;
import java.io.IOException;
import java.text.AttributedCharacterIterator;
import java.text.CharacterIterator;
import java.util.logging.Level;

import com.openhtmltopdf.css.constants.IdentValue;
import com.openhtmltopdf.outputdevice.helper.FontCache;
import com.openhtmltopdf.util.LogMessageId;
import com.openhtmltopdf.util.XRLog;
import org.apache.batik.gvt.font.GVTFont;
import org.apache.batik.gvt.font.GVTFontFamily;
import org.apache.batik.gvt.font.GVTGlyphVector;
import org.apache.batik.gvt.text.ArabicTextHandler;
import org.apache.batik.gvt.font.GVTLineMetrics;

/**
 * An adapter around awt.Font to GVTFont.
 * Code from: http://svn.apache.org/viewvc/xmlgraphics/fop/trunk/fop-core/src/main/java/org/apache/fop/svg/font/FOPGVTFont.java
 *
 */
public class OpenHtmlGvtFont implements GVTFont {

	private final Font baseFont;
	private final GVTFontFamily fontFamily;
	private int cssWeight = 400;
	private IdentValue cssStyle = IdentValue.NORMAL;
	
    public OpenHtmlGvtFont(File fontFile, GVTFontFamily family, float size, Float fontWeight, Float fontStyle) throws IOException, FontFormatException {
        Font font = FontCache.getTrueTypeFont(fontFile);

        this.baseFont = font;
        this.fontFamily = family;
    }

	public OpenHtmlGvtFont(byte[] fontBytes, GVTFontFamily family, float size, Float fontWeight, Float fontStyle) throws FontFormatException {
		Font font;

		try {
			// The weight and style describe the face itself, so they must not be applied
			// again: a bold or italic AWT style would embolden or slant it synthetically.
			font = FontCache.getTrueTypeFont(fontBytes).deriveFont(size);
		} catch (IOException e) {
			// Shouldn't happen
			XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.EXCEPTION_SVG_CREATE_FONT, family != null ? family.getFamilyName() : "", e);
			font = null;
		}

		this.baseFont = font;
		this.fontFamily = family;
	}
	
	private OpenHtmlGvtFont(Font font, GVTFontFamily family, float size) {
		this.baseFont = font;
		this.fontFamily = family;
	}
	
	/** Sets which face of its family this font is. */
	OpenHtmlGvtFont withFace(int cssWeight, IdentValue cssStyle) {
		this.cssWeight = cssWeight;
		this.cssStyle = cssStyle;
		return this;
	}

	int getCssWeight() {
		return this.cssWeight;
	}

	IdentValue getCssStyle() {
		return this.cssStyle;
	}

	float getFontSize() {
		return this.baseFont.getSize2D();
	}

	@Override
	public boolean canDisplay(char c) {
		return this.baseFont.canDisplay(c);
	}

	@Override
	public int canDisplayUpTo(String str) {
		for (int i = 0; i < str.length(); i++) {
			if (!this.baseFont.canDisplay(str.charAt(i)))
				return i;
		}
	
		return -1;
	}

	@Override
	public int canDisplayUpTo(char[] str, int start, int limit) {
		for (int i = start; i < limit; i++) {
			if (!this.baseFont.canDisplay(str[i]))
				return i;
		}
	
		return -1;
	}

	@Override
	public int canDisplayUpTo(CharacterIterator iter, int start, int limit) {
        for (char c = iter.setIndex(start); iter.getIndex() < limit; c = iter.next()) {
	            if (!canDisplay(c)) {
	                return iter.getIndex();
	            }
        }
        
        return -1;
	}

	@Override
	public GVTGlyphVector createGlyphVector(FontRenderContext frc, char[] arg1) {
		return createGlyphVector(frc, new String(arg1));
	}

	@Override
	public GVTGlyphVector createGlyphVector(FontRenderContext frc,
			CharacterIterator arg1) {
		if (arg1 instanceof AttributedCharacterIterator &&
			ArabicTextHandler.containsArabic((AttributedCharacterIterator) arg1)) {
			// The letters in the forms that join them to their neighbours.
			String joined = ArabicTextHandler.createSubstituteString((AttributedCharacterIterator) arg1);
			if (canDisplayUpTo(joined) == -1) {
				return createGlyphVector(frc, joined);
			}
		}

		StringBuilder text = new StringBuilder();
		for (char c = arg1.first(); arg1.getIndex() < arg1.getEndIndex(); c = arg1.next()) {
			text.append(c);
		}
		return createGlyphVector(frc, text.toString());
	}

	@Override
	public GVTGlyphVector createGlyphVector(FontRenderContext frc, String arg1) {
		return new OpenHtmlGvtGlyphVector(this.baseFont.createGlyphVector(frc, arg1), this, frc, arg1);
	}

	@Override
	public GVTGlyphVector createGlyphVector(FontRenderContext frc, int[] arg1,
			CharacterIterator arg2) {
		throw new UnsupportedOperationException();
	}

	@Override
	public GVTFont deriveFont(float arg0) {
		Font newFont = this.baseFont.deriveFont(arg0);
		return new OpenHtmlGvtFont(newFont, this.fontFamily, arg0).withFace(this.cssWeight, this.cssStyle);
	}

	@Override
	public String getFamilyName() {
		return this.fontFamily.getFamilyName();
	}

	@Override
	public float getHKern(int arg0, int arg1) {
		return 0;
	}

	@Override
	public GVTLineMetrics getLineMetrics(String arg0, FontRenderContext arg1) {
		return new GVTLineMetrics(this.baseFont.getLineMetrics(arg0, arg1));
	}

	@Override
	public GVTLineMetrics getLineMetrics(char[] arg0, int arg1, int arg2,
			FontRenderContext arg3) {
		return new GVTLineMetrics(this.baseFont.getLineMetrics(arg0, arg1, arg2, arg3));
	}

	@Override
	public GVTLineMetrics getLineMetrics(CharacterIterator arg0, int arg1,
			int arg2, FontRenderContext arg3) {
		return new GVTLineMetrics(this.baseFont.getLineMetrics(arg0, arg1, arg2, arg3));
	}

	@Override
	public GVTLineMetrics getLineMetrics(String arg0, int arg1, int arg2,
			FontRenderContext arg3) {
		return new GVTLineMetrics(this.baseFont.getLineMetrics(arg0, arg1, arg2, arg3));
	}

	@Override
	public float getSize() {
		return this.baseFont.getSize() / 1000f;
	}

	@Override
	public float getVKern(int arg0, int arg1) {
		return 0;
	}
}
