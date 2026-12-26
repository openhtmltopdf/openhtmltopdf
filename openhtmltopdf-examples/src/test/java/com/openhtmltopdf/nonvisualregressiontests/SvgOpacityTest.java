package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.svgsupport.BatikSVGDrawer;
import com.openhtmltopdf.testlistener.PrintingRunner;

/**
 * Tests that SVG elements with an opacity stay vector art where one color takes it.
 */
@RunWith(PrintingRunner.class)
public class SvgOpacityTest {

    @Test
    public void testOneColorStaysVector() throws IOException {
        assertEquals("fill", 0, images("<circle cx='30' cy='30' r='25' fill='#c06' opacity='0.5'/>"));
        assertEquals("stroke", 0, images("<path d='M0 0h50v50' fill='none' stroke='red' opacity='0.5'/>"));
        assertEquals("text", 0, images("<text x='5' y='30' opacity='0.5'>Text <tspan fill='red'>red</tspan></text>"));
        assertEquals("group with one child", 0, images("<g opacity='0.5'><g opacity='0.5'><rect width='9' height='9'/></g></g>"));
    }

    @Test
    public void testOverlappingPartsAreFlattened() throws IOException {
        assertEquals("fill and stroke", 1, images("<circle cx='30' cy='30' r='25' fill='#c06' stroke='red' opacity='0.5'/>"));
        assertEquals("group", 1, images("<g opacity='0.5'><rect width='9' height='9'/><rect width='5' height='5'/></g>"));
    }

    /**
     * What is drawn through a bitmap. Compares colors inside the areas only, as the pixels at
     * the edges depend on the Java version and platform.
     */
    @Test
    public void testFlattenedPartsWithClipPathOrMask() throws IOException {
        String svg =
            "<linearGradient id='g'><stop offset='0' stop-color='red'/><stop offset='1' stop-color='blue'/></linearGradient>" +
            "<clipPath id='c'><circle cx='30' cy='30' r='25'/></clipPath>" +
            "<mask id='m'><rect width='35' height='60' fill='white'/></mask>" +
            "<circle cx='30' cy='30' r='20' fill='#fc0' stroke='#06c' stroke-width='10' opacity='0.5'/>" +
            "<g transform='translate(60,0)' opacity='0.5'><rect width='40' height='40' fill='red'/>" +
            "<rect x='20' y='20' width='40' height='40' fill='blue'/></g>" +
            "<rect transform='translate(120,0)' width='60' height='60' fill='url(#g)' opacity='0.5' clip-path='url(#c)'/>" +
            "<g transform='translate(180,0)' clip-path='url(#c)'><rect width='60' height='60' fill='red' mask='url(#m)' clip-path='url(#c)'/></g>" +
            "<g transform='translate(240,0)' opacity='0.5' clip-path='url(#c)'><rect width='60' height='60' fill='#c06'/>" +
            "<rect x='30' width='60' height='60' fill='#090'/></g>" +
            "<rect x='300' width='60' height='60' fill='#06c'/>";

        try (PDDocument doc = render(svg)) {
            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, 96);
            assertColor("fill", 0xffe57f, image, 30, 30);
            assertColor("stroke, not mixed with the fill", 0x7fb2e5, image, 12, 30);
            assertColor("first of the group", 0xff7f7f, image, 70, 10);
            assertColor("overlap in the group", 0x7f7fff, image, 90, 30);
            assertColor("gradient", 0xbf7fbf, image, 150, 30);
            assertColor("gradient outside the clip path", 0xffffff, image, 123, 3);
            assertColor("mask", 0xff0000, image, 200, 30);
            assertColor("outside the mask", 0xffffff, image, 225, 30);
            assertColor("first of the clipped group", 0xe57fb2, image, 255, 30);
            assertColor("second of the clipped group", 0x7fcc7f, image, 285, 30);
            assertColor("outside the clip path", 0xffffff, image, 243, 3);
            assertColor("what follows", 0x0066cc, image, 330, 30);
        }
    }

    private static void assertColor(String message, int expected, BufferedImage image, int x, int y) {
        int actual = image.getRGB(x, y) & 0xffffff;
        for (int shift = 0; shift <= 16; shift += 8) {
            assertEquals(message + " is " + Integer.toHexString(actual),
                    expected >> shift & 0xff, actual >> shift & 0xff, 6);
        }
    }

    private static int images(String svg) throws IOException {
        try (PDDocument doc = render(svg)) {
            return images(doc.getPage(0).getResources());
        }
    }

    private static PDDocument render(String svg) throws IOException {
        ByteArrayOutputStream actual = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent("<html><head><style>@page { size: 400px 100px; margin: 0; } body { margin: 0; } svg { display: block; }</style></head>" +
                "<body><svg xmlns='http://www.w3.org/2000/svg' width='360' height='60'>" +
                svg + "</svg></body></html>", null);
        builder.useSVGDrawer(new BatikSVGDrawer());
        builder.toStream(actual);
        builder.run();

        return Loader.loadPDF(actual.toByteArray());
    }

    private static int images(PDResources resources) throws IOException {
        int count = 0;
        for (COSName name : resources.getXObjectNames()) {
            PDXObject object = resources.getXObject(name);
            if (object instanceof PDImageXObject) {
                count++;
            } else if (object instanceof PDFormXObject && ((PDFormXObject) object).getResources() != null) {
                count += images(((PDFormXObject) object).getResources());
            }
        }
        return count;
    }
}
