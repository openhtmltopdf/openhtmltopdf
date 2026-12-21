package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.reflect.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.extend.FSStream;
import com.openhtmltopdf.extend.FSStreamFactory;
import com.openhtmltopdf.extend.UserAgentCallback;
import com.openhtmltopdf.java2d.api.BufferedImagePageProcessor;
import com.openhtmltopdf.java2d.api.Java2DRendererBuilder;
import com.openhtmltopdf.latexsupport.LaTeXDOMMutator;
import com.openhtmltopdf.objects.StandardObjectDrawerFactory;
import com.openhtmltopdf.objects.zxing.ZXingObjectDrawer;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceControlPriority;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceType;
import com.openhtmltopdf.outputdevice.helper.RenderLimits;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.svgsupport.BatikSVGDrawer;
import com.openhtmltopdf.svgsupport.BatikSVGDrawer.SvgScriptMode;
import com.openhtmltopdf.svgsupport.SVGImageExtension;
import com.openhtmltopdf.swing.NaiveUserAgent;
import com.openhtmltopdf.testlistener.PrintingRunner;

/**
 * Small documents that made the SVG, LaTeX and object plugins run without end, exhaust
 * the heap or load resources past the access control. Each test has a timeout: before
 * the fix it hung, failed with OutOfMemoryError or StackOverflowError, or the server
 * was reached although every resource was denied.
 */
@RunWith(PrintingRunner.class)
public class ResourceLimitsPluginsTest {
    /** An 8x8 red PNG. */
    private static final byte[] RED_PNG = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEklEQVR4nGP4z8CAFWEXHbQSACj/P8Fu7N9hAAAAAElFTkSuQmCC");

    /** A 1x1 red GIF. */
    private static final byte[] RED_GIF = Base64.getDecoder().decode("R0lGODlhAQABAIAAAP8AAAAAACH5BAAAAAAALAAAAAABAAEAAAICRAEAOw==");

    private static final String SVG_START =
        "<svg xmlns='http://www.w3.org/2000/svg' xmlns:xlink='http://www.w3.org/1999/xlink' width='100' height='100'>";

    /**
     * With http allowed in the SVG drawer, Batik fetched images, imported and font-face
     * stylesheets, stylesheet processing instructions, feImage and color profiles itself,
     * without asking the access control. The server was reached although everything was
     * denied.
     */
    @Test(timeout = 30_000)
    public void testSvgExternalResourcesAskTheAccessControl() throws IOException {
        try (LocalServer server = new LocalServer()) {
            String base = "http://127.0.0.1:" + server.port() + "/";
            AtomicInteger asked = new AtomicInteger();

            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withHtmlContent(externalSvg(base), null);
            builder.useSVGDrawer(new BatikSVGDrawer(SvgScriptMode.SECURE, Collections.singleton("http")));
            denyAll(builder, asked);
            builder.toStream(new ByteArrayOutputStream());
            builder.run();

            assertTrue("the access control was asked", asked.get() > 0);
            assertEquals("no connection was made", 0, server.connections());
        }
    }

    /**
     * The Java2D renderer never gave the SVG drawer its user agent, so external SVG
     * resources could not go through the access control there.
     */
    @Test(timeout = 30_000)
    public void testJava2DSvgExternalResourcesAskTheAccessControl() throws IOException {
        try (LocalServer server = new LocalServer()) {
            String base = "http://127.0.0.1:" + server.port() + "/";
            AtomicInteger asked = new AtomicInteger();

            Java2DRendererBuilder builder = new Java2DRendererBuilder();
            builder.withHtmlContent(externalSvg(base), null);
            builder.useSVGDrawer(new BatikSVGDrawer(SvgScriptMode.SECURE, Collections.singleton("http")));
            denyAll(builder, asked);
            builder.toPageProcessor(new BufferedImagePageProcessor(BufferedImage.TYPE_INT_RGB, 1.0));
            builder.runFirstPage();

            assertTrue("the access control was asked", asked.get() > 0);
            assertEquals("no connection was made", 0, server.connections());
        }
    }

