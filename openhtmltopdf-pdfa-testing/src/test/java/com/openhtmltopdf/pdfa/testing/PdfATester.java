package com.openhtmltopdf.pdfa.testing;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertFalse;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.stream.Collectors;

import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.text.PDFMarkedContentExtractor;
import org.apache.pdfbox.text.TextPosition;
import org.junit.BeforeClass;
import org.junit.Test;
import org.verapdf.gf.foundry.VeraGreenfieldFoundryProvider;
import org.verapdf.pdfa.Foundries;
import org.verapdf.pdfa.PDFAParser;
import org.verapdf.pdfa.PDFAValidator;
import org.verapdf.pdfa.VeraPDFFoundry;
import org.verapdf.pdfa.flavours.PDFAFlavour;
import org.verapdf.pdfa.results.TestAssertion.Status;
import org.verapdf.pdfa.results.TestAssertion;
import org.verapdf.pdfa.results.ValidationResult;

import com.openhtmltopdf.outputdevice.helper.ExternalResourceControlPriority;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder.PdfAConformance;
import com.openhtmltopdf.util.XRLog;

public class PdfATester {
    @BeforeClass
    public static void initialize() {
        VeraGreenfieldFoundryProvider.initialise();

        XRLog.listRegisteredLoggers().forEach(log -> XRLog.setLevel(log, Level.WARNING));
    }

    public static <T> Predicate<T> distinctByKey(Function<? super T, ?> keyExtractor) {
        Set<Object> seen = ConcurrentHashMap.newKeySet();
        return t -> seen.add(keyExtractor.apply(t));
    }

