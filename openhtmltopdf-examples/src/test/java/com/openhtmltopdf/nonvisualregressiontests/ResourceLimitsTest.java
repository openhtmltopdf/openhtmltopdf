package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.java2d.api.BufferedImagePageProcessor;
import com.openhtmltopdf.java2d.api.Java2DRendererBuilder;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.testlistener.PrintingRunner;

/**
 * Small documents that used to make a render run without end or exhaust the heap.
 * Each test has a timeout: before the fix it hung or failed with OutOfMemoryError.
 */
@RunWith(PrintingRunner.class)
public class ResourceLimitsTest {
    /** An 8x8 blue PNG. */
    private static final String PNG =
        "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEUlEQVR4nGOQm/AfK2IYWhIAr+9rQUHkcqkAAAAASUVORK5CYII=";

    /**
     * A self-touching polygon has no ear to cut as one outline; ear clipping looped
     * forever. Its link is still placed.
     */
    @Test(timeout = 20_000)
    public void testSelfTouchingImageMapPolygon() throws IOException {
        String html =
            "<html><head><style>@page { size: 300px 300px; margin: 0 } body { margin: 0 }</style></head><body>" +
            "<map name='m'><area shape='poly' href='https://example.com/' coords='2,4,2,1,4,0,2,2,7,2,4,5'/></map>" +
            "<img src='" + PNG + "' usemap='#m' width='200' height='200'/>" +
            "</body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertEquals(1, links(doc));
        }
    }

    /**
     * An area with very many points is linked by its bounding box instead of being
     * triangulated, which takes time with the cube of the points.
     */
    @Test(timeout = 20_000)
    public void testImageMapPolygonWithManyPoints() throws IOException {
        StringBuilder coords = new StringBuilder();
        for (int i = 0; i < 5000; i++) {
            double angle = 2 * Math.PI * i / 5000;
            // A star: every other point inward, so most vertices are concave.
            double r = i % 2 == 0 ? 90 : 40;
            coords.append(i == 0 ? "" : ",")
                  .append((int) Math.round(100 + r * Math.cos(angle))).append(',')
                  .append((int) Math.round(100 + r * Math.sin(angle)));
        }
        String html =
            "<html><head><style>@page { size: 300px 300px; margin: 0 } body { margin: 0 }</style></head><body>" +
            "<map name='m'><area shape='poly' href='https://example.com/' coords='" + coords + "'/></map>" +
            "<img src='" + PNG + "' usemap='#m' width='200' height='200'/>" +
            "</body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertEquals(1, links(doc));
        }
    }

    /**
     * rowspan is clamped to the rows of its section (and to HTML's 65534); one grid
     * row was allocated per spanned row.
     */
    @Test(timeout = 20_000)
    public void testHugeRowspan() throws IOException {
        String html =
            "<html><head><style>@page { size: 300px 300px; margin: 0 } td { width: 40px; height: 20px; background: #00f }</style></head><body>" +
            "<table><tr><td rowspan='2000000000'></td><td></td></tr><tr><td></td></tr></table>" +
            "<table><tr><td colspan='2000000000'></td></tr></table>" +
            "</body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertEquals(1, doc.getNumberOfPages());
        }
    }

    /**
     * A background scaled to nothing is not drawn; tiling stepped by 0 and filled
     * the heap. A tiny background over a large box is not drawn as millions of tiles.
     */
    @Test(timeout = 20_000)
    public void testBackgroundScaledToNothing() throws IOException {
        String html =
            "<html><head><style>@page { size: 300px 600px; margin: 0 } body { margin: 0 }" +
            "div { width: 200px; height: 100px; background-image: url('" + PNG + "'); }" +
            "</style></head><body>" +
            "<div style='background-size: 0px 0px'></div>" +
            "<div style='background-size: 0px 10px; background-repeat: repeat-x'></div>" +
            "<div style='background-size: 10px 0px; background-repeat: repeat-y'></div>" +
            "<div style='background-size: 0.01px 0.01px'></div>" +
            "<div style='background-size: 10px 10px; background-position: 100000000px 100000000px'></div>" +
            "<div style='background-size: 10px 10px'></div>" +
            "</body></html>";

        byte[] pdf = pdf(html);
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, 96);
            // Whatever the position, 10px tiles cover their box, as without a position.
            assertEquals("tiles at a huge position", image.getRGB(100, 550), image.getRGB(100, 450));
            assertTrue("tiles are drawn", (image.getRGB(100, 550) & 0xffffff) != 0xffffff);
            assertEquals("nothing drawn for a size of 0", 0xffffff, image.getRGB(100, 50) & 0xffffff);
        }
    }

    /**
     * Nested page-break-after: avoid runs that cannot be kept together were each laid
     * out up to three times per level, so layouts grew threefold per level.
     */
    @Test(timeout = 30_000)
    public void testNestedAvoidRuns() throws IOException {
        String inner = "<div style='page-break-after: avoid'></div><div style='line-height: 150px; font-size: 10px'>x</div>";
        for (int i = 1; i < 40; i++) {
            inner = "<div style='page-break-after: avoid'></div><div>" + inner + "</div>";
        }
        String html =
            "<html><head><style>@page { size: 100px 100px; margin: 0 } body { margin: 0 }</style></head><body>" +
            inner + "</body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertTrue(doc.getNumberOfPages() >= 1);
        }
    }

    /**
     * Each open opacity group of the Java2D output holds an image of the clip's size.
     * 90 nested groups on a 4000px page asked for 5.7 GB. Past a budget, groups are
     * painted straight at their opacity, which multiplies as before.
     */
    @Test(timeout = 60_000)
    public void testDeeplyNestedOpacityInJava2D() throws IOException {
        int depth = 90;
        StringBuilder html = new StringBuilder(
            "<html><head><style>@page { size: 4000px 4000px; margin: 0 } body { margin: 0 }" +
            "div { opacity: 0.97 } .ink { width: 100px; height: 100px; background: #000 }</style></head><body>");
        for (int i = 0; i < depth; i++) {
            html.append("<div>");
        }
        html.append("<p class='ink'></p>");
        for (int i = 0; i < depth; i++) {
            html.append("</div>");
        }
        html.append("</body></html>");

        Java2DRendererBuilder builder = new Java2DRendererBuilder();
        builder.withHtmlContent(html.toString(), null);
        BufferedImagePageProcessor pages = new BufferedImagePageProcessor(BufferedImage.TYPE_INT_RGB, 1.0);
        // Paged, so the page, and the clip of each group, is the full 4000px square.
        builder.toPageProcessor(pages).runFirstPage();

        BufferedImage image = pages.getPageImages().get(0);
        int expected = (int) Math.round(255 * (1 - Math.pow(0.97, depth)));
        int gray = (image.getRGB(50, 50) >> 8) & 0xff;
        assertEquals("the opacities multiply", expected, gray, 3);
    }

    private static int links(PDDocument doc) throws IOException {
        int links = 0;
        List<PDAnnotation> annotations = doc.getPage(0).getAnnotations();
        for (PDAnnotation annotation : annotations) {
            if (annotation instanceof PDAnnotationLink) {
                links++;
            }
        }
        return links;
    }

    private static byte[] pdf(String html) throws IOException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.toStream(os);
        builder.testMode(true);
        builder.run();
        return os.toByteArray();
    }
}