    /**
     * A relative reference looks like a file: URL to Batik, so it passed a drawer that
     * allows only file:, and was then resolved against the http base of the document
     * and fetched from there.
     */
    @Test(timeout = 30_000)
    public void testSvgProtocolIsCheckedAfterResolving() throws IOException {
        try (LocalServer server = new LocalServer()) {
            String html = "<html><body>" + SVG_START +
                "<image xlink:href='a.png' width='10' height='10'/>" +
                "<use xlink:href='b.svg#r'/></svg></body></html>";

            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withHtmlContent(html, "http://127.0.0.1:" + server.port() + "/");
            builder.useSVGDrawer(new BatikSVGDrawer(SvgScriptMode.SECURE, Collections.singleton("file")));
            builder.toStream(new ByteArrayOutputStream());
            builder.run();

            assertEquals("no connection was made", 0, server.connections());
        }
    }

    /**
     * Batik read external SVG resources without a read timeout, so a server that never
     * answers held the render for good. They now use the stream factory and its
     * timeouts.
     */
    @Test(timeout = 30_000)
    public void testSvgExternalResourcesUseTheStreamTimeouts() throws IOException {
        try (LocalServer server = new LocalServer()) {
            String base = "http://127.0.0.1:" + server.port() + "/";
            String html = "<html><body>" + SVG_START +
                "<style type='text/css'>@import url(" + base + "a.css);</style>" +
                "<image xlink:href='" + base + "a.png' width='10' height='10'/></svg></body></html>";

            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withHtmlContent(html, null);
            builder.useSVGDrawer(new BatikSVGDrawer(SvgScriptMode.SECURE, Collections.singleton("http")));
            builder.useHttpStreamImplementation(new NaiveUserAgent.DefaultHttpStreamFactory(500, 500));
            builder.toStream(new ByteArrayOutputStream());
            builder.run();
        }
    }

