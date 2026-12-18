package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.junit.BeforeClass;
import org.junit.Test;

import com.openhtmltopdf.bidi.support.ICUBidiReorderer;
import com.openhtmltopdf.bidi.support.ICUBidiSplitter;
import com.openhtmltopdf.layout.Layer;
import com.openhtmltopdf.pdfboxout.PdfBoxRenderer;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.render.BlockBox;
import com.openhtmltopdf.render.Box;
import com.openhtmltopdf.render.InlineLayoutBox;
import com.openhtmltopdf.render.LineBox;
import com.openhtmltopdf.visualtest.TestSupport;

/**
 * Nowrap text directly in a table cell, with no inline elements, cannot break,
 * so a table squeezed to its minimum must give the cell the width it gets in a
 * roomy table, even when the bidi splitter has cut the text into one box per
 * direction run. Other content, and text whose maximum width may not measure
 * its line, keeps its current minimum.
 */
public class NoWrapMinWidthTest {

    @BeforeClass
    public static void configure() {
        TestSupport.quietLogs();
    }

    private static final String NOWRAP = "white-space: nowrap";
    private static final String FILLER = "Apples, pears and plums";
    private static final String INLINE_BLOCK = "<span style=\"display: inline-block; white-space: normal\">or 37.00 EUR</span>";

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

    /** A pair, plus a squeezed control cell holding only the widest piece of the content. */
    private static String withControl(String id, String dir, String cls, String style, String content, String control) {
        String d = dir.isEmpty() ? "" : " dir=\"" + dir + "\"";
        String c = cls.isEmpty() ? "" : " class=\"" + cls + "\"";
        return pair(id, dir, cls, style, content) + tight(id + "-control", d, c, style, control);
    }

    /** Puts each table of a case inside the given element. */
    private static String inside(String open, String close, String tables) {
        return tables.replace("  <table", "  " + open + "<table").replace("</table>\n", "</table>" + close + "\n");
    }

    /** Adds a class to each table of a case. */
    private static String withTableClass(String cls, String tables) {
        return tables.replace("<table class=\"tight\"", "<table class=\"tight " + cls + "\"")
            .replace("<table dir", "<table class=\"" + cls + "\" dir");
    }

    /**
     * Text straight in a row, which gets an anonymous cell. The row has the id,
     * and the cell is its first child.
     */
    private static String anonymousCells(String id, String content, String control) {
        String row = "<tr id=\"%s\" style=\"" + NOWRAP + "\">%s<td class=\"filler\">" + FILLER + "</td></tr>";
        return "  <table class=\"tight\" dir=\"rtl\">" + String.format(row, id + "-tight", content) + "</table>\n" +
            "  <table dir=\"rtl\"><tr id=\"" + id + "-roomy\" style=\"" + NOWRAP + "\">" + content + "</tr></table>\n" +
            "  <table class=\"tight\" dir=\"rtl\">" + String.format(row, id + "-control", control) + "</table>\n";
    }

    /** Cells with no table element, which get an anonymous table. */
    private static String anonymousTables(String id, String content, String control) {
        String cells = "<div dir=\"rtl\" style=\"display: table-row\"><div id=\"%s\" class=\"cell\" style=\"" + NOWRAP +
            "\">%s</div>%s</div>";
        String filler = "<div class=\"cell filler\">" + FILLER + "</div>";
        return "  <div style=\"width: 1px\">" + String.format(cells, id + "-tight", content, filler) + "</div>\n" +
            "  <div>" + String.format(cells, id + "-roomy", content, "") + "</div>\n" +
            "  <div style=\"width: 1px\">" + String.format(cells, id + "-control", control, filler) + "</div>\n";
    }

