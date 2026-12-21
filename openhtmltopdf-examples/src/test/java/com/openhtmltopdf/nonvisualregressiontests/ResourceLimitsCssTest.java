package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import javax.xml.parsers.DocumentBuilderFactory;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import com.openhtmltopdf.outputdevice.helper.RenderLimits;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.testlistener.PrintingRunner;

/**
 * Small style sheets that used to make a render run without end, exhaust the heap
 * or overflow the stack. Each test has a timeout.
 */
@RunWith(PrintingRunner.class)
public class ResourceLimitsCssTest {
    private static final String HEAD =
        "<html><head><style>@page { size: 300px 300px; margin: 0 } body { margin: 0 }\n";

    /**
     * Each custom property used the next one twice, so the value doubled per
     * property; 28 of them filled the heap. Too long a value is now invalid.
     */
    @Test(timeout = 20_000)
    public void testVarDoublingChain() throws IOException {
        StringBuilder css = new StringBuilder(":root {");
        for (int i = 0; i < 40; i++) {
            css.append("--v").append(i).append(": var(--v").append(i + 1).append(") var(--v").append(i + 1).append(");");
        }
        css.append("--v40: 1px; }\n");
        css.append("div { margin: var(--v0); width: calc(var(--v0)); height: 10px; background: blue }");

        assertEquals(1, pages(HEAD + css + "</style></head><body><div></div><div></div></body></html>"));
    }

    /**
     * Each custom property used the next one ten times and was resolved anew for
     * every use: ten properties took for ever. A resolved property is reused.
     */
    @Test(timeout = 20_000)
    public void testVarFanOut() throws IOException {
        StringBuilder css = new StringBuilder(":root {");
        for (int i = 0; i < 12; i++) {
            css.append("--v").append(i).append(':');
            for (int j = 0; j < 10; j++) {
                css.append(" var(--u, var(--v").append(i + 1).append("))");
            }
            css.append(';');
        }
        css.append("--v12: 0; }\n");
        css.append("div { margin: var(--v0); height: 10px; background: blue }");

        assertEquals(1, pages(HEAD + css + "</style></head><body><div></div></body></html>"));
    }

    /**
     * A long chain of custom properties, each referring to the next, overflowed
     * the stack. Past the nesting limit the reference is invalid.
     */
    @Test(timeout = 20_000)
    public void testVarLongChain() throws IOException {
        StringBuilder css = new StringBuilder(":root {");
        for (int i = 0; i < 20_000; i++) {
            css.append("--v").append(i).append(":var(--u, var(--v").append(i + 1).append("));");
        }
        css.append("--v20000: 1px; }\n");
        css.append("div { margin: var(--v0); height: 10px; background: blue }");

        assertEquals(1, pages(HEAD + css + "</style></head><body><div></div></body></html>"));
    }

    /**
     * A custom property first reached past the nesting limit was kept as
     * invalid, also for a later reference that reaches it directly.
     */
    @Test(timeout = 20_000)
    public void testVarDepthLimitNotKept() throws IOException {
        StringBuilder css = new StringBuilder(":root {");
        for (int i = 0; i < 55; i++) {
            css.append("--v").append(i).append(": var(--v").append(i + 1).append(");");
        }
        css.append("--v55: 1000px; }\n");
        css.append("#a { height: var(--v0) } #b { height: var(--v50) }");

        // #a is too deep and has no height; #b is 1000px high, four pages.
        assertEquals(4, pages(HEAD + css + "</style></head><body><div id='a'></div><div id='b'></div></body></html>"));

        // Such values are kept per level, so a fan-out past the limit stays fast.
        css = new StringBuilder(":root {");
        for (int i = 0; i < 70; i++) {
            css.append("--v").append(i).append(':');
            for (int j = 0; j < 10; j++) {
                css.append(" var(--u, var(--v").append(i + 1).append("))");
            }
            css.append(';');
        }
        css.append("--v70: 0; }\n");
        css.append("#a { margin: var(--v0) } #b { margin: var(--v30) } #c { margin: var(--v60) }");
        assertEquals(1, pages(HEAD + css + "</style></head><body><div id='a'></div><div id='b'></div><div id='c'></div></body></html>"));
    }

