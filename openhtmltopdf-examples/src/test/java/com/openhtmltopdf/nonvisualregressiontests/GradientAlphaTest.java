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
 * Tests gradients with colors that are not opaque by the colors they paint on white, in
 * the PDF, in PDF/A-1, which allows no transparency, and in the Java2D output.
 */
@RunWith(PrintingRunner.class)
public class GradientAlphaTest {
    private static final String HTML =
        "<html><head><style>" +
        "@page { size: 400px 200px; margin: 0; }" +
        "body { margin: 0; }" +
        "div { height: 40px; }" +
        "</style></head><body>" +
        "<div style='background-image: linear-gradient(to right, red, transparent, blue)'></div>" +
        "<div style='background-image: linear-gradient(to right, rgba(255, 0, 0, 0.5), blue)'></div>" +
        "<div style='width: 40px; background-image: radial-gradient(circle 100px at 0 0, red, transparent)'></div>" +
        // A color with alpha before and after a gradient.
        "<div style='background: linear-gradient(to right, blue 50%, transparent 50%), rgba(255, 0, 0, 0.2)'></div>" +
        "<div style='background-color: rgba(255, 0, 0, 0.2)'></div>" +
        "</body></html>";

    @Test
    public void testColorsInThePdf() throws IOException {
        byte[] pdf = pdf(PdfAConformance.NONE);
        assertEquals(4, countMasks(pdf));
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, 96);
            assertGradients(image);
            assertBackgroundColors(image);
        }
    }

    @Test
    public void testColorsInJava2D() throws IOException {
        Java2DRendererBuilder builder = new Java2DRendererBuilder();
        builder.withHtmlContent(HTML, null);
        BufferedImagePageProcessor pages = new BufferedImagePageProcessor(BufferedImage.TYPE_INT_RGB, 1.0);
        builder.toSinglePage(pages).runFirstPage();
        assertGradients(pages.getPageImages().get(0));
        assertBackgroundColors(pages.getPageImages().get(0));
    }

    @Test
    public void testPdfA1ShowsTheGradientsAsOnWhite() throws IOException {
        byte[] pdf = pdf(PdfAConformance.PDFA_1_B);
        assertEquals(0, countMasks(pdf));
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertGradients(new PDFRenderer(doc).renderImageWithDPI(0, 96));
        }
    }

    private static void assertGradients(BufferedImage image) {
        assertColor("red, half transparent", 255, 128, 128, image, 100, 20);
        assertColor("transparent, in the middle", 255, 255, 255, image, 200, 20);
        assertColor("blue, half transparent", 128, 128, 255, image, 300, 20);

        assertColor("alpha 0.5", 255, 128, 128, image, 1, 60);
        // Red and blue at a half of their alphas, on a quarter of white.
        assertColor("alpha and color between", 128, 64, 191, image, 200, 60);
        assertColor("opaque", 0, 0, 255, image, 398, 60);

        assertColor("radial, 30% of the radius", 255, 77, 77, image, 30, 81);
    }

    private static void assertBackgroundColors(BufferedImage image) {
        assertColor("opaque on the background color", 0, 0, 255, image, 100, 140);
        assertColor("transparent on the background color", 255, 204, 204, image, 300, 140);
        assertColor("the same background color again", 255, 204, 204, image, 300, 180);
    }

    private static void assertColor(String message, int red, int green, int blue, BufferedImage image, int x, int y) {
        int rgb = image.getRGB(x, y);
        assertEquals(message + ", red", red, (rgb >> 16) & 0xff, 5);
        assertEquals(message + ", green", green, (rgb >> 8) & 0xff, 5);
        assertEquals(message + ", blue", blue, rgb & 0xff, 5);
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
            try (InputStream profile = GradientAlphaTest.class.getResourceAsStream("/visualtest/colorspaces/sRGB.icc")) {
                builder.useColorProfile(IOUtils.toByteArray(profile));
            }
        }
        builder.run();
        return os.toByteArray();
    }
}
