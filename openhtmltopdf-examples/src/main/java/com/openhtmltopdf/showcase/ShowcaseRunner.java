package com.openhtmltopdf.showcase;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;

import com.openhtmltopdf.bidi.support.ICUBidiReorderer;
import com.openhtmltopdf.bidi.support.ICUBidiSplitter;
import com.openhtmltopdf.objects.zxing.ZXingObjectDrawer;
import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.render.DefaultObjectDrawerFactory;
import com.openhtmltopdf.svgsupport.BatikSVGDrawer;

/**
 * Renders the showcase documents of the README from
 * <code>src/main/resources/showcase/</code> to PDF files.
 * <p>
 * Usage: <code>ShowcaseRunner [output directory [name ...]]</code>. Without
 * arguments all documents are written to <code>target/showcase</code>.
 */
public class ShowcaseRunner {
    private static final String RESOURCES = "/showcase/";
    private static final String FONTS = "/visualtest/html/fonts/";
    private static final String[] DOCUMENTS = { "invoice", "report", "ticket", "leaflet" };
    private static final String ACCESSIBLE = "leaflet";

    public static void main(String[] args) throws Exception {
        File outDir = new File(args.length > 0 ? args[0] : "target/showcase");

        if (!outDir.isDirectory() && !outDir.mkdirs()) {
            throw new IOException("Cannot create " + outDir);
        }

        if (args.length > 1) {
            for (int i = 1; i < args.length; i++) {
                render(args[i], outDir);
            }
        } else {
            for (String name : DOCUMENTS) {
                render(name, outDir);
            }
        }
    }

    private static void render(String name, File outDir) throws Exception {
        URL html = ShowcaseRunner.class.getResource(RESOURCES + name + ".html");
        File pdf = new File(outDir, name + ".pdf");

        try (OutputStream os = new FileOutputStream(pdf)) {
            PdfRendererBuilder builder = new PdfRendererBuilder();

            // The documents are well-formed XML, so they need no HTML parser such as jsoup.
            // Relative links, here to an SVG image, are resolved against this URI.
            builder.withUri(html.toString());

            // Fonts for font-family in CSS. One file per weight.
            builder.useFont(() -> font("SourceSansPro-Regular.ttf"), "Source Sans Pro", 400, FontStyle.NORMAL, true);
            builder.useFont(() -> font("Karla-Bold.ttf"), "Karla", 700, FontStyle.NORMAL, true);
            builder.useFont(() -> font("NotoNaskhArabic-Regular.ttf"), "Noto Naskh Arabic", 400, FontStyle.NORMAL, true);
            // Kerning is off by default.
            builder.useFontKerning(true);

            // Optional modules: SVG, right-to-left text, QR codes.
            builder.useSVGDrawer(new BatikSVGDrawer());
            builder.useUnicodeBidiSplitter(new ICUBidiSplitter.ICUBidiSplitterFactory());
            builder.useUnicodeBidiReorderer(new ICUBidiReorderer());

            DefaultObjectDrawerFactory objects = new DefaultObjectDrawerFactory();
            objects.registerDrawer("image/barcode", new ZXingObjectDrawer());
            builder.useObjectDrawerFactory(objects);

            if (name.equals(ACCESSIBLE)) {
                // Tagged for screen readers: PDF/UA.
                builder.usePdfUaAccessibility(true);
            }

            builder.toStream(os);
            builder.run();
        }

        System.out.println("Wrote " + pdf.getPath());
    }

    private static InputStream font(String file) {
        return ShowcaseRunner.class.getResourceAsStream(FONTS + file);
    }
}
