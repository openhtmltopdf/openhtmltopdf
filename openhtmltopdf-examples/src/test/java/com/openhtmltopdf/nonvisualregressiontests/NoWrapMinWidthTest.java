package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.bidi.support.ICUBidiReorderer;
import com.openhtmltopdf.bidi.support.ICUBidiSplitter;
import com.openhtmltopdf.pdfboxout.PdfBoxRenderer;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.render.BlockBox;
import com.openhtmltopdf.render.Box;
import com.openhtmltopdf.render.InlineLayoutBox;
import com.openhtmltopdf.render.LineBox;
import com.openhtmltopdf.testlistener.PrintingRunner;
import com.openhtmltopdf.visualtest.TestSupport;

/**
 * Adjacent nowrap text has no break opportunity, even when it is split into
 * several boxes: by the bidi splitter into direction runs, by inline elements
 * or by comments. A table squeezed to its minimum must give such a cell the
 * width it gets in a table with room, so its one line fits.
 */
@RunWith(PrintingRunner.class)
public class NoWrapMinWidthTest {

    @BeforeClass
    public static void configure() {
        TestSupport.quietLogs();
    }

    private static final String NOWRAP = "white-space: nowrap";
    private static final String FILLER = "Apples, pears and plums";

    private static String tight(String id, String d, String c, String style, String content) {
        return "  <table class=\"tight\"" + d + "><tr><td id=\"" + id + "\"" + c + " style=\"" + style + "\">" + content +
            "</td><td class=\"filler\">" + FILLER + "</td></tr></table>\n";
    }

    /** The same cell twice: in a table squeezed to its minimum, and in a table with room. */
    private static String pair(String id, String dir, String cls, String style, String content) {
        String d = dir.isEmpty() ? "" : " dir=\"" + dir + "\"";
        String c = cls.isEmpty() ? "" : " class=\"" + cls + "\"";
        return tight(id + "-tight", d, c, style, content) +
            "  <table" + d + "><tr><td id=\"" + id + "-roomy\"" + c + " style=\"" + style + "\">" + content + "</td></tr></table>\n";
    }

    /** Puts each table of a case inside the given element. */
    private static String inside(String open, String close, String tables) {
        return tables.replace("  <table", "  " + open + "<table").replace("</table>\n", "</table>" + close + "\n");
    }

    /** Text straight in a row, which gets an anonymous cell. The row has the id. */
    private static String anonymousCells(String id, String content) {
        String row = "<tr id=\"%s\" style=\"" + NOWRAP + "\">%s<td class=\"filler\">" + FILLER + "</td></tr>";
        return "  <table class=\"tight\" dir=\"rtl\">" + String.format(row, id + "-tight", content) + "</table>\n" +
            "  <table dir=\"rtl\"><tr id=\"" + id + "-roomy\" style=\"" + NOWRAP + "\">" + content + "</tr></table>\n";
    }

    /** Cells with no table element, which get an anonymous table. */
    private static String anonymousTables(String id, String content) {
        String cells = "<div dir=\"rtl\" style=\"display: table-row\"><div id=\"%s\" class=\"cell\" style=\"" + NOWRAP +
            "\">%s</div>%s</div>";
        String filler = "<div class=\"cell filler\">" + FILLER + "</div>";
        return "  <div style=\"width: 1px\">" + String.format(cells, id + "-tight", content, filler) + "</div>\n" +
            "  <div>" + String.format(cells, id + "-roomy", content, "") + "</div>\n";
    }

    private static final String LIST = "<ul style=\"list-style-position: inside; margin: 0; padding: 0\"><li>";

