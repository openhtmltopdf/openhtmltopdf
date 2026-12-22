package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.awt.Rectangle;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.io.IOUtils;
import org.junit.BeforeClass;
import org.junit.Test;

import com.openhtmltopdf.css.constants.CSSName;
import com.openhtmltopdf.css.style.CalculatedStyle;
import com.openhtmltopdf.layout.Layer;
import com.openhtmltopdf.pdfboxout.PdfBoxRenderer;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.render.BlockBox;
import com.openhtmltopdf.render.Box;
import com.openhtmltopdf.render.InlineLayoutBox;
import com.openhtmltopdf.render.LineBox;
import com.openhtmltopdf.render.PageBox;
import com.openhtmltopdf.visualtest.TestSupport;

/**
 * Tests display: flex and inline-flex.
 */
public class FlexboxTest {
    private static final double DOTS_PER_PIXEL = 20;

    private final Map<String, Rectangle> rects = new HashMap<>();
    private final Map<String, CalculatedStyle> styles = new HashMap<>();
    private List<PageBox> pages;

    @BeforeClass
    public static void configure() {
        TestSupport.quietLogs();
    }

    /* Geometry */

    /**
     * Compares every box with an id with where Chrome puts it. The .chrome.txt files hold
     * the getBoundingClientRect() of these elements in Chrome, for the same document with
     * a doctype and Karla-Bold.ttf as TestFont.
     */
    private void assertAsInChrome(String name) throws IOException {
        layout(resource(name + ".html"));

        List<String> problems = new ArrayList<>();
        String[] lines = resource(name + ".chrome.txt").trim().split("\n");
        for (String line : lines) {
            String[] parts = line.trim().split(" ");
            Rectangle rect = rects.get(parts[0]);
            if (rect == null) {
                problems.add("no box: " + line);
                continue;
            }
            int[] actual = { rect.x, rect.y, rect.width, rect.height };
            for (int i = 0; i < 4; i++) {
                if (Math.abs(actual[i] / DOTS_PER_PIXEL - Double.parseDouble(parts[i + 1])) > 1) {
                    problems.add("Chrome: " + line + ", ours: " + rect.x / DOTS_PER_PIXEL + " " +
                        rect.y / DOTS_PER_PIXEL + " " + rect.width / DOTS_PER_PIXEL + " " +
                        rect.height / DOTS_PER_PIXEL);
                    break;
                }
            }
        }
        assertTrue(lines.length + " boxes, different: " + String.join("\n", problems), problems.isEmpty());
        assertTrue(lines.length > 50);
    }

    @Test
    public void testJustifyContent() throws IOException {
        assertAsInChrome("justify");
    }

    @Test
    public void testAlignItemsAndSelf() throws IOException {
        assertAsInChrome("align");
    }

    @Test
    public void testWrapAndAlignContent() throws IOException {
        assertAsInChrome("wrap");
    }

    @Test
    public void testColumns() throws IOException {
        assertAsInChrome("column");
    }

    @Test
    public void testItemsOfAllKinds() throws IOException {
        assertAsInChrome("mixed");
    }

    /**
     * Overflow in every direction, intrinsic sizes, flex-basis against width and
     * max-width, a negative calc() gap, boxes positioned in a stretched item, and
     * baselines without text.
     */
    @Test
    public void testEdgeCases() throws IOException {
        assertAsInChrome("edge");
    }

    @Test(timeout = 20000)
    public void testHugeValues() throws IOException {
        String huge = "999999999999999999999999999999999999999";
        for (String style : new String[] {
                "flex-grow: " + huge, "flex: 1 " + huge + " 900px", "flex: 1 1 " + huge + "px",
                "flex: 1 1 " + huge + "%", "flex: 1; min-width: " + huge + "px", "flex: 1; max-width: " + huge + "px" }) {
            for (String direction : new String[] { "row", "column; height: 100px", "column; width: 0", "row; width: 0" }) {
                layout(page(9000, "", "<div class='f' style='flex-direction: " + direction + "'><i id='a' style='" +
                    style + "'>a</i><i style='" + style + "'>b</i><i>c</i></div>"));
                assertNotNull(rects.get("a"));
            }
        }
    }

