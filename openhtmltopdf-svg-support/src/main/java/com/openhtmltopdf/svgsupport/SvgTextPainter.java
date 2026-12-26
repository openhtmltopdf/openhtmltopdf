package com.openhtmltopdf.svgsupport;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.font.TextAttribute;
import java.awt.geom.AffineTransform;
import java.text.AttributedCharacterIterator;
import java.text.AttributedString;
import java.util.Collections;
import java.util.List;

import org.apache.batik.bridge.GlyphLayout;
import org.apache.batik.bridge.StrokingTextPainter;
import org.apache.batik.bridge.TextNode;
import org.apache.batik.bridge.TextSpanLayout;
import org.apache.batik.gvt.text.GVTAttributedCharacterIterator;
import org.apache.batik.gvt.text.TextPaintInfo;

import com.openhtmltopdf.outputdevice.helper.PositionedText;

/**
 * Draws SVG text as text where the output device can, so that it can be searched and copied.
 * Batik still lays it out, and each glyph goes to the place that Batik has for it. Text that
 * is no more than filled glyphs of a known font qualifies, the rest is drawn as outlines.
 */
class SvgTextPainter extends StrokingTextPainter {
    private Class<?> deviceGraphics;

    /**
     * @param deviceGraphics the class of the graphics that understand {@link PositionedText}, or
     * null when they do not. Batik draws some nodes into a bitmap, with graphics of another class.
     */
    void setDeviceGraphics(Class<?> deviceGraphics) {
        this.deviceGraphics = deviceGraphics;
    }

    /**
     * In right-to-left text the start, where a text is anchored, is at the right. Batik only
     * does that for a right-to-left writing-mode, not for the direction property.
     */
    @Override
    protected AttributedCharacterIterator createModifiedACIForFontMatching(AttributedCharacterIterator aci) {
        aci.first();
        if (TextAttribute.RUN_DIRECTION_RTL.equals(aci.getAttribute(TextAttribute.RUN_DIRECTION)) &&
            aci.getAttribute(WRITING_MODE) != WRITING_MODE_RTL) {
            Object anchor = aci.getAttribute(ANCHOR_TYPE);
            if (anchor != TextNode.Anchor.MIDDLE) {
                AttributedString swapped = new AttributedString(aci);
                swapped.addAttribute(ANCHOR_TYPE,
                        anchor == TextNode.Anchor.END ? TextNode.Anchor.START : TextNode.Anchor.END);
                aci = swapped.getIterator();
            }
        }
        return super.createModifiedACIForFontMatching(aci);
    }

    @Override
    protected void paintTextRuns(@SuppressWarnings("rawtypes") List textRuns, Graphics2D g2d) {
        for (Object run : textRuns) {
            if (g2d.getClass() != deviceGraphics || !paintAsText((TextRun) run, g2d)) {
                super.paintTextRuns(Collections.singletonList(run), g2d);
            }
        }
    }

    private boolean paintAsText(TextRun run, Graphics2D g2d) {
        AttributedCharacterIterator aci = run.getACI();
        aci.first();
        Object attribute = aci.getAttribute(GVTAttributedCharacterIterator.TextAttribute.PAINT_INFO);
        if (!(attribute instanceof TextPaintInfo)) {
            return false;
        }

        TextPaintInfo info = (TextPaintInfo) attribute;
        if (!info.visible || info.fillPaint == null || info.fillPaint.getClass() != Color.class ||
            info.strokePaint != null && info.strokeStroke != null) {
            return false;
        }

        PositionedText text = toPositionedText(run.getLayout());
        if (text == null) {
            return false;
        }

        if (info.composite != null) {
            g2d.setComposite(info.composite);
        }
        g2d.setPaint(info.fillPaint);
        g2d.drawString(text.toIterator(), 0, 0);
        return text.isDrawn();
    }

    private static PositionedText toPositionedText(TextSpanLayout layout) {
        if (!(layout instanceof GlyphLayout)) {
            return null;
        }

        // Asking for the bounds makes the layout put the glyphs in their final place.
        layout.getGeometricBounds();
        if (!(((GlyphLayout) layout).getGlyphVector() instanceof OpenHtmlGvtGlyphVector)) {
            return null;
        }

        OpenHtmlGvtGlyphVector glyphs = (OpenHtmlGvtGlyphVector) ((GlyphLayout) layout).getGlyphVector();
        String text = glyphs.getText();
        int length = text.length();
        if (glyphs.getNumGlyphs() != length || length == 0 || text.chars().anyMatch(c -> Character.isSurrogate((char) c))) {
            return null;
        }

        AffineTransform[] transforms = new AffineTransform[length];
        for (int i = 0; i < length; i++) {
            transforms[i] = glyphs.getGlyphTransform(i);
        }

        OpenHtmlGvtFont font = (OpenHtmlGvtFont) glyphs.getFont();
        return new PositionedText(
                font.getFamilyName(), font.getCssWeight(), font.getCssStyle(), font.getFontSize(),
                text, glyphs.getGlyphCodes(0, length, null),
                glyphs.getGlyphPositions(0, length, null), transforms);
    }
}
