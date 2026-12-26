package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.testlistener.PrintingRunner;

/**
 * Tests that a margin at the end of a document adds no empty page.
 */
@RunWith(PrintingRunner.class)
public class EndMarginPageTest {

    private static final String FILLER = "<div style='height: 180px'></div>";

    @Test
    public void testMarginAddsNoPage() throws IOException {
        assertPages(1, "<div style='height: 180px; margin-bottom: 30px'></div>");
        assertPages(1, "<div style='height: 180px; margin-bottom: 900px'></div>");
        assertPages(1, "<div><div><div style='height: 180px; margin-bottom: 30px'></div></div></div>");
        assertPages(1, "<div style='display: flow-root'><div style='height: 180px; margin-bottom: 30px'></div></div>");
        assertPages(1, "<div style='margin-bottom: 15px; display: flow-root'><div style='height: 180px; margin-bottom: 15px'></div></div>");
        assertPages(1, "<table style='height: 180px; margin-bottom: 30px'><tr><td>x</td></tr></table>");
        assertPages(1, "<div style='column-count: 2; margin-bottom: 190px'>x</div>");
        assertPages(1, "<div style='display: flex; height: 180px; margin-bottom: 30px'>x</div>");
        assertPages(2, FILLER + "<div style='height: 180px; margin-bottom: 30px'></div>");
    }

    @Test
    public void testBodyMarginAddsNoPage() throws IOException {
        assertPages(1, "<style>body { margin-bottom: 30px; background: silver; }</style>" + FILLER);
        assertPages(1, "<style>html { margin-bottom: 30px; }</style>" + FILLER);
    }

    @Test
    public void testWhatIsNoMarginNeedsItsPage() throws IOException {
        assertPages(2, FILLER + "<div style='height: 30px'></div>");
        assertPages(2, "<div style='padding-bottom: 30px'>" + FILLER + "</div>");
        assertPages(2, "<div style='min-height: 230px'>" + FILLER + "</div>");
        assertPages(2, "<div style='height: 20px; margin-bottom: 300px'><div style='height: 230px'>x</div></div>");
        assertPages(2, FILLER + "<div style='float: left; height: 30px'>x</div>");
        assertPages(2, FILLER + "<div style='position: absolute; height: 30px'>x</div>");
    }

    /**
     * An empty page that the document asks for stays.
     */
    @Test
    public void testForcedBreakKeepsItsPage() throws IOException {
        assertPages(2, "<style>body { margin-bottom: 10px; }</style>" + FILLER + "<div style='break-before: page'></div>");
    }

    private static void assertPages(int expected, String body) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent("<html><head><style>@page { size: 200px 200px; margin: 0; } body { margin: 0; }</style></head><body>" + body + "</body></html>", null);
        builder.toStream(out);
        builder.run();

        try (PDDocument doc = Loader.loadPDF(out.toByteArray())) {
            assertEquals(body, expected, doc.getNumberOfPages());
        }
    }
}
