package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.function.BiPredicate;

import javax.xml.parsers.DocumentBuilderFactory;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import com.openhtmltopdf.extend.FSStream;
import com.openhtmltopdf.java2d.api.BufferedImagePageProcessor;
import com.openhtmltopdf.java2d.api.Java2DRendererBuilder;
import com.openhtmltopdf.java2d.image.AWTFSImage;
import com.openhtmltopdf.java2d.image.ImageReplacedElement;
import com.openhtmltopdf.java2d.image.ImageUtil;
import com.openhtmltopdf.layout.SharedContext;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceControlPriority;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceType;
import com.openhtmltopdf.outputdevice.helper.RenderLimits;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.svgsupport.BatikSVGDrawer;
import com.openhtmltopdf.swing.NaiveUserAgent;
import com.openhtmltopdf.testlistener.PrintingRunner;
import com.openhtmltopdf.util.LimitExceededException;
import com.openhtmltopdf.util.ThreadCtx;

/**
 * Loading resources: small documents that used to hang the render, exhaust the heap
 * or get past the access control. Each test has a timeout.
 */
@RunWith(PrintingRunner.class)
public class ResourceLimitsLoadingTest {
    /** An 8x8 blue PNG. */
    private static final String PNG =
        "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEUlEQVR4nGOQm/AfK2IYWhIAr+9rQUHkcqkAAAAASUVORK5CYII=";

    private static final byte[] PNG_BYTES = Base64.getDecoder().decode(PNG.substring(PNG.indexOf(',') + 1));

    private static final String SVG =
        "<svg xmlns='http://www.w3.org/2000/svg' width='50' height='50'><rect width='50' height='50' fill='#000'/></svg>";

    private static final String PAGE =
        "<style>@page { size: 100px 100px; margin: 0 } body { margin: 0 }</style>";

    /**
     * A GIF of a few bytes whose header declares 40000x40000 pixels was decoded in
     * full and filled the heap. Images over the pixel limit now fail to load like a
     * missing image.
     */
    @Test(timeout = 20_000)
    public void testHugeImageIsNotDecoded() throws IOException {
        String html = "<html><head>" + PAGE + "</head><body>" +
            "<img src='" + hugeGif(40000, 40000, 0) + "'/>" +
            "<img src='" + hugeGif(40000, 40000, 1) + "'/>" +
            "<div style='width: 50px; height: 50px; background-image: url(" + hugeGif(40000, 40000, 2) + ")'></div>" +
            "</body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html, null))) {
            assertEquals(1, doc.getNumberOfPages());
        }