    private static final String HTML =
        "<html><head><style>\n" +
        "table { border-collapse: separate; border-spacing: 0; margin-bottom: 6px; }\n" +
        "table.tight { width: 1px; background: #dbe7f5; margin-top: 10px; }\n" +
        "td, .cell { padding: 0 4px; border: 1px solid #333; vertical-align: top; }\n" +
        ".cell { display: table-cell; }\n" +
        ".filler { color: #666; }\n" +
        ".small-first-line::first-line { font-size: 8px; }\n" +
        "td.big-first-letter::first-letter { font-size: 32px; }\n" +
        "td.page-count::before { content: counter(page) \"/\" counter(pages); }\n" +
        "td.page-number::before { content: counter(page); }\n" +
        "tr.generated-cell::before { display: table-cell; " + NOWRAP + "; content: \"          \" \"40.00 USD\"; }\n" +
        "tr.generated-control::before { display: table-cell; " + NOWRAP + "; content: \"40.00 USD\"; }\n" +
        "</style></head>\n" +
        "<body>\n" +
        pair("rtl", "rtl", "", NOWRAP, "40.00 USD") +
        tight("clipped-split", "", "", NOWRAP + "; overflow: hidden; text-overflow: ellipsis",
            "Total<!-- split --> 40.00<!-- split --> USD") +
        tight("clipped-unsplit", "", "", NOWRAP + "; overflow: hidden; text-overflow: ellipsis", "Total 40.00 USD") +
        tight("rtl-percentage-cell", " dir=\"rtl\"", "", NOWRAP + "; width: 50%", "40.00 USD") +
        withControl("rtl-block", "rtl", "", NOWRAP, "<div>40.00 USD</div>", "<div>40.00</div>") +
        anonymousCells("rtl-anonymous-cell", "40.00 USD", "40.00") +
        anonymousTables("rtl-anonymous-table", "40.00 USD", "40.00") +
        "  <table class=\"tight\"><tr id=\"generated-cell-tight\" class=\"generated-cell\"><td class=\"filler\">" + FILLER + "</td></tr></table>\n" +
        "  <table><tr id=\"generated-cell-roomy\" class=\"generated-cell\"></tr></table>\n" +
        "  <table class=\"tight\"><tr id=\"generated-cell-control\" class=\"generated-control\"><td class=\"filler\">" + FILLER + "</td></tr></table>\n" +
        pair("indent", "", "", NOWRAP + "; text-indent: 12px", "Total 40.00") +
        tight("indent-control", "", "", NOWRAP, "Total 40.00") +
        withControl("percent-indent", "rtl", "", NOWRAP + "; text-indent: 50%", "40.00 USD", "40.00") +
        withControl("rtl-negative-indent", "rtl", "", NOWRAP + "; text-indent: -2px", "40.00 USD", "40.00") +
        withControl("rtl-normal", "rtl", "", "", "40.00 USD", "40.00") +
        withControl("rtl-element", "rtl", "", NOWRAP,
            "<span style=\"padding: 0 20px\">40.00 USD</span>", "<span style=\"padding: 0 20px\">40.00</span>") +
        withControl("rtl-inline-block", "rtl", "", NOWRAP, "40.00 USD " + INLINE_BLOCK, INLINE_BLOCK) +
        withControl("rtl-first-line", "rtl", "small-first-line", NOWRAP, "40.00 USD", "40.00") +
        withControl("rtl-first-letter", "rtl", "big-first-letter", NOWRAP, "40.00 USD", "40.00") +
        inside("<div class=\"small-first-line\">", "</div>",
            withControl("rtl-outer-first-line", "rtl", "", NOWRAP, "40.00 USD", "40.00")) +
        withTableClass("small-first-line", withControl("rtl-table-first-line", "rtl", "", NOWRAP, "40.00 USD", "40.00")) +
        withControl("rtl-max-width", "rtl", "", NOWRAP + "; max-width: 50px", "40.00 USD", "40.00") +
        inside("<div style=\"max-width: 300px\">", "</div>",
            withControl("rtl-outer-max-width", "rtl", "", NOWRAP, "40.00 USD", "40.00")) +
        inside("<ul style=\"list-style-position: inside; margin: 0; padding: 0\"><li>", "</li></ul>",
            withControl("rtl-list-marker", "rtl", "", NOWRAP, "40.00 USD", "40.00")) +
        inside("<table><tr><td><ul style=\"list-style-position: inside; margin: 0; padding: 0\"><li>", "</li></ul></td></tr></table>",
            withControl("rtl-list-in-table", "rtl", "", NOWRAP, "40.00 USD", "40.00")) +
        inside("<div style=\"display: inline-block\"><ul style=\"list-style-position: inside; margin: 0; padding: 0\"><li>", "</li></ul></div>",
            withControl("rtl-list-in-inline-block", "rtl", "", NOWRAP, "40.00 USD", "40.00")) +
        withControl("rtl-comment", "rtl", "", NOWRAP, "40.00 USD <!-- note --> ", "40.00") +
        withControl("rtl-fractional-letter-spacing", "rtl", "", NOWRAP + "; letter-spacing: calc(1px / 32)", "40.00 USD", "40.00") +
        withControl("rtl-negative-letter-spacing", "rtl", "", NOWRAP + "; letter-spacing: -0.3px", "40.00 USD", "40.00") +
        withControl("rtl-negative-word-spacing", "rtl", "", NOWRAP + "; word-spacing: -2px", "40.00 USD", "40.00") +
        withControl("rtl-kerned", "rtl", "", NOWRAP + "; font-family: KernFont; font-kerning: normal", "40.00 AVA", "40.00") +
        pair("page-count", "", "page-count", NOWRAP, "") + tight("page-count-control", "", " class=\"page-number\"", NOWRAP, "") +
        "</body></html>";

