package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.testlistener.PrintingRunner;

/**
 * Tests <code>@supports</code> and the <code>supports()</code> condition of
 * <code>@import</code> (CSS Conditional 3 and 4).
 *
 * <p>As in {@link CssLayerTest}, the position of a paragraph's text tells which rule won.
 */
@RunWith(PrintingRunner.class)
public class CssSupportsTest {
    @ClassRule
    public static final TemporaryFolder FOLDER = new TemporaryFolder();

    @BeforeClass
    public static void writeImportedSheets() throws IOException {
        write("imp.css", "p { padding-left: 30px }");
    }

    @Test
    public void testDeclarations() throws IOException {
        assertSupported("(display: flex)");
        assertSupported("( display : flex )");
        assertSupported("(color: red !important)");
        assertSupported("(background: linear-gradient(red, blue))");
        assertSupported("(width: calc(100% - 10px))");
        assertSupported("(--custom: anything)");
        assertSupported("(color: var(--custom))");
        assertSupported("(overflow-wrap: anywhere)");

        assertNotSupported("(display: grid)");
        assertNotSupported("(grid-template-columns: 1fr 1fr)");
        assertNotSupported("(no-such-property: 1px)");
        assertNotSupported("(width: red)");
        assertNotSupported("(color:)");
    }

    @Test
    public void testOperators() throws IOException {
        assertSupported("not (display: grid)");
        assertSupported("NOT (display: grid)");
        assertSupported("(display: flex) and (color: red)");
        assertSupported("(display: grid) or (display: flex)");
        assertSupported("((display: flex) and (not (display: grid))) or (display: grid)");
        assertSupported("(((display: flex)))");

        assertNotSupported("not (display: flex)");
        assertNotSupported("(display: flex) and (display: grid)");
        assertNotSupported("(display: grid) or (display: grid)");
    }

    @Test
    public void testSelectors() throws IOException {
        assertSupported("selector(a > b)");
        assertSupported("selector(p:is(.a, .b))");
        assertNotSupported("selector(p:no-such-class)");
        assertNotSupported("selector(>)");
    }

    /**
     * An invalid condition, or a function not known here, drops the rule, and only it.
     */
    @Test
    public void testInvalidConditions() throws IOException {
        for (String condition : new String[] {
                "", "display: flex", "(display: flex) (color: red)",
                "(display: flex) and (color: red) or (color: red)", "not (display: grid) and (color: red)",
                "(display: flex) and", "font-tech(color-COLRv1)" }) {
            assertEquals(condition, 10,
                    paddingPx("@supports " + condition + " { p { padding-left: 50px } } p { padding-left: 10px }"));
        }
    }

    @Test
    public void testRulesAroundAndInside() throws IOException {
        // What follows a skipped block is read.
        assertEquals(20, paddingPx(
                "@supports (display: grid) { @media print { p { padding-left: 50px } } p { padding-left: 40px } }" +
                "p { padding-left: 20px }"));
        assertEquals(50, paddingPx("@supports (display: flex) { @media print { p { padding-left: 50px } } }"));
        assertEquals(50, paddingPx("@media print { @supports (display: flex) { p { padding-left: 50px } } }"));
        assertEquals(20, paddingPx(
                "@media print { @supports (display: grid) { p { padding-left: 50px } } p { padding-left: 20px } }"));
        assertEquals(0, paddingPx("@media screen { @supports (display: flex) { p { padding-left: 50px } } }"));
        assertEquals(50, paddingPx("@supports (display: flex) { @supports (color: red) { p { padding-left: 50px } } }"));
    }

    @Test
    public void testLayers() throws IOException {
        assertEquals(20, paddingPx(
                "@layer a { @supports (display: flex) { p.x { padding-left: 50px } } } p { padding-left: 20px }"));
        // A layer named only in a skipped block does not count for the order.
        assertEquals(50, paddingPx(
                "@supports (display: grid) { @layer b; } @layer a { p { padding-left: 20px } }" +
                "@layer b { p { padding-left: 50px } }"));
    }

    @Test
    public void testImport() throws IOException {
        assertEquals(30, paddingPx("@import url(imp.css) supports(display: flex);"));
        assertEquals(30, paddingPx("@import url(imp.css) supports((display: flex) and (not (display: grid)));"));
        assertEquals(0, paddingPx("@import url(imp.css) supports(display: grid);"));
        assertEquals(0, paddingPx("@import url(imp.css) supports(not (display: flex)) print;"));
    }

    private static void assertSupported(String condition) throws IOException {
        assertEquals(condition, 50, paddingPx("@supports " + condition + " { p { padding-left: 50px } }"));
    }

    private static void assertNotSupported(String condition) throws IOException {
        assertEquals(condition, 0, paddingPx("@supports " + condition + " { p { padding-left: 50px } }"));
    }

    private static void write(String name, String css) throws IOException {
        Files.write(new File(FOLDER.getRoot(), name).toPath(), css.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * The left padding of the paragraph, in CSS pixels, under these styles.
     */
    private static int paddingPx(String styles) throws IOException {
        String html =
            // The styles come first, where @import is allowed.
            "<html><head><style>" +
            styles +
            "@page { size: 300px 100px; margin: 0; }" +
            "body { margin: 0; font-family: 'TestFont'; font-size: 20px; }" +
            "p { margin: 0; }" +
            "</style></head><body><p class=\"x\">t</p></body></html>";

        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, FOLDER.getRoot().toURI().toString());
        builder.toStream(os);
        builder.testMode(true);
        builder.useFont(() -> CssSupportsTest.class.getClassLoader().getResourceAsStream(
                "org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf"), "TestFont");
        builder.run();

        try (PDDocument doc = Loader.loadPDF(os.toByteArray())) {
            List<TextPosition> glyphs = new ArrayList<>();
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void processTextPosition(TextPosition text) {
                    glyphs.add(text);
                }
            };
            stripper.getText(doc);
            // The first glyph's x, in points, as CSS pixels.
            return Math.round(glyphs.get(0).getXDirAdj() / 0.75f);
        }
    }
}