    @Test
    public void testFlexibleLengths() throws IOException {
        layout(page(9000, "width: 600px",
            "<div class='f'><i id='a1' style='flex: 1'/><i id='a2' style='flex: 2'/><i id='a3' style='flex: 1'/></div>" +
            // The factors add up to less than 1, so space is left.
            "<div class='f'><i id='b1' style='flex: 0.2'/><i id='b2' style='flex: 0.3'/></div>" +
            // Violated limits freeze first, the rest shares what is left.
            "<div class='f'><i id='c1' style='flex: 1; max-width: 80px'/><i id='c2' style='flex: 1'/>" +
            "<i id='c3' style='flex: 1; min-width: 300px'/></div>" +
            // Shrinking is weighted by the base size.
            "<div class='f'><i id='d1' style='width: 600px'/><i id='d2' style='width: 300px'/>" +
            "<i id='d3' style='width: 100px; flex-shrink: 0'/></div>" +
            // Nothing is lost to rounding.
            "<div class='f' style='width: 100px'><i id='e1' style='flex: 1'/><i id='e2' style='flex: 1'/>" +
            "<i id='e3' style='flex: 1'/></div>"));
        assertWidths(150, "a1", "a3");
        assertWidths(300, "a2", "c3");
        assertWidths(120, "b1");
        assertWidths(180, "b2");
        assertWidths(80, "c1");
        assertWidths(220, "c2");
        assertWidths(333.3, "d1");
        assertWidths(166.7, "d2");
        assertWidths(100, "d3");
        assertEquals(100 * DOTS_PER_PIXEL, rects.get("e1").width + rects.get("e2").width + rects.get("e3").width, 0);
    }

    @Test
    public void testAutomaticMinimumSize() throws IOException {
        layout(page(9000, "width: 600px",
            "<div class='f' style='width: 50px'><i id='content'>Unbreakableword</i></div>" +
            "<div class='f' style='width: 50px'><i id='zero' style='min-width: 0'>Unbreakableword</i></div>" +
            "<div class='f' style='width: 50px'><i id='hidden' style='overflow: hidden'>Unbreakableword</i></div>"));
        assertTrue(rects.get("content").width > 90 * DOTS_PER_PIXEL);
        assertWidths(50, "zero", "hidden");
    }

    /**
     * The least width of a container has room for items that do not shrink (CSS Flexbox
     * 9.9.3). Chrome lets them overflow.
     */
    @Test
    public void testLeastWidthFitsItemsThatDoNotShrink() throws IOException {
        layout(page(9000, "", "<div style='width: 10px'><div class='f' id='f' style='display: inline-flex'>" +
            "<i id='a' style='flex: none'>no shrinking</i><i id='b'>may shrink</i></div></div>"));
        assertTrue(rects.get("a").width > 70 * DOTS_PER_PIXEL);
        assertEquals(rects.get("f").width, rects.get("a").width + rects.get("b").width, 1);
    }

    private void assertWidths(double expected, String... ids) {
        for (String id : ids) {
            assertEquals(id, expected, rects.get(id).width / DOTS_PER_PIXEL, 0.1);
        }
    }

    /* Page breaks, on pages that hold ten lines */

