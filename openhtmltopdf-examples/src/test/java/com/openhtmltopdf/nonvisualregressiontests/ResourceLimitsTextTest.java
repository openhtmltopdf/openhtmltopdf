package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.bidi.support.ICUBidiReorderer;
import com.openhtmltopdf.bidi.support.ICUBidiSplitter;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.testlistener.PrintingRunner;

/**
 * Small documents whose text used to make line breaking run without end, take time
 * growing with the square of their size, or fail.
 * Each test has a timeout: before the fix it hung, took far longer or threw.
 */
@RunWith(PrintingRunner.class)
public class ResourceLimitsTextTest {
    /**
     * With break-word, a character too wide for its line after content without width
     * was retried on the same line forever: not even one character fit, and as it ended
     * its text the line breaker did not ask for a new line.
     */
    @Test(timeout = 20_000)
    public void testBreakWordAfterZeroWidthInlineBlock() throws IOException {
        assertEquals("x", text(narrowBreakWord("<span style='display: inline-block; width: 0'></span><span>x</span>")));
    }

    /**
     * As {@link #testBreakWordAfterZeroWidthInlineBlock()}, after a zero width space.
     */
    @Test(timeout = 20_000)
    public void testBreakWordAfterZeroWidthSpace() throws IOException {
        assertEquals("x", text(narrowBreakWord("&#8203;<span>x</span>")));
    }

    /**
     * As {@link #testBreakWordAfterZeroWidthInlineBlock()}, after text of font size 0.
     */
    @Test(timeout = 20_000)
    public void testBreakWordAfterZeroSizeText() throws IOException {
        assertTrue(text(narrowBreakWord("<span style='font-size: 0'>y</span><span>x</span>")).endsWith("x"));
    }

    /**
     * For every inline element, all following elements up to the next whitespace were
     * measured: 8,000 adjacent elements took over a minute.
     */
    @Test(timeout = 15_000)
    public void testManyAdjacentInlineElements() throws IOException {
        assertTrue(pages(pdf(html("<div>" + repeat("<b>x</b>", 8000) + "</div>"))) > 1);
    }

    /**
     * As {@link #testManyAdjacentInlineElements()}, with elements without width, so
     * that no width limits how far ahead they are measured.
     */
    @Test(timeout = 15_000)
    public void testManyAdjacentZeroWidthInlineElements() throws IOException {
        assertEquals(1, pages(pdf(html("<div>" + repeat("<b style='font-size: 0'>x</b>", 8000) + "</div>"))));
    }

    /**
     * With break-word, every line of a long word copied and broke the rest of the word:
     * 300,000 characters took half a minute.
     */
    @Test(timeout = 15_000)
    public void testBreakWordLongWord() throws IOException {
        assertTrue(pages(pdf(html("<div style='width: 200px; word-wrap: break-word'>" +
                repeat("a", 300_000) + "</div>"))) > 1);
    }

    /**
     * As {@link #testBreakWordLongWord()}, in a container without width, which takes one
     * character per line.
     */
    @Test(timeout = 15_000)
    public void testBreakWordLongWordInZeroWidth() throws IOException {
        assertTrue(pages(pdf(html("<div style='width: 0; word-wrap: break-word'>" +
                repeat("a", 60_000) + "</div>"))) > 1);
    }

    /**
     * As {@link #testBreakWordLongWord()}, with pre-wrap, for which every line also
     * searched the rest of the text for a line feed.
     */
    @Test(timeout = 15_000)
    public void testBreakWordLongPreWrapWord() throws IOException {
        assertTrue(pages(pdf(html("<div style='width: 20px; white-space: pre-wrap; word-wrap: break-word'>" +
                repeat("a", 60_000) + "</div>"))) > 1);
    }

    /**
     * With pre-wrap, pre-line or break-spaces, every line of a long paragraph
     * ending in a line feed measured all the rest of the paragraph first.
     */
    @Test(timeout = 5_000)
    public void testLongPreWrapParagraph() throws IOException {
        String paragraph = repeat("ab ", 60_000) + "\n" + "end";
        for (String whitespace : new String[] { "pre-wrap", "pre-line", "break-spaces" }) {
            assertTrue(pages(pdf(html("<div style='width: 200px; white-space: " + whitespace + "'>" +
                    paragraph + "</div>"))) > 1);
        }
    }

    /**
     * A footnote body that does not fit on its page with bidi splitting failed with a
     * NullPointerException: its anonymous content has no paragraph.
     */
    @Test(timeout = 20_000)
    public void testFootnoteWithoutRoomWithBidi() throws IOException {
        String html =
            "<html><head><style>@page { size: 200px 200px; margin: 0; @footnote { max-height: 0 } }" +
            "p { line-height: 5px; font-size: 10px } span.fn { float: footnote }</style></head><body>" +
            "<p>a<span class='fn'><div style='height: 50px'>fn</div></span>" + repeat("b", 36) + "</p>" +
            "</body></html>";
        assertTrue(text(pdfWithBidi(html)).contains("fn"));
    }

    /**
     * As {@link #testFootnoteWithoutRoomWithBidi()}, for a footnote body that starts with
     * a page break.
     */
    @Test(timeout = 20_000)
    public void testFootnoteWithPageBreakWithBidi() throws IOException {
        String html =
            "<html><head><style>@page { size: 200px 200px; margin: 0; @footnote { max-height: 100% } }" +
            "p { line-height: 5px; font-size: 10px } span.fn { float: footnote }" +
            "div.b { page-break-before: always }</style></head><body>" +
            "<p>a<span class='fn'><div class='b' style='height: 20px'>fn</div></span>" + repeat("b", 27) + "</p>" +
            "</body></html>";
        assertTrue(text(pdfWithBidi(html)).contains("fn"));
    }

    private static byte[] narrowBreakWord(String content) throws IOException {
        return pdf(html("<div style='width: 1px; word-wrap: break-word'>" + content + "</div>"));
    }

    private static String html(String body) {
        return "<html><body>" + body + "</body></html>";
    }

    private static String repeat(String s, int count) {
        StringBuilder sb = new StringBuilder(s.length() * count);
        for (int i = 0; i < count; i++) {
            sb.append(s);
        }
        return sb.toString();
    }

    private static int pages(byte[] pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return doc.getNumberOfPages();
        }
    }

    private static String text(byte[] pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(doc).replaceAll("\\s", "");
        }
    }

    private static byte[] pdf(String html) throws IOException {
        return pdf(html, false);
    }

    private static byte[] pdfWithBidi(String html) throws IOException {
        return pdf(html, true);
    }

    private static byte[] pdf(String html, boolean bidi) throws IOException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        if (bidi) {
            builder.useUnicodeBidiSplitter(new ICUBidiSplitter.ICUBidiSplitterFactory());
            builder.useUnicodeBidiReorderer(new ICUBidiReorderer());
        }
        builder.withHtmlContent(html, null);
        builder.toStream(os);
        builder.testMode(true);
        builder.run();
        return os.toByteArray();
    }
}
