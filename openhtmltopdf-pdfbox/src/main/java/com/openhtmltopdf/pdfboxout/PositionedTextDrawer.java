package com.openhtmltopdf.pdfboxout;

import java.awt.FontFormatException;
import java.awt.geom.AffineTransform;
import java.io.IOException;
import java.text.AttributedCharacterIterator;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.util.Matrix;

import com.openhtmltopdf.css.constants.IdentValue;
import com.openhtmltopdf.css.value.FontSpecification;
import com.openhtmltopdf.layout.SharedContext;
import com.openhtmltopdf.outputdevice.helper.PositionedText;

import de.rototor.pdfbox.graphics2d.PdfBoxGraphics2DFontTextDrawer;

/**
 * Draws {@link PositionedText} with the font of the document, each glyph at its given place.
 */
class PositionedTextDrawer extends PdfBoxGraphics2DFontTextDrawer {
    private final SharedContext sharedContext;

    PositionedTextDrawer(SharedContext sharedContext) {
        this.sharedContext = sharedContext;
    }

    private static PositionedText positionedText(AttributedCharacterIterator iterator) {
        return (PositionedText) iterator.getAttribute(PositionedText.ATTRIBUTE);
    }

    @Override
    public boolean canDrawText(AttributedCharacterIterator iterator, IFontTextDrawerEnv env)
            throws IOException, FontFormatException {
        return positionedText(iterator) != null || super.canDrawText(iterator, env);
    }

    @Override
    public void drawText(AttributedCharacterIterator iterator, IFontTextDrawerEnv env)
            throws IOException, FontFormatException {
        PositionedText text = positionedText(iterator);
        if (text == null) {
            super.drawText(iterator, env);
            return;
        }

        PDFont font = findFont(text);
        if (font != null) {
            draw(text, font, env);
            text.setDrawn();
        }
    }

    /**
     * The font of the document with the very same glyphs, or null.
     */
    private PDFont findFont(PositionedText text) throws IOException {
        FontSpecification spec = new FontSpecification();
        spec.size = text.getFontSize();
        spec.families = new String[] { text.getFontFamily() };
        spec.fontWeight = IdentValue.valueOf(String.valueOf(text.getFontWeight()));
        spec.fontStyle = text.getFontStyle();
        spec.variant = IdentValue.NORMAL;

        PdfBoxFSFont fsFont = (PdfBoxFSFont) sharedContext.getFontResolver().resolveFont(sharedContext, spec);
        if (fsFont == null || fsFont.getFontDescriptions().isEmpty()) {
            return null;
        }

        PDFont font = fsFont.getFontDescriptions().get(0).getFont();
        if (!(font instanceof PDType0Font)) {
            return null;
        }

        try {
            for (int i = 0; i < text.getLength(); i++) {
                byte[] code = font.encode(String.valueOf(text.getChar(i)));
                if (code.length != 2 ||
                    ((PDType0Font) font).codeToGID((code[0] & 0xff) << 8 | code[1] & 0xff) != text.getGlyphCode(i)) {
                    return null;
                }
            }
        } catch (IllegalArgumentException e) {
            // A character that the font does not have.
            return null;
        }
        return font;
    }

    private static void draw(PositionedText text, PDFont font, IFontTextDrawerEnv env) throws IOException {
        PDPageContentStream stream = env.getContentStream();
        env.applyPaint(env.getPaint(), null);
        stream.beginText();
        stream.setFont(font, text.getFontSize());

        for (int start = 0; start < text.getLength();) {
            AffineTransform matrix = AffineTransform.getTranslateInstance(text.getX(start), text.getY(start));
            if (text.getTransform(start) != null) {
                matrix.concatenate(text.getTransform(start));
            }
            matrix.scale(1, -1);
            stream.setTextMatrix(new Matrix(matrix));

            // The glyphs on one line go into one operator, with the difference to where the
            // widths of the font would put them. One by one, so that none form a ligature.
            List<Object> line = new ArrayList<>();
            line.add(String.valueOf(text.getChar(start)));
            double x = text.getX(start) + width(font, text, start);
            int next = start + 1;
            while (next < text.getLength() && text.getTransform(start) == null && text.getTransform(next) == null &&
                   text.getY(next) == text.getY(start)) {
                float adjust = Math.round((x - text.getX(next)) * 1000 / text.getFontSize());
                if (adjust != 0) {
                    line.add(adjust);
                    x -= adjust * text.getFontSize() / 1000;
                }
                line.add(String.valueOf(text.getChar(next)));
                x += width(font, text, next);
                next++;
            }
            stream.showTextWithPositioning(line.toArray());
            start = next;
        }

        stream.endText();
    }

    private static double width(PDFont font, PositionedText text, int index) throws IOException {
        return font.getStringWidth(String.valueOf(text.getChar(index))) * text.getFontSize() / 1000;
    }
}
