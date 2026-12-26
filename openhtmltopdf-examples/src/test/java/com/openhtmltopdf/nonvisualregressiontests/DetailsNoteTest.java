package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.ClosedDetails;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.testlistener.PrintingRunner;

/**
 * Tests the notes that hold the content of closed details elements.
 */
@RunWith(PrintingRunner.class)
public class DetailsNoteTest {
    private static final String CLOSED = "<details><summary>Sum</summary>hidden</details>";

    @Test
    public void testNoteByDefault() throws IOException {
        assertEquals(1, notes(CLOSED, null).size());
        assertTrue(notes(CLOSED, ClosedDetails.HIDE).isEmpty());
        assertTrue(notes(CLOSED, ClosedDetails.SHOW).isEmpty());
        assertEquals(1, notes(CLOSED, ClosedDetails.AS_ANNOTATION).size());
    }

    @Test
    public void testContentIsNotOnThePage() throws IOException {
        try (PDDocument doc = render(CLOSED, ClosedDetails.AS_ANNOTATION)) {
            assertEquals("Sum", new PDFTextStripper().getText(doc).trim());
        }
    }

    @Test
    public void testNoNoteWithoutHiddenContent() throws IOException {
        assertTrue(notes("<details open=\"open\"><summary>Sum</summary>shown</details>" +
                "<details><summary>Sum</summary> </details><details>no summary</details>" +
                "<summary>alone</summary>", ClosedDetails.AS_ANNOTATION).isEmpty());
    }

    @Test
    public void testText() throws IOException {
        assertEquals("before a b c\nOne\nTwo\n1 2\nAlt text\nInner\nnested",
                notes("<details>before <summary>Sum</summary> a\n  <b>b</b> c<p>One<br/>Two</p>" +
                      "<table><tr><td>1</td><td>2</td></tr></table><img src=\"\" alt=\"Alt  text\"/>" +
                      "<span style=\"display: none\">secret</span><style>p { color: red }</style>" +
                      "<details><summary>Inner</summary>nested</details></details>",
                      ClosedDetails.AS_ANNOTATION).get(0));
    }

    private static List<String> notes(String body, ClosedDetails closedDetails) throws IOException {
        List<String> result = new ArrayList<>();
        try (PDDocument doc = render(body, closedDetails)) {
            for (PDPage page : doc.getPages()) {
                for (PDAnnotation annotation : page.getAnnotations()) {
                    result.add(annotation.getContents());
                }
            }
        }
        return result;
    }

    private static PDDocument render(String body, ClosedDetails closedDetails) throws IOException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent("<html><body>" + body + "</body></html>", null);
        if (closedDetails != null) {
            builder.renderClosedDetails(closedDetails);
        }
        builder.toStream(os);
        builder.run();
        return Loader.loadPDF(os.toByteArray());
    }
}
