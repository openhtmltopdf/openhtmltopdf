package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.testlistener.PrintingRunner;

/**
 * Ligatures and other glyph substitutions are looked up by us, as PDFBox is slow at it.
 * The result must be the one PDFBox gives for the same text.
 */
@RunWith(PrintingRunner.class)
public class LigatureTest {
    private static final String LIBERATION = "/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf";
    private static final String SOURCE_SANS = "/visualtest/html/fonts/SourceSansPro-Regular.ttf";
    private static final String KARLA = "/visualtest/html/fonts/Karla-Bold.ttf";

    private static final String TEXT = "office affluent fjord filter ffi fi fl ff 12.5 end";

    @Test
    public void testSameGlyphsAsPdfBox() throws IOException {
        for (String font : new String[] { LIBERATION, SOURCE_SANS, KARLA }) {
            assertArrayEquals(font, shownByPdfBox(font, TEXT), shownText(render(font, "", TEXT)));
        }

        // Karla has no combining accents.
        String accents = "A\u0301 e\u0308 o\u0302";
        assertArrayEquals(shownByPdfBox(LIBERATION, accents), shownText(render(LIBERATION, "", accents)));
        assertArrayEquals(shownByPdfBox(SOURCE_SANS, accents), shownText(render(SOURCE_SANS, "", accents)));
    }

    @Test
    public void testLigatureIsUsedAndTextCanBeExtracted() throws IOException {
        byte[] pdf = render(SOURCE_SANS, "", "ff");

        assertEquals("one glyph of two bytes", 2, shownText(pdf).length);

        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertEquals("ff", new PDFTextStripper().getText(doc).trim());
        }
    }

    /**
     * Letter spacing places every character on its own, so there are no ligatures.
     */
    @Test
    public void testNoLigatureWithLetterSpacing() throws IOException {
        byte[] pdf = render(SOURCE_SANS, "letter-spacing: 2px;", "ff");

        assertEquals("two glyphs of two bytes", 4, shownText(pdf).length);
        assertTrue(content(pdf).contains("] TJ"));
        assertFalse(content(pdf).contains(" Tj"));
    }

    private static byte[] render(String font, String css, String text) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.useFont(() -> LigatureTest.class.getResourceAsStream(font), "TestFont");
        builder.withHtmlContent("<html><head><style>@page { size: 1000px 200px; margin: 0; }"
                + "body { margin: 0; font: 16px TestFont; " + css + "}</style></head><body>"
                + text + "</body></html>", null);
        builder.toStream(out);
        builder.run();
        return out.toByteArray();
    }

    private static byte[] shownByPdfBox(String fontResource, String text) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PDDocument doc = new PDDocument();
             InputStream in = LigatureTest.class.getResourceAsStream(fontResource)) {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDFont font = PDType0Font.load(doc, in, true);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(font, 12);
                cs.showText(text);
                cs.endText();
            }
            doc.save(out);
        }
        return shownText(out.toByteArray());
    }

    private static String content(byte[] pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf);
             InputStream in = doc.getPage(0).getContents()) {
            return new String(IOUtils.toByteArray(in), "ISO-8859-1");
        }
    }

    /** The operands of all text showing operators, one after the other. */
    private static byte[] shownText(byte[] pdf) throws IOException {
        ByteArrayOutputStream shown = new ByteArrayOutputStream();
        PDFStreamParser parser = new PDFStreamParser(content(pdf).getBytes("ISO-8859-1"));
        Object previous = null;
        for (Object token = parser.parseNextToken(); token != null; token = parser.parseNextToken()) {
            if (token instanceof Operator) {
                String name = ((Operator) token).getName();
                if (name.equals("Tj")) {
                    shown.write(((COSString) previous).getBytes());
                } else if (name.equals("TJ")) {
                    for (COSBase item : (COSArray) previous) {
                        if (item instanceof COSString) {
                            shown.write(((COSString) item).getBytes());
                        }
                    }
                }
            }
            previous = token;
        }
        return shown.toByteArray();
    }
}
