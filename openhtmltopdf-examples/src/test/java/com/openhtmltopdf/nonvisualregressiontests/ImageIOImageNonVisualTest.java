package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import javax.imageio.ImageIO;

import org.apache.commons.io.IOUtils;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.testlistener.PrintingRunner;
import com.openhtmltopdf.visualtest.TestSupport;

/**
 * Tests for images in a format that PDFBox does not embed itself, but that an ImageIO plugin
 * on the classpath can read. The tests use WebP, read by the TwelveMonkeys plugin, a test
 * dependency of this module.
 *
 * <p>The visual side of this is covered by the visual regression test
 * {@code image-webp-imageio}.</p>
 */
@RunWith(PrintingRunner.class)
public class ImageIOImageNonVisualTest {
    private static final String IMAGES = "/demos/images/webp/";

    @BeforeClass
    public static void configure() {
        TestSupport.quietLogs();
    }

    private static byte[] resource(String name) throws IOException {
        try (InputStream is = ImageIOImageNonVisualTest.class.getResourceAsStream(IMAGES + name)) {
            assertNotNull(name, is);
            return IOUtils.toByteArray(is);
        }
    }

    private static PDDocument renderImage(String mimeType, byte[] image) throws IOException {
        String html = "<html><head><style>@page { size: 200px 200px; margin: 0; }</style></head><body>" +
                "<img src=\"data:" + mimeType + ";base64," + Base64.getEncoder().encodeToString(image) + "\"/>" +
                "</body></html>";

        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.toStream(os);
        builder.testMode(true);
        builder.run();

        return Loader.loadPDF(os.toByteArray());
    }

    private static List<PDImageXObject> imagesOnPage(PDDocument doc) throws IOException {
        List<PDImageXObject> images = new ArrayList<>();
        PDResources resources = doc.getPage(0).getResources();

        for (COSName name : resources.getXObjectNames()) {
            PDXObject xobject = resources.getXObject(name);

            if (xobject instanceof PDImageXObject) {
                images.add((PDImageXObject) xobject);
            }
        }

        return images;
    }

    private static BufferedImage onlyImage(PDDocument doc) throws IOException {
        List<PDImageXObject> images = imagesOnPage(doc);
        assertEquals("image objects on the page", 1, images.size());
        return images.get(0).getImage();
    }

    /**
     * The test relies on the WebP plugin being found by ImageIO.
     */
    @Test
    public void testWebpPluginIsAvailable() {
        assertTrue(ImageIO.getImageReadersByMIMEType("image/webp").hasNext());
    }

    /**
     * A lossless WebP image ends up in the PDF with the same pixels, transparency included,
     * as the same picture saved as PNG.
     */
    @Test
    public void testLosslessWebpIsEmbeddedLikeThePngVersion() throws IOException {
        try (PDDocument webp = renderImage("image/webp", resource("lossless-alpha.webp"));
             PDDocument png = renderImage("image/png", resource("lossless-alpha.png"))) {
            BufferedImage fromWebp = onlyImage(webp);
            BufferedImage fromPng = onlyImage(png);

            assertEquals(96, fromWebp.getWidth());
            assertEquals(64, fromWebp.getHeight());
            assertTrue("transparency is kept", fromWebp.getColorModel().hasAlpha());

            for (int y = 0; y < fromPng.getHeight(); y++) {
                for (int x = 0; x < fromPng.getWidth(); x++) {
                    int expected = fromPng.getRGB(x, y);
                    int actual = fromWebp.getRGB(x, y);
                    // A fully transparent pixel has no colour to compare.
                    if ((expected >>> 24) == 0) {
                        expected = 0;
                        actual &= 0xff000000;
                    }
                    assertEquals("pixel " + x + "," + y, Integer.toHexString(expected), Integer.toHexString(actual));
                }
            }
        }
    }

    /**
     * A lossy WebP image is embedded too, with colours close to the original.
     */
    @Test
    public void testLossyWebpIsEmbedded() throws IOException {
        try (PDDocument doc = renderImage("image/webp", resource("lossy.webp"))) {
            BufferedImage image = onlyImage(doc);

            assertEquals(96, image.getWidth());
            assertEquals(64, image.getHeight());
            // The red quarter, top left: 220, 40, 40 in the original.
            int rgb = image.getRGB(20, 12);
            assertClose(220, (rgb >> 16) & 0xff);
            assertClose(40, (rgb >> 8) & 0xff);
            assertClose(40, rgb & 0xff);
        }
    }

    private static void assertClose(int expected, int actual) {
        assertTrue("expected about " + expected + ", got " + actual, Math.abs(expected - actual) <= 12);
    }
}
