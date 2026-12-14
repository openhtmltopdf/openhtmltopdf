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
 * Regression test for the footnote area repositioning after a multi-page
 * re-layout: footnote content before a block that jumps to the next page
 * must stay at the bottom of the first page, not at the top of the
 * (still maximal) reserved footnote strip.
 */
public class FootnotePrecedingContentAtBottomTest {

    @BeforeClass
    public static void configure() {
        TestSupport.quietLogs();
    }

    @Test
    public void testFootnotePrecedingContentStaysAtBottomWhenBlockJumps() throws IOException {
        // Taller than a page: stays on the next page and splits from there.
        assertPrecedingContentAtBottom(tallBlock(), "START_TALL");
        // Fits on a fresh page: jumps whole to the next page.
        assertPrecedingContentAtBottom(mediumBlock(), "START_MED");
    }

    private static void assertPrecedingContentAtBottom(String obsBody, String startMarker) throws IOException {
        String html = "<html><head><style>\n"
                + "@page { size: 250px 300px; margin: 10px; }\n"
                + "@page { @footnote { float: bottom; max-height: 30%; } }\n"
                + "body { margin: 0; font-size: 14px; line-height: 16px; orphans: 0; widows: 0; }\n"
                + "div.footnote { float: footnote; }\n"
                + "::footnote-call { counter-increment: footnote; content: '[' counter(footnote) ']'; }\n"
                + "::footnote-marker { content: counter(footnote) '. '; }\n"
                + ".obs { break-inside: avoid; }\n"
                + "p { margin: 0; }\n</style></head><body>\n"
                + "<p>Text.</p>"
                + "<div class='footnote'><div>PRECEDING</div>"
                + "<div class='obs'>" + obsBody + "</div></div>\n"
                + "</body></html>";

        try (PDDocument document = render(html)) {
            float pageHeight = document.getPage(0).getMediaBox().getHeight();
            float precedingY = yOfWord(document, 1, "PRECEDING");
            // Bottom margin is 7.5pt; PRECEDING sitting at the bottom of page 1
            // has its baseline within ~15pt of the content bottom. Before the
            // fix it sat ~39pt higher, at the top of the reserved strip.
            assertTrue("PRECEDING must sit at the bottom of page 1, y=" + precedingY
                    + " pageHeight=" + pageHeight, precedingY > pageHeight - 30);
            assertEquals(2, pageOf(document, startMarker));
        }
    }

    private static String mediumBlock() {
        return "START_MED<br/>M1<br/>M2<br/>M3<br/>M4<br/>M5<br/>END_MED";
    }

    private static String tallBlock() {
        StringBuilder sb = new StringBuilder("START_TALL<br/>");
        for (int i = 0; i < 40; i++) {
            sb.append("LINE").append(i).append("<br/>");
        }
        return sb.append("END_TALL").toString();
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
