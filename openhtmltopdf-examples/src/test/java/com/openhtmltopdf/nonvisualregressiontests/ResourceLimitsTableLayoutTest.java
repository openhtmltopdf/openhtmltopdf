package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.testlistener.PrintingRunner;

/**
 * Small nested documents whose layout retries multiplied with the nesting depth.
 * Each test has a timeout: before the fix the layout took time exponential in the
 * depth, so these depths did not finish.
 */
@RunWith(PrintingRunner.class)
public class ResourceLimitsTableLayoutTest {
    private static final String SMALL_PAGE =
        "@page { size: 100px 100px; margin: 0 } body { margin: 0 }";

    /**
     * Each paginated table whose first row could not start on its page was laid out,
     * then moved to the next page and laid out again, with all tables inside it:
     * twice the layouts per level.
     */
    @Test(timeout = 30_000)
    public void testNestedPaginatedTables() throws IOException {
        String html = nest(23,
            "<table style='-fs-table-paginate: paginate'><thead><tr><td>h</td></tr></thead><tbody><tr><td>",
            "x",
            "</td></tr></tbody></table>");

        render(SMALL_PAGE, html);
    }

    /**
     * Each paginated table lays out its header and footer once to measure them; a
     * paginated table inside a header or footer did that again inside every
     * measurement, twice the layouts per level.
     */
    @Test(timeout = 30_000)
    public void testNestedPaginatedTablesInHeaderAndFooter() throws IOException {
        String html = nest(23,
            "<table style='-fs-table-paginate: paginate'><thead><tr><td>",
            "x",
            "</td></tr></thead><tfoot><tr><td>f</td></tr></tfoot><tbody><tr><td>b</td></tr></tbody></table>");

        render("@page { size: 400px 4000px; margin: 0 } body { margin: 0 }", html);
    }

    /**
     * A paragraph that cannot satisfy orphans asks for a page break before it, which
     * moves its parent along. A relatively positioned parent was not seen as already
     * at the top of the new page, so every level moved and laid out its subtree again.
     */
    @Test(timeout = 30_000)
    public void testNestedRelativeBlocksWithOrphans() throws IOException {
        String html = "<div style='height: 50px'></div>" + nest(30,
            "<div style='position: relative; top: 1px'>",
            "<p style='orphans: 10; margin: 0; line-height: 20px'>a<br/>a<br/>a<br/>a<br/>a<br/>a<br/>a<br/>a</p>",
            "</div>");

        render(SMALL_PAGE, html);
    }

    /**
     * Inside a paginated table a block moved to a new page starts below the repeated
     * header, so it was never seen as already at the top of the page: every level of
     * blocks moved and laid out its subtree again.
     */
    @Test(timeout = 30_000)
    public void testNestedBlocksWithOrphansInPaginatedTable() throws IOException {
        StringBuilder lines = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            lines.append("a<br/>");
        }
        String html =
            "<table style='-fs-table-paginate: paginate'><thead><tr><td>h</td></tr></thead><tbody><tr><td>" +
            "<div style='height: 150px'></div>" +
            nest(30, "<div>", "<p style='orphans: 10; margin: 0; line-height: 20px'>" + lines + "</p>", "</div>") +
            "</td></tr></tbody></table>";