    /**
     * Columns lay out an absolute box early, while the ::first-line or
     * ::first-letter style of a block around them is applied, though the box's
     * containing block is outside that block.
     */
    private static String absoluteInColumns(String pseudo) {
        return "<html><head><style>\n" +
            "table { border-collapse: separate; border-spacing: 0; }\n" +
            "table.tight { width: 1px; }\n" +
            "td { padding: 0 4px; }\n" +
            ".columns { column-count: 2; }\n" +
            ".scope::" + pseudo + " { font-size: 8px; }\n" +
            "</style></head>\n" +
            "<body>\n" +
            inside("<div class=\"columns\"><div class=\"scope\"><div style=\"position: absolute; left: 0\">", "</div></div></div>",
                withControl("absolute", "rtl", "", NOWRAP, "40.00 USD", "40.00")) +
            "</body></html>";
    }

    private BlockBox rootBox;

    private BlockBox layout() throws IOException {
        if (rootBox == null) {
            rootBox = layout(HTML);
        }
        return rootBox;
    }

    private static BlockBox layout(String html) throws IOException {
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.useUnicodeBidiSplitter(new ICUBidiSplitter.ICUBidiSplitterFactory());
        builder.useUnicodeBidiReorderer(new ICUBidiReorderer());
        // Kerns AV, and only where font-kerning: normal asks for it.
        builder.useFont(() -> NoWrapMinWidthTest.class.getClassLoader().getResourceAsStream(
            "org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf"), "KernFont");
        builder.toStream(new ByteArrayOutputStream());
        try (PdfBoxRenderer renderer = builder.buildPdfRenderer()) {
            renderer.layout();
            return renderer.getRootBox();
        }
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
        // An inline-block sits in the inline content of its line.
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

    /** Absolute boxes are laid out in their own layer, outside the box tree. */
    private static Box findInLayers(Layer layer, String id) {
        Box found = findById(layer.getMaster(), id);
        for (int i = 0; found == null && i < layer.getChildren().size(); i++) {
            found = findInLayers(layer.getChildren().get(i), id);
        }
        return found;
    }

    private static void assertAbsoluteKeepsItsMinimum(String pseudo) throws IOException {
        Layer layer = layout(absoluteInColumns(pseudo)).getLayer();
        Box[] cells = new Box[3];
        String[] kinds = { "tight", "roomy", "control" };
        for (int i = 0; i < cells.length; i++) {
            cells[i] = findInLayers(layer, "absolute-" + kinds[i]);
            assertNotNull("no box for #absolute-" + kinds[i], cells[i]);
        }
        assertKeepsItsMinimum("absolute", cells[0], cells[1], cells[2]);
    }

    private Box cell(String id) throws IOException {
        Box box = findById(layout(), id);
        assertNotNull("no box for #" + id, box);
        return box;
    }

    /** The first cell of the row with the id. */
    private Box firstCell(String id) throws IOException {
        Box row = cell(id);
        assertTrue("#" + id + " has no cells", row.getChildCount() > 0);
        return row.getChild(0);
    }

    /** The squeezed cell is as wide as the roomy one and holds its text on one line that fits. */
    private void assertKeepsItsRoomyWidth(String id) throws IOException {
        Box tight = cell(id + "-tight");
        assertEquals("#" + id + "-tight content width", cell(id + "-roomy").getContentWidth(), tight.getContentWidth());
        assertFitsOnOneLine(id + "-tight");
    }

    /** The squeezed cell holds its text on one line that fits. */
    private void assertFitsOnOneLine(String id) throws IOException {
        Box cell = cell(id);
        assertEquals("#" + id + " line count", 1, cell.getChildCount());
        LineBox line = (LineBox) cell.getChild(0);
        assertTrue("#" + id + " line " + line.getContentWidth() + " wider than cell " + cell.getContentWidth(),
                line.getContentWidth() <= cell.getContentWidth());
    }

    /**
     * Content that can wrap, or whose maximum width may not measure its line,
     * keeps its current minimum: the width of its widest piece, held alone in the
     * control cell. The minimum leaves out text-indent, so indented cells are
     * compared with the same text unindented.
     */
    private static void assertKeepsItsMinimum(String id, Box tight, Box roomy, Box control) {
        assertTrue("#" + id + "-tight " + tight.getContentWidth() + " should be narrower than #" + id + "-roomy " +
                roomy.getContentWidth(), tight.getContentWidth() < roomy.getContentWidth());
        assertEquals("#" + id + "-tight content width", control.getContentWidth(), tight.getContentWidth());
    }

    private void assertKeepsItsMinimum(String id) throws IOException {
        assertKeepsItsMinimum(id, cell(id + "-tight"), cell(id + "-roomy"), cell(id + "-control"));
    }

    private void assertFirstCellKeepsItsMinimum(String id) throws IOException {
        assertKeepsItsMinimum(id, firstCell(id + "-tight"), firstCell(id + "-roomy"), firstCell(id + "-control"));
    }

    @Test
    public void testNoWrapTextSplitByBidiKeepsItsWholeLine() throws IOException {
        assertKeepsItsRoomyWidth("rtl");
    }

    /**
     * Comments split text into several boxes too. Clipped text split that way is
     * sized like the same text unsplit, which is sized for its whole line.
     */
    @Test
    public void testClippedTextSplitByCommentsIsSizedLikeUnsplitText() throws IOException {
        assertEquals("#clipped-split content width",
                cell("clipped-unsplit").getContentWidth(), cell("clipped-split").getContentWidth());
    }

    /** The table keeps a column at least as wide as its cell's minimum, whatever the cell's width. */
    @Test
    public void testNoWrapTextInACellWithAPercentageWidthFits() throws IOException {
        assertFitsOnOneLine("rtl-percentage-cell");
    }

    /** A block between the text and its cell can be sized in layout in ways the maximum doesn't measure. */
    @Test
    public void testTextInABlockInsideTheCellKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-block");
    }

