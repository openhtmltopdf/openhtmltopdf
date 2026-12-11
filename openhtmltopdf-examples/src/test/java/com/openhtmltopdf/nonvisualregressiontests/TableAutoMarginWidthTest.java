package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.junit.BeforeClass;
import org.junit.Test;

import com.openhtmltopdf.css.style.CssContext;
import com.openhtmltopdf.pdfboxout.PdfBoxRenderer;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.render.BlockBox;
import com.openhtmltopdf.render.Box;
import com.openhtmltopdf.visualtest.TestSupport;

/**
 * A table with a fixed width and auto horizontal margins keeps its width and is
 * centred, in both border models. With collapsed borders the width counts the
 * table's border, half of the outer collapsed borders (#316). With
 * box-sizing: border-box the auto margins leave room for the border-box width,
 * also for an ordinary block.
 */
public class TableAutoMarginWidthTest {

    @BeforeClass
    public static void configure() {
        TestSupport.quietLogs();
    }

    /** Page content width: 600px page, no page margin. */
    private static final int PAGE_WIDTH = 600;
    private static final int TABLE_WIDTH = 400;

    private static final String TABLE =
        "<table id=\"t\"><tr><td id=\"a\">A</td><td id=\"b\">B</td></tr></table>";

    private static String html(String tableCss, String extraCss, String body) {
        return "<html><head><style>\n" +
            "@page { size: " + PAGE_WIDTH + "px 400px; margin: 0; }\n" +
            "body { margin: 0; font-family: sans-serif; font-size: 10px; }\n" +
            "table { width: " + TABLE_WIDTH + "px; " + tableCss + " }\n" +
            "td { border: 2px solid black; padding: 0; }\n" +
            extraCss + "\n" +
            "</style></head>\n" +
            "<body>" + body + "</body></html>";
    }

    private static final class Result {
        Box box;
        Box a;
        Box b;
        CssContext ctx;
        int dotsPerPixel;

        int x() {
            return box.getAbsX() + (int) box.getMargin(ctx).left();
        }
    }

    private static Result layout(String tableCss) throws IOException {
        return layout(tableCss, "", TABLE);
    }

    private static Result layout(String tableCss, String extraCss, String body) throws IOException {
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html(tableCss, extraCss, body), null);
        builder.toStream(new ByteArrayOutputStream());
        try (PdfBoxRenderer renderer = builder.buildPdfRenderer()) {
            renderer.layout();
            BlockBox root = renderer.getRootBox();
            Result r = new Result();
            r.box = findById(root, "t");
            r.a = findById(root, "a");
            r.b = findById(root, "b");
            r.ctx = renderer.getSharedContext().newLayoutContextInstance();
            r.dotsPerPixel = renderer.getSharedContext().getDotsPerPixel();
            assertNotNull(r.box);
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
        assertCentred(tableCss, "", TABLE);
    }

    private static void assertCentred(String tableCss, String extraCss, String body) throws IOException {
        Result r = layout(tableCss, extraCss, body);
        int dpp = r.dotsPerPixel;
        int pageWidth = PAGE_WIDTH * dpp;
        int width = TABLE_WIDTH * dpp;

        assertEquals("border box width", width, r.box.getBorderBoxWidth(r.ctx));
        assertEquals("left margin", (pageWidth - width) / 2, (int) r.box.getMargin(r.ctx).left());
        assertEquals("x", (pageWidth - width) / 2, r.x());
        if (r.a != null) {
            // Two equal columns sharing the width.
            assertEquals("cell widths", r.a.getWidth(), r.b.getWidth(), dpp);
        }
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
        assertCentred("margin-left: auto; margin-right: auto; border-collapse: collapse;",
            "td { width: 200px; }", TABLE);
    }

    @Test
    public void testCollapsedBordersAutoMarginsRtl() throws IOException {
        assertCentred("margin-left: auto; margin-right: auto; border-collapse: collapse; direction: rtl;");
    }

    @Test
    public void testCollapsedBordersNoAutoMargins() throws IOException {
        Result r = layout("margin-left: 0; border-collapse: collapse;");
        assertEquals("table border box width", TABLE_WIDTH * r.dotsPerPixel, r.box.getBorderBoxWidth(r.ctx));
        assertEquals("cell widths", r.a.getWidth(), r.b.getWidth(), r.dotsPerPixel);
    }

    /**
     * One auto margin next to a fixed one: the table is as wide and placed as in the
     * separated border model, which #316 did not change.
     */
    @Test
    public void testCollapsedBordersOneAutoMargin() throws IOException {
        for (String margins : new String[] {
                "margin-left: 50px; margin-right: auto;",
                "margin-left: auto; margin-right: 50px;" }) {
            Result separate = layout(margins + " border-collapse: separate; border-spacing: 0;");
            Result collapse = layout(margins + " border-collapse: collapse;");

            assertEquals(margins + " width as separated",
                separate.box.getBorderBoxWidth(separate.ctx), collapse.box.getBorderBoxWidth(collapse.ctx));
            assertEquals(margins + " x", separate.x(), collapse.x());
        }
    }

    @Test
    public void testBorderBoxCollapsedBordersAutoMargins() throws IOException {
        assertCentred("margin: 0 auto; border-collapse: collapse; box-sizing: border-box; border: 6px solid red;");
    }

    @Test
    public void testBorderBoxSeparatedBordersAutoMargins() throws IOException {
        assertCentred("margin: 0 auto; border-collapse: separate; border-spacing: 0;"
            + " box-sizing: border-box; border: 6px solid red; padding: 4px;");
    }

    @Test
    public void testBorderBoxBlockAutoMargins() throws IOException {
        assertCentred("", "div { width: " + TABLE_WIDTH + "px; height: 10px; margin: 0 auto;"
            + " box-sizing: border-box; border: 6px solid red; padding: 0 10px; }", "<div id=\"t\"></div>");
    }
}