    private static final String HTML =
        "<html><head><style>\n" +
        "table { border-collapse: separate; border-spacing: 0; margin-bottom: 6px; }\n" +
        "table.tight { width: 1px; background: #dbe7f5; margin-top: 10px; }\n" +
        "td, .cell { padding: 0 4px; border: 1px solid #333; vertical-align: top; }\n" +
        ".cell { display: table-cell; }\n" +
        ".filler { color: #666; }\n" +
        ".small-first-line::first-line { font-size: 8px; }\n" +
        "td.page-count::before { content: counter(page) \"/\" counter(pages); }\n" +
        "tr.generated-cell::before { display: table-cell; " + NOWRAP + "; content: \"40.00 USD\"; }\n" +
        "</style></head>\n" +
        "<body>\n" +
        pair("rtl", "rtl", "", NOWRAP, "40.00 USD") +
        pair("ltr-element", "", "", NOWRAP, "Total <b>40.00</b> USD") +
        pair("rtl-element", "rtl", "", NOWRAP, "<b>40.00</b> USD") +
        pair("rtl-padded-element", "rtl", "", NOWRAP, "<span style=\"padding: 0 20px\">40.00 USD</span>") +
        pair("nested-nowrap", "", "", "", "Total <span style=\"" + NOWRAP + "\">40.00 <b>USD</b></span>") +
        pair("comments", "", "", NOWRAP, "Total<!-- split --> 40.00<!-- split --> USD") +
        pair("rtl-comment", "rtl", "", NOWRAP, "40.00 USD <!-- note --> ") +
        tight("rtl-percentage-cell", " dir=\"rtl\"", "", NOWRAP + "; width: 50%", "40.00 USD") +
        pair("rtl-block", "rtl", "", NOWRAP, "<div>40.00 USD</div>") +
        anonymousCells("rtl-anonymous-cell", "40.00 USD") +
        anonymousTables("rtl-anonymous-table", "40.00 USD") +
        "  <table class=\"tight\"><tr id=\"generated-cell-tight\" class=\"generated-cell\"><td class=\"filler\">" + FILLER + "</td></tr></table>\n" +
        "  <table><tr id=\"generated-cell-roomy\" class=\"generated-cell\"></tr></table>\n" +
        pair("indent", "", "", NOWRAP + "; text-indent: 12px", "Total 40.00") +
        pair("percent-indent", "rtl", "", NOWRAP + "; text-indent: 50%", "40.00 USD") +
        pair("rtl-first-line", "rtl", "small-first-line", NOWRAP, "40.00 USD") +
        pair("rtl-max-width", "rtl", "", NOWRAP + "; max-width: 50px", "40.00 USD") +
        inside("<div style=\"max-width: 300px\">", "</div>", pair("rtl-outer-max-width", "rtl", "", NOWRAP, "40.00 USD")) +
        inside(LIST, "</li></ul>", pair("rtl-list-marker", "rtl", "", NOWRAP, "40.00 USD")) +
        pair("rtl-fractional-letter-spacing", "rtl", "", NOWRAP + "; letter-spacing: calc(1px / 32)", "40.00 USD") +
        pair("rtl-negative-letter-spacing", "rtl", "", NOWRAP + "; letter-spacing: -0.3px", "40.00 USD") +
        pair("rtl-negative-word-spacing", "rtl", "", NOWRAP + "; word-spacing: -2px", "40.00 USD") +
        pair("rtl-kerned", "rtl", "", NOWRAP + "; font-family: KernFont; font-kerning: normal", "40.00 AVA") +
        pair("page-count", "", "page-count", NOWRAP, "") +
        pair("rtl-normal", "rtl", "", "", "40.00 USD") +
        pair("rtl-inline-block", "rtl", "", NOWRAP,
            "40.00 USD <span style=\"display: inline-block; white-space: normal\">or 37.00 EUR</span>") +
        "</body></html>";

    private static BlockBox rootBox;

