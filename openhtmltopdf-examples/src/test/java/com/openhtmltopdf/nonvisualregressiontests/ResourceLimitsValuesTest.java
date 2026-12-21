package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.outputdevice.helper.RenderLimits;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder.PdfAConformance;
import com.openhtmltopdf.testlistener.PrintingRunner;
import com.openhtmltopdf.util.LimitExceededException;

/**
 * Small documents whose CSS values made a render run without end, exhaust the
 * heap or fail. Each test has a timeout: before the fix it hung, failed with
 * OutOfMemoryError or threw.
 */
@RunWith(PrintingRunner.class)
public class ResourceLimitsValuesTest {
    /**
     * tab-size sized an array of spaces from the CSS value, even for text
     * without a tab. Tabs still become tab-size spaces.
     */
    @Test(timeout = 20_000)
    public void testHugeTabSize() throws IOException {
        String html =
            "<html><head><style>@page { size: 300px 300px; margin: 0 }</style></head><body>" +
            "<pre style='tab-size: 2000000000'>notab</pre>" +
            "<pre style='tab-size: 2000000000'>a\tb</pre>" +
            "<pre style='tab-size: 4'>c\td</pre>" +
            "</body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            String text = new PDFTextStripper().getText(doc);
            assertTrue(text, text.contains("notab"));
            assertTrue(text, text.contains("c    d"));
        }
    }

    /**
     * Shadow pages of -fs-max-overflow-pages did not count against the page
     * limit, so a far right box made one page per page width until the heap was
     * gone. Base and shadow pages together are held to the limit now.
     */
    @Test(timeout = 60_000)
    public void testShadowPagesCountAgainstPageLimit() throws IOException {
        String huge =
            "<html><head><style>@page { size: 1px 100px; margin: 0; -fs-max-overflow-pages: 2000000000 } body { margin: 0 }" +
            " div { position: absolute; left: 100000000px; width: 1px; height: 1px; background: red }</style></head>" +
            "<body><div></div></body></html>";
        try {
            pdf(huge);
            fail("expected the page limit to stop the render");
        } catch (LimitExceededException expected) {
            // 100,000,000 shadow pages are past the default limit.
        }

        String wide =
            "<html><head><style>@page { size: 100px 100px; margin: 0; -fs-max-overflow-pages: 100 } body { margin: 0 }" +
            " div { width: 1000px; height: 150px; background: red }</style></head><body><div></div></body></html>";
        try (PDDocument doc = Loader.loadPDF(pdf(wide))) {
            // Two base pages with nine shadow pages each.
            assertEquals(20, doc.getNumberOfPages());
        }

        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(wide, null);
        builder.toStream(new ByteArrayOutputStream());
        builder.useRenderLimits(RenderLimits.DEFAULT.withMaxPageCount(15));
        try {
            builder.run();
            fail("expected the page limit to stop the render");
        } catch (LimitExceededException expected) {
            // 20 pages are past a limit of 15, though there are only two base pages.
        }
    }

    /**
     * Each box tested the shadow pages from the first one up to its own: a page per
     * page width for every box far to the side. A clipped box never made a page, so
     * the page limit did not stop it either.
     */
    @Test(timeout = 5_000)
    public void testClippedBoxesFarToTheSide() throws IOException {
        String html =
            "<html><head><style>@page { size: 100px 2000px; margin: 0; -fs-max-overflow-pages: 99999 } body { margin: 0 }" +
            " .far { margin-left: 9000000px; width: 1px; height: 1px }</style></head>" +
            "<body><div style='overflow: hidden; width: 100px'>" + repeat("<div class='far'></div>", 200) +
            "</div>x</body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertEquals(1, doc.getNumberOfPages());
            assertEquals("x", new PDFTextStripper().getText(doc).trim());
        }
    }

    /**
     * Each layer far to the side had all shadow pages before its own collected and
     * painted, layer by layer, though they share the same pages.
     */
    @Test(timeout = 5_000)
    public void testManyLayersFarToTheSide() throws IOException {
        String html =
            "<html><head><style>@page { size: 100px 5000px; margin: 0; -fs-max-overflow-pages: 99999 } body { margin: 0 }" +
            " .far { position: relative; margin-left: 2000000px; width: 1px; height: 1px }</style></head>" +
            "<body>" + repeat("<div class='far'></div>", 4000) + "</body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            // The base page and the 20,000 shadow pages up to the one with the layers.
            assertEquals(20_001, doc.getNumberOfPages());
        }
    }

    /**
     * Dotted and dashed decorations stepped by an int that overflowed for a huge
     * thickness, so the loop never ended; a wavy or dotted line across a huge box
     * drew millions of pieces, and a wavy one stopped advancing in float.
     */
    @Test(timeout = 30_000)
    public void testHugeTextDecorations() throws IOException {
        String html =
            "<html><head><style>@page { size: 300px 300px; margin: 0 } body { margin: 0 }" +
            " .wide { width: 100000000px; -fs-text-decoration-extent: block }</style></head><body>" +
            "<div style='text-decoration: underline dotted; text-decoration-thickness: 53687092px'>dotted</div>" +
            "<div style='text-decoration: underline dashed; text-decoration-thickness: 25000000px'>dashed</div>" +
            "<div class='wide' style='text-decoration: underline wavy'>wavy</div>" +
            "<div class='wide' style='text-decoration: underline dotted'>dotted</div>" +
            "<div class='wide' style='text-decoration: underline dashed'>dashed</div>" +
            "</body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertEquals(1, doc.getNumberOfPages());
        }
    }

    /**
     * A repeating gradient of one dot per period along a line longer than an int
     * overflowed the count of periods, so the limit on repeated stops let billions
     * of stops through.
     */
    @Test(timeout = 20_000)
    public void testRepeatingGradientWithTinyPeriod() throws IOException {
        String[] gradients = {
            "repeating-linear-gradient(45deg, red 1px, blue 1.05px)",
            "repeating-radial-gradient(circle, red 1px, blue 1.05px)"
        };
        for (String gradient : gradients) {
            String html =
                "<html><head><style>@page { size: 100000000px 100000000px; margin: 0 } body { margin: 0 }" +
                " div { width: 100000000px; height: 100000000px; background-image: " + gradient + " }" +
                "</style></head><body><div></div></body></html>";

            try (PDDocument doc = Loader.loadPDF(pdf(html))) {
                assertEquals(1, doc.getNumberOfPages());
            }
        }
    }

    /**
     * A gradient with a stop that is no color, such as an unknown side after
     * "to", aborted the render with a NullPointerException. It is not drawn, like
     * any invalid background image, and the rest of the page is.
     */
    @Test(timeout = 20_000)
    public void testInvalidGradientsAreIgnored() throws IOException {
        String[] gradients = {
            "linear-gradient(to \"1111x\", red, blue)",
            "linear-gradient(to sideways, red, blue)",
            "linear-gradient(red, nocolor, blue)",
            "linear-gradient(red, 'x', blue)",
            "linear-gradient(red 10px, 20px)",
            "repeating-linear-gradient(red, nocolor 10px, blue 20px)",
            "radial-gradient(red, nocolor, blue)",
            "repeating-radial-gradient(red 1px, nocolor 5px)",
            "linear-gradient(to left)",
            "radial-gradient(circle)",
            "linear-gradient()"
        };
        for (String gradient : gradients) {
            String html =
                "<html><head><style>@page { size: 300px 300px; margin: 0 } body { margin: 0 }" +
                " div { width: 200px; height: 50px; background-color: #00f; background-image: " + gradient + " }" +
                "</style></head><body><div></div><p>after</p></body></html>";

            try (PDDocument doc = Loader.loadPDF(pdf(html))) {
                BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, 96);
                assertEquals(gradient, 0x0000ff, image.getRGB(100, 25) & 0xffffff);
                String text = new PDFTextStripper().getText(doc);
                assertTrue(gradient, text.contains("after"));
            }
        }
    }

    /**
     * Roman numerals had no range, so a huge counter became millions of Ms; out of
     * range they are decimal now, as CSS Counter Styles say. A negative counter in
     * arabic-indic threw. Deeply nested counters() repeated every level above,
     * growing with the square of the depth.
     */
    @Test(timeout = 30_000)
    public void testCounterValues() throws IOException {
        String html =
            "<html><head><style>@page { size: 600px 300px; margin: 0 } body { margin: 0 }" +
            " .r { counter-reset: c 2147483647 } .r::before { content: counter(c, upper-roman) }" +
            " .z { counter-reset: z 0 } .z::before { content: counter(z, lower-roman) }" +
            " .s { counter-reset: s 14 } .s::before { content: counter(s, upper-roman) }" +
            " .a { counter-reset: a -12 } .a::before { content: counter(a, arabic-indic) }" +
            "</style></head><body>" +
            "<div class='r'> big</div><div class='z'> zero</div><div class='s'> small</div><div class='a'> negative</div>" +
            "</body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            String text = new PDFTextStripper().getText(doc);
            assertTrue(text, text.contains("2147483647 big"));
            assertTrue(text, text.contains("0 zero"));
            assertTrue(text, text.contains("XIV small"));
        }

        StringBuilder separator = new StringBuilder();
        for (int i = 0; i < 60_000; i++) {
            separator.append('-');
        }
        StringBuilder nested = new StringBuilder();
        StringBuilder close = new StringBuilder();
        // Close to the XML parser's depth limit of 100.
        for (int i = 0; i < 97; i++) {
            nested.append("<div>");
            close.append("</div>");
        }
        String deep =
            "<html><head><style>@page { size: 300px 300px; margin: 0 } body { margin: 0 }" +
            " div { counter-reset: n; font-size: 1px } div::before { content: counters(n, '" + separator + "') }" +
            "</style></head><body>" + nested + close + "</body></html>";

        pdf(deep);
    }

    /**
     * In PDF/A-1 a dotted border far past the page was turned into one shape per
     * dot over its whole length before it was cut down to the page.
     */
    @Test(timeout = 30_000)
    public void testHugeDottedBorderInPdfA1() throws IOException {
        String html =
            "<html><head><style>@page { size: 300px 300px; margin: 0 } body { margin: 0 }" +
            " div { width: 10000000px; height: 50px; border-top: 1px dotted black; border-bottom: 2px dashed black }" +
            "</style></head><body><div></div></body></html>";

        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.usePdfAConformance(PdfAConformance.PDFA_1_B);
        builder.toStream(os);
        builder.run();

        try (PDDocument doc = Loader.loadPDF(os.toByteArray())) {
            assertEquals(1, doc.getNumberOfPages());
        }
    }

    /**
     * In PDF/A-1 the parts of a dotted border near the page were outlined dot by
     * dot, however many dots a huge page holds. Past a bound the border near the
     * page is outlined solid.
     */
    @Test(timeout = 30_000)
    public void testTinyDashesNearPageInPdfA1() throws IOException {
        String html =
            "<html><head><style>@page { size: 1000000px 300px; margin: 0 } body { margin: 0 }" +
            " div { width: 10000000px; height: 100px; border-top: 0.05px dotted black; border-bottom: 0.05px dotted black }" +
            "</style></head><body><div></div></body></html>";

        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.usePdfAConformance(PdfAConformance.PDFA_1_B);
        builder.toStream(os);
        builder.run();

        try (PDDocument doc = Loader.loadPDF(os.toByteArray())) {
            assertEquals(1, doc.getNumberOfPages());
        }
    }

    /**
     * A page taller than half of what an int can address overflowed the bottom of
     * the second page, and pages were added until the page limit, without end
     * under a high one.
     */
    @Test(timeout = 20_000)
    public void testPageBottomOverflow() throws IOException {
        String html =
            "<html><head><style>@page { size: 100px 107374182px; margin: 0 } body { margin: 0 }" +
            "</style></head><body><div>a</div><div style='page-break-before: always'>b</div></body></html>";

        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.toStream(new ByteArrayOutputStream());
        // Not the page limit, which stopped it before.
        builder.useRenderLimits(RenderLimits.DEFAULT.withMaxPageCount(Integer.MAX_VALUE));
        try {
            builder.run();
            fail("expected the render to stop");
        } catch (LimitExceededException expected) {
            // Pages past what an int can address.
        }
    }

    /**
     * A footnote longer than a page and a second footnote on the next line moved
     * the line one page ahead per round, laying out the long footnote each time,
     * until the page limit. The second footnote joins the area of the first.
     */
    @Test(timeout = 20_000)
    public void testFootnoteLeapfrog() throws IOException {
        StringBuilder longNote = new StringBuilder();
        for (int i = 0; i < 600; i++) {
            longNote.append("word ");
        }
        String html =
            "<html><head><style>@page { size: 200px 200px; margin: 10px; @footnote { max-height: 100% } }" +
            " body { margin: 0 } .fn { float: footnote; font-size: 10px; line-height: 12px } p { line-height: 0; font-size: 0 }" +
            "</style></head><body><p>x<span class='fn'>" + longNote + "</span><br/>y<span class='fn'>short</span></p></body></html>";

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            // The long footnote takes a few pages.
            assertTrue(String.valueOf(doc.getNumberOfPages()), doc.getNumberOfPages() < 20);
        }
    }

    private static String repeat(String s, int count) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            sb.append(s);
        }
        return sb.toString();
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
