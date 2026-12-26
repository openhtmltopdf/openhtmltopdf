package com.openhtmltopdf.outputdevice.helper;

import java.awt.geom.AffineTransform;
import java.text.AttributedCharacterIterator;
import java.text.AttributedString;

import com.openhtmltopdf.css.constants.IdentValue;

/**
 * Text whose glyphs are laid out already, to be drawn as text rather than as outlines.
 * It is passed through {@link java.awt.Graphics2D#drawString(AttributedCharacterIterator, float, float)}
 * as the value of {@link #ATTRIBUTE}. An output device that draws it calls {@link #setDrawn()};
 * the caller draws the outlines when that did not happen.
 */
public class PositionedText {
    public static final AttributedCharacterIterator.Attribute ATTRIBUTE = new Attribute();

    private static class Attribute extends AttributedCharacterIterator.Attribute {
        private static final long serialVersionUID = 1L;

        Attribute() {
            super("openhtmltopdf-positioned-text");
        }
    }

    private final String fontFamily;
    private final int fontWeight;
    private final IdentValue fontStyle;
    private final float fontSize;
    private final String text;
    private final int[] glyphCodes;
    private final float[] positions;
    private final AffineTransform[] transforms;
    private boolean drawn;

    /**
     * @param fontWeight the CSS weight, 100 to 900
     * @param text one char for each glyph
     * @param glyphCodes the glyph ids in the font file
     * @param positions x and y of the origin of each glyph
     * @param transforms the transform of each glyph around its origin, null for none
     */
    public PositionedText(
            String fontFamily, int fontWeight, IdentValue fontStyle, float fontSize,
            String text, int[] glyphCodes, float[] positions, AffineTransform[] transforms) {
        this.fontFamily = fontFamily;
        this.fontWeight = fontWeight;
        this.fontStyle = fontStyle;
        this.fontSize = fontSize;
        this.text = text;
        this.glyphCodes = glyphCodes;
        this.positions = positions;
        this.transforms = transforms;
    }

    public AttributedCharacterIterator toIterator() {
        AttributedString string = new AttributedString(text);
        string.addAttribute(ATTRIBUTE, this);
        return string.getIterator();
    }

    public String getFontFamily() {
        return fontFamily;
    }

    public int getFontWeight() {
        return fontWeight;
    }

    public IdentValue getFontStyle() {
        return fontStyle;
    }

    public float getFontSize() {
        return fontSize;
    }

    public int getLength() {
        return text.length();
    }

    public char getChar(int index) {
        return text.charAt(index);
    }

    public int getGlyphCode(int index) {
        return glyphCodes[index];
    }

    public float getX(int index) {
        return positions[index * 2];
    }

    public float getY(int index) {
        return positions[index * 2 + 1];
    }

    public AffineTransform getTransform(int index) {
        return transforms[index];
    }

    public boolean isDrawn() {
        return drawn;
    }

    public void setDrawn() {
        this.drawn = true;
    }
}