        render("@page { size: 100px 200px; margin: 0 } body { margin: 0 }", html);
    }

    /**
     * As above, with blocks that keep their children's top margin: a moved child
     * still started a margin below the top of the page.
     */
    @Test(timeout = 30_000)
    public void testNestedOverflowHiddenBlocksWithOrphans() throws IOException {
        String html = "<div style='height: 50px'></div>" + nest(44,
            "<div style='overflow: hidden; margin-top: 1px'>",
            "<p style='orphans: 10; margin: 0; line-height: 20px'>a<br/>a<br/>a<br/>a<br/>a<br/>a<br/>a<br/>a</p>",
            "</div>");

        render(SMALL_PAGE, html);
    }

    /**
     * Each -fs-keep-with-inline block whose last line ends a page before the block
     * does is laid out again with that line moved; the nested blocks inside did the
     * same within that relayout, twice the layouts per level.
     */
    @Test(timeout = 30_000)
    public void testNestedKeepWithInline() throws IOException {
        String html = "<div style='height: 60px'></div>" + nest(30,
            "<div style='-fs-keep-with-inline: keep; widows: 1'>",
            "<p style='margin: 0; line-height: 15px'>a<br/>b</p><div style='height: 100px'></div>",
            "</div>");

        render(SMALL_PAGE, html);
    }

    /**
     * A baseline-aligned cell moved down across a page break is laid out again; the
     * nested table in it did the same for its own cells, twice the layouts per level.
     */
    @Test(timeout = 30_000)
    public void testNestedBaselineAlignedCellsAcrossPageBreak() throws IOException {
        int depth = 30;
        StringBuilder html = new StringBuilder();
        for (int i = 0; i < depth; i++) {
            html.append("<table><tr><td style='vertical-align: baseline; padding-top: ")
                .append(10 * (depth - i))
                .append("px'>a</td><td style='vertical-align: baseline'>");
        }
        html.append("<div style='height: 300px'>x</div>");
        for (int i = 0; i < depth; i++) {
            html.append("</td></tr></table>");
        }

        render("@page { size: 2000px 200px; margin: 0 } body { margin: 0 }", html.toString());
    }

    /**
     * A middle-aligned cell ending in the space kept for a repeated footer is laid out
     * again; the nested table in it did the same for its own cells.
     */
    @Test(timeout = 30_000)
    public void testNestedMiddleAlignedCellsAboveRepeatedFooter() throws IOException {
        int depth = 28;
        StringBuilder html = new StringBuilder(
            "<table style='-fs-table-paginate: paginate'><tfoot><tr><td style='height: 300px'>f</td></tr></tfoot>" +
            "<tbody><tr><td><div style='height: " + (580 - 10 * depth) + "px'></div>");
        for (int i = 0; i < depth; i++) {
            html.append("<table><tr><td style='height: ")
                .append(200 + 10 * (depth - i))
                .append("px'></td><td style='vertical-align: middle'>");
        }
        html.append("<div style='height: 150px'></div>");
        for (int i = 0; i < depth; i++) {
            html.append("</td></tr></table>");
        }
        html.append("</td></tr></tbody></table>");

        render("@page { size: 2000px 800px; margin: 0 } body { margin: 0 }", html.toString());
    }

    /**
     * An inline-block that breaks its lines again to satisfy widows also laid out the
     * inline-blocks inside it again, each retrying its own widows: twice the layouts
     * per level.
     */
    @Test(timeout = 30_000)
    public void testNestedInlineBlocksWithWidows() throws IOException {
        String html = nest(34,
            "<div style='display: inline-block; widows: 2; orphans: 1; line-height: 12px'>l1<br/>l2<br/>",
            "<div style='height: 150px; width: 10px'></div>",
            "<br/>t</div>");

        render("@page { size: 200px 100px; margin: 0 } body { margin: 0 }", html);
    }

    /**
     * Columns inside columns switched pagination back on when the inner ones were done,
     * in the middle of the outer columns: a block that avoids breaks with a sibling after
     * it then failed with a NullPointerException.
     */
    @Test(timeout = 30_000)
    public void testAvoidBlockInNestedColumns() throws IOException {
        String html = nest(3,
            "<div style='column-count: 2'><div style='page-break-inside: avoid'>",
            "x<p>ttt</p>",
            "</div></div><p>ttt</p>");

        render("@page { size: 200px 300px; margin: 0 } body { margin: 0 }", html);
    }

    private static String nest(int depth, String open, String inner, String close) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < depth; i++) {
            sb.append(open);
        }
        sb.append(inner);
        for (int i = 0; i < depth; i++) {
            sb.append(close);
        }
        return sb.toString();
    }

    private static void render(String css, String body) throws IOException {
        String html = "<html><head><style>" + css + "</style></head><body>" + body + "</body></html>";

        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.toStream(os);
        builder.testMode(true);
        builder.run();

        try (PDDocument doc = Loader.loadPDF(os.toByteArray())) {
            assertTrue(doc.getNumberOfPages() >= 1);
        }
    }
}