    private static String lines(int count) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < count; i++) {
            result.append("line<br/>");
        }
        return result.toString();
    }

    private static String spacer(int lines) {
        return "<div style='height: " + lines * 16 + "px'></div>";
    }

    private static String page(int height, String body, String content) {
        return "<html><head><style>@page { size: 640px " + height + "px; margin: 20px; } " +
            "body { margin: 0; font: 12px/16px TestFont; " + body + " } .f { display: flex; } i { font-style: normal; }" +
            "</style></head><body>" + content + "</body></html>";
    }

    private void layoutPaged(String content) throws IOException {
        layout(page(200, "", content));
    }

    private void assertAt(String id, int page, double y) {
        Rectangle rect = rects.get(id);
        PageBox first = null;
        for (PageBox candidate : pages) {
            if (rect.y >= candidate.getTop() && rect.y < candidate.getBottom()) {
                first = candidate;
            }
        }
        assertNotNull(id + " is on a page", first);
        assertEquals("page of " + id, page, first.getPageNo());
        assertEquals("position of " + id, y, (rect.y - first.getTop()) / DOTS_PER_PIXEL, 0.1);
    }

    @Test
    public void testTallItemsBreakSideBySide() throws IOException {
        layoutPaged(spacer(5) + "<div class='f' id='f'><i id='a'>" + lines(12) + "</i><i id='b'>" + lines(2) + "</i></div>" +
            "<div id='after'>after</div>");
        assertAt("a", 0, 80);
        assertAt("b", 0, 80);
        assertEquals(rects.get("a").height, rects.get("b").height);
        assertAt("after", 1, 7 * 16);
    }

    @Test
    public void testFirstLineMovesWithContainer() throws IOException {
        layoutPaged("<div style='height: 155px'></div><div class='f' id='f'><i id='a'>one</i><i id='b'>" + lines(3) + "</i></div>");
        assertAt("f", 1, 0);
        assertAt("a", 1, 0);
        assertAt("b", 1, 0);
    }

    @Test
    public void testFlexLineIsNotSplitByAvoid() throws IOException {
        layoutPaged(spacer(4) + "<div class='f' id='f' style='flex-wrap: wrap; row-gap: 10px'>" +
            "<i id='a' style='flex: 0 0 60%'>" + lines(4) + "</i>" +
            "<i id='b' style='flex: 0 0 60%; break-inside: avoid'>" + lines(4) + "</i>" +
            "<i id='c'>" + lines(1) + "</i></div>");
        assertAt("f", 0, 64);
        assertAt("a", 0, 64);
        assertAt("b", 1, 0);
        assertAt("c", 1, 0);
    }

    @Test
    public void testGapEndsAtPageBreak() throws IOException {
        layoutPaged("<div class='f' style='flex-wrap: wrap; gap: 20px'>" +
            "<i id='a' style='flex: 0 0 60%'>" + lines(9) + "</i><i id='b' style='flex: 0 0 60%'>one</i></div>" +
            "<div class='f' style='break-before: page; flex-direction: column; gap: 20px'>" +
            "<i id='c'>" + lines(9) + "</i><i id='d'>one</i></div>");
        assertAt("b", 1, 0);
        assertAt("c", 2, 0);
        assertAt("d", 3, 0);
    }

    @Test
    public void testGapEndsAboveFootnotes() throws IOException {
        for (String direction : new String[] { "row; flex-wrap: wrap", "column" }) {
            layoutPaged("<style>.fn { float: footnote; }</style><div class='f' style='gap: 20px; flex-direction: " + direction +
                "'><i id='a' style='flex: 0 0 auto; width: 60%'>one<span class='fn'>" + lines(3) + "</span><br/>" + lines(5) +
                "</i><i id='b' style='flex: 0 0 auto; width: 60%; height: 10px'></i></div>");
            assertAt("a", 0, 0);
            assertAt("b", 1, 0);
        }
    }

    @Test
    public void testForcedBreaks() throws IOException {
        layoutPaged("<div class='f' style='flex-direction: column'><i id='a'>a</i><i id='b' style='break-before: page'>b</i>" +
            "<i id='c' style='break-after: page'>c</i><i id='d'>d</i></div>" +
            "<div class='f' style='flex-wrap: wrap'><i id='e' style='flex: 0 0 60%'>e</i>" +
            "<i id='g' style='flex: 0 0 60%; break-before: page'>g</i></div>");
        assertAt("a", 0, 0);
        assertAt("b", 1, 0);
        assertAt("c", 1, 16);
        assertAt("d", 2, 0);
        assertAt("e", 2, 16);
        assertAt("g", 3, 0);
    }

    @Test
    public void testColumnItemsAvoidBreaks() throws IOException {
        layoutPaged(spacer(3) + "<div class='f' style='flex-direction: column; gap: 5px'>" +
            "<i id='a' style='break-inside: avoid'>" + lines(5) + "</i>" +
            "<i id='b' style='break-inside: avoid'>" + lines(5) + "</i></div>");
        assertAt("a", 0, 48);
        assertAt("b", 1, 0);
    }

    @Test
    public void testColumnReverseKeepsDocumentOrderOfBoxes() throws IOException {
        layoutPaged("<div class='f' style='flex-direction: column-reverse'><i id='a'>a</i><i id='b'>b</i></div>");
        assertAt("b", 0, 0);
        assertAt("a", 0, 16);
        assertEquals("[a, b]", order.toString());
    }

    /**
     * Every kind of container nested, with a page break inside: the layouts must not
     * multiply with the depth.
     */
    @Test(timeout = 60000)
    public void testNestedContainers() throws IOException {
        String[] containers = {
            "", "align-items: center", "flex-wrap: wrap", "flex-direction: column",
            "flex-direction: column-reverse; justify-content: center; min-height: 20px" };
        for (String container : containers) {
            for (String avoid : new String[] { "", "; break-inside: avoid" }) {
                for (int before : new int[] { 0, 9 }) {
                    String inner = lines(12);
                    for (int depth = 0; depth < 25; depth++) {
                        inner = "<div class='f' style='" + container + avoid + "'><div style='flex: 1 0 auto; max-width: 100%'>" +
                            "<div>" + inner + "</div></div><i>side</i></div>";
                    }
                    layoutPaged(spacer(before) + inner);
                    assertTrue(pages.size() > 1);
                }
            }
        }
    }

    /* Properties */

    @Test
    public void testShorthands() throws IOException {
        String[][] cases = {
            // style, grow, shrink, basis
            { "flex: none", "0", "0", "auto" },
            { "flex: auto", "1", "1", "auto" },
            { "flex: initial", "0", "1", "auto" },
            { "flex: 2", "2", "1", "0%" },
            { "flex: 0", "0", "1", "0%" },
            { "flex: 2 3", "2", "3", "0%" },
            { "flex: 10%", "1", "1", "10%" },
            { "flex: 2 10%", "2", "1", "10%" },
            { "flex: 10% 2 3", "2", "3", "10%" },
            { "flex: 2 3 content", "2", "3", "content" },
            { "--b: 10%; flex: 2 3 var(--b)", "2", "3", "10%" },
            // Invalid, so the declaration before it stays.
            { "flex: 5 6 7%; flex: -1", "5", "6", "7%" },
            { "flex: 5 6 7%; flex: 1 10% 2", "5", "6", "7%" },
            { "flex: 5 6 7%; flex: 1 2 3 4", "5", "6", "7%" },
            { "flex: 5 6 7%; flex: 1 1 -10%", "5", "6", "7%" },
        };
        StringBuilder html = new StringBuilder();
        for (int i = 0; i < cases.length; i++) {
            html.append("<div id='c").append(i).append("' style='").append(cases[i][0]).append("'>x</div>");
        }
        html.append("<div id='flow' style='flex-flow: wrap column-reverse'>x</div>")
            .append("<div id='flow2' style='flex-flow: wrap row; flex-flow: row column'>x</div>")
            .append("<div id='flow3' style='flex-wrap: wrap; flex-flow: column'>x</div>")
            .append("<div id='gap' style='gap: 1px 2px'>x</div>")
            .append("<div id='gap1' style='gap: 3px; row-gap: -1px'>x</div>");
        layout(page(9000, "", html.toString()));

        for (int i = 0; i < cases.length; i++) {
            CalculatedStyle style = styles.get("c" + i);
            assertEquals(cases[i][0], Float.parseFloat(cases[i][1]), style.asFloat(CSSName.FLEX_GROW), 0);
            assertEquals(cases[i][0], Float.parseFloat(cases[i][2]), style.asFloat(CSSName.FLEX_SHRINK), 0);
            assertEquals(cases[i][0], cases[i][3], style.asString(CSSName.FLEX_BASIS).replace(".0%", "%"));
        }
        assertValues("flow", "column-reverse", "wrap");
        assertValues("flow2", "row", "wrap");
        assertValues("flow3", "column", "nowrap");
        assertEquals("1.0px", px("gap", CSSName.ROW_GAP));
        assertEquals("2.0px", px("gap", CSSName.COLUMN_GAP));
        assertEquals("3.0px", px("gap1", CSSName.ROW_GAP));
    }

    private void assertValues(String id, String direction, String wrap) {
        assertEquals(direction, styles.get(id).asString(CSSName.FLEX_DIRECTION));
        assertEquals(wrap, styles.get(id).asString(CSSName.FLEX_WRAP));
    }

    private String px(String id, CSSName name) {
        return styles.get(id).asFloat(name) + "px";
    }

    /* Layout and lookup */

    private final List<String> order = new ArrayList<>();

    private String resource(String name) throws IOException {
        try (InputStream in = FlexboxTest.class.getResourceAsStream("/flexbox/" + name)) {
            return new String(IOUtils.toByteArray(in), StandardCharsets.UTF_8);
        }
    }

    private void layout(String html) throws IOException {
        rects.clear();
        styles.clear();
        order.clear();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.useFont(() -> FlexboxTest.class.getResourceAsStream("/visualtest/html/fonts/Karla-Bold.ttf"), "TestFont");
        builder.toStream(new ByteArrayOutputStream());
        try (PdfBoxRenderer renderer = builder.buildPdfRenderer()) {
            renderer.layout();
            pages = new ArrayList<>(renderer.getRootBox().getLayer().getPages());
            collect(renderer.getRootBox());
            collectPositioned(renderer.getRootBox().getLayer());
            renderer.createPDF();
        }
    }

    private void collectPositioned(Layer layer) {
        for (Layer child : layer.getChildren()) {
            if (child.getMaster().getStyle().isAbsolute()) {
                collect(child.getMaster());
            }
            collectPositioned(child);
        }
    }

    private void collect(Box box) {
        if (box instanceof BlockBox && box.getElement() != null && !box.isAnonymous() &&
            box.getPseudoElementOrClass() == null && box.getElement().hasAttribute("id")) {
            String id = box.getElement().getAttribute("id");
            if (rects.put(id, box.getPaintingBorderEdge(null)) == null) {
                order.add(id);
            }
            styles.put(id, box.getStyle());
        }
        for (Box child : box.getChildren()) {
            collect(child);
        }
        if (box instanceof InlineLayoutBox) {
            for (Object child : ((InlineLayoutBox) box).getInlineChildren()) {
                if (child instanceof Box) {
                    collect((Box) child);
                }
            }
        } else if (box instanceof LineBox) {
            for (Box child : ((LineBox) box).getNonFlowContent()) {
                if (child.getStyle().isFloated()) {
                    collect(child);
                }
            }
        }
    }
}