    /** Generated tables size their columns differently. */
    @Test
    public void testTextInAnAnonymousCellKeepsItsMinimum() throws IOException {
        assertFirstCellKeepsItsMinimum("rtl-anonymous-cell");
    }

    @Test
    public void testTextInACellOfAnAnonymousTableKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-anonymous-table");
    }

    /** The maximum counts the spaces of generated content, which layout drops at the start of the line. */
    @Test
    public void testGeneratedCellKeepsItsMinimum() throws IOException {
        assertFirstCellKeepsItsMinimum("generated-cell");
    }

    /** Layout fits an indented first line differently from how the maximum measures it. */
    @Test
    public void testIndentedTextKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("indent");
    }

    /** A percentage indent resolves to 0 while the minimum is measured, and not in layout. */
    @Test
    public void testPercentageIndentKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("percent-indent");
    }

    /** The maximum subtracts a negative indent from every box, not only the first. */
    @Test
    public void testNegativeIndentKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-negative-indent");
    }

    @Test
    public void testWrappingTextKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-normal");
    }

    /** Each direction run of a padded element is charged the element's padding. */
    @Test
    public void testTextInAnElementKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-element");
    }

    @Test
    public void testTextWithAnInlineBlockKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-inline-block");
    }

    /** The maximum is measured without the ::first-line font. */
    @Test
    public void testFirstLineStyleKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-first-line");
    }

    /** The maximum is measured without the ::first-letter font. */
    @Test
    public void testFirstLetterStyleKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-first-letter");
    }

    /** The ::first-line style of a block around the table reaches the cell. */
    @Test
    public void testFirstLineStyleAroundTheTableKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-outer-first-line");
    }

    /** A table's ::first-line style reaches the text of its first row. */
    @Test
    public void testFirstLineStyleOfTheTableKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-table-first-line");
    }

    @Test
    public void testFirstLineStyleAppliedAroundColumnsKeepsItsMinimum() throws IOException {
        assertAbsoluteKeepsItsMinimum("first-line");
    }

    @Test
    public void testFirstLetterStyleAppliedAroundColumnsKeepsItsMinimum() throws IOException {
        assertAbsoluteKeepsItsMinimum("first-letter");
    }

    /** max-width caps the maximum but not the minimum. */
    @Test
    public void testMaxWidthKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-max-width");
    }

    @Test
    public void testMaxWidthAroundTheTableKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-outer-max-width");
    }

    /** An inside list marker indents the first line, which can be in a table cell of the list item. */
    @Test
    public void testInsideListMarkerKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-list-marker");
    }

    /** A table around the list measures the cell before the list item's layout sets its marker. */
    @Test
    public void testInsideListMarkerInATableKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-list-in-table");
    }

    /** So does an inline-block around the list. */
    @Test
    public void testInsideListMarkerInAnInlineBlockKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-list-in-inline-block");
    }

    /** The comment leaves an empty last box, so the maximum keeps the trailing space. */
    @Test
    public void testTextEndingInAnEmptyBoxKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-comment");
    }

    /** Spacing of a fraction of a dot is rounded differently while measuring than in layout. */
    @Test
    public void testFractionalLetterSpacingKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-fractional-letter-spacing");
    }

    /** Negative spacing is truncated apart from the text width while measuring, and with it in layout. */
    @Test
    public void testNegativeLetterSpacingKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-negative-letter-spacing");
    }

    /** Negative spacing is truncated apart from the text width while measuring, and with it in layout. */
    @Test
    public void testNegativeWordSpacingKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-negative-word-spacing");
    }

    /** Kerned text is measured whole while measuring, and kerned by word and trimmed in layout. */
    @Test
    public void testKernedTextKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("rtl-kerned");
    }

    /** Page counters are measured with a placeholder wider than the number printed. */
    @Test
    public void testPageCounterKeepsItsMinimum() throws IOException {
        assertKeepsItsMinimum("page-count");
    }
}
