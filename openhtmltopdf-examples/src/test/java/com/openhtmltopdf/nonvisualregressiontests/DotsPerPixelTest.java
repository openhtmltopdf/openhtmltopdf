package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.fail;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.testlistener.PrintingRunner;

/**
 * Tests {@link PdfRendererBuilder#useDotsPerPixel(int)}: the size a CSS pixel is
 * laid out and drawn at. The default of 20 is 1px = 0.75pt, so a left margin of
 * 100px puts the text at 75pt and 20px text is 15pt; 16 is 1px = 0.6pt, so 60pt and
 * 12pt. Absolute units, such as the pt page size or a PDF embedded with img,
 * must not change.
 */
@RunWith(PrintingRunner.class)
public class DotsPerPixelTest {
    private static final String TEST_FONT = "org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf";
    private static final float TOLERANCE = 0.05f;

    private static final String BODY_STYLES =
        "body { margin: 0; font-family: 'TestFont'; font-size: 20px; }" +
        "p { margin: 0 0 0 100px; }";

    private static class Result {
        PDRectangle pageSize;
        float textX;
        float fontSizePt;
    }

    @Test
    public void testDefaultIsTwentyDotsPerPixel() throws IOException {
        Result result = render("@page { size: 400pt 300pt; margin: 0; }", null);

        assertEquals("x of 100px", 75f, result.textX, TOLERANCE);
        assertEquals("size of 20px", 15f, result.fontSizePt, TOLERANCE);
    }

    @Test
    public void testExplicitDefaultIsTheSameAsNotSettingIt() throws IOException {
        Result unset = render("@page { size: 400pt 300pt; margin: 0; }", null);
        Result explicit = render("@page { size: 400pt 300pt; margin: 0; }", 20);

        assertEquals(unset.textX, explicit.textX, 0f);
        assertEquals(unset.fontSizePt, explicit.fontSizePt, 0f);
        assertEquals(unset.pageSize.getWidth(), explicit.pageSize.getWidth(), 0f);
        assertEquals(unset.pageSize.getHeight(), explicit.pageSize.getHeight(), 0f);
    }

    @Test
    public void testSixteenDotsPerPixelIsPointSixPointsPerPixel() throws IOException {
        Result result = render("@page { size: 400pt 300pt; margin: 0; }", 16);

        assertEquals("x of 100px", 60f, result.textX, TOLERANCE);
        assertEquals("size of 20px", 12f, result.fontSizePt, TOLERANCE);
    }

    @Test
    public void testAbsoluteUnitsAreNotAffected() throws IOException {
        Result result = render("@page { size: 400pt 300pt; margin: 0; }", 16);

        assertEquals("page width", 400f, result.pageSize.getWidth(), TOLERANCE);
        assertEquals("page height", 300f, result.pageSize.getHeight(), TOLERANCE);

        Result margin = render("@page { size: 400pt 300pt; margin: 0 0 0 36pt; }", 16);
        assertEquals("36pt page margin + 100px", 36f + 60f, margin.textX, TOLERANCE);
    }

    @Test
    public void testPageSizeInPxFollowsDotsPerPixel() throws IOException {
        Result byDefault = render("@page { size: 400px 300px; margin: 0; }", null);
        assertEquals("width", 300f, byDefault.pageSize.getWidth(), TOLERANCE);
        assertEquals("height", 225f, byDefault.pageSize.getHeight(), TOLERANCE);

        Result sixteen = render("@page { size: 400px 300px; margin: 0; }", 16);
        assertEquals("width", 240f, sixteen.pageSize.getWidth(), TOLERANCE);
        assertEquals("height", 180f, sixteen.pageSize.getHeight(), TOLERANCE);
    }

    @Test
    public void testLessThanOneIsRejected() {
        for (int invalid : new int[] { 0, -1, Integer.MIN_VALUE }) {
            try {
                new PdfRendererBuilder().useDotsPerPixel(invalid);
                fail("Expected IllegalArgumentException for " + invalid);
            } catch (IllegalArgumentException expected) {
                // Expected.
            }
        }
    }

    @Test
    public void testEmbeddedPdfKeepsItsPageSize() throws IOException {
        File dir = Files.createTempDirectory("dots-per-pixel").toFile();
        File embedded = new File(dir, "embedded.pdf");
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage(new PDRectangle(200, 100)));
            doc.save(embedded);
        }

        try {
            String body = "<div><img src=\"embedded.pdf\" style=\"vertical-align: top;\"/>Hello</div>";
            String baseUri = dir.toURI().toString();

            Result byDefault = render("@page { size: 400pt 300pt; margin: 0; }", body, baseUri, null);
            assertEquals("text after a 200pt wide PDF", 200f, byDefault.textX, TOLERANCE);

            Result sixteen = render("@page { size: 400pt 300pt; margin: 0; }", body, baseUri, 16);
            assertEquals("text after a 200pt wide PDF", 200f, sixteen.textX, TOLERANCE);
        } finally {
            embedded.delete();
            dir.delete();
        }
    }

    private static Result render(String pageStyle, Integer dotsPerPixel) throws IOException {
        return render(pageStyle, "<p>Hello</p>", null, dotsPerPixel);
    }

    private static Result render(String pageStyle, String body, String baseUri, Integer dotsPerPixel) throws IOException {
        String html =
            "<html><head><style>" + pageStyle + BODY_STYLES + "</style></head>" +
            "<body>" + body + "</body></html>";

        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, baseUri);
        builder.toStream(os);
        builder.testMode(true);
        builder.useFont(() -> resource(TEST_FONT), "TestFont");

        if (dotsPerPixel != null) {
            builder.useDotsPerPixel(dotsPerPixel);
        }

        builder.run();

        try (PDDocument doc = Loader.loadPDF(os.toByteArray())) {
            Result result = new Result();
            result.pageSize = doc.getPage(0).getMediaBox();

            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void writeString(String string, List<TextPosition> positions) {
                    if (result.fontSizePt == 0 && !positions.isEmpty()) {
                        result.textX = positions.get(0).getXDirAdj();
                        result.fontSizePt = positions.get(0).getFontSizeInPt();
                    }
                }
            };
            stripper.getText(doc);

            assertNotNull(result.pageSize);
            return result;
        }
    }

    private static InputStream resource(String path) {
        return DotsPerPixelTest.class.getClassLoader().getResourceAsStream(path);
    }
}
