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

/**
 * A block with break-inside: avoid that is taller than a page starts on a new
 * page, as in Chrome, and its content is laid out as usual from there.
 * Only the outermost avoid block is moved: break-inside inherits in this
 * engine, see the issue-551-page-break-inside-avoid-deep visual test.
 */
public class AvoidBlockTallerThanPageTest {
    private static final String STYLE =
            "<html><head><style>\n" +
            "@page { size: 300px 300px; margin: 10px; }\n" +
            "body { margin: 0; font-size: 14px; line-height: 20px; }\n" +
            "p, h2 { margin: 0; font-size: 14px; }\n" +
            ".avoid { break-inside: avoid; }\n" +
            ".inner { break-inside: avoid; border: 1px solid red; }\n" +
            "</style></head><body>\n";

    @BeforeClass
    public static void configure() {
        TestSupport.quietLogs();
    }

    /**
     * The moved block is laid out with break-inside: avoid still honoured
     * inside it: block C would straddle the end of page 2 and goes whole to
     * page 3.
     */
    @Test
    public void testNestedAvoidHonouredInsideMovedBlock() throws IOException {
        String html = STYLE + "<p>INTRO</p>\n<div class='avoid'>" +
                inner("A") + inner("B") + inner("C") + inner("D") +
                "</div></body></html>";

        try (PDDocument doc = render(html)) {
            assertEquals(1, pageOf(doc, "INTRO"));
            assertEquals(2, pageOf(doc, "A1"));
            assertEquals(3, pageOf(doc, "C1"));
            assertEquals(3, pageOf(doc, "C5"));
        }
    }

    /**
     * In a break-after: avoid run, the heading and the tall block move to the
     * next page together.
     */
    @Test
    public void testTallBlockStaysWithHeadingInAvoidRun() throws IOException {
        StringBuilder lines = new StringBuilder();
        for (int i = 1; i <= 20; i++) {
            lines.append("T").append(i).append("<br/>");
        }
        String html = STYLE + "<p>INTRO1<br/>INTRO2<br/>INTRO3</p>\n" +
                "<h2 style='break-after: avoid'>HEAD</h2>\n" +
                "<div class='avoid'>" + lines + "</div></body></html>";

        try (PDDocument doc = render(html)) {
            assertEquals(1, pageOf(doc, "INTRO3"));
            assertEquals(2, pageOf(doc, "HEAD"));
            assertEquals(2, pageOf(doc, "T1"));
            assertEquals(3, doc.getNumberOfPages());
        }
    }

    private static String inner(String name) {
        StringBuilder sb = new StringBuilder("<div class='inner'>");
        for (int i = 1; i <= 5; i++) {
            sb.append(name).append(i).append("<br/>");
        }
        return sb.append("</div>").toString();
    }

    private static PDDocument render(String html) throws IOException {
        Document document = new W3CDom().fromJsoup(Jsoup.parse(html));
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
            for (String word : stripper.getText(document).split("\\s+")) {
                if (word.equals(marker)) {
                    return page;
                }
            }
        }
        return -1;
    }
}
