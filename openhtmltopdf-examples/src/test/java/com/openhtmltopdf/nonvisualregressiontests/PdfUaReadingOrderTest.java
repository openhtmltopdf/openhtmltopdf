package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDMarkedContentReference;
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureNode;
import org.apache.pdfbox.pdmodel.documentinterchange.markedcontent.PDMarkedContent;
import org.apache.pdfbox.text.PDFMarkedContentExtractor;
import org.apache.pdfbox.text.TextPosition;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.testlistener.PrintingRunner;
import com.openhtmltopdf.visualtest.TestSupport;

/**
 * Tests that the structure tree of a PDF/UA document holds the text in the order of the
 * document, not in the order it is painted in: backgrounds and blocks come before text, and
 * positioned elements after it.
 */
@RunWith(PrintingRunner.class)
public class PdfUaReadingOrderTest {

    @BeforeClass
    public static void makeFontFiles() throws IOException {
        TestSupport.makeFontFiles();
    }

    @Test
    public void testTextBetweenBlocks() throws IOException {
        assertReadInOrder("<div><div>1</div>2<p>3</p>4<p>5</p>6</div>");
        assertReadInOrder("<div>1<p>2</p>3<b>4</b><p>5</p></div>");
        assertReadInOrder("<p>1</p>2<h2>3</h2>4<div>5</div>6");
    }

    @Test
    public void testTextBetweenBlocksInListsAndTables() throws IOException {
        assertReadInOrder("<ol style='list-style: none'><li>1<p>2</p>3</li><li><p>4</p>5<ul style='list-style: none'><li>6</li></ul>7</li></ol>");
        assertReadInOrder("<table><tr><td>1<p>2</p>3</td><td><p>4</p>5</td></tr></table>");
        assertReadInOrder("<dl><dt>1</dt><dd>2<p>3</p>4</dd></dl>");
    }

    @Test
    public void testTextBetweenBlocksInColumnsAndFlexbox() throws IOException {
        assertReadInOrder("<div style='columns: 2'><p>1</p>2<p>3</p>4</div>");
        assertReadInOrder("<div style='display: flex'><div>1</div>2<div>3</div></div>");
    }

    @Test
    public void testTextAroundPositionedElements() throws IOException {
        assertReadInOrder("<div style='position: relative'><p>1</p>2" +
                "<div style='position: absolute; top: 0; right: 0'>3</div><p>4</p>5</div>");
        assertReadInOrder("<div><p style='position: relative; z-index: -1'>1</p>2<p style='background: #eee'>3</p>4</div>");
    }

    @Test
    public void testGeneratedBlocks() throws IOException {
        assertReadInOrder("<div class='generated'><p>2</p>3</div>");
        assertReadInOrder("<div class='generated'>2<p>3</p></div>");
    }

    private static void assertReadInOrder(String body) throws IOException {
        int length = body.replaceAll("<[^>]*>", "").length() + (body.contains("generated") ? 2 : 0);
        assertEquals(body, "1234567".substring(0, length), readingOrder(body));
    }

    private static String readingOrder(String body) throws IOException {
        String html =
            "<html lang='en'><head><title>Order</title><meta name='description' content='Reading order'/>" +
            "<style>body { font: 12px TestFont; }" +
            ".generated::before { content: '1'; display: block; }" +
            ".generated::after { content: '4'; display: block; }</style></head><body>" + body + "</body></html>";

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        TestSupport.WITH_FONT.configure(builder);
        builder.usePdfUaAccessibility(true);
        builder.withHtmlContent(html, null);
        builder.toStream(out);
        builder.run();

        try (PDDocument doc = Loader.loadPDF(out.toByteArray())) {
            assertEquals(1, doc.getNumberOfPages());
            PDFMarkedContentExtractor extractor = new PDFMarkedContentExtractor();
            extractor.processPage(doc.getPage(0));

            Map<Integer, String> textById = new HashMap<>();
            for (PDMarkedContent content : extractor.getMarkedContents()) {
                StringBuilder text = new StringBuilder();
                for (Object item : content.getContents()) {
                    if (item instanceof TextPosition) {
                        text.append(((TextPosition) item).getUnicode());
                    }
                }
                textById.put(content.getMCID(), text.toString());
            }

            StringBuilder result = new StringBuilder();
            appendText(doc.getDocumentCatalog().getStructureTreeRoot(), textById, result);
            return result.toString().replaceAll("\\s", "");
        }
    }

    private static void appendText(PDStructureNode node, Map<Integer, String> textById, StringBuilder result) {
        for (Object kid : node.getKids()) {
            if (kid instanceof PDStructureNode) {
                appendText((PDStructureNode) kid, textById, result);
            } else if (kid instanceof Integer) {
                result.append(textById.getOrDefault(kid, ""));
            } else if (kid instanceof PDMarkedContentReference) {
                result.append(textById.getOrDefault(((PDMarkedContentReference) kid).getMCID(), ""));
            }
        }
    }
}
