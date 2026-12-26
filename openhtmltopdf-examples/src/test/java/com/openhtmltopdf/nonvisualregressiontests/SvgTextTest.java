package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.text.Normalizer;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.svgsupport.BatikSVGDrawer;
import com.openhtmltopdf.testlistener.PrintingRunner;

/**
 * Tests that SVG text in a font of the document can be found in the PDF.
 */
@RunWith(PrintingRunner.class)
public class SvgTextTest {

    @Test
    public void testTextIsFound() throws IOException {
        assertEquals("plain office", text("<text x='5' y='30'>plain office</text>"));
        assertEquals("one two", text("<text x='5' y='30'>one <tspan fill='red'>two</tspan></text>"));
        assertEquals("wide", text("<text x='5' y='30' letter-spacing='2'>wide</text>").replaceAll("\\s", ""));
        assertEquals("turned", text("<text transform='translate(50,50) rotate(-90)'>turned</text>").replaceAll("\\s", ""));
        assertEquals("faint", text("<text x='5' y='30' opacity='0.5'>faint</text>"));
    }

    @Test
    public void testArabicTextIsFound() throws IOException {
        String word = "\u0645\u0631\u062d\u0628\u0627";
        String found = text("<text x='150' y='30' font-family='Naskh' direction='rtl'>" + word + "</text>");
        // The joined letters have code points of their own.
        assertEquals(word, Normalizer.normalize(found, Normalizer.Form.NFKC));
    }

    @Test
    public void testHiddenTextIsNotFound() throws IOException {
        assertEquals("", text("<text x='5' y='30' visibility='hidden'>hidden</text>"));
    }

    /**
     * What can not be drawn as text must not get lost.
     */
    @Test
    public void testOtherTextStaysOutlines() throws IOException {
        for (String svg : new String[] {
                "<text x='5' y='30' stroke='red'>stroke</text>",
                "<text x='5' y='30' font-family='sans-serif'>system font</text>" }) {
            try (PDDocument doc = render(svg)) {
                assertEquals(svg, "", new PDFTextStripper().getText(doc).trim());
                assertTrue(svg, hasInk(doc));
            }
        }
    }

    private static boolean hasInk(PDDocument doc) throws IOException {
        java.awt.image.BufferedImage image = new org.apache.pdfbox.rendering.PDFRenderer(doc).renderImageWithDPI(0, 96);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) & 0xffffff) != 0xffffff) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String text(String svg) throws IOException {
        try (PDDocument doc = render(svg)) {
            return new PDFTextStripper().getText(doc).trim();
        }
    }

    private static PDDocument render(String svg) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent("<html><head><style>" +
                "@font-face { font-family: SourceSans; src: url(fonts/SourceSansPro-Regular.ttf); }" +
                "@font-face { font-family: Naskh; src: url(fonts/NotoNaskhArabic-Regular.ttf); }" +
                "</style></head><body><svg xmlns='http://www.w3.org/2000/svg' width='200' height='60' font-family='SourceSans'>" +
                svg + "</svg></body></html>", SvgTextTest.class.getResource("/visualtest/html/").toString());
        builder.useSVGDrawer(new BatikSVGDrawer());
        builder.toStream(out);
        builder.run();
        return Loader.loadPDF(out.toByteArray());
    }
}