    /**
     * Every nested element that declared a custom property copied all the
     * inherited ones, levels times properties. An element now keeps only its own
     * and refers to its parent's.
     */
    @Test(timeout = 30_000)
    public void testManyInheritedCustomProperties() throws Exception {
        StringBuilder css = new StringBuilder(":root {");
        for (int i = 0; i < 100_000; i++) {
            css.append("--p").append(i).append(":rgb(0,0,").append(i % 256).append(");");
        }
        css.append("} div { --own: 1; color: var(--p99999) }");

        // Built in memory: the XML parser of newer JDKs allows only 100 levels.
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        Element html = (Element) doc.appendChild(doc.createElement("html"));
        Element head = (Element) html.appendChild(doc.createElement("head"));
        head.appendChild(doc.createElement("style")).setTextContent(css.toString());
        Element parent = (Element) html.appendChild(doc.createElement("body"));
        for (int i = 0; i < 600; i++) {
            parent = (Element) parent.appendChild(doc.createElement("div"));
        }
        parent.setTextContent("x");

        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withW3cDocument(doc, null);
        // Deeper than the default document depth limit, which this test is not about.
        builder.useRenderLimits(RenderLimits.DEFAULT.withMaxDocumentDepth(1000));
        builder.toStream(os);
        builder.testMode(true);
        builder.run();
        try (PDDocument pdf = Loader.loadPDF(os.toByteArray())) {
            assertEquals(1, pdf.getNumberOfPages());
        }
    }

    /**
     * Deeply nested calc(), min() and parentheses overflowed the stack while the
     * style sheet was parsed. Past the nesting limit the declaration is dropped.
     */
    @Test(timeout = 20_000)
    public void testNestedCalc() throws IOException {
        assertEquals(1, pages(HEAD +
            "#a { width: " + nest("calc(", "1px", ")", 5000) + " }\n" +
            "#b { width: " + nest("min(", "1px", ", 2px)", 5000) + " }\n" +
            "#c { width: calc(" + nest("(", "1px", ")", 10_000) + ") }\n" +
            "#d { width: calc(var(--x, " + nest("calc(", "1px", ")", 5000) + ")) }\n" +
            "#e { background-image: " + nest("f(", "1px", ")", 10_000) + " }\n" +
            "#f { width: calc(" + nest("calc(", "1px", ")", 3) + ") }\n" +
            "</style></head><body><div id='a'></div><div id='b'></div><div id='c'></div>" +
            "<div id='d'></div><div id='e'></div><div id='f'></div></body></html>"));
    }

    /**
     * Nested @layer blocks were bounded only by the layer name limit; raised,
     * they overflowed the stack. Past the nesting limit the block is dropped.
     */
    @Test(timeout = 20_000)
    public void testNestedLayerBlocks() throws IOException {
        String html = HEAD + repeat("@layer {", 20_000) + "div { color: red }" + repeat("}", 20_000) +
            "</style></head><body><div>x</div></body></html>";
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        builder.useRenderLimits(RenderLimits.DEFAULT.withMaxLayerNameLength(Integer.MAX_VALUE));
        builder.toStream(os);
        builder.testMode(true);
        builder.run();
        try (PDDocument doc = Loader.loadPDF(os.toByteArray())) {
            assertEquals(1, doc.getNumberOfPages());
        }
    }

    /**
     * A long product in calc() is a deep tree, which overflowed the stack when it
     * was checked, evaluated or written out.
     */
    @Test(timeout = 20_000)
    public void testLongCalcProduct() throws IOException {
        StringBuilder calc = new StringBuilder("calc(1px");
        for (int i = 0; i < 50_000; i++) {
            calc.append(" * 1");
        }
        calc.append(')');

        assertEquals(1, pages(HEAD + "div { width: " + calc + "; height: " + calc + " }" +
            "</style></head><body><div></div></body></html>"));
    }

    /**
     * Deeply nested :is(), :not(), :where() and :has() overflowed the stack while
     * the style sheet was parsed. Past the nesting limit the rule is dropped.
     */
    @Test(timeout = 20_000)
    public void testNestedSelectorFunctions() throws IOException {
        assertEquals(1, pages(HEAD +
            nest(":is(", "div", ")", 5000) + " { color: red }\n" +
            nest(":not(", "div", ")", 5000) + " { color: red }\n" +
            nest(":where(", "div", ")", 5000) + " { color: red }\n" +
            "div" + nest(":has(", "p", ")", 5000) + " { color: red }\n" +
            nest(":nth-child(n of ", "div", ")", 5000) + " { color: red }\n" +
            "</style></head><body><div>x</div></body></html>"));
    }