    public boolean run(String resource, PDFAFlavour flavour, PdfAConformance conform) throws Exception  {
        byte[] htmlBytes = null;
        try (InputStream is = PdfATester.class.getResourceAsStream("/html/" + resource + ".html")) {
            htmlBytes = IOUtils.toByteArray(is);
        }
        String html = new String(htmlBytes, StandardCharsets.UTF_8);
        
        Files.createDirectories(Paths.get("target/test/artefacts/"));
        if (!Files.exists(Paths.get("target/test/artefacts/Karla-Bold.ttf"))) {
            try (InputStream in = PdfATester.class.getResourceAsStream("/fonts/Karla-Bold.ttf")) {
                Files.write(Paths.get("target/test/artefacts/Karla-Bold.ttf"), IOUtils.toByteArray(in));
            }
        }
        
        byte[] pdfBytes;
        
            PdfRendererBuilder builder = new PdfRendererBuilder();
            //builder.testMode(true);
            builder.usePdfVersion(conform.getPart() == 1 ? 1.4f : 1.5f);
            builder.usePdfAConformance(conform);
            builder.useFont(new File("target/test/artefacts/Karla-Bold.ttf"), "TestFont");
            builder.withHtmlContent(html, PdfATester.class.getResource("/html/").toString());

            // File embeds are blocked by default, allow everything.
            builder.useExternalResourceAccessControl((uri, type) -> true, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
            builder.useExternalResourceAccessControl((uri, type) -> true, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI);

            try (InputStream colorProfile = PdfATester.class.getResourceAsStream("/colorspaces/sRGB.icc")) {
                byte[] colorProfileBytes = IOUtils.toByteArray(colorProfile);
                builder.useColorProfile(colorProfileBytes);
            }
        
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            builder.toStream(baos);
            builder.run();
            pdfBytes = baos.toByteArray();
        
        Files.createDirectories(Paths.get("target/test/pdf/"));
        Files.write(Paths.get("target/test/pdf/" + resource + "--" + flavour + ".pdf"), pdfBytes);
        
       

        try (VeraPDFFoundry foundry = Foundries.defaultInstance();
             InputStream is = new ByteArrayInputStream(pdfBytes);
             PDFAValidator validator = foundry.createValidator(flavour, true);
             PDFAParser parser = foundry.createParser(is, flavour)) {

            ValidationResult result = validator.validate(parser);

            List<TestAssertion> asserts = result.getTestAssertions().stream()
                                    .filter(ta -> ta.getStatus() == Status.FAILED)
                                    .filter(distinctByKey(TestAssertion::getRuleId))
                                    .collect(Collectors.toList());
                    
            String errs = asserts.stream()
                    .map(ta -> String.format("%s\n    %s", ta.getMessage().replaceAll("\\s+", " "), ta.getLocation().getContext()))
                    .collect(Collectors.joining("\n    ", "[\n    ", "\n]"));
            
            System.err.format("\nDISTINCT ERRORS(%s--%s) (%d): %s\n", resource, flavour, asserts.size(), errs);
            
            return asserts.isEmpty() && result.isCompliant();
        }
    }
    
    /**
     * PDF/A conformance. Issue 326.
     * NOTE: PDF/A1 standards do not support alpha in images.
     */
    @Test
    public void testAllInOnePdfA1b() throws Exception {
        assertTrue(run("all-in-one-no-alpha", PDFAFlavour.PDFA_1_B, PdfAConformance.PDFA_1_B));
    }

    @Test
    public void testAllInOnePdfA1a() throws Exception {
        assertTrue(run("all-in-one-no-alpha", PDFAFlavour.PDFA_1_A, PdfAConformance.PDFA_1_A));
    }
    
    @Test
    public void testAllInOnePdfA2b() throws Exception {
        assertTrue(run("all-in-one", PDFAFlavour.PDFA_2_B, PdfAConformance.PDFA_2_B));
    }

    @Test
    public void testAllInOnePdfA2a() throws Exception {
        assertTrue(run("all-in-one", PDFAFlavour.PDFA_2_A, PdfAConformance.PDFA_2_A));
    }
    
    @Test
    public void testAllInOnePdfA2u() throws Exception {
        assertTrue(run("all-in-one", PDFAFlavour.PDFA_2_U, PdfAConformance.PDFA_2_U));
    }

    @Test
    public void testAllInOnePdfA3a() throws Exception {
        assertTrue(run("all-in-one", PDFAFlavour.PDFA_3_A, PdfAConformance.PDFA_3_A));
    }

    @Test
    public void testAllInOnePdfA3u() throws Exception {
        assertTrue(run("all-in-one", PDFAFlavour.PDFA_3_U, PdfAConformance.PDFA_3_U));
    }

    /**
     * Boxes spanning dozens of pages must not write coordinates beyond the
     * PDF/A-1 real value limit of 32767 (issue 290).
     */
    @Test
    public void testLongBoxPdfA1b() throws Exception {
        assertTrue(run("long-box", PDFAFlavour.PDFA_1_B, PdfAConformance.PDFA_1_B));
    }

    /**
     * Gradients with colors that are not opaque are painted through a soft mask, which
     * PDF/A-1 forbids and later versions allow.
     */
    @Test
    public void testGradientAlpha() throws Exception {
        assertTrue(run("gradient-alpha", PDFAFlavour.PDFA_1_B, PdfAConformance.PDFA_1_B));
        assertTrue(run("gradient-alpha", PDFAFlavour.PDFA_2_A, PdfAConformance.PDFA_2_A));
        assertTrue(run("gradient-alpha", PDFAFlavour.PDFA_3_B, PdfAConformance.PDFA_3_B));
    }

    /**
     * Blurred box shadows are painted through a soft mask, which PDF/A-1 forbids and
     * later versions allow.
     */
    @Test
    public void testBoxShadowBlur() throws Exception {
        assertTrue(run("box-shadow-blur", PDFAFlavour.PDFA_1_B, PdfAConformance.PDFA_1_B));
        assertTrue(run("box-shadow-blur", PDFAFlavour.PDFA_2_A, PdfAConformance.PDFA_2_A));
        assertTrue(run("box-shadow-blur", PDFAFlavour.PDFA_3_B, PdfAConformance.PDFA_3_B));
    }

    /**
     * File embedding is allowed as of PDF/A3.
     */
    @Test
    public void testFileEmbedA3b() throws Exception {
        assertTrue(run("file-embed", PDFAFlavour.PDFA_3_B, PdfAConformance.PDFA_3_B));
    }

    /**
     * A form without controls must not produce an AcroForm, which would carry
     * the NeedAppearances flag PDF/A forbids. Issue 289.
     */
    @Test
    public void testEmptyFormPdfA1b() throws Exception {
        assertTrue(run("form-empty", PDFAFlavour.PDFA_1_B, PdfAConformance.PDFA_1_B));

        try (PDDocument doc = Loader.loadPDF(new File("target/test/pdf/form-empty--" + PDFAFlavour.PDFA_1_B + ".pdf"))) {
            assertNull(doc.getDocumentCatalog().getAcroForm());
        }
    }

    /**
     * Form controls in PDF/A need appearance streams instead of NeedAppearances. Issue 289.
     */
    @Test
    public void testFormControlsPdfA1b() throws Exception {
        assertTrue(run("form-controls", PDFAFlavour.PDFA_1_B, PdfAConformance.PDFA_1_B));

        try (PDDocument doc = Loader.loadPDF(new File("target/test/pdf/form-controls--" + PDFAFlavour.PDFA_1_B + ".pdf"))) {
            PDAcroForm acro = doc.getDocumentCatalog().getAcroForm();
            assertFalse(acro.getNeedAppearances());
            assertEquals(11, acro.getFields().size());
        }
    }

    @Test
    public void testFormControlsPdfA2b() throws Exception {
        assertTrue(run("form-controls", PDFAFlavour.PDFA_2_B, PdfAConformance.PDFA_2_B));
    }

    @Test
    public void testPaginatedTable() throws Exception {
        // Ensure the paginated table document is PDF-A compliant
        assertTrue(run("paginated-table", PDFAFlavour.PDFA_3_A, PdfAConformance.PDFA_3_A));

        // Check the generated document and ensure, that the pagined header is
        // only represented once in the marked content. All other instances of
        // the visible headers are marked as artifacts.
        try(PDDocument doc = Loader.loadPDF(new File("target/test/pdf/paginated-table--" + PDFAFlavour.PDFA_3_A + ".pdf"))) {
            PDFMarkedContentExtractor extractor = new PDFMarkedContentExtractor();
            extractor.setSuppressDuplicateOverlappingText(false);
            for(PDPage page: doc.getPages()) {
                extractor.processPage(page);
            }
            List<String> textsFromMarkedContent = extractor.getMarkedContents()
                    .stream()
                    .filter(pdmc -> !"Artifact".equals(pdmc.getTag()))
                    .map(pdmc -> {
                        String textContent = pdmc
                                .getContents()
                                .stream()
                                .filter(o -> o instanceof TextPosition)
                                .map(o -> ((TextPosition) o).toString())
                                .collect(Collectors.joining(""));
                        return textContent;
                    })
                    .collect(Collectors.toList());
            Map<String, Long> textStats = textsFromMarkedContent
                    .stream()
                    .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));

            // Try to find the column headers/footers in the text statistics.
            // This assumes that the header/footer are unique enough to be found
            // like this.
            assertEquals("Column header found multiple times", 1L, (long) textStats.getOrDefault("Name", -1L));
            assertEquals("Column header found multiple times", 1L, (long) textStats.getOrDefault("Value", -1L));
            assertEquals("Column footer found multiple times", 1L, (long) textStats.getOrDefault("Summary", -1L));
            assertEquals("Column footer found multiple times", 1L, (long) textStats.getOrDefault("Demo", -1L));
        }
    }

}