        Java2DRendererBuilder builder = new Java2DRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.toPageProcessor(new BufferedImagePageProcessor(BufferedImage.TYPE_INT_RGB, 1.0)).runFirstPage();
    }

    /**
     * The pixel limit can be lowered: an 8x8 image is not drawn under a limit of 32
     * pixels, and drawn under the default one.
     */
    @Test(timeout = 20_000)
    public void testConfiguredImagePixelLimit() throws IOException {
        String html = "<html><head>" + PAGE + "</head><body>" +
            "<img style='width: 50px; height: 50px' src='" + PNG + "'/></body></html>";

        assertTrue("drawn by default", isInked(pdf(html, null)));
        assertFalse("not drawn past the limit",
                isInked(pdf(html, RenderLimits.DEFAULT.withMaxImagePixels(32))));
    }

    /**
     * The Java2D output scaled an image to its CSS size in memory: an 8x8 image shown
     * 40000px wide asked for gigabytes. A scaled image over the pixel limit is no
     * longer allocated.
     */
    @Test(timeout = 20_000)
    public void testHugeScaledImageInJava2D() throws IOException {
        String html = "<html><head>" + PAGE + "</head><body>" +
            "<img style='width: 40000px; height: 40000px' src='" + PNG + "'/>" +
            "<img style='width: 40000px; height: 40000px; object-fit: contain' src='" + PNG + "'/>" +
            "<div style='width: 50px; height: 50px; background-image: url(" + PNG + "); background-size: 40000px 40000px'></div>" +
            "</body></html>";

        Java2DRendererBuilder builder = new Java2DRendererBuilder();
        builder.withHtmlContent(html, null);
        BufferedImagePageProcessor pages = new BufferedImagePageProcessor(BufferedImage.TYPE_INT_RGB, 1.0);
        builder.toPageProcessor(pages).runFirstPage();
        assertEquals(1, pages.getPageImages().size());
    }

    /**
     * file: URLs have no timeout: an image pointing at a FIFO blocked the render
     * forever. Only regular files are opened now.
     */
    @Test(timeout = 20_000)
    public void testFifoIsNotOpened() throws Exception {
        File dir = Files.createTempDirectory("fifo").toFile();
        File fifo = new File(dir, "fifo");
        try {
            boolean made;
            try {
                made = new ProcessBuilder("mkfifo", fifo.getAbsolutePath()).start().waitFor() == 0;
            } catch (IOException noMkfifo) {
                made = false;
            }
            Assume.assumeTrue("mkfifo is available", made);

            String uri = fifo.toURI().toString();
            String html = "<html><head>" + PAGE +
                "<link rel='stylesheet' href='" + uri + "#css'/></head><body>" +
                "<img src='" + uri + "'/>" +
                "<img src='" + dir.toURI() + "'/>" +
                "</body></html>";

            try (PDDocument doc = Loader.loadPDF(pdf(html, null))) {
                assertEquals(1, doc.getNumberOfPages());
            }
        } finally {
            fifo.delete();
            dir.delete();
        }
    }

    /**
     * A server sending one byte every 100 ms never hit the read timeout, so the image
     * was read for as long as the server kept sending. Each resource now has a total
     * time budget.
     */
    @Test(timeout = 20_000)
    public void testDrippingServerIsCutOff() throws IOException {
        try (TestServer server = new TestServer((path, out) -> {
            out.write("HTTP/1.0 200 OK\r\nContent-Type: image/png\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            while (true) {
                out.write(0);
                out.flush();
                Thread.sleep(100);
            }
        })) {
            String html = "<html><body><img src='" + server.url("/drip.png") + "'/></body></html>";

            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withHtmlContent(html, null);
            builder.useHttpStreamImplementation(new NaiveUserAgent.DefaultHttpStreamFactory(1000, 1000));
            builder.useRenderLimits(RenderLimits.DEFAULT.withMaxResourceTime(1000));
            builder.toStream(new ByteArrayOutputStream());
            builder.run();
        }
    }

    /**
     * Each URL on a server that never answers cost the full read timeout, one after
     * another. After a timeout, the host is not asked again during the render.
     */
    @Test(timeout = 20_000)
    public void testSilentHostIsAskedOnce() throws IOException {
        try (TestServer server = new TestServer((path, out) -> Thread.sleep(60_000))) {
            StringBuilder html = new StringBuilder("<html><body>");
            for (int i = 0; i < 5; i++) {
                html.append("<img src='").append(server.url("/image" + i + ".png")).append("'/>");
            }
            html.append("</body></html>");

            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withHtmlContent(html.toString(), null);
            builder.useHttpStreamImplementation(new NaiveUserAgent.DefaultHttpStreamFactory(1000, 500));
            builder.toStream(new ByteArrayOutputStream());
            builder.run();

            assertEquals(1, server.requests.size());
        }
    }

    /**
     * HTTP redirects were followed by the JDK, so the access control only saw the
     * first URL. Redirects are now followed one by one, each checked again.
     */
    @Test(timeout = 20_000)
    public void testRedirectIsCheckedAgain() throws IOException {
        try (TestServer secret = new TestServer((path, out) -> png(out));
             TestServer allowed = new TestServer((path, out) -> {
                 if (path.equals("/png")) {
                     png(out);
                 } else {
                     String location = path.equals("/secret") ? secret.url("/secret.png") :
                                       path.equals("/loop") ? "/loop" : "/png";
                     out.write(("HTTP/1.0 302 Found\r\nLocation: " + location + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                 }
             })) {
            List<String> seen = Collections.synchronizedList(new ArrayList<>());
            BiPredicate<String, ExternalResourceType> onlyAllowed = (uri, type) -> {
                seen.add(uri);
                // Before resolving, a relative URI is let through.
                return uri.startsWith(allowed.url("/")) || !uri.contains(":");
            };

            String html = "<html><head>" + PAGE + "</head><body>" +
                "<img src='" + allowed.url("/secret") + "'/>" +
                "<img src='" + allowed.url("/loop") + "'/>" +
                "<img style='width: 50px; height: 50px' src='" + allowed.url("/ok") + "'/>" +
                "</body></html>";

            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withHtmlContent(html, null);
            builder.useExternalResourceAccessControl(onlyAllowed, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI);
            builder.useExternalResourceAccessControl(onlyAllowed, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            builder.toStream(os);
            builder.run();

            assertTrue("the redirect target was checked", seen.contains(secret.url("/secret.png")));
            assertTrue("the refused target was not asked", secret.requests.isEmpty());
            assertTrue("a redirect loop ends", allowed.count("/loop") <= 6);
            assertTrue("an allowed redirect is followed", isInked(os.toByteArray()));
        }
    }

    /**
     * An embedded PDF in a data: URI was decoded directly, without the access control
     * and the size limit of the user agent.
     */
    @Test(timeout = 20_000)
    public void testDataPdfIsChecked() throws IOException {
        List<ExternalResourceType> types = Collections.synchronizedList(new ArrayList<>());
        String html = "<html><body><img src='data:application/pdf;base64," +
            Base64.getEncoder().encodeToString("%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII)) + "'/></body></html>";

        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.useExternalResourceAccessControl((uri, type) -> {
            types.add(type);
            return type != ExternalResourceType.PDF;
        }, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI);
        builder.toStream(new ByteArrayOutputStream());
        builder.run();

        assertTrue("the access control was asked", types.contains(ExternalResourceType.PDF));
    }

    /**
     * A data: URI was decoded in full before the size limit applied. One that is
     * larger than the limit is now refused before it is decoded.
     */
    @Test(timeout = 20_000)
    public void testLargeDataUriIsNotDecoded() throws IOException {
        StringBuilder large = new StringBuilder("data:image/png;base64,");
        for (int i = 0; i < 2000; i++) {
            large.append('A');
        }
        String html = "<html><head>" + PAGE + "</head><body>" +
            "<img src='" + large + "'/>" +
            "<img style='width: 50px; height: 50px' src='" + PNG + "'/></body></html>";

        CountingDataUriFactory factory = new CountingDataUriFactory();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.useProtocolsStreamImplementation(factory, "data");
        builder.useRenderLimits(RenderLimits.DEFAULT.withMaxResourceSize(1000));
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        builder.toStream(os);
        builder.run();

        assertEquals("only the small image is decoded", 1, factory.opened);
        assertTrue("the small image is drawn", isInked(os.toByteArray()));
    }

    /**
     * An image whose content is SVG was drawn as SVG after only the raster image check,
     * so a policy refusing SVG did not apply to it.
     */
    @Test(timeout = 30_000)
    public void testSniffedSvgIsChecked() throws IOException {
        String svg = "data:image/png;base64," + Base64.getEncoder().encodeToString(SVG.getBytes(StandardCharsets.UTF_8));
        String html = "<html><head>" + PAGE + "</head><body>" +
            "<div style='width: 50px; height: 50px; background-image: url(" + svg + ")'></div></body></html>";

        List<ExternalResourceType> types = Collections.synchronizedList(new ArrayList<>());
        BiPredicate<String, ExternalResourceType> noSvg = (uri, type) -> {
            types.add(type);
            return type != ExternalResourceType.XML_SVG;
        };

        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.useSVGDrawer(new BatikSVGDrawer());
        builder.useExternalResourceAccessControl(noSvg, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI);
        builder.useExternalResourceAccessControl(noSvg, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        builder.toStream(os);
        builder.run();

        assertTrue("the SVG check was asked", types.contains(ExternalResourceType.XML_SVG));
        assertFalse("the SVG is not drawn", isInked(os.toByteArray()));

        types.clear();
        Java2DRendererBuilder java2d = new Java2DRendererBuilder();
        java2d.withHtmlContent(html, null);
        java2d.useSVGDrawer(new BatikSVGDrawer());
        java2d.useExternalResourceAccessControl(noSvg, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI);
        java2d.useExternalResourceAccessControl(noSvg, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
        BufferedImagePageProcessor pages = new BufferedImagePageProcessor(BufferedImage.TYPE_INT_RGB, 1.0);
        java2d.toPageProcessor(pages).runFirstPage();

        assertTrue("the SVG check was asked in Java2D", types.contains(ExternalResourceType.XML_SVG));
        assertEquals("the SVG is not drawn in Java2D", 0xffffff, pages.getPageImages().get(0).getRGB(25, 25) & 0xffffff);
    }

    /**
     * The Java2D font cache is shared by all renders: a font cached by one render was
     * used by the next without asking its access control.
     */
    @Test(timeout = 30_000)
    public void testCachedFontIsChecked() throws IOException {
        String font = ResourceLimitsLoadingTest.class.getResource("/visualtest/html/fonts/Karla-Bold.ttf").toString();
        String html = "<html><head><style>@page { size: 100px 100px; margin: 0 }" +
            " @font-face { font-family: cached; src: url('" + font + "') } body { font-family: cached }" +
            "</style></head><body>x</body></html>";

        java2d(html, (uri, type) -> true);

        List<ExternalResourceType> types = Collections.synchronizedList(new ArrayList<>());
        java2d(html, (uri, type) -> {
            types.add(type);
            return type != ExternalResourceType.FONT;
        });

        assertTrue("the font check was asked", types.contains(ExternalResourceType.FONT));
    }

    /**
     * withW3cDocument skipped the depth limit of the XML parser: 1000 nested tables
     * overflowed the stack. Such a document is refused with a LimitExceededException,
     * while one 200 elements deep still renders.
     */
    @Test(timeout = 20_000)
    public void testDeepW3cDocument() throws Exception {
        try {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withW3cDocument(nestedTables(1000), null);
            builder.toStream(new ByteArrayOutputStream());
            builder.run();
            fail("expected the depth limit to refuse the document");
        } catch (LimitExceededException expected) {
            // 3002 elements deep.
        }

        try {
            Java2DRendererBuilder builder = new Java2DRendererBuilder();
            builder.withW3cDocument(nestedTables(1000), null);
            builder.toPageProcessor(new BufferedImagePageProcessor(BufferedImage.TYPE_INT_RGB, 1.0)).runFirstPage();
            fail("expected the depth limit to refuse the document in Java2D");
        } catch (LimitExceededException expected) {
            // As above.
        }

        // 200 elements deep.
        Document deep = nestedTables(66);
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withW3cDocument(deep, null);
        builder.toStream(new ByteArrayOutputStream());
        builder.run();

        try {
            PdfRendererBuilder lower = new PdfRendererBuilder();
            lower.withW3cDocument(deep, null);
            lower.useRenderLimits(RenderLimits.DEFAULT.withMaxDocumentDepth(100));
            lower.toStream(new ByteArrayOutputStream());
            lower.run();
            fail("expected the lower limit to refuse the document");
        } catch (LimitExceededException expected) {
            // 200 is past 100.
        }
    }

    /**
     * Older JDKs' XML parsers have no depth limit, so a parsed document overflowed the
     * stack like a DOM. Parsed documents are held to the same limit.
     */
    @Test(timeout = 20_000)
    public void testDeepParsedDocument() throws IOException {
        StringBuilder html = new StringBuilder("<html><body>");
        for (int i = 0; i < 1000; i++) {
            html.append("<table><tr><td>");
        }
        html.append('x');
        for (int i = 0; i < 1000; i++) {
            html.append("</td></tr></table>");
        }
        html.append("</body></html>");

        // As an old JDK: no parser limit.
        String old = System.getProperty("jdk.xml.maxElementDepth");
        System.setProperty("jdk.xml.maxElementDepth", "0");
        try {
            pdf(html.toString(), null);
            fail("expected the depth limit to refuse the document");
        } catch (LimitExceededException expected) {
            // 3002 elements deep.
        } finally {
            if (old == null) {
                System.clearProperty("jdk.xml.maxElementDepth");
            } else {
                System.setProperty("jdk.xml.maxElementDepth", old);
            }
        }
    }

    /**
     * A malformed base64 data: URI threw an IllegalArgumentException out of the render.
     * It now fails like a missing resource.
     */
    @Test(timeout = 20_000)
    public void testMalformedDataUri() throws IOException {
        String html = "<html><head>" + PAGE +
            "<link rel='stylesheet' href='data:text/css;base64,@@@'/></head><body>" +
            "<img src='" + PNG + "#fragment'/>" +
            "<div style='width: 50px; height: 50px; background-image: url(\"data:image/png;base64,A\")'></div>" +
            "</body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html, null))) {
            assertEquals(1, doc.getNumberOfPages());
        }

        Java2DRendererBuilder builder = new Java2DRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.toPageProcessor(new BufferedImagePageProcessor(BufferedImage.TYPE_INT_RGB, 1.0)).runFirstPage();
    }

    /**
     * In Java2D, text whose only font family is an @font-face font that failed to load,
     * or was refused, threw an IndexOutOfBoundsException. It falls back to a default font.
     */
    @Test(timeout = 20_000)
    public void testFailedFontFaceInJava2D() throws IOException {
        String font = ResourceLimitsLoadingTest.class.getResource("/visualtest/html/fonts/Karla-Bold.ttf").toString();
        String html = "<html><head><style>@page { size: 100px 100px; margin: 0 }" +
            " @font-face { font-family: refused; src: url('" + font + "#refused') } body { font-family: refused; font-size: 40px }" +
            "</style></head><body>x</body></html>";

        java2d(html, (uri, type) -> type != ExternalResourceType.FONT);
    }

    /**
     * The new limits must be positive too.
     */
    @Test
    public void testRenderLimitsAreValidated() {
        try {
            RenderLimits.DEFAULT.withMaxImagePixels(0);
            fail("a zero limit is refused");
        } catch (IllegalArgumentException expected) {
            // As it should be.
        }
        try {
            RenderLimits.DEFAULT.withMaxResourceTime(-1);
            fail("a negative limit is refused");
        } catch (IllegalArgumentException expected) {
            // As it should be.
        }
        try {
            RenderLimits.DEFAULT.withMaxDocumentDepth(0);
            fail("a zero limit is refused");
        } catch (IllegalArgumentException expected) {
            // As it should be.
        }
        RenderLimits limits = RenderLimits.DEFAULT.withMaxImagePixels(5).withMaxResourceTime(6).withMaxDocumentDepth(7);
        assertEquals(5, limits.getMaxImagePixels());
        assertEquals(6, limits.getMaxResourceTime());
        assertEquals(7, limits.getMaxDocumentDepth());
        assertEquals(RenderLimits.DEFAULT.getMaxPageCount(), limits.getMaxPageCount());
    }

    /**
     * The JDK opens file: URLs with the host "~" or "localhost", with any port or user,
     * as local files, yet only those without a host were checked to be regular files.
     * A path the platform can not represent threw out of the render.
     */
    @Test(timeout = 20_000)
    public void testFifoBehindLocalHostIsNotOpened() throws Exception {
        File dir = Files.createTempDirectory("fifo").toFile();
        File fifo = new File(dir, "fifo");
        try {
            boolean made;
            try {
                made = new ProcessBuilder("mkfifo", fifo.getAbsolutePath()).start().waitFor() == 0;
            } catch (IOException noMkfifo) {
                made = false;
            }
            Assume.assumeTrue("mkfifo is available", made);

            String path = fifo.toURI().getRawPath();
            String html = "<html><head>" + PAGE + "</head><body>" +
                "<img src='file://~" + path + "'/>" +
                "<img src='file://LocalHost:80" + path + "'/>" +
                "<img src='file://user@localhost" + path + "'/>" +
                "<img src='jar:file://~" + path + "!/x.png'/>" +
                "<img src='file:///a%00b'/>" +
                "</body></html>";

            try (PDDocument doc = Loader.loadPDF(pdf(html, null))) {
                assertEquals(1, doc.getNumberOfPages());
            }
        } finally {
            fifo.delete();
            dir.delete();
        }
    }

    /**
     * The time limit of a resource started with its first byte: each redirect cost up
     * to the full timeouts again. Opening, with every redirect, now counts against the
     * same time limit.
     */
    @Test(timeout = 20_000)
    public void testOpeningCountsAgainstResourceTime() throws IOException {
        try (TestServer server = new TestServer((path, out) -> {
            if (path.startsWith("/hop")) {
                int hop = Integer.parseInt(path.substring(4));
                Thread.sleep(400);
                String location = hop < 5 ? "/hop" + (hop + 1) : "/png";
                out.write(("HTTP/1.0 302 Found\r\nLocation: " + location + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            } else {
                png(out);
            }
        })) {
            String html = "<html><head>" + PAGE + "</head><body>" +
                "<img style='width: 50px; height: 50px' src='" + server.url("/hop0") + "'/>" +
                "</body></html>";

            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withHtmlContent(html, null);
            builder.useHttpStreamImplementation(new NaiveUserAgent.DefaultHttpStreamFactory(1000, 1000));
            builder.useRenderLimits(RenderLimits.DEFAULT.withMaxResourceTime(1000));
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            builder.toStream(os);
            builder.run();

            assertFalse("the redirects ran out of time", isInked(os.toByteArray()));
            assertTrue("no redirect after the time is up", server.requests.size() <= 4);
        }
    }

    /**
     * Headers sent a byte at a time never hit the read timeout, and the time limit
     * only applied to the content, so the render waited for as long as the server
     * kept sending. They are now cut off when the time is up.
     */
    @Test(timeout = 20_000)
    public void testDrippingHeadersAreCutOff() throws IOException {
        try (TestServer server = new TestServer((path, out) -> {
            out.write("HTTP/1.0 200 OK\r\nX-Slow: ".getBytes(StandardCharsets.US_ASCII));
            while (true) {
                out.write('x');
                out.flush();
                Thread.sleep(100);
            }
        })) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withHtmlContent("<html><body><img src='" + server.url("/drip-headers") + "'/></body></html>", null);
            builder.useHttpStreamImplementation(new NaiveUserAgent.DefaultHttpStreamFactory(1000, 1000));
            builder.useRenderLimits(RenderLimits.DEFAULT.withMaxResourceTime(1000));
            builder.toStream(new ByteArrayOutputStream());
            builder.run();
        }
    }

    /**
     * A redirect target that timed out while its content was read was remembered by
     * the URI first asked for, so other URIs redirecting to the same silent host each
     * cost the timeout again.
     */
    @Test(timeout = 20_000)
    public void testTimedOutRedirectTargetIsRemembered() throws IOException {
        try (TestServer silent = new TestServer((path, out) -> {
                 out.write("HTTP/1.0 200 OK\r\nContent-Type: image/png\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                 out.flush();
                 Thread.sleep(60_000);
             });
             TestServer one = new TestServer((path, out) -> redirect(out, silent.url("/one")));
             TestServer two = new TestServer((path, out) -> redirect(out, silent.url("/two")));
             TestServer three = new TestServer((path, out) -> redirect(out, silent.url("/three")))) {
            String html = "<html><body>" +
                "<img src='" + one.url("/a.png") + "'/>" +
                "<img src='" + two.url("/b.png") + "'/>" +
                "<img src='" + three.url("/c.png") + "'/>" +
                "</body></html>";

            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withHtmlContent(html, null);
            builder.useHttpStreamImplementation(new NaiveUserAgent.DefaultHttpStreamFactory(1000, 500));
            builder.toStream(new ByteArrayOutputStream());
            builder.run();

            assertEquals("the silent host is asked once", 1, silent.requests.size());
        }
    }

    /**
     * An image found to be an SVG was checked as an SVG at the URI asked for, not at the
     * one a redirect led to.
     */
    @Test(timeout = 30_000)
    public void testRedirectedSniffedSvgIsChecked() throws IOException {
        try (TestServer svgHost = new TestServer((path, out) -> {
                 byte[] svg = SVG.getBytes(StandardCharsets.UTF_8);
                 out.write(("HTTP/1.0 200 OK\r\nContent-Type: image/png\r\nContent-Length: " + svg.length + "\r\n\r\n")
                         .getBytes(StandardCharsets.US_ASCII));
                 out.write(svg);
             });
             TestServer redirector = new TestServer((path, out) -> redirect(out, svgHost.url("/image.png")))) {
            List<String> svgChecks = Collections.synchronizedList(new ArrayList<>());
            BiPredicate<String, ExternalResourceType> noSvgFromSvgHost = (uri, type) -> {
                if (type == ExternalResourceType.XML_SVG) {
                    svgChecks.add(uri);
                    return !uri.startsWith(svgHost.url("/"));
                }
                return true;
            };

            String html = "<html><head>" + PAGE + "</head><body>" +
                "<div style='width: 50px; height: 50px; background-image: url(" + redirector.url("/image.png") + ")'></div>" +
                "</body></html>";

            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withHtmlContent(html, null);
            builder.useSVGDrawer(new BatikSVGDrawer());
            builder.useExternalResourceAccessControl(noSvgFromSvgHost, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI);
            builder.useExternalResourceAccessControl(noSvgFromSvgHost, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            builder.toStream(os);
            builder.run();

            assertTrue("the final URI was checked as SVG", svgChecks.contains(svgHost.url("/image.png")));
            assertFalse("the SVG is not drawn", isInked(os.toByteArray()));
        }
    }

    /**
     * The Java2D font cache keyed fonts of documents on their URI, so a later render
     * used a cached font without checking where its redirect led, or its size limit.
     */
    @Test(timeout = 30_000)
    public void testCachedFontRedirectIsChecked() throws IOException {
        byte[] karla;
        try (InputStream in = ResourceLimitsLoadingTest.class.getResourceAsStream("/visualtest/html/fonts/Karla-Bold.ttf")) {
            karla = OpenUtilForTest.readAll(in);
        }
        try (TestServer server = new TestServer((path, out) -> {
            if (path.equals("/font.ttf")) {
                out.write(("HTTP/1.0 200 OK\r\nContent-Length: " + karla.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                out.write(karla);
            } else {
                redirect(out, "/font.ttf");
            }
        })) {
            String html = "<html><head><style>@page { size: 100px 100px; margin: 0 }" +
                " @font-face { font-family: redirected; src: url('" + server.url("/redirect") + "') }" +
                " body { font-family: redirected }</style></head><body>x</body></html>";

            java2d(html, (uri, type) -> true);

            List<String> seen = Collections.synchronizedList(new ArrayList<>());
            java2d(html, (uri, type) -> {
                seen.add(uri);
                return !uri.endsWith("/font.ttf");
            });

            synchronized (seen) {
                assertTrue("the redirect target was checked: " + seen, seen.stream().anyMatch(uri -> uri.endsWith("/font.ttf")));
            }
            assertEquals("the refused target was not fetched again", 1, server.count("/font.ttf"));
        }
    }

    /**
     * A font of a document read from its URI itself is cached under that URI for later
     * renders, but only used by a render whose size limit it fits.
     */
    @Test(timeout = 30_000)
    public void testCachedFontRespectsSizeLimit() throws IOException {
        byte[] karla;
        try (InputStream in = ResourceLimitsLoadingTest.class.getResourceAsStream("/visualtest/html/fonts/Karla-Bold.ttf")) {
            karla = OpenUtilForTest.readAll(in);
        }
        try (TestServer server = new TestServer((path, out) -> {
            out.write(("HTTP/1.0 200 OK\r\nContent-Length: " + karla.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(karla);
        })) {
            String html = "<html><head><style>@page { size: 100px 100px; margin: 0 }" +
                " @font-face { font-family: sized; src: url('" + server.url("/sized.ttf") + "') }" +
                " body { font-family: sized }</style></head><body>x</body></html>";

            java2d(html, (uri, type) -> true);
            java2d(html, (uri, type) -> true);
            assertEquals("the font was cached", 1, server.count("/sized.ttf"));

            Java2DRendererBuilder builder = new Java2DRendererBuilder();
            builder.withHtmlContent(html, null);
            builder.useRenderLimits(RenderLimits.DEFAULT.withMaxResourceSize(karla.length - 1));
            builder.toPageProcessor(new BufferedImagePageProcessor(BufferedImage.TYPE_INT_RGB, 1.0)).runFirstPage();
            assertEquals("a render with a smaller limit fetched it itself", 2, server.count("/sized.ttf"));
        }
    }

    /**
     * A renderer whose construction failed, such as for a document past the depth
     * limit, left its shared context, and so its limits, registered with the thread.
     */
    @Test(timeout = 20_000)
    public void testFailedRendererLeavesNoThreadState() throws Exception {
        RenderLimits lower = RenderLimits.DEFAULT.withMaxDocumentDepth(100).withMaxImagePixels(77);
        try {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withW3cDocument(nestedTables(66), null);
            builder.useRenderLimits(lower);
            builder.toStream(new ByteArrayOutputStream());
            builder.run();
            fail("expected the depth limit to refuse the document");
        } catch (LimitExceededException expected) {
            // 200 is past 100.
        }
        assertEquals(RenderLimits.DEFAULT.getMaxImagePixels(), ThreadCtx.limits().getMaxImagePixels());

        try {
            Java2DRendererBuilder builder = new Java2DRendererBuilder();
            builder.withW3cDocument(nestedTables(66), null);
            builder.useRenderLimits(lower);
            builder.toPageProcessor(new BufferedImagePageProcessor(BufferedImage.TYPE_INT_RGB, 1.0)).runFirstPage();
            fail("expected the depth limit to refuse the document in Java2D");
        } catch (LimitExceededException expected) {
            // As above.
        }
        assertEquals(RenderLimits.DEFAULT.getMaxImagePixels(), ThreadCtx.limits().getMaxImagePixels());
    }

    /**
     * In Java2D, a side of 0 kept the image's own side when scaled, while the pixel
     * limit was checked with the 0, so any image could be stretched past the limit
     * along the other side.
     */
    @Test(timeout = 20_000)
    public void testZeroSideImageInJava2D() {
        long limit = 1_000_000;
        SharedContext context = new SharedContext();
        context.setRenderLimits(RenderLimits.DEFAULT.withMaxImagePixels(limit));
        context.registerWithThread();
        try {
            BufferedImage image = new BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB);

            BufferedImage scaled = ImageUtil.getScaledInstance(image, 0, 20_000);
            assertTrue("not scaled past the limit: " + scaled.getWidth() + " x " + scaled.getHeight(),
                (long) scaled.getWidth() * scaled.getHeight() <= limit);

            ImageReplacedElement element = new ImageReplacedElement(image, 0, 20_000);
            Image drawn = element.getImage();
            assertTrue("not scaled past the limit: " + drawn.getWidth(null) + " x " + drawn.getHeight(null),
                (long) drawn.getWidth(null) * drawn.getHeight(null) <= limit);
            assertEquals("takes the size it would have", 100, element.getIntrinsicWidth());
            assertEquals("takes the size it would have", 20_000, element.getIntrinsicHeight());

            AWTFSImage fsImage = (AWTFSImage) AWTFSImage.createImage(image);
            fsImage.scale(0, 20_000);
            assertTrue("not scaled past the limit: " + fsImage.getImage().getWidth() + " x " + fsImage.getImage().getHeight(),
                (long) fsImage.getImage().getWidth() * fsImage.getImage().getHeight() <= limit);
            assertEquals(20_000, fsImage.getHeight());
        } finally {
            ThreadCtx.cleanup();
        }
    }

    private static void redirect(OutputStream out, String location) throws IOException {
        out.write(("HTTP/1.0 302 Found\r\nLocation: " + location + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
    }

    /** Reads a stream to its end. */
    private static final class OpenUtilForTest {
        static byte[] readAll(InputStream in) throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        }
    }

    /**
     * A GIF whose header declares the given size, with one tiny frame of data. The
     * variant makes otherwise equal images distinct.
     */
    private static String hugeGif(int width, int height, int variant) {
        ByteArrayOutputStream gif = new ByteArrayOutputStream();
        gif.write('G'); gif.write('I'); gif.write('F'); gif.write('8'); gif.write('9'); gif.write('a');
        short16(gif, width);
        short16(gif, height);
        gif.write(0x80); // A global color table of two colors.
        gif.write(variant);
        gif.write(0);
        gif.write(0); gif.write(0); gif.write(0);
        gif.write(255); gif.write(255); gif.write(255);
        gif.write(0x2c); // The image descriptor.
        short16(gif, 0);
        short16(gif, 0);
        short16(gif, width);
        short16(gif, height);
        gif.write(0);
        gif.write(2); // LZW minimum code size, then a clear and an end code.
        gif.write(1); gif.write(0x2c); gif.write(0);
        gif.write(0x3b);
        return "data:image/gif;base64," + Base64.getEncoder().encodeToString(gif.toByteArray());
    }

    private static void short16(ByteArrayOutputStream out, int value) {
        out.write(value & 0xff);
        out.write((value >> 8) & 0xff);
    }

    private static Document nestedTables(int depth) throws Exception {
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        Element html = doc.createElement("html");
        doc.appendChild(html);
        Element parent = doc.createElement("body");
        html.appendChild(parent);
        for (int i = 0; i < depth; i++) {
            Element table = doc.createElement("table");
            Element tr = doc.createElement("tr");
            Element td = doc.createElement("td");
            parent.appendChild(table);
            table.appendChild(tr);
            tr.appendChild(td);
            parent = td;
        }
        parent.appendChild(doc.createTextNode("x"));
        return doc;
    }

    private static void png(OutputStream out) throws IOException {
        out.write(("HTTP/1.0 200 OK\r\nContent-Type: image/png\r\nContent-Length: " + PNG_BYTES.length + "\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII));
        out.write(PNG_BYTES);
    }

    private static void java2d(String html, BiPredicate<String, ExternalResourceType> access) throws IOException {
        Java2DRendererBuilder builder = new Java2DRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.useExternalResourceAccessControl(access, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI);
        builder.useExternalResourceAccessControl(access, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
        builder.toPageProcessor(new BufferedImagePageProcessor(BufferedImage.TYPE_INT_RGB, 1.0)).runFirstPage();
    }

    /** Whether the middle of the first 100px square of the first page is not white. */
    private static boolean isInked(byte[] pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, 96);
            return (image.getRGB(25, 25) & 0xffffff) != 0xffffff;
        }
    }

    private static byte[] pdf(String html, RenderLimits limits) throws IOException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        if (limits != null) {
            builder.useRenderLimits(limits);
        }
        builder.toStream(os);
        builder.run();
        return os.toByteArray();
    }

    /** Counts the data: URIs it decodes. */
    private static class CountingDataUriFactory extends NaiveUserAgent.DataUriFactory {
        int opened;

        @Override
        public FSStream getUrl(String url) {
            opened++;
            return super.getUrl(url);
        }
    }

    private interface Handler {
        void handle(String path, OutputStream out) throws Exception;
    }

    /** A local HTTP server: one thread per connection, the handler writes the response. */
    private static class TestServer implements AutoCloseable {
        final ServerSocket socket;
        final List<String> requests = Collections.synchronizedList(new ArrayList<>());
        final List<Socket> accepted = Collections.synchronizedList(new ArrayList<>());

        TestServer(Handler handler) throws IOException {
            socket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            Thread acceptor = new Thread(() -> {
                try {
                    while (true) {
                        Socket s = socket.accept();
                        accepted.add(s);
                        Thread worker = new Thread(() -> serve(s, handler));
                        worker.setDaemon(true);
                        worker.start();
                    }
                } catch (IOException closed) {
                    // The test is over.
                }
            });
            acceptor.setDaemon(true);
            acceptor.start();
        }

        private void serve(Socket s, Handler handler) {
            try (Socket closing = s) {
                InputStream in = s.getInputStream();
                String first = readLine(in);
                // Read the headers too, so that closing does not reset the connection.
                while (!readLine(in).isEmpty()) {
                    // Skip.
                }
                String[] parts = first.split(" ");
                String path = parts.length > 1 ? parts[1] : "";
                requests.add(path);
                OutputStream out = s.getOutputStream();
                handler.handle(path, out);
                out.flush();
            } catch (Exception e) {
                // The client went away.
            }
        }

        private static String readLine(InputStream in) throws IOException {
            StringBuilder line = new StringBuilder();
            int c;
            while ((c = in.read()) != -1 && c != '\n') {
                line.append((char) c);
            }
            return line.toString().trim();
        }

        String url(String path) {
            return "http://127.0.0.1:" + socket.getLocalPort() + path;
        }

        int count(String path) {
            synchronized (requests) {
                int n = 0;
                for (String request : requests) {
                    if (request.equals(path)) {
                        n++;
                    }
                }
                return n;
            }
        }

        @Override
        public void close() throws IOException {
            socket.close();
            synchronized (accepted) {
                for (Socket s : accepted) {
                    s.close();
                }
            }
        }
    }
}