    /**
     * External SVG resources are read through the user agent and its stream factories:
     * Batik could not open a scheme only the renderer knows, so the images and the
     * imported stylesheet were missing. A GIF, which Batik decodes only from a URL, is
     * drawn too.
     */
    @Test(timeout = 30_000)
    public void testSvgExternalResourcesUseTheStreamFactory() throws IOException {
        String html =
            "<html><head><style>@page { size: 100px 100px; margin: 0 } body { margin: 0 } svg { display: block }</style></head><body>" +
            SVG_START +
            "<style type='text/css'>@import url(mem:a.css);</style>" +
            "<image xlink:href='mem:a.png' x='0' y='0' width='50' height='50'/>" +
            "<image xlink:href='mem:b.gif' x='50' y='0' width='50' height='50' preserveAspectRatio='none'/>" +
            "<rect class='r' x='50' y='50' width='50' height='50'/></svg></body></html>";

        FSStreamFactory memory = url -> new BytesStream(
            url.endsWith(".png") ? RED_PNG :
            url.endsWith(".gif") ? RED_GIF : ".r { fill: #00ff00 }".getBytes(StandardCharsets.UTF_8));

        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.useSVGDrawer(new BatikSVGDrawer(SvgScriptMode.SECURE, Collections.singleton("mem")));
        builder.useProtocolsStreamImplementation(memory, "mem");
        builder.toStream(os);
        builder.run();

        try (PDDocument doc = Loader.loadPDF(os.toByteArray())) {
            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, 96);
            assertEquals("the image is drawn", 0xff0000, image.getRGB(20, 20) & 0xffffff);
            assertEquals("the GIF is drawn", 0xff0000, image.getRGB(75, 20) & 0xffffff);
            assertEquals("the imported stylesheet applies", 0x00ff00, image.getRGB(75, 75) & 0xffffff);
        }
    }

    /**
     * A denied external use reference failed the whole render with a
     * NullPointerException. Now the SVG is reported as not drawn and the rest of the
     * document renders.
     */
    @Test(timeout = 30_000)
    public void testDeniedSvgUseReference() throws IOException {
        String html =
            "<html><head><style>@page { size: 100px 200px; margin: 0 } body { margin: 0 } svg { display: block }" +
            " div { width: 50px; height: 50px; background: #00ff00 }</style></head><body>" +
            SVG_START + "<use xlink:href='http://127.0.0.1:1/a.svg#r'/></svg><div></div></body></html>";

        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.useSVGDrawer(new BatikSVGDrawer(SvgScriptMode.SECURE, Collections.singleton("http")));
        denyAll(builder, new AtomicInteger());
        builder.toStream(os);
        builder.run();

        try (PDDocument doc = Loader.loadPDF(os.toByteArray())) {
            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, 96);
            assertEquals("the rest of the document is drawn", 0x00ff00, image.getRGB(25, 125) & 0xffffff);
        }
    }

    /**
     * Each group uses the one before twice, so Batik built 2^24 nodes from a short SVG.
     */
    @Test(timeout = 30_000)
    public void testSvgUseDoublingChain() throws IOException {
        StringBuilder svg = new StringBuilder(SVG_START).append("<defs><rect id='g0' width='5' height='5'/>");
        for (int i = 1; i <= 24; i++) {
            svg.append("<g id='g").append(i).append("'><use xlink:href='#g").append(i - 1)
               .append("'/><use xlink:href='#g").append(i - 1).append("'/></g>");
        }
        svg.append("</defs><use xlink:href='#g24'/></svg>");

        try (PDDocument doc = Loader.loadPDF(svgPdf(svg.toString()))) {
            assertEquals(1, doc.getNumberOfPages());
        }
    }

    /**
     * A dash pattern far shorter than a pixel along a long path made Batik create one
     * segment per dash, millions of them. Such a stroke is now drawn solid.
     */
    @Test(timeout = 30_000)
    public void testSvgTinyDashPattern() throws IOException {
        String svg = SVG_START +
            "<path d='M0 20 L100000 20' stroke='black' stroke-width='4' stroke-dasharray='0.001'/>" +
            "<path d='M0 60 L100000 60' stroke='black' stroke-width='4' style='stroke-dasharray: 0.001 0.001'/></svg>";

        try (PDDocument doc = Loader.loadPDF(svgPdf(svg))) {
            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, 96);
            assertEquals("the stroke is drawn", 0, image.getRGB(50, 20) & 0xffffff);
            assertEquals("the stroke is drawn", 0, image.getRGB(50, 60) & 0xffffff);
        }
    }

    /**
     * The same for the outline of text in a huge font size.
     */
    @Test(timeout = 30_000)
    public void testSvgTinyDashPatternOnText() throws IOException {
        String svg = SVG_START +
            "<text x='0' y='80' font-size='3000' stroke='black' stroke-dasharray='0.0001'>WWWWWWWWWW</text></svg>";

        try (PDDocument doc = Loader.loadPDF(svgPdf(svg))) {
            assertEquals(1, doc.getNumberOfPages());
        }
    }

    /**
     * Batik loads the images of an SVG 1.2 multiImage while painting, after the
     * resource loader of the SVG had been put away, so a stylesheet such an image
     * imports was fetched directly, without the access control.
     */
    @Test(timeout = 30_000)
    public void testSvgResourcesLoadedWhilePainting() throws IOException {
        try (LocalServer server = new LocalServer()) {
            String base = "http://127.0.0.1:" + server.port() + "/";
            String inner = "<svg xmlns='http://www.w3.org/2000/svg' width='10' height='10'>" +
                "<style type='text/css'>@import url(" + base + "a.css);</style><rect width='10' height='10'/></svg>";
            String multi = "<svg xmlns='http://www.w3.org/2000/svg' xmlns:xlink='http://www.w3.org/1999/xlink' version='1.2' width='100' height='100'>" +
                "<multiImage x='0' y='0' width='50' height='50'><subImageRef xlink:href='" + svgData(inner) + "'/></multiImage></svg>";
            String html = "<html><body>" + SVG_START +
                "<image x='0' y='0' width='100' height='100' xlink:href='" + svgData(multi) + "'/></svg></body></html>";

            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withHtmlContent(html, null);
            builder.useSVGDrawer(new BatikSVGDrawer(SvgScriptMode.SECURE, new HashSet<>(Arrays.asList("http", "data"))));
            builder.useExternalResourceAccessControl((uri, type) -> uri.startsWith("data:"), ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
            builder.toStream(new ByteArrayOutputStream());
            builder.run();

            assertEquals("no connection was made", 0, server.connections());
        }
    }

    /**
     * Raster images in an SVG were decoded whatever their size; now the image pixel
     * limit of the render applies to them, loaded or inline.
     */
    @Test(timeout = 30_000)
    public void testSvgRasterImagePixelLimit() throws IOException {
        String svg = SVG_START +
            "<image xlink:href='mem:a.png' x='0' y='0' width='50' height='50'/>" +
            "<image xlink:href='data:image/png;base64," + Base64.getEncoder().encodeToString(RED_PNG) + "' x='50' y='0' width='50' height='50'/></svg>";
        FSStreamFactory memory = url -> new BytesStream(RED_PNG);

        // 8x8 pixels.
        BufferedImage allowed = svgImage(svg, memory, RenderLimits.DEFAULT.withMaxImagePixels(64), null);
        assertEquals("the image is drawn", 0xff0000, allowed.getRGB(20, 20) & 0xffffff);
        assertEquals("the image is drawn", 0xff0000, allowed.getRGB(75, 20) & 0xffffff);

        BufferedImage refused = svgImage(svg, memory, RenderLimits.DEFAULT.withMaxImagePixels(63), null);
        assertTrue("the image is not drawn", (refused.getRGB(20, 20) & 0xffffff) != 0xff0000);
        assertTrue("the image is not drawn", (refused.getRGB(75, 20) & 0xffffff) != 0xff0000);
    }

    /**
     * Compressed SVG images were inflated without limit; now no further than the
     * resource size limit.
     */
    @Test(timeout = 30_000)
    public void testSvgCompressedResourcesInflationLimit() throws IOException {
        StringBuilder padding = new StringBuilder();
        for (int i = 0; i < 200_000; i++) {
            padding.append(' ');
        }
        byte[] image = gzip("<svg xmlns='http://www.w3.org/2000/svg' width='10' height='10' viewBox='0 0 10 10'><!--" + padding +
            "--><rect width='10' height='10' fill='#00ff00'/></svg>");
        String svg = SVG_START + "<image xlink:href='mem:a.svgz' x='0' y='0' width='50' height='50'/></svg>";
        FSStreamFactory memory = url -> new BytesStream(image);

        BufferedImage inflated = svgImage(svg, memory, RenderLimits.DEFAULT, null);
        assertEquals("the image is drawn", 0x00ff00, inflated.getRGB(20, 20) & 0xffffff);

        BufferedImage refused = svgImage(svg, memory, RenderLimits.DEFAULT.withMaxResourceSize(100_000), null);
        assertTrue("the image is not drawn", (refused.getRGB(20, 20) & 0xffffff) != 0x00ff00);
    }

    /**
     * An image that turned out to be an SVG was built although the access control was
     * only asked for a raster image.
     */
    @Test(timeout = 30_000)
    public void testSvgImageThatIsAnSvgIsCheckedAsOne() throws IOException {
        String svg = SVG_START + "<image xlink:href='mem:a.png' x='0' y='0' width='50' height='50'/></svg>";
        byte[] inner = "<svg xmlns='http://www.w3.org/2000/svg' width='10' height='10' viewBox='0 0 10 10'><rect width='10' height='10' fill='#00ff00'/></svg>"
            .getBytes(StandardCharsets.UTF_8);
        FSStreamFactory memory = url -> new BytesStream(inner);

        BufferedImage allowed = svgImage(svg, memory, RenderLimits.DEFAULT, null);
        assertEquals("the image is drawn", 0x00ff00, allowed.getRGB(20, 20) & 0xffffff);

        BufferedImage refused = svgImage(svg, memory, RenderLimits.DEFAULT,
            type -> type != ExternalResourceType.SVG_BINARY && type != ExternalResourceType.XML_SVG);
        assertTrue("the image is not drawn", (refused.getRGB(20, 20) & 0xffffff) != 0x00ff00);
    }

    /**
     * The <use> copy count missed references by xml:id, counted a later element with
     * a repeated id where Batik takes the first, and did not follow references into
     * other documents. Each made Batik build millions of copies.
     */
    @Test(timeout = 30_000)
    public void testSvgUseCopiesByXmlIdDecoyAndOtherDocuments() throws IOException {
        StringBuilder xmlId = new StringBuilder(SVG_START).append("<defs><rect xml:id='g0' width='5' height='5'/>");
        StringBuilder decoy = new StringBuilder(SVG_START).append("<defs><rect id='g0' width='5' height='5'/>");
        for (int i = 1; i <= 24; i++) {
            xmlId.append("<g xml:id='g").append(i).append("'><use xlink:href='#g").append(i - 1)
                 .append("'/><use xlink:href='#g").append(i - 1).append("'/></g>");
            decoy.append("<g id='g").append(i).append("'><use xlink:href='#g").append(i - 1)
                 .append("'/><use xlink:href='#g").append(i - 1).append("'/></g>");
        }
        xmlId.append("</defs><use xlink:href='#g24'/></svg>");
        for (int i = 1; i <= 24; i++) {
            decoy.append("<g id='g").append(i).append("'/>");
        }
        decoy.append("</defs><use xlink:href='#g24'/></svg>");

        try (PDDocument doc = Loader.loadPDF(svgPdf(xmlId.toString()))) {
            assertEquals(1, doc.getNumberOfPages());
        }
        try (PDDocument doc = Loader.loadPDF(svgPdf(decoy.toString()))) {
            assertEquals(1, doc.getNumberOfPages());
        }

        // Each document uses the one before twice.
        FSStreamFactory documents = url -> {
            int n = Integer.parseInt(url.replaceAll(".*d(\\d+)\\.svg.*", "$1"));
            String body = n == 0 ? "<rect id='g' width='5' height='5'/>" :
                "<g id='g'><use xlink:href='mem:d" + (n - 1) + ".svg#g'/><use xlink:href='mem:d" + (n - 1) + ".svg#g'/></g>";
            return new BytesStream((SVG_START + body + "</svg>").getBytes(StandardCharsets.UTF_8));
        };
        svgImage(SVG_START + "<use xlink:href='mem:d24.svg#g'/></svg>", documents, RenderLimits.DEFAULT, null);
    }

    /**
     * Dashes were counted as one per pattern round, however many entries the pattern
     * has, and not at all inside patterns that fill text or in images of filters.
     */
    @Test(timeout = 30_000)
    public void testSvgDashesInLongPatternsAndPaintServers() throws IOException {
        StringBuilder dashes = new StringBuilder();
        // 2,000 entries of 0.001: 50,000 rounds but 50 million dashes.
        for (int i = 0; i < 2000; i++) {
            dashes.append("0.001 ");
        }
        String svg = SVG_START +
            "<defs><pattern id='p' width='100' height='100' patternUnits='userSpaceOnUse'>" +
            "<path d='M0 50 L100000 50' stroke='black' stroke-width='100' stroke-dasharray='0.0001'/></pattern>" +
            "<path id='q' d='M0 50 L100000 50' stroke='black' stroke-width='4' stroke-dasharray='0.0001'/>" +
            "<filter id='f' x='0' y='0' width='1' height='1'><feImage xlink:href='#q'/></filter></defs>" +
            "<path d='M0 20 L100000 20' stroke='black' stroke-width='4' stroke-dasharray='" + dashes + "'/>" +
            "<text x='0' y='80' font-size='40' fill='url(#p)'>W</text>" +
            "<rect x='0' y='90' width='100' height='10' filter='url(#f)'/></svg>";

        try (PDDocument doc = Loader.loadPDF(svgPdf(svg))) {
            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, 96);
            assertEquals("the stroke is drawn", 0, image.getRGB(50, 20) & 0xffffff);
        }
    }

    /**
     * file://host/path lost its scheme and was resolved against the base URL as a
     * network path.
     */
    @Test
    public void testSvgFileUriWithHostStaysFile() {
        UserAgentCallback uac = (UserAgentCallback) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] { UserAgentCallback.class }, (proxy, method, args) ->
                "resolveURI".equals(method.getName()) && args.length == 1
                    ? new NaiveUserAgent.DefaultUriResolver().resolveURI("http://example.com/doc/", (String) args[0])
                    : null);

        assertEquals("file://host/a.svg", SVGImageExtension.resolveUri("file://host/a.svg", uac));
        assertEquals("http://example.com/doc/a.svg", SVGImageExtension.resolveUri("file:a.svg", uac));
    }

    /**
     * An SVG 1.2 element in an inline SVG threw out of the render.
     */
    @Test(timeout = 30_000)
    public void testSvg12ElementDoesNotStopTheRender() throws IOException {
        try (PDDocument doc = Loader.loadPDF(svgPdf(SVG_START + "<multiImage width='10' height='10'/></svg>"))) {
            assertEquals(1, doc.getNumberOfPages());
        }
    }

    private static String svgData(String svg) {
        return "data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(svg.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] gzip(String text) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(bytes)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }

    /**
     * Renders an SVG with resources from the mem: protocol, under the given limits and
     * with an access control allowing the resource types the filter accepts.
     */
    private static BufferedImage svgImage(String svg, FSStreamFactory memory, RenderLimits limits,
            java.util.function.Predicate<ExternalResourceType> allowed) throws IOException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent("<html><head><style>@page { size: 100px 100px; margin: 0 } body { margin: 0 } svg { display: block }</style></head>" +
            "<body>" + svg + "</body></html>", null);
        builder.useSVGDrawer(new BatikSVGDrawer(SvgScriptMode.SECURE, new HashSet<>(Arrays.asList("mem", "data"))));
        builder.useProtocolsStreamImplementation(memory, "mem");
        builder.useRenderLimits(limits);
        if (allowed != null) {
            builder.useExternalResourceAccessControl((uri, type) -> allowed.test(type), ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
        }
        builder.toStream(os);
        builder.run();
        try (PDDocument doc = Loader.loadPDF(os.toByteArray())) {
            return new PDFRenderer(doc).renderImageWithDPI(0, 96);
        }
    }

    /**
     * A macro that expands to itself twice never stopped expanding.
     */
    @Test(timeout = 30_000)
    public void testLatexRecursiveMacro() throws IOException {
        assertLatexRenders("\\newcommand{\\x}{\\x\\x} $\\x$");
    }

    /**
     * Seven macros, each ten copies of the one before, expanded to 10^7 tokens.
     */
    @Test(timeout = 30_000)
    public void testLatexMacroExpansion() throws IOException {
        StringBuilder latex = new StringBuilder("\\newcommand{\\a}{xx}");
        String previous = "a";
        for (String name : new String[] { "b", "c", "d", "e", "f", "g", "h" }) {
            latex.append("\\newcommand{\\").append(name).append("}{");
            for (int i = 0; i < 10; i++) {
                latex.append('\\').append(previous);
            }
            latex.append('}');
            previous = name;
        }
        latex.append("$\\h$");
        assertLatexRenders(latex.toString());
    }

    /**
     * Thousands of nested square roots overflowed the stack of the LaTeX parser.
     */
    @Test(timeout = 30_000)
    public void testLatexDeepNesting() throws IOException {
        StringBuilder latex = new StringBuilder("$");
        for (int i = 0; i < 5000; i++) {
            latex.append("\\sqrt{");
        }
        latex.append('x');
        for (int i = 0; i < 5000; i++) {
            latex.append('}');
        }
        latex.append('$');
        assertLatexRenders(latex.toString());
    }

    /**
     * The check before SnuggleTeX missed commands it defines and expands: starred
     * names, names with spaces in the braces and names pasted together from a
     * definition and its argument.
     */
    @Test(timeout = 30_000)
    public void testLatexMacroNamesAsSnuggleTeXReadsThem() throws IOException {
        assertLatexRenders("\\newcommand{\\x*}{\\x*\\x*} $\\x*$");
        assertLatexRenders("\\newcommand{ \\x }{\\x\\x} $\\x$");
        assertLatexRenders("\\newcommand{\\m}[1]{\\new#1{\\x}{\\x\\x}} \\m{command} $\\x$");
    }

    /**
     * Arguments of built-in commands without braces, and a \right in each group that
     * cancelled the count of the group, nested without limit and overflowed the stack.
     */
    @Test(timeout = 30_000)
    public void testLatexDeepNestingWithoutBraces() throws IOException {
        assertLatexRenders("$" + repeat("\\sqrt", 5000) + "x$");
        assertLatexRenders("$" + repeat("\\frac 12", 5000) + "x$");
        assertLatexRenders("$" + repeat("\\not", 5000) + "x$");
        assertLatexRenders("$" + repeat("\\sqrt{\\right.", 5000) + "x" + repeat("}", 5000) + "$");
    }

    private static String repeat(String s, int times) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < times; i++) {
            sb.append(s);
        }
        return sb.toString();
    }

    /**
     * A bar chart with 50,000 data items took minutes to draw.
     */
    @Test(timeout = 30_000)
    public void testBarChartWithManyItems() throws IOException {
        StringBuilder html = new StringBuilder("<html><body><object type='jfreechart/bar' style='width:400px;height:300px'>");
        for (int i = 0; i < 50_000; i++) {
            html.append("<data series='s").append(i).append("' category='c").append(i).append("' value='1'/>");
        }
        html.append("</object></body></html>");

        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html.toString(), null);
        builder.useObjectDrawerFactory(new StandardObjectDrawerFactory());
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        builder.toStream(os);
        builder.run();

        try (PDDocument doc = Loader.loadPDF(os.toByteArray())) {
            assertEquals(1, doc.getNumberOfPages());
        }
    }

    /**
     * The barcode image was allocated at the size of its box, 40,000px square.
     */
    @Test(timeout = 30_000)
    public void testHugeBarcode() throws IOException {
        String html = "<html><body>" +
            "<object type='zxing/qr' value='hi' style='width:40000px;height:40000px'></object>" +
            "</body></html>";

        StandardObjectDrawerFactory factory = new StandardObjectDrawerFactory();
        factory.registerDrawer("zxing/qr", new ZXingObjectDrawer());
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.useObjectDrawerFactory(factory);
        builder.toStream(new ByteArrayOutputStream());
        builder.run();
    }

    /**
     * A barcode box less than a pixel high, a long flat box or a huge quiet zone made ZXing
     * pad the matrix to an image of millions of pixels. Now the image stays within
     * 16 million pixels, and a box less than a pixel high gets no barcode.
     */
    @Test(timeout = 30_000)
    public void testBarcodePadding() throws IOException {
        assertEquals("no barcode in an empty box", 0, largestBarcodeImage(
            "<object type='zxing/qr' value='hi' style='display:block;width:400000px;height:0.5px'></object>"));
        long flat = largestBarcodeImage(
            "<object type='zxing/qr' value='hi' style='display:block;width:400000px;height:1px'></object>");
        assertTrue(String.valueOf(flat), flat > 0 && flat <= 4_000 * 21);
        long margin = largestBarcodeImage(
            "<object type='zxing/qr' value='hi' style='display:block;width:10px;height:10px'>" +
            "<encode-hint name='MARGIN' value='2100'/></object>");
        assertTrue(String.valueOf(margin), margin > 0 && margin <= 16_000_000);
    }

    /** The pixel count of the largest image in the PDF of a document with this body. */
    private static long largestBarcodeImage(String body) throws IOException {
        StandardObjectDrawerFactory factory = new StandardObjectDrawerFactory();
        factory.registerDrawer("zxing/qr", new ZXingObjectDrawer());
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent("<html><head><style>@page { size: 200px 200px; margin: 0 } body { margin: 0 }</style></head><body>" +
            body + "</body></html>", null);
        builder.useObjectDrawerFactory(factory);
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        builder.toStream(os);
        builder.run();

        try (PDDocument doc = Loader.loadPDF(os.toByteArray())) {
            long largest = 0;
            for (PDPage page : doc.getPages()) {
                largest = Math.max(largest, largestImage(page.getResources()));
            }
            return largest;
        }
    }

    private static long largestImage(PDResources resources) throws IOException {
        long largest = 0;
        if (resources == null) {
            return 0;
        }
        for (COSName name : resources.getXObjectNames()) {
            PDXObject xobject = resources.getXObject(name);
            if (xobject instanceof PDImageXObject) {
                PDImageXObject image = (PDImageXObject) xobject;
                largest = Math.max(largest, (long) image.getWidth() * image.getHeight());
            } else if (xobject instanceof PDFormXObject) {
                largest = Math.max(largest, largestImage(((PDFormXObject) xobject).getResources()));
            }
        }
        return largest;
    }

    private static void assertLatexRenders(String latex) throws IOException {
        String html =
            "<html><head><style>@page { size: 200px 200px; margin: 0 } body { margin: 0 }" +
            " div { width: 50px; height: 50px; background: #00ff00 }</style></head><body>" +
            "<div></div><latex>" + latex + "</latex></body></html>";

        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.addDOMMutator(LaTeXDOMMutator.INSTANCE);
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        builder.toStream(os);
        builder.run();

        try (PDDocument doc = Loader.loadPDF(os.toByteArray())) {
            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, 96);
            assertEquals("the document still renders", 0x00ff00, image.getRGB(20, 20) & 0xffffff);
        }
    }

    /** An SVG referring to the base URL in every way Batik loads an external resource. */
    private static String externalSvg(String base) {
        return "<html><body>" + SVG_START +
            "<?xml-stylesheet type='text/css' href='" + base + "pi.css'?>" +
            "<style type='text/css'>@import url(" + base + "import.css);" +
            " @font-face { font-family: sf; src: url(" + base + "font.ttf); } text { font-family: sf; }</style>" +
            "<defs><filter id='fi'><feImage xlink:href='" + base + "feimage.png'/></filter>" +
            "<color-profile name='p' xlink:href='" + base + "profile.icc'/></defs>" +
            "<image xlink:href='" + base + "image.png' width='10' height='10'/>" +
            "<image xlink:href='" + base + "image.svg' width='10' height='10'/>" +
            "<rect width='10' height='10' filter='url(#fi)' fill='rgb(1,2,3) icc-color(p, 0.1, 0.2, 0.3)'/>" +
            "<use xlink:href='" + base + "use.svg#r'/>" +
            "<text x='1' y='20'>abc</text></svg></body></html>";
    }

    private static void denyAll(com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder<?, ?> builder, AtomicInteger asked) {
        builder.useExternalResourceAccessControl((uri, type) -> {
            asked.incrementAndGet();
            return false;
        }, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI);
        builder.useExternalResourceAccessControl((uri, type) -> {
            asked.incrementAndGet();
            return false;
        }, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
    }

    private static byte[] svgPdf(String svg) throws IOException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent("<html><head><style>@page { size: 200px 200px; margin: 0 } body { margin: 0 } svg { display: block }</style></head>" +
            "<body>" + svg + "</body></html>", null);
        builder.useSVGDrawer(new BatikSVGDrawer());
        builder.toStream(os);
        builder.run();
        return os.toByteArray();
    }

    private static class BytesStream implements FSStream {
        private final byte[] bytes;

        BytesStream(byte[] bytes) {
            this.bytes = bytes;
        }

        @Override
        public InputStream getStream() {
            return new ByteArrayInputStream(bytes);
        }

        @Override
        public Reader getReader() {
            return new InputStreamReader(getStream(), StandardCharsets.UTF_8);
        }
    }

    /** Accepts connections on 127.0.0.1 and never answers. */
    private static class LocalServer implements AutoCloseable {
        private final ServerSocket server;
        private final List<Socket> accepted = new CopyOnWriteArrayList<>();

        LocalServer() throws IOException {
            server = new ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"));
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
        }

        int port() {
            return server.getLocalPort();
        }

        /** Connections made so far, after giving the acceptor a moment to catch up. */
        int connections() {
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return accepted.size();
        }

        @Override
        public void close() throws IOException {
            server.close();
            for (Socket socket : accepted) {
                socket.close();
            }
        }
    }
}
