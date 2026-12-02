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
 * A box moved to the next page by a page clear (here escalated by a table's
 * first body row, or by an orphans violation) must not disable
 * page-break-inside: avoid on the content inside it.
 */
public class TableRowAvoidAfterPageClearTest {
    private static final String STYLE =
            "<html><head><style>\n" +
            "@page { size: 200px 200px; margin: 10px; }\n" +
            "body { margin: 0; font-size: 10px; line-height: 12px; }\n" +
            "table { width: 100%; border-collapse: collapse; }\n" +
            "th, td { padding: 0; font-size: 10px; line-height: 12px; }\n" +
            "tr { page-break-inside: avoid; break-inside: avoid; }\n" +
            ".avoid { page-break-inside: avoid; }\n" +
            "p { margin: 0; }\n" +
            "</style></head><body>\n";

    private static final String LONG =
            "START_LONG<br>L1<br>L2<br>L3<br>L4<br>END_LONG";

    private static final String TABLE =
            "<table><thead><tr><th>HEADER</th></tr></thead><tbody>\n" +
            "<tr><td>FIRST<br>F1<br>F2</td></tr>\n" +
            "<tr><td>FILLER</td></tr>\n" +
            "<tr><td>FILLER</td></tr>\n" +
            "<tr><td>FILLER</td></tr>\n" +
            "<tr><td>FILLER</td></tr>\n" +
            "<tr><td>FILLER</td></tr>\n" +
            "<tr><td>FILLER</td></tr>\n" +
            "<tr><td>FILLER</td></tr>\n" +
            "<tr><td>" + LONG + "</td></tr>\n" +
            "</tbody></table>\n";

    private static final String HTML =
            STYLE + "<div style='height: 150px'></div>\n" + TABLE + "</body></html>";

    /** The page clear escalates from the table to the wrapping div. */
    private static final String HTML_TABLE_IN_DIV =
            STYLE + "<div style='height: 150px'></div>\n<div>" + TABLE + "</div></body></html>";

    /** No table: an orphans violation of the first paragraph moves the div. */
    private static final String HTML_ORPHANS_IN_DIV =
            STYLE + "<div style='height: 160px'></div>\n<div>" +
            "<p style='orphans: 3'>FIRST<br>F1<br>F2</p>\n" +
            "<p>FILLER</p><p>FILLER</p><p>FILLER</p><p>FILLER</p>" +
            "<p>FILLER</p><p>FILLER</p><p>FILLER</p>\n" +
            "<div class='avoid'>" + LONG + "</div></div></body></html>";

    @BeforeClass
    public static void configure() {
        TestSupport.quietLogs();
    }

    @Test
    public void testLaterRowsStillHonorAvoidAfterFirstRowMovesTable() throws IOException {
        assertLongBlockMovedTogether(HTML);
    }

    @Test
    public void testLaterRowsStillHonorAvoidWhenTableInDivMoves() throws IOException {
        assertLongBlockMovedTogether(HTML_TABLE_IN_DIV);
    }

    @Test
    public void testAvoidBlockStillHonoredAfterOrphansMoveDiv() throws IOException {
        assertLongBlockMovedTogether(HTML_ORPHANS_IN_DIV);
    }

    private static void assertLongBlockMovedTogether(String html) throws IOException {
        try (PDDocument document = Loader.loadPDF(renderPdf(html))) {
            int startPage = pageOf(document, "START_LONG");
            int endPage = pageOf(document, "END_LONG");

            assertTrue("The first block should move to the next page", pageOf(document, "FIRST") > 1);
            assertEquals("The later avoid block must remain together", startPage, endPage);
            assertTrue("The later avoid block should move rather than split", startPage > 1);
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