    private static BlockBox layout() throws IOException {
        if (rootBox == null) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withHtmlContent(HTML, null);
            builder.useUnicodeBidiSplitter(new ICUBidiSplitter.ICUBidiSplitterFactory());
            builder.useUnicodeBidiReorderer(new ICUBidiReorderer());
            // Kerns AV, and only where font-kerning: normal asks for it.
            builder.useFont(() -> NoWrapMinWidthTest.class.getClassLoader().getResourceAsStream(
                "org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf"), "KernFont");
            builder.toStream(new ByteArrayOutputStream());
            try (PdfBoxRenderer renderer = builder.buildPdfRenderer()) {
                renderer.layout();
                rootBox = renderer.getRootBox();
            }
        }
        return rootBox;
    }

    private static Box findById(Box box, String id) {
        if (box.getElement() != null && id.equals(box.getElement().getAttribute("id"))) {
            return box;
        }
        for (int i = 0; i < box.getChildCount(); i++) {
            Box found = findById(box.getChild(i), id);
            if (found != null) {
                return found;
            }
        }
        if (box instanceof InlineLayoutBox) {
            InlineLayoutBox inline = (InlineLayoutBox) box;
            for (int i = 0; i < inline.getInlineChildCount(); i++) {
                Object child = inline.getInlineChild(i);
                Box found = child instanceof Box ? findById((Box) child, id) : null;
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static Box cell(String id) throws IOException {
        Box box = findById(layout(), id);
        assertNotNull("no box for #" + id, box);
        return box;
    }

    /** The first cell of the row with the id. */
    private static Box firstCell(String id) throws IOException {
        Box row = cell(id);
        assertTrue("#" + id + " has no cells", row.getChildCount() > 0);
        return row.getChild(0);
    }

    private static void collectLines(Box box, List<LineBox> lines) {
        for (int i = 0; i < box.getChildCount(); i++) {
            Box child = box.getChild(i);
            if (child instanceof LineBox) {
                lines.add((LineBox) child);
            } else {
                collectLines(child, lines);
            }
        }
    }

    /** Every line of the box, and of the blocks in it, fits the block it sits in. */
    private static List<LineBox> assertLinesFit(String id, Box box) {
        List<LineBox> lines = new ArrayList<>();
        collectLines(box, lines);
        assertTrue("#" + id + " has no lines", !lines.isEmpty());
        for (LineBox line : lines) {
            Box block = line.getParent();
            assertTrue("#" + id + " line " + line.getContentWidth() + " wider than its block " + block.getContentWidth(),
                    line.getContentWidth() <= block.getContentWidth());
        }
        return lines;
    }

    /** The squeezed cell is as wide as the roomy one, and its text fits on one line. */
    private static void assertKeepsItsRoomyWidth(String id, Box tight, Box roomy) {
        assertEquals("#" + id + "-tight content width", roomy.getContentWidth(), tight.getContentWidth());
        assertEquals("#" + id + "-tight line count", 1, assertLinesFit(id + "-tight", tight).size());
    }

    private static void assertKeepsItsRoomyWidth(String... ids) throws IOException {
        for (String id : ids) {
            assertKeepsItsRoomyWidth(id, cell(id + "-tight"), cell(id + "-roomy"));
        }
    }

    @Test
    public void testNoWrapTextSplitByBidiKeepsItsWholeLine() throws IOException {
        assertKeepsItsRoomyWidth("rtl");
    }

    /** Inline elements split nowrap text into boxes too, and together they still make one line. */
    @Test
    public void testNoWrapTextWithInlineElementsKeepsItsWholeLine() throws IOException {
        assertKeepsItsRoomyWidth("ltr-element", "rtl-element");
    }

    /** The text before a nowrap element may break from it, so only the element's text is one piece. */
    @Test
    public void testTextBeforeANoWrapElementMayBreak() throws IOException {
        Box tight = cell("nested-nowrap-tight");
        assertTrue("#nested-nowrap-tight should be narrower than #nested-nowrap-roomy",
                tight.getContentWidth() < cell("nested-nowrap-roomy").getContentWidth());
        assertEquals("#nested-nowrap-tight line count", 2, assertLinesFit("nested-nowrap-tight", tight).size());
    }

    /** An element split into direction runs is charged its padding once, not once per run. */
    @Test
    public void testPaddedElementIsChargedItsPaddingOnce() throws IOException {
        assertKeepsItsRoomyWidth("rtl-padded-element");
        Box tight = cell("rtl-padded-element-tight");
        assertEquals("#rtl-padded-element-tight content width",
                assertLinesFit("rtl-padded-element-tight", tight).get(0).getContentWidth(), tight.getContentWidth());
    }

    @Test
    public void testNoWrapTextSplitByCommentsKeepsItsWholeLine() throws IOException {
        assertKeepsItsRoomyWidth("comments");
        // The space before the trailing comment hangs, so this squeezed cell may be narrower than its roomy one.
        assertEquals(1, assertLinesFit("rtl-comment-tight", cell("rtl-comment-tight")).size());
    }

    /** The table keeps a column at least as wide as its cell's minimum, whatever the cell's width. */
    @Test
    public void testNoWrapTextInACellWithAPercentageWidthFits() throws IOException {
        assertEquals(1, assertLinesFit("rtl-percentage-cell", cell("rtl-percentage-cell")).size());
    }

    @Test
    public void testNoWrapTextInABlockInsideTheCellKeepsItsWholeLine() throws IOException {
        assertKeepsItsRoomyWidth("rtl-block");
    }

    @Test
    public void testGeneratedCellsAndTablesKeepTheirWholeLine() throws IOException {
        assertKeepsItsRoomyWidth("rtl-anonymous-cell",
                firstCell("rtl-anonymous-cell-tight"), firstCell("rtl-anonymous-cell-roomy"));
        assertKeepsItsRoomyWidth("rtl-anonymous-table");
        assertKeepsItsRoomyWidth("generated-cell", firstCell("generated-cell-tight"), firstCell("generated-cell-roomy"));
    }

    @Test
    public void testIndentedTextKeepsItsWholeLine() throws IOException {
        assertKeepsItsRoomyWidth("indent", "percent-indent");
    }

    @Test
    public void testFirstLineStyleKeepsItsWholeLine() throws IOException {
        assertKeepsItsRoomyWidth("rtl-first-line");
    }

    /** max-width caps the max-content width, never the min-content width. */
    @Test
    public void testMaxWidthKeepsItsWholeLine() throws IOException {
        assertKeepsItsRoomyWidth("rtl-max-width", "rtl-outer-max-width");
    }

    @Test
    public void testListItemKeepsItsWholeLine() throws IOException {
        assertKeepsItsRoomyWidth("rtl-list-marker");
    }

    @Test
    public void testSpacingAndKerningKeepTheirWholeLine() throws IOException {
        assertKeepsItsRoomyWidth("rtl-fractional-letter-spacing", "rtl-negative-letter-spacing",
                "rtl-negative-word-spacing", "rtl-kerned");
    }

    @Test
    public void testPageCounterKeepsItsWholeLine() throws IOException {
        assertKeepsItsRoomyWidth("page-count");
    }

    @Test
    public void testWrappingTextStillWraps() throws IOException {
        Box tight = cell("rtl-normal-tight");
        assertTrue("#rtl-normal-tight should be narrower than #rtl-normal-roomy",
                tight.getContentWidth() < cell("rtl-normal-roomy").getContentWidth());
        assertEquals("#rtl-normal-tight line count", 2, tight.getChildCount());
    }

    /** The inline-block ends the nowrap run: the text keeps its line, the inline-block may move down. */
    @Test
    public void testNoWrapTextBeforeAnInlineBlockKeepsItsLine() throws IOException {
        Box tight = cell("rtl-inline-block-tight");
        assertTrue("#rtl-inline-block-tight should be narrower than #rtl-inline-block-roomy",
                tight.getContentWidth() < cell("rtl-inline-block-roomy").getContentWidth());
        assertLinesFit("rtl-inline-block-tight", tight);
    }
}
