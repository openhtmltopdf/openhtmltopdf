package com.openhtmltopdf.nonvisualregressiontests;

import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.svgsupport.BatikSVGDrawer;
import com.openhtmltopdf.testlistener.PrintingRunner;

/**
 * Tests that SVG elements with an opacity stay vector art where one color takes it.
 */
@RunWith(PrintingRunner.class)
public class SvgOpacityTest {

    @Test
    public void testOneColorStaysVector() throws IOException {
        assertEquals("fill", 0, images("<circle cx='30' cy='30' r='25' fill='#c06' opacity='0.5'/>"));
        assertEquals("stroke", 0, images("<path d='M0 0h50v50' fill='none' stroke='red' opacity='0.5'/>"));
        assertEquals("text", 0, images("<text x='5' y='30' opacity='0.5'>Text <tspan fill='red'>red</tspan></text>"));
        assertEquals("group with one child", 0, images("<g opacity='0.5'><g opacity='0.5'><rect width='9' height='9'/></g></g>"));
    }

    @Test
    public void testOverlappingPartsAreFlattened() throws IOException {
        assertEquals("fill and stroke", 1, images("<circle cx='30' cy='30' r='25' fill='#c06' stroke='red' opacity='0.5'/>"));
        assertEquals("group", 1, images("<g opacity='0.5'><rect width='9' height='9'/><rect width='5' height='5'/></g>"));
    }

    private static int images(String svg) throws IOException {
        ByteArrayOutputStream actual = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent("<html><body><svg xmlns='http://www.w3.org/2000/svg' width='90' height='60'>" +
                svg + "</svg></body></html>", null);
        builder.useSVGDrawer(new BatikSVGDrawer());
        builder.toStream(actual);
        builder.run();

        try (PDDocument doc = Loader.loadPDF(actual.toByteArray())) {
            return images(doc.getPage(0).getResources());
        }
    }

    private static int images(PDResources resources) throws IOException {
        int count = 0;
        for (COSName name : resources.getXObjectNames()) {
            PDXObject object = resources.getXObject(name);
            if (object instanceof PDImageXObject) {
                count++;
            } else if (object instanceof PDFormXObject && ((PDFormXObject) object).getResources() != null) {
                count += images(((PDFormXObject) object).getResources());
            }
        }
        return count;
    }
}
