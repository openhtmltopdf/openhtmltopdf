package com.openhtmltopdf.nonvisualregressiontests;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.visualtest.TestSupport;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.jsoup.Jsoup;
import org.jsoup.helper.W3CDom;
import org.junit.BeforeClass;
import org.junit.Test;
import org.w3c.dom.Document;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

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
