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
 * A page clear escalated by a table's first body row must not disable
 * page-break-inside: avoid on later rows in the moved table.
 */
public class TableRowAvoidAfterPageClearTest {
    private static final String HTML =
            "<html><head><style>\n" +
            "@page { size: 200px 200px; margin: 10px; }\n" +
            "body { margin: 0; font-size: 10px; line-height: 12px; }\n" +
            "table { width: 100%; border-collapse: collapse; }\n" +
            "th, td { padding: 0; font-size: 10px; line-height: 12px; }\n" +
            "tr { page-break-inside: avoid; break-inside: avoid; }\n" +
            "</style></head><body>\n" +
            "<div style='height: 150px'></div>\n" +
            "<table><thead><tr><th>HEADER</th></tr></thead><tbody>\n" +
            "<tr><td>FIRST<br>F1<br>F2</td></tr>\n" +
            "<tr><td>FILLER</td></tr>\n" +
            "<tr><td>FILLER</td></tr>\n" +
            "<tr><td>FILLER</td></tr>\n" +
            "<tr><td>FILLER</td></tr>\n" +
            "<tr><td>FILLER</td></tr>\n" +
            "<tr><td>FILLER</td></tr>\n" +
            "<tr><td>FILLER</td></tr>\n" +
            "<tr><td>START_LONG<br>L1<br>L2<br>L3<br>L4<br>END_LONG</td></tr>\n" +
            "</tbody></table></body></html>";

    @BeforeClass
    public static void configure() {
        TestSupport.quietLogs();
    }

    @Test
    public void testLaterRowsStillHonorAvoidAfterFirstRowMovesTable() throws IOException {
        try (PDDocument document = Loader.loadPDF(renderPdf(HTML))) {
            int startPage = pageOf(document, "START_LONG");
            int endPage = pageOf(document, "END_LONG");

            assertTrue("The first body row should move with its table", pageOf(document, "FIRST") > 1);
            assertEquals("The later avoid row must remain together", startPage, endPage);
            assertTrue("The later avoid row should move rather than split", startPage > 1);
        }
    }

    private static byte[] renderPdf(String html) throws IOException {
        org.jsoup.nodes.Document jsoupDocument = Jsoup.parse(html);
        Document document = new W3CDom().fromJsoup(jsoupDocument);

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withW3cDocument(document, null);
        builder.toStream(output);
        builder.run();
        return output.toByteArray();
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
