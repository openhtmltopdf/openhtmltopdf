package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.java2d.api.BufferedImagePageProcessor;
import com.openhtmltopdf.java2d.api.Java2DRendererBuilder;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder.PdfAConformance;
import com.openhtmltopdf.testlistener.PrintingRunner;

/**
 * Tests blurred box shadows by the colors they paint, in the PDF and in the Java2D
 * output, and that the PDF paints them through a soft mask and not as an image.
 *
 * <p>The page is 1 CSS pixel per image pixel. With a blur radius of 20px the standard
 * deviation is 10px: 50% of the shadow's color is left at the edge, 15.9% at 10px and
 * 2.3% at 20px from it.
 */
@RunWith(PrintingRunner.class)
public class BoxShadowBlurTest {
    private static final String HTML =
        "<html><head><style>" +
        "@page { size: 400px 200px; margin: 0; }" +
        "body { margin: 0; height: 200px; }" +
        "div { position: absolute; top: 50px; width: 100px; height: 100px; box-shadow: 0 0 20px black; }" +
        "</style></head><body>" +
        "<div style='left: 50px; background: red'></div>" +
        // No background: the shadow is only painted outside the box.
        "<div style='left: 250px'></div>" +
        "</body></html>";

    @Test
    public void testColorsInThePdf() throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf(PdfAConformance.NONE))) {
            assertColors(new PDFRenderer(doc).renderImageWithDPI(0, 96));
        }
    }

    @Test
    public void testColorsInJava2D() throws IOException {
        Java2DRendererBuilder builder = new Java2DRendererBuilder();
        builder.withHtmlContent(HTML, null);
        BufferedImagePageProcessor pages = new BufferedImagePageProcessor(BufferedImage.TYPE_INT_RGB, 1.0);
        builder.toSinglePage(pages).runFirstPage();
        assertColors(pages.getPageImages().get(0));
    }

    @Test
    public void testBoxesOfTheSameShapeShareOneMask() throws IOException {
        assertEquals(1, countMasks(pdf(PdfAConformance.NONE)));
        assertEquals("PDF/A-2 allows transparency", 1, countMasks(pdf(PdfAConformance.PDFA_2_B)));
    }

    /** PDF/A-1 forbids soft masks, so there the shadow is left out. */
    @Test
    public void testPdfA1HasNoMask() throws IOException {
        byte[] pdf = pdf(PdfAConformance.PDFA_1_B);
        assertEquals(0, countMasks(pdf));
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertEquals(255, gray(new PDFRenderer(doc).renderImageWithDPI(0, 96), 45, 100));
        }
    }

    private static void assertColors(BufferedImage image) {
        // Taken at the center of the pixels, 0.5, 9.5 and 19.5 pixels from the edge. The
        // tolerance is for renderers that are half a pixel off.
        assertEquals("next to the left edge", 132, gray(image, 49, 100), 8);
        assertEquals("9.5px left", 211, gray(image, 40, 100), 5);
        assertEquals("19.5px left", 249, gray(image, 30, 100), 3);
        assertEquals("9.5px above", 211, gray(image, 100, 40), 5);
        assertEquals("9.5px below", 211, gray(image, 100, 159), 5);
        assertEquals("beyond the blur", 255, gray(image, 10, 100), 0);
        assertEquals("inside, with a background", 0xffff0000, image.getRGB(100, 100) | 0xff000000);
        assertEquals("inside, without a background", 255, gray(image, 300, 100));
        assertEquals("next to the second box", 132, gray(image, 249, 100), 8);
    }

    private static int gray(BufferedImage image, int x, int y) {
        return (image.getRGB(x, y) >> 8) & 0xff;
    }

    private static int countMasks(byte[] pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PDResources resources = doc.getPage(0).getResources();
            int masks = 0;
            for (COSName name : resources.getExtGStateNames()) {
                if (resources.getExtGState(name).getCOSObject().getCOSDictionary(COSName.SMASK) != null) {
                    masks++;
                }
            }
            assertEquals("no images", false, resources.getXObjectNames().iterator().hasNext());
            return masks;
        }
    }

    private static byte[] pdf(PdfAConformance conformance) throws IOException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(HTML, null);
        builder.toStream(os);
        builder.testMode(true);
        if (conformance != PdfAConformance.NONE) {
            builder.usePdfAConformance(conformance);
            try (InputStream profile = BoxShadowBlurTest.class.getResourceAsStream("/visualtest/colorspaces/sRGB.icc")) {
                builder.useColorProfile(IOUtils.toByteArray(profile));
            }
        }
        builder.run();
        return os.toByteArray();
    }
}
