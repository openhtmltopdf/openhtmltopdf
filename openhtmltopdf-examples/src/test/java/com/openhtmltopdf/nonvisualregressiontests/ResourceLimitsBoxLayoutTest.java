package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.jsoup.Jsoup;
import org.jsoup.helper.W3CDom;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.outputdevice.helper.RenderLimits;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.testlistener.PrintingRunner;
import com.openhtmltopdf.util.Diagnostic;
import com.openhtmltopdf.util.LimitExceededException;
import com.openhtmltopdf.util.LogMessageId;

/**
 * Small documents whose boxes, nested a few dozen levels deep, were built, laid out or
 * painted again at every level, so the work doubled (or more) with each level. Each
 * test has a timeout: before the fix it ran out of time or heap.
 */
@RunWith(PrintingRunner.class)
public class ResourceLimitsBoxLayoutTest {
    private static final int DEPTH = 30;

    /**
     * A column container built the children of its element a second time, next to
     * those of its column box: 2^d boxes for d nested column containers.
     */
    @Test(timeout = 20_000)
    public void testNestedColumns() throws IOException {
        String html = doc("200px 200px",
            repeat("<div style='column-count: 2'>", DEPTH) + "x" + repeat("</div>", DEPTH));

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertEquals("x", text(doc));
        }
    }

    /**
     * A fixed box painted its fixed descendants, and each of them painted theirs again:
     * the innermost box was painted 2^(d-1) times. Now each box is painted once.
     */
    @Test(timeout = 20_000)
    public void testNestedFixedBoxes() throws IOException {
        String html = doc("200px 300px",
            repeat("<div style='position: fixed'>", DEPTH) + "x" + repeat("</div>", DEPTH));

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertEquals(1, doc.getNumberOfPages());
            assertEquals("x", text(doc));
        }
    }

    /**
     * An absolute box with a bottom offset is laid out twice, to learn its height.
     * Its nested absolute boxes were laid out in both passes, 2^d layouts in all.
     */
    @Test(timeout = 20_000)
    public void testNestedAbsoluteBoxesWithBottom() throws IOException {
        String html = doc("200px 300px",
            repeat("<div style='position: absolute; bottom: 0'>", DEPTH) + "x" + repeat("</div>", DEPTH));

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertTrue(doc.getNumberOfPages() >= 1);
        }
    }

    /**
     * An absolute box with page-break-inside: avoid that crosses a page is laid out up
     * to three times; its nested absolute boxes retried in each of them, 3^d layouts.
     */
    @Test(timeout = 20_000)
    public void testNestedAbsoluteBoxesWithBreakInsideAvoid() throws IOException {
        String html = doc("200px 300px",
            repeat("<div style='position: absolute; page-break-inside: avoid'>" + repeat("<p>tttt</p>", 8), DEPTH) +
            "x" + repeat("</div>", DEPTH));

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertTrue(doc.getNumberOfPages() >= 1);
        }
    }

    /**
     * A float that inherits page-break-inside: avoid and crosses a page is laid out up
     * to three times, and its nested floats retried in each of them.
     */
    @Test(timeout = 20_000)
    public void testNestedFloatsWithBreakInsideAvoid() throws IOException {
        String html = doc("200px 300px",
            repeat("<div style='float: left'><div style='page-break-inside: avoid'>", DEPTH) + "x<p>tttt</p>" +
            repeat("</div></div><p>tttt</p>", DEPTH));

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertTrue(doc.getNumberOfPages() >= 1);
        }
    }

    /**
     * A float too wide for the rest of its line was laid out, thrown away and laid out
     * again below the line, and so were all floats nested in it: 2^d layouts.
     */
    @Test(timeout = 20_000)
    public void testNestedFloatsBelowTheirLine() throws IOException {
        String html = doc("200px 300px",
            repeat("x<div style='float: left; width: 100%'>", DEPTH) + "x" + repeat("</div>", DEPTH));

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertTrue(doc.getNumberOfPages() >= 1);
        }
    }

    /**
     * A float moved down by an earlier float is laid out again at its new place, and
     * floats nested in it were laid out again in both layouts: 2^d layouts.
     */
    @Test(timeout = 20_000)
    public void testNestedFloatsMovedDown() throws IOException {
        String html = doc("200px 300px",
            repeat("<div style='float: left; width: 100%'><div style='float: left; width: 100%; height: 2px'></div>", DEPTH) +
            "x" + repeat("</div>", DEPTH));

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertTrue(doc.getNumberOfPages() >= 1);
        }
    }

    /**
     * A float with a forced page break before it is laid out again after the break,
     * and so were the floats nested in it: 2^d layouts.
     */
    @Test(timeout = 20_000)
    public void testNestedFloatsWithForcedBreak() throws IOException {
        String html = doc("200px 300px",
            repeat("<div style='float: left; page-break-before: always'>x", DEPTH) + "x" + repeat("</div>", DEPTH));

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertTrue(doc.getNumberOfPages() >= 1);
        }
    }

    /**
     * An inline-block that does not fit on its line was laid out again on the next
     * line, with all inline-blocks nested in it: 2^d layouts.
     */
    @Test(timeout = 20_000)
    public void testNestedWrappingInlineBlocks() throws IOException {
        String html = doc("200px 300px",
            repeat("x<span style='display: inline-block; width: 100%'>", DEPTH) + "x" + repeat("</span>", DEPTH));

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertTrue(doc.getNumberOfPages() >= 1);
        }
    }

    /**
     * The same for inline tables.
     */
    @Test(timeout = 20_000)
    public void testNestedWrappingInlineTables() throws IOException {
        String html = doc("200px 300px",
            repeat("x<span style='display: inline-table; width: 100%'><span style='display: table-cell'>", DEPTH) +
            "x" + repeat("</span></span>", DEPTH));

        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            assertTrue(doc.getNumberOfPages() >= 1);
        }
    }

    /**
     * Each kind of retry (an absolute box avoiding a page break, a float laid out again
     * below its line, an inline-block meeting its widows) is limited in how deep it
     * nests in itself, but kinds nested in each other multiplied their layouts. Now all
     * retries of a run share one budget of boxes laid out again. 120 levels: past the
     * XML parser's limit, so the DOM is built with jsoup.
     */
    @Test(timeout = 10_000)
    public void testStackedRetriesOfDifferentKinds() throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdfFromDom(stackedRetries(40), RenderLimits.DEFAULT))) {
            assertTrue(doc.getNumberOfPages() >= 1);
        }
    }

    /**
     * The retry budget is a render limit: a smaller one ends the retries sooner.
     */
    @Test(timeout = 10_000)
    public void testStackedRetriesWithSmallRetryBudget() throws IOException {
        RenderLimits limits = RenderLimits.DEFAULT.withMaxLayoutRetries(1_000);
        assertEquals(1_000, limits.getMaxLayoutRetries());

        try (PDDocument doc = Loader.loadPDF(pdfFromDom(stackedRetries(40), limits))) {
            assertTrue(doc.getNumberOfPages() >= 1);
        }
    }

    /**
     * A footnote area is laid out again for each footnote added to it. Those layouts
     * are not retries and must not use up the budget, or a long document with many
     * footnotes would ignore its page break rules from then on.
     */
    @Test(timeout = 20_000)
    public void testManyFootnotesKeepTheRetryBudget() throws IOException {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 3000; i++) {
            if (i % 5 == 0) {
                body.append("<p>Text ");
            }
            body.append("word<span style='float: footnote'>Footnote ").append(i).append(" text.</span> ");
            if (i % 5 == 4) {
                body.append("</p>");
            }
        }
        List<Diagnostic> logs = new ArrayList<>();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent("<html><head><style>@page { size: A4; margin: 2cm }</style></head><body>" +
            body + "</body></html>", null);
        builder.withDiagnosticConsumer(logs::add);
        builder.toStream(new ByteArrayOutputStream());
        builder.run();

        assertTrue("the retry budget was not used up",
            logs.stream().noneMatch(d -> d.getLogMessageId() == LogMessageId.LogMessageId1Param.LAYOUT_RETRY_BUDGET_EXHAUSTED));
    }

    /**
     * Table cells without a table or row get an anonymous table, row group and row
     * each, so their boxes nest four times as deep as their elements, and layout
     * overflowed the stack well within the element depth limit. Boxes are held to a
     * limit too now. On a thread with the usual default stack size of 1 MB.
     */
    @Test(timeout = 10_000)
    public void testNestedTableCellsWithoutTables() throws Exception {
        final String deep = doc("200px 300px",
            repeat("<div style='display: table-cell'>", 250) + "x" + repeat("</div>", 250));
        final Throwable[] thrown = new Throwable[1];

        Thread thread = new Thread(null, () -> {
            try {
                pdfFromDom(deep, RenderLimits.DEFAULT);
            } catch (Throwable e) {
                thrown[0] = e;
            }
        }, "default-stack", 1024 * 1024);
        thread.start();
        thread.join();

        assertTrue(String.valueOf(thrown[0]), thrown[0] instanceof LimitExceededException);

        // 60 levels are 240 boxes, within the limit.
        String allowed = doc("200px 300px",
            repeat("<div style='display: table-cell'>", 60) + "x" + repeat("</div>", 60));
        try (PDDocument doc = Loader.loadPDF(pdfFromDom(allowed, RenderLimits.DEFAULT))) {
            assertEquals("x", text(doc));
        }
    }

    private static String stackedRetries(int depth) {
        String inner =
            repeat("<div style='display: inline-block; widows: 2; orphans: 1; line-height: 12px'>l1<br/>l2<br/>", depth) +
            "<div style='height: 150px; width: 10px'></div>" + repeat("<br/>t</div>", depth);
        inner = repeat("x<div style='float: left; width: 100%'>", depth) + inner + repeat("</div>", depth);
        inner = repeat("<div style='position: absolute; page-break-inside: avoid'>" + repeat("<p>tttt</p>", 6), depth) +
            inner + repeat("</div>", depth);
        return doc("200px 100px", inner);
    }

    private static byte[] pdfFromDom(String html, RenderLimits limits) throws IOException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withW3cDocument(new W3CDom().fromJsoup(Jsoup.parse(html)), null);
        builder.useRenderLimits(limits);
        builder.toStream(os);
        builder.testMode(true);
        builder.run();
        return os.toByteArray();
    }

    private static String doc(String pageSize, String body) {
        return "<html><head><style>@page { size: " + pageSize + "; margin: 0 } body { margin: 0 }</style></head><body>" +
               body + "</body></html>";
    }

    private static String repeat(String s, int count) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            sb.append(s);
        }
        return sb.toString();
    }

    private static String text(PDDocument doc) throws IOException {
        return new PDFTextStripper().getText(doc).trim();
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
