package com.openhtmltopdf.nonvisualregressiontests;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.visualtest.TestSupport;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.jsoup.Jsoup;
import org.jsoup.helper.W3CDom;
import org.junit.BeforeClass;
import org.junit.Test;
import org.w3c.dom.Document;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Tests for {@code -fs-stay-if-not-fits} combined with
 * {@code break-inside: avoid}: auto (default, true) = stay where it is;
 * avoid (false) = jump to the next page.
 */
public class FsStayIfNotFitsTest {

    @BeforeClass
    public static void configure() {
        TestSupport.quietLogs();
    }

    @Test
    public void testSmallBlockActsTheSameWithAndWithoutFlag() throws IOException {
        // Small block that fits in the remaining space: stays on page 1 either way.
        assertEquals(1, pageOf(render(normalFlow("break-inside: avoid;", "SHORTBLOCK")), "SHORTBLOCK"));
        assertEquals(1, pageOf(render(normalFlow(
                "break-inside: avoid; -fs-stay-if-not-fits: avoid;", "SHORTBLOCK")), "SHORTBLOCK"));
    }

    @Test
    public void testLargeBlockWithoutFlagDoesNotCreateNewPage() throws IOException {
        // Taller than a page: without the flag it starts (and splits) on the current page.
        try (PDDocument document = render(normalFlow("break-inside: avoid;", tallBlock()))) {
            assertEquals(1, pageOf(document, "START_TALL"));
            assertTrue(pageOf(document, "END_TALL") > 1);
        }
    }

    @Test
    public void testLargeBlockWithFlagCreatesNewPage() throws IOException {
        // Taller than a page: with the flag it starts on the next page and splits from there.
        try (PDDocument document = render(normalFlow(
                "break-inside: avoid; -fs-stay-if-not-fits: avoid;", tallBlock()))) {
            assertEquals(2, pageOf(document, "START_TALL"));
            assertTrue(pageOf(document, "END_TALL") > 2);
        }
    }

    /**
     * Regression: footnote content before an observations block that jumps
     * to the next page must stay at the bottom of the first page, not at
     * the top of the (still maximal) reserved footnote strip. Covers both
     * ways a block can jump: a medium block that fits on a fresh page
     * (plain avoid, no flag needed) and a taller-than-page block kept on
     * the next page by -fs-stay-if-not-fits: avoid.
     */
    @Test
    public void testFootnotePrecedingContentStaysAtBottomWhenBlockJumps() throws IOException {
        assertPrecedingContentAtBottom(
                "break-inside: avoid; -fs-stay-if-not-fits: avoid;", tallBlock(), "START_TALL");
        assertPrecedingContentAtBottom(
                "break-inside: avoid;", mediumBlock(), "START_MED");
    }

    private static void assertPrecedingContentAtBottom(
            String obsCss, String obsBody, String startMarker) throws IOException {
        String html = "<html><head><style>\n"
                + "@page { size: 250px 300px; margin: 10px; }\n"
                + "@page { @footnote { float: bottom; max-height: 30%; } }\n"
                + "body { margin: 0; font-size: 14px; line-height: 16px; orphans: 0; widows: 0; }\n"
                + "div.footnote { float: footnote; }\n"
                + "::footnote-call { counter-increment: footnote; content: '[' counter(footnote) ']'; }\n"
                + "::footnote-marker { content: counter(footnote) '. '; }\n"
                + ".obs { " + obsCss + " }\n"
                + "p { margin: 0; }\n</style></head><body>\n"
                + "<p>Text.</p>"
                + "<div class='footnote'><div>PRECEDING</div>"
                + "<div class='obs'>" + obsBody + "</div></div>\n"
                + "</body></html>";

        try (PDDocument document = render(html)) {
            float pageHeight = document.getPage(0).getMediaBox().getHeight();
            float precedingY = yOfWord(document, 1, "PRECEDING");
            assertTrue("PRECEDING must sit at the bottom of page 1, y=" + precedingY
                    + " pageHeight=" + pageHeight, precedingY > pageHeight - 30);
            assertEquals(2, pageOf(document, startMarker));
        }
    }

    private static String mediumBlock() {
        return "START_MED<br/>M1<br/>M2<br/>M3<br/>M4<br/>M5<br/>END_MED";
    }

    /** Y (points, from the top of the page) of the given word on the given page. */
    private static float yOfWord(PDDocument document, int page, String word) throws IOException {
        float[] result = { -1 };
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void writeString(String string, List<TextPosition> textPositions) throws IOException {
                if (string.contains(word)) {
                    for (TextPosition tp : textPositions) {
                        result[0] = Math.max(result[0], tp.getY());
                    }
                }
                super.writeString(string, textPositions);
            }
        };
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        stripper.getText(document);
        return result[0];
    }

    private static String tallBlock() {
        StringBuilder sb = new StringBuilder("START_TALL<br/>");
        for (int i = 0; i < 40; i++) {
            sb.append("LINE").append(i).append("<br/>");
        }
        return sb.append("END_TALL").toString();
    }

    /** Page of 280px usable height, already 100px used before the block. */
    private static String normalFlow(String obsCss, String obsBody) {
        return "<html><head><style>\n"
                + "@page { size: 250px 300px; margin: 10px; }\n"
                + "body { margin: 0; font-size: 14px; line-height: 16px; }\n"
                + ".obs { " + obsCss + " }\n"
                + "</style></head><body>\n"
                + "<div style='height: 100px'>FILLER</div>\n"
                + "<div class='obs'>" + obsBody + "</div>\n"
                + "</body></html>";
    }

    private static PDDocument render(String html) throws IOException {
        org.jsoup.nodes.Document jsoupDocument = Jsoup.parse(html);
        Document document = new W3CDom().fromJsoup(jsoupDocument);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withW3cDocument(document, null);
        builder.toStream(output);
        builder.run();
        return Loader.loadPDF(output.toByteArray());
    }

    private static int pageOf(PDDocument document, String marker) throws IOException {
        for (int page = 1; page <= document.getNumberOfPages(); page++) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(page);
            stripper.setEndPage(page);
            if (stripper.getText(document).contains(marker)) {
                return page;
            }
        }
        return -1;
    }
}