    /**
     * A selector of thousands of compound selectors overflowed the stack when the
     * style sheet was added to the matcher. Such a rule is dropped.
     */
    @Test(timeout = 20_000)
    public void testLongSelectorChain() throws IOException {
        assertEquals(1, pages(HEAD +
            repeat("div ", 30_000) + "div { color: red }\n" +
            repeat("div + ", 30_000) + "div { color: red }\n" +
            repeat("div ~ ", 30_000) + "div { color: red }\n" +
            repeat("div > ", 30_000) + "div { color: red }\n" +
            ":is(" + repeat("div ", 30_000) + "div) { color: red }\n" +
            "</style></head><body><div>x</div></body></html>"));
    }

    /**
     * div div ... div against nested divs: every level added each chained part
     * of the selector once more for each way it matched, doubling per level.
     */
    @Test(timeout = 20_000)
    public void testRepeatedDescendantSelector() throws IOException {
        assertEquals(1, pages(HEAD +
            repeat("div ", 23) + "div { color: red }\n" +
            "</style></head><body>" + repeat("<div>", 30) + "x" + repeat("</div>", 30) + "</body></html>"));
    }

    /**
     * z ~ a ~ ... ~ a over many siblings without a z tried every combination of
     * preceding siblings.
     */
    @Test(timeout = 20_000)
    public void testSubsequentSiblingBacktracking() throws IOException {
        assertEquals(1, pages(HEAD +
            "i " + repeat("~ b ", 20) + "{ color: red }\n" +
            "b + i " + repeat("~ b + b ", 10) + "{ color: red }\n" +
            "</style></head><body><p>" + repeat("<b>x</b>", 40) + "</p></body></html>"));
    }

    /**
     * :is(z a ... a), :not() and :has() with long complex selectors over nested
     * elements without a z tried every combination of ancestors.
     */
    @Test(timeout = 20_000)
    public void testComplexSelectorBacktracking() throws IOException {
        assertEquals(1, pages(HEAD +
            ":is(i " + repeat("b ", 20) + ") { color: red }\n" +
            ":not(i " + repeat("b ", 20) + ") { color: red }\n" +
            "p:has(i " + repeat("b ", 20) + ") { color: red }\n" +
            ":is(i " + repeat("~ b ", 20) + ") { color: red }\n" +
            "</style></head><body><p>" + repeat("<b>", 40) + "x" + repeat("</b>", 40) +
            repeat("<b>x</b>", 40) + "</p></body></html>"));
    }

    /**
     * :is() nested in a compound left of a combinator was evaluated anew for every
     * ancestor at every level.
     */
    @Test(timeout = 20_000)
    public void testNestedComplexSelectorBacktracking() throws IOException {
        assertEquals(1, pages(HEAD +
            nest(":is(", "i b", " b)", 12) + " { color: red }\n" +
            "</style></head><body><p>" + repeat("<b>", 40) + "x" + repeat("</b>", 40) + "</p></body></html>"));
    }

    /**
     * :has() inside :has() searched the subtree of every element of the subtree,
     * level by level. Selectors Level 4 does not allow it; the rule is dropped.
     */
    @Test(timeout = 20_000)
    public void testNestedHas() throws IOException {
        assertEquals(1, pages(HEAD +
            nest("b:has(", "i", ")", 20) + " { color: red }\n" +
            "b:has(:is(b:has(i))) { color: red }\n" +
            "</style></head><body><p>" + repeat("<b>", 40) + "x" + repeat("</b>", 40) + "</p></body></html>"));
    }

    /**
     * Nested :nth-child(An+B of S) counted the matching preceding siblings anew for
     * every sibling at every level.
     */
    @Test(timeout = 20_000)
    public void testNestedNthChildOf() throws IOException {
        assertEquals(1, pages(HEAD +
            nest(":nth-child(n of ", "b", ")", 20) + " { color: red }\n" +
            "</style></head><body><p>" + repeat("<b>x</b>", 40) + "</p></body></html>"));
    }

    private static String nest(String open, String inner, String close, int depth) {
        return repeat(open, depth) + inner + repeat(close, depth);
    }

    private static String repeat(String s, int count) {
        StringBuilder sb = new StringBuilder(s.length() * count);
        for (int i = 0; i < count; i++) {
            sb.append(s);
        }
        return sb.toString();
    }

    private static int pages(String html) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf(html))) {
            return doc.getNumberOfPages();
        }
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
