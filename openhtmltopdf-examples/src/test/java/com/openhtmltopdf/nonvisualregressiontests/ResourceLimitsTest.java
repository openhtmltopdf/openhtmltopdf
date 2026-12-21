package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.java2d.api.BufferedImagePageProcessor;
import com.openhtmltopdf.java2d.api.Java2DRendererBuilder;
import com.openhtmltopdf.outputdevice.helper.RenderLimits;
import com.openhtmltopdf.extend.FSStream;
import com.openhtmltopdf.extend.FSStreamFactory;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.swing.NaiveUserAgent;
import com.openhtmltopdf.util.LimitExceededException;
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

    /**
     * A line whose glyphs reach into the footnote area of every page it is moved to was
     * moved to a new page without end. It now stays on the page it starts.
     */
    @Test(timeout = 20_000)
    public void testFootnoteLineThatFitsNoPage() throws IOException {
        String html =
            "<html><head><style>" +
            "@page{size:200px 200px;margin:0;@footnote{max-height:100%}}" +
            " p{line-height:5px;font-size:40px}" +
            " span.fn{float:footnote}" +
            "</style></head><body>" +
            "<p>ffff<span class=\"fn\"><div style=\"height:190px\">footnote</div></span>" +
            "fffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff</p>" +
            "</body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertTrue(doc.getNumberOfPages() < 10);
        }
    }

    /**
     * A nested page-break-inside: avoid block that does not fit tells its ancestors not to
     * retry (danfickle#551). A sibling after it lost that, so every level laid out its
     * subtree three times.
     */
    @Test(timeout = 30_000)
    public void testNestedBreakInsideAvoidWithTrailingSiblings() throws IOException {
        int depth = 42;
        StringBuilder html = new StringBuilder(
            "<html><head><style>@page { size: 100px 100px; margin: 0; } div { page-break-inside: avoid; }</style></head><body>");
        for (int i = 0; i < depth; i++) {
            html.append("<div>");
        }
        for (int i = 0; i < 40; i++) {
            html.append("<p>xxxxx</p>");
        }
        for (int i = 0; i < depth; i++) {
            html.append("<div>t</div></div>");
        }
        html.append("</body></html>");

        try (PDDocument doc = Loader.loadPDF(pdf(html.toString()))) {
            assertTrue(doc.getNumberOfPages() >= 1);
        }
    }

    /**
     * Each nested @layer block kept a copy of its full dotted name, so memory grew with the
     * square of the depth. A full name past 1024 characters drops the rule.
     */
    @Test(timeout = 20_000)
    public void testLongNestedLayerNames() throws IOException {
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < 600; i++) {
            name.append('n');
        }
        StringBuilder css = new StringBuilder();
        for (int i = 0; i < 3000; i++) {
            css.append("@layer ").append(name).append(" {");
        }
        css.append(" .a { background: #000 } ");
        for (int i = 0; i < 3000; i++) {
            css.append('}');
        }
        String html =
            "<html><head><style>@page { size: 100px 100px; margin: 0 } body { margin: 0 }" +
            "div { width: 50px; height: 50px } " + css +
            " @layer x.y { .b { background: #000 } }" +
            "</style></head><body><div class='a'></div><div class='b'></div></body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, 96);
            assertEquals("the over-long layer is dropped", 0xffffff, image.getRGB(25, 25) & 0xffffff);
            assertEquals("the rules after it apply", 0x000000, image.getRGB(25, 75) & 0xffffff);
        }
    }

    /**
     * Each limit can be set: a longer layer name is kept when the limit allows it.
     */
    @Test(timeout = 20_000)
    public void testConfiguredLayerNameLength() throws IOException {
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < 2000; i++) {
            name.append('n');
        }
        String html =
            "<html><head><style>@page { size: 100px 100px; margin: 0 } body { margin: 0 }" +
            "div { width: 50px; height: 50px } @layer " + name + " { .a { background: #000 } }" +
            "</style></head><body><div class='a'></div></body></html>";

        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.useRenderLimits(RenderLimits.DEFAULT.withMaxLayerNameLength(4000));
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        builder.toStream(os);
        builder.run();

        try (PDDocument doc = Loader.loadPDF(os.toByteArray())) {
            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, 96);
            assertEquals("the layer is kept", 0x000000, image.getRGB(25, 25) & 0xffffff);
        }

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, 96);
            assertEquals("by default it is dropped", 0xffffff, image.getRGB(25, 25) & 0xffffff);
        }
    }

    /**
     * Under a right-to-left root, each nested inline box was positioned twice, so the
     * work doubled with each level.
     */
    @Test(timeout = 10_000)
    public void testDeeplyNestedInlinesRightToLeft() throws IOException {
        int depth = 40;
        StringBuilder html = new StringBuilder(
            "<html><head><style>html { direction: rtl }</style></head><body><p>");
        for (int i = 0; i < depth; i++) {
            html.append("<span>");
        }
        html.append("hello world");
        for (int i = 0; i < depth; i++) {
            html.append("</span>");
        }
        html.append("</p></body></html>");

        try (PDDocument doc = Loader.loadPDF(pdf(html.toString()))) {
            assertEquals(1, doc.getNumberOfPages());
        }
    }

    /**
     * leader() repeated its value line width / value width times: a tiny font asked for
     * gigabytes, an empty value for Integer.MAX_VALUE copies, and a zero-width one
     * overflowed the buffer size.
     */
    @Test(timeout = 20_000)
    public void testLeaderWithTinyOrEmptyValue() throws IOException {
        StringBuilder html = new StringBuilder(
            "<html><head><style>@page { size: 500pt 300pt }" +
            " p.tiny { font-size: 0.0001px } p.tiny::after { content: leader(dotted) }" +
            " p.empty::after { content: leader('') }" +
            " p.zero::after { content: leader('\\200B') }" +
            "</style></head><body><p class='tiny'>tiny</p><p class='zero'>zero</p>");
        for (int i = 0; i < 20; i++) {
            html.append("<p class='empty'>empty ").append(i).append("</p>");
        }
        html.append("</body></html>");

        try (PDDocument doc = Loader.loadPDF(pdf(html.toString()))) {
            assertTrue(doc.getNumberOfPages() >= 1);
        }
    }

    /**
     * A tiny @page and a tall block added pages until the heap was gone. Past the page
     * limit, the render fails at once.
     */
    @Test(timeout = 60_000)
    public void testPageCountLimit() throws IOException {
        String tiny =
            "<html><head><style>@page { size: 1px 2px; margin: 0 } body { margin: 0 }" +
            " div { width: 10px; height: 20000000px }</style></head><body><div></div></body></html>";
        try {
            pdf(tiny);
            fail("expected the page limit to stop the render");
        } catch (LimitExceededException expected) {
            // The default limit.
        }

        String tall =
            "<html><head><style>@page { size: 100px 100px; margin: 0 } body { margin: 0 }" +
            " div { height: 20000px }</style></head><body><div></div></body></html>";
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(tall, null);
        builder.toStream(new ByteArrayOutputStream());
        builder.useRenderLimits(RenderLimits.DEFAULT.withMaxPageCount(100));
        try {
            builder.run();
            fail("expected the page limit to stop the render");
        } catch (LimitExceededException expected) {
            // 200 pages are past a limit of 100.
        }

        try (PDDocument doc = Loader.loadPDF(pdf(tall))) {
            assertEquals(200, doc.getNumberOfPages());
        }
    }

    /**
     * A huge @page needed a page image of gigabytes in the Java2D output.
     */
    @Test(timeout = 20_000)
    public void testHugePageImage() throws IOException {
        String html =
            "<html><head><style>@page { size: 40000px 40000px; margin: 0 }</style></head><body><div style='height: 10px'></div></body></html>";

        Java2DRendererBuilder builder = new Java2DRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.toPageProcessor(new BufferedImagePageProcessor(BufferedImage.TYPE_INT_RGB, 1.0));
        try {
            builder.runFirstPage();
            fail("expected the page image limit to stop the render");
        } catch (LimitExceededException expected) {
            // 1.6 billion pixels.
        }
    }

    /**
     * Images and fonts were read into memory whole, however long. An endless one now
     * fails like a missing one once past the size limit.
     */
    @Test(timeout = 60_000)
    public void testEndlessResources() throws IOException {
        String html =
            "<html><head><style>@page { size: 100px 100px; margin: 0 }" +
            " @font-face { font-family: endless; src: url('endless://font.ttf') }" +
            " body { font-family: endless; margin: 0 }" +
            " div { width: 50px; height: 50px; background-image: url('endless://background.png') }" +
            "</style></head><body><img src='endless://image.png'/><div>x</div></body></html>";

        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.useProtocolsStreamImplementation(new EndlessStreamFactory(), "endless");
        builder.useRenderLimits(RenderLimits.DEFAULT.withMaxResourceSize(10 * 1024 * 1024));
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        builder.toStream(os);
        builder.run();

        try (PDDocument doc = Loader.loadPDF(os.toByteArray())) {
            assertEquals(1, doc.getNumberOfPages());
        }
    }

    /**
     * The default limit applies too.
     */
    @Test(timeout = 60_000)
    public void testEndlessImageWithDefaultLimit() throws IOException {
        String html = "<html><body><img src='endless://image.png'/></body></html>";

        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.useProtocolsStreamImplementation(new EndlessStreamFactory(), "endless");
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        builder.toStream(os);
        builder.run();

        try (PDDocument doc = Loader.loadPDF(os.toByteArray())) {
            assertEquals(1, doc.getNumberOfPages());
        }
    }

    /**
     * A scheme written in upper case missed its stream factory, and the JDK fallback
     * waited for a silent server without a timeout.
     */
    @Test(timeout = 20_000)
    public void testUpperCaseSchemeUsesItsFactory() throws IOException {
        try (ServerSocket server = new ServerSocket(0)) {
            List<Socket> accepted = new ArrayList<>();
            Thread acceptor = new Thread(() -> {
                try {
                    while (true) {
                        // Accept, then never answer.
                        accepted.add(server.accept());
                    }
                } catch (IOException closed) {
                    // The test is over.
                }
            });
            acceptor.setDaemon(true);
            acceptor.start();

            String html = "<html><body><img src='HTTP://127.0.0.1:" + server.getLocalPort() + "/a.png'/></body></html>";
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withHtmlContent(html, null);
            builder.useHttpStreamImplementation(new NaiveUserAgent.DefaultHttpStreamFactory(1000, 1000));
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            builder.toStream(os);
            builder.run();

            assertNotNull(os.toByteArray());
            for (Socket socket : accepted) {
                socket.close();
            }
        }
    }

    /**
     * A footnote as tall as the page reserved every page the line was moved to, until the
     * page limit stopped the render.
     */
    @Test(timeout = 20_000)
    public void testFootnoteAsTallAsThePage() throws IOException {
        String html =
            "<html><head><style>@page{size:200px 200px;margin:0;@footnote{max-height:100%}}" +
            " p{line-height:0;font-size:10px} span.fn{float:footnote}</style></head><body>" +
            "<p>ffff<span class=\"fn\"><div style=\"height:200px\">footnote</div></span>ffff</p>" +
            "</body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertTrue(doc.getNumberOfPages() < 10);
        }
    }

    /**
     * A line and its footnote both as tall as the page: the footnote area, placed at the
     * top of the next page, stayed mapped to the line's page after it was removed, and
     * was laid out again there after its layer was gone, failing the render.
     */
    @Test(timeout = 20_000)
    public void testFootnoteAndLineAsTallAsThePage() throws IOException {
        String html =
            "<html><head><style>@page{size:200px 200px;margin:0;@footnote{max-height:100%}}" +
            " body{margin:0} p{line-height:200px;margin:0} span.fn{float:footnote}</style></head><body>" +
            "<p>a<span class=\"fn\"><div style=\"height:200px\">footnote</div></span>b</p><p>c</p>" +
            "</body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertTrue(doc.getNumberOfPages() < 10);
        }
    }

    /**
     * Columns inside columns added their footnotes while the outer columns were laid
     * out with pagination off, and adding a footnote switched pagination back on for
     * the rest of the outer columns, which then failed.
     */
    @Test(timeout = 20_000)
    public void testFootnoteInNestedColumns() throws IOException {
        String html =
            "<html><head><style>@page{size:200px 200px;margin:0} span.fn{float:footnote}</style></head><body>" +
            "<div style=\"column-count:2\"><p>a</p><div style=\"column-count:2\">" +
            "<p>x<span class=\"fn\">note</span>y</p><p>z</p></div><p>after</p><p>end</p></div>" +
            "</body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            String text = new PDFTextStripper().getText(doc);
            assertTrue(text, text.contains("note"));
            assertTrue(text, text.contains("end"));
            assertEquals(text, text.indexOf("note"), text.lastIndexOf("note"));
        }
    }

    /**
     * An @import into a layer is held to the layer name limit like an @layer block.
     */
    @Test(timeout = 20_000)
    public void testLongImportLayerName() throws IOException {
        StringBuilder name = new StringBuilder("a");
        for (int i = 0; i < 5000; i++) {
            name.append(".a");
        }
        String html =
            "<html><head><style>@import url('data:text/css,div%7Bbackground:%23000%7D') layer(" + name + ");" +
            " @page { size: 100px 100px; margin: 0 } body { margin: 0 } div { width: 50px; height: 50px }" +
            "</style></head><body><div></div></body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, 96);
            assertEquals("the import is dropped", 0xffffff, image.getRGB(25, 25) & 0xffffff);
        }
    }

    /**
     * The JDK downloads a remote jar: archive itself, without timeout or size limit, so
     * only local jar: URLs are opened.
     */
    @Test(timeout = 20_000)
    public void testRemoteJarIsNotOpened() throws IOException {
        try (ServerSocket server = new ServerSocket(0)) {
            List<Socket> accepted = new ArrayList<>();
            Thread acceptor = new Thread(() -> {
                try {
                    while (true) {
                        accepted.add(server.accept());
                    }
                } catch (IOException closed) {
                    // The test is over.
                }
            });
            acceptor.setDaemon(true);
            acceptor.start();

            String html = "<html><body><img src='jar:http://127.0.0.1:" + server.getLocalPort() + "/a.jar!/a.png'/></body></html>";
            try (PDDocument doc = Loader.loadPDF(pdf(html))) {
                assertEquals(1, doc.getNumberOfPages());
            }
            assertTrue("no connection was made", accepted.isEmpty());
        }
    }

    /**
     * Schemes are case-insensitive: an upper-case DATA: URI reaches the data factory,
     * which must read it rather than return nothing.
     */
    @Test(timeout = 20_000)
    public void testUpperCaseDataUri() throws IOException {
        String html =
            "<html><head><style>@page { size: 100px 100px; margin: 0 } body { margin: 0 }</style></head><body>" +
            "<img style='width: 50px; height: 50px' src='DATA:" + PNG.substring("data:".length()) + "'/>" +
            "</body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, 96);
            assertTrue("the image is drawn", (image.getRGB(25, 25) & 0xffffff) != 0xffffff);
        }
    }

    /**
     * An image that fails to load is remembered for the render: used twenty times past
     * the size limit, it was read twenty times.
     */
    @Test(timeout = 60_000)
    public void testFailedImageIsReadOnce() throws IOException {
        StringBuilder html = new StringBuilder("<html><body>");
        for (int i = 0; i < 20; i++) {
            html.append("<img src='ENDLESS://image.png'/>");
        }
        html.append("</body></html>");

        EndlessStreamFactory factory = new EndlessStreamFactory();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html.toString(), null);
        // Registered in upper case, used in upper case: both match the lower-case key.
        builder.useProtocolsStreamImplementation(factory, "Endless");
        builder.useRenderLimits(RenderLimits.DEFAULT.withMaxResourceSize(1024 * 1024));
        builder.toStream(new ByteArrayOutputStream());
        builder.run();

        assertEquals(1, factory.opened);
    }

    /**
     * Limits must be positive, and there must be some.
     */
    @Test
    public void testRenderLimitsAreValidated() {
        try {
            RenderLimits.DEFAULT.withMaxLeaderLength(-10);
            fail("a negative limit is refused");
        } catch (IllegalArgumentException expected) {
            // As it should be.
        }
        try {
            new PdfRendererBuilder().useRenderLimits(null);
            fail("null is refused");
        } catch (NullPointerException expected) {
            // As it should be.
        }
    }

    /** Serves every URI as a stream of zeros that never ends. */
    private static class EndlessStreamFactory implements FSStreamFactory {
        int opened;

        @Override
        public FSStream getUrl(String url) {
            opened++;
            return new FSStream() {
                @Override
                public InputStream getStream() {
                    return new InputStream() {
                        @Override
                        public int read() {
                            return 0;
                        }

                        @Override
                        public int read(byte[] b, int off, int len) {
                            java.util.Arrays.fill(b, off, off + len, (byte) 0);
                            return len;
                        }
                    };
                }

                @Override
                public Reader getReader() {
                    return new InputStreamReader(getStream(), StandardCharsets.UTF_8);
                }
            };
        }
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
