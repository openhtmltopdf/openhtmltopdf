package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.junit.BeforeClass;
import org.junit.Test;

import com.openhtmltopdf.css.style.CssContext;
import com.openhtmltopdf.newtable.TableBox;
import com.openhtmltopdf.newtable.TableCellBox;
import com.openhtmltopdf.pdfboxout.PdfBoxRenderer;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.render.BlockBox;
import com.openhtmltopdf.render.Box;
import com.openhtmltopdf.visualtest.TestSupport;

/**
 * A table with a fixed width and auto horizontal margins keeps its width and is
 * centred, in both border models. With collapsed borders the width counts the
 * table's border, half of the outer collapsed borders (#316).
 */
public class TableAutoMarginWidthTest {

    @BeforeClass
    public static void configure() {
        TestSupport.quietLogs();
    }

    /** Page content width: 600px page, no page margin. */
    private static final int PAGE_WIDTH = 600;
    private static final int TABLE_WIDTH = 400;

    private static String html(String tableCss) {
        return "<html><head><style>\n" +
            "@page { size: " + PAGE_WIDTH + "px 400px; margin: 0; }\n" +
            "body { margin: 0; font-family: sans-serif; font-size: 10px; }\n" +
            "table { width: " + TABLE_WIDTH + "px; " + tableCss + " }\n" +
            "td { border: 2px solid black; padding: 0; }\n" +
            "</style></head>\n" +
            "<body><table id=\"t\"><tr><td id=\"a\">A</td><td id=\"b\">B</td></tr></table></body></html>";
    }

    private static final class Result {
        TableBox table;
        TableCellBox a;
        TableCellBox b;
        CssContext ctx;
        int dotsPerPixel;
    }

    private static Result layout(String tableCss) throws IOException {
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html(tableCss), null);
        builder.toStream(new ByteArrayOutputStream());
        try (PdfBoxRenderer renderer = builder.buildPdfRenderer()) {
            renderer.layout();
            BlockBox root = renderer.getRootBox();
            Result r = new Result();
            r.table = (TableBox) findById(root, "t");
            r.a = (TableCellBox) findById(root, "a");
            r.b = (TableCellBox) findById(root, "b");
            r.ctx = renderer.getSharedContext().newLayoutContextInstance();
            r.dotsPerPixel = renderer.getSharedContext().getDotsPerPixel();
            assertNotNull(r.table);
            assertNotNull(r.a);
            assertNotNull(r.b);
            return r;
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
        return null;
    }

    private static void assertCentred(String tableCss) throws IOException {
        Result r = layout(tableCss);
        int dpp = r.dotsPerPixel;
        int pageWidth = PAGE_WIDTH * dpp;
        int tableWidth = TABLE_WIDTH * dpp;

        assertEquals("table border box width", tableWidth, r.table.getBorderBoxWidth(r.ctx));
        assertEquals("table left margin", (pageWidth - tableWidth) / 2, (int) r.table.getMargin(r.ctx).left());
        assertEquals("table x", (pageWidth - tableWidth) / 2, r.table.getAbsX() + (int) r.table.getMargin(r.ctx).left());
        // Two equal columns sharing the width.
        assertEquals("cell widths", r.a.getWidth(), r.b.getWidth(), dpp);
    }

    @Test
    public void testCollapsedBordersAutoMargins() throws IOException {
        assertCentred("margin-left: auto; margin-right: auto; border-collapse: collapse;");
    }

    @Test
    public void testSeparatedBordersAutoMargins() throws IOException {
        assertCentred("margin-left: auto; margin-right: auto; border-collapse: separate; border-spacing: 0;");
    }

    @Test
    public void testCollapsedBordersAutoMarginsFixedCellWidths() throws IOException {
        assertCentred("margin-left: auto; margin-right: auto; border-collapse: collapse; } td { width: 200px;");
    }

    @Test
    public void testCollapsedBordersNoAutoMargins() throws IOException {
        Result r = layout("margin-left: 0; border-collapse: collapse;");
        assertEquals("table border box width", TABLE_WIDTH * r.dotsPerPixel, r.table.getBorderBoxWidth(r.ctx));
        assertEquals("cell widths", r.a.getWidth(), r.b.getWidth(), r.dotsPerPixel);
    }
}
