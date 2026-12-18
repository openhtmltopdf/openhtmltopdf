package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.awt.Rectangle;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.junit.BeforeClass;
import org.junit.Test;

import com.openhtmltopdf.bidi.support.ICUBidiReorderer;
import com.openhtmltopdf.bidi.support.ICUBidiSplitter;
import com.openhtmltopdf.css.style.CssContext;
import com.openhtmltopdf.pdfboxout.PdfBoxRenderer;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.render.BlockBox;
import com.openhtmltopdf.render.Box;
import com.openhtmltopdf.visualtest.TestSupport;

/**
 * A table places its cells. Moving a right-to-left block to the start of its
 * container must not move a table cell as well: a cell with a width would land
 * outside its table, and a repeated header's cells, laid out before the column
 * widths are known, would keep a stale offset. Regression from #307.
 */
public class RtlTableCellPositionTest {

    @BeforeClass
    public static void configure() {
        TestSupport.quietLogs();
    }

    private static final String HTML =
        "<html><head><style>\n" +
        "table { width: 300px; border-collapse: separate; border-spacing: 0; background: #dbe7f5; margin-bottom: 16px; }\n" +
        "td, th { padding: 0 4px; border: 1px solid #333; }\n" +
        "th { text-align: start; }\n" +
        "</style></head>\n" +
        "<body>\n" +
        "  <table id=\"sized\" dir=\"rtl\"><tr>\n" +
        "    <td id=\"sized-a\">Apple</td><td id=\"sized-b\">Pear</td><td id=\"sized-c\" style=\"width: 80px\">3</td>\n" +
        "  </tr></table>\n" +
        "  <table id=\"paged\" dir=\"rtl\" style=\"-fs-table-paginate: paginate\">\n" +
        "    <thead><tr><th id=\"head-a\">Fruit</th><th id=\"head-b\">Count</th></tr></thead>\n" +
        "    <tbody><tr><td id=\"body-a\">Plum</td><td id=\"body-b\">12</td></tr></tbody>\n" +
        "  </table>\n" +
        "</body></html>";

    private BlockBox rootBox;
    private CssContext ctx;

    private BlockBox layout() throws IOException {
        if (rootBox == null) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withHtmlContent(HTML, null);
            builder.useUnicodeBidiSplitter(new ICUBidiSplitter.ICUBidiSplitterFactory());
            builder.useUnicodeBidiReorderer(new ICUBidiReorderer());
            builder.toStream(new ByteArrayOutputStream());
            try (PdfBoxRenderer renderer = builder.buildPdfRenderer()) {
                renderer.layout();
                rootBox = renderer.getRootBox();
                ctx = renderer.getSharedContext().newLayoutContextInstance();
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
        return null;
    }

    private Rectangle border(String id) throws IOException {
        Box box = findById(layout(), id);
        assertNotNull("no box for #" + id, box);
        return box.getBorderEdge(box.getAbsX(), box.getAbsY(), ctx);
    }

    @Test
    public void testCellWithWidthStaysInsideItsTable() throws IOException {
        Rectangle table = border("sized");
        for (String id : new String[] { "sized-a", "sized-b", "sized-c" }) {
            Rectangle cell = border(id);
            assertTrue("#" + id + " " + cell + " outside table " + table,
                    cell.x >= table.x && cell.x + cell.width <= table.x + table.width);
        }
        // Right to left: the first cell is at the right edge, the sized one at the left.
        assertEquals("#sized-a right edge", table.x + table.width, border("sized-a").x + border("sized-a").width);
        assertEquals("#sized-c left edge", table.x, border("sized-c").x);
    }

    @Test
    public void testRepeatedHeaderCellsLineUpWithTheirColumns() throws IOException {
        assertEquals("#head-a x", border("body-a").x, border("head-a").x);
        assertEquals("#head-b x", border("body-b").x, border("head-b").x);
    }
}
