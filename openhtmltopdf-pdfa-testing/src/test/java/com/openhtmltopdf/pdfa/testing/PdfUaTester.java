package com.openhtmltopdf.pdfa.testing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.stream.Collectors;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.common.COSObjectable;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureElement;
import org.apache.pdfbox.pdmodel.documentinterchange.taggedpdf.StandardStructureTypes;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationFileAttachment;
import org.junit.BeforeClass;
import org.junit.Test;
import org.verapdf.gf.foundry.VeraGreenfieldFoundryProvider;
import org.verapdf.pdfa.Foundries;
import org.verapdf.pdfa.PDFAParser;
import org.verapdf.pdfa.PDFAValidator;
import org.verapdf.pdfa.VeraPDFFoundry;
import org.verapdf.pdfa.flavours.PDFAFlavour;
import org.verapdf.pdfa.results.TestAssertion;
import org.verapdf.pdfa.results.TestAssertion.Status;
import org.verapdf.pdfa.results.ValidationResult;

import com.openhtmltopdf.outputdevice.helper.ExternalResourceControlPriority;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.util.XRLog;

/**
 * PDF/UA-1 validation tests using veraPDF.
 * Validates structure tree ordering (rule 7.4.2-1) and link structure (rules 7.18.x).
 */
public class PdfUaTester {
    @BeforeClass
    public static void initialize() {
        VeraGreenfieldFoundryProvider.initialise();
        XRLog.listRegisteredLoggers().forEach(log -> XRLog.setLevel(log, Level.WARNING));
    }

    private static <T> Predicate<T> distinctByKey(Function<? super T, ?> keyExtractor) {
        Set<Object> seen = ConcurrentHashMap.newKeySet();
        return t -> seen.add(keyExtractor.apply(t));
    }

    private boolean run(String resource) throws Exception {
        return run(resource, builder -> { });
    }

    private boolean run(String resource, java.util.function.Consumer<PdfRendererBuilder> config) throws Exception {
        byte[] htmlBytes;
        try (InputStream is = PdfUaTester.class.getResourceAsStream("/html/" + resource + ".html")) {
            if (is == null) {
                throw new IllegalStateException("HTML resource /html/" + resource + ".html not found");
            }
            htmlBytes = IOUtils.toByteArray(is);
        }
        String html = new String(htmlBytes, StandardCharsets.UTF_8);

        Files.createDirectories(Paths.get("target/test/artefacts/"));
        if (!Files.exists(Paths.get("target/test/artefacts/Karla-Bold.ttf"))) {
            try (InputStream in = PdfUaTester.class.getResourceAsStream("/fonts/Karla-Bold.ttf")) {
                if (in == null) {
                    throw new IllegalStateException("Font resource /fonts/Karla-Bold.ttf not found");
                }
                Files.write(Paths.get("target/test/artefacts/Karla-Bold.ttf"), IOUtils.toByteArray(in));
            }
        }

        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.usePdfVersion(1.7f);
        builder.usePdfUaAccessibility(true);
        builder.useFont(new File("target/test/artefacts/Karla-Bold.ttf"), "TestFont");
        builder.withHtmlContent(html, PdfUaTester.class.getResource("/html/").toString());
        builder.useExternalResourceAccessControl((uri, type) -> true, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
        builder.useExternalResourceAccessControl((uri, type) -> true, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        builder.toStream(baos);
        config.accept(builder);
        builder.run();
        byte[] pdfBytes = baos.toByteArray();

        Files.createDirectories(Paths.get("target/test/pdf/"));
        Files.write(Paths.get("target/test/pdf/" + resource + "--PDFUA_1.pdf"), pdfBytes);

        PDFAFlavour flavour = PDFAFlavour.PDFUA_1;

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

            System.err.format("\nDISTINCT ERRORS(%s--PDFUA_1) (%d): %s\n", resource, asserts.size(), errs);

            return asserts.isEmpty() && result.isCompliant();
        }
    }

    @Test
    public void testAllInOnePdfUa1() throws Exception {
        assertTrue(run("all-in-one"));
    }

    /**
     * File attachment annotations (from {@code <a download>}) must be nested in an
     * Annot structure element and carry a /Contents description (GH issues #65, #66).
     */
    @Test
    public void testFileEmbedPdfUa1() throws Exception {
        assertTrue(run("file-embed"));
        assertTrue(run("pdfua-file-embed"));

        try (PDDocument doc = Loader.loadPDF(new File("target/test/pdf/pdfua-file-embed--PDFUA_1.pdf"))) {
            List<String> contents = new ArrayList<>();
            for (PDAnnotation annot : doc.getPage(0).getAnnotations()) {
                assertTrue(annot instanceof PDAnnotationFileAttachment);
                PDStructureElement parent = new PDStructureElement((COSDictionary) ((COSObjectable) doc.getDocumentCatalog()
                        .getStructureTreeRoot().getParentTree().getValue(annot.getStructParent())).getCOSObject());
                assertEquals(StandardStructureTypes.ANNOT, parent.getStructureType());
                assertEquals(StandardStructureTypes.LINK, ((PDStructureElement) parent.getParent()).getStructureType());
                contents.add(annot.getContents());
            }
            // One annotation per line box of each link; the wrapped link gives several.
            assertTrue(contents.size() >= 4);
            assertEquals("Structure test page", contents.get(contents.size() - 1));
            assertTrue(contents.subList(0, contents.size() - 1).stream().allMatch("source.html"::equals));
        }
    }

    @Test
    public void testStructureWithRunningFooterLinks() throws Exception {
        assertTrue(run("pdfua-structure"));
    }

    /**
     * The copies of the text drawn for text-shadow are artifacts: the structure tree
     * holds each text once.
     */
    @Test
    public void testTextShadowPdfUa1() throws Exception {
        assertTrue(run("pdfua-text-shadow"));
        assertMarkedContentReferencesResolve("pdfua-text-shadow", false);

        // Count the text showing operators inside Span (content) and Artifact marked
        // content: the heading has two shadows, the paragraph one.
        try (PDDocument doc = Loader.loadPDF(new File("target/test/pdf/pdfua-text-shadow--PDFUA_1.pdf"))) {
            List<Object> tokens = new org.apache.pdfbox.pdfparser.PDFStreamParser(doc.getPage(0)).parse();
            java.util.Deque<String> open = new java.util.ArrayDeque<>();
            int inSpan = 0;
            int inArtifact = 0;
            for (int i = 0; i < tokens.size(); i++) {
                Object token = tokens.get(i);
                if (token instanceof org.apache.pdfbox.contentstream.operator.Operator) {
                    String op = ((org.apache.pdfbox.contentstream.operator.Operator) token).getName();
                    if (op.equals("BDC") || op.equals("BMC")) {
                        Object tag = tokens.get(i - (op.equals("BDC") ? 2 : 1));
                        open.push(((org.apache.pdfbox.cos.COSName) tag).getName());
                    } else if (op.equals("EMC")) {
                        open.pop();
                    } else if (op.equals("Tj") || op.equals("TJ")) {
                        if (open.contains("Artifact")) {
                            inArtifact++;
                        } else if (open.contains("Span")) {
                            inSpan++;
                        }
                    }
                }
            }
            assertEquals("the text once, as content", 2, inSpan);
            assertEquals("each shadow as an artifact", 3, inArtifact);
        }
    }

    /**
     * object-fit: cover and none clip the image to its content box, inside its Figure.
     */
    @Test
    public void testObjectFitPdfUa1() throws Exception {
        assertTrue(run("pdfua-object-fit"));
        assertMarkedContentReferencesResolve("pdfua-object-fit", false);
    }

    @Test
    public void testDescriptionListsPdfUa1() throws Exception {
        assertTrue(run("pdfua-description-lists"));
    }

    /**
     * An absolutely positioned li::before, as used for custom list markers, must not
     * make a list item outside its list (GH issue #96).
     */
    @Test
    public void testPositionedListItemMarkerPdfUa1() throws Exception {
        assertTrue(run("pdfua-positioned-list-marker"));
    }

    /**
     * Content inside an opacity group is drawn in the group's form XObject, so it is
     * marked and numbered in that form's stream; the form gets its own parent tree
     * entry. GH issue #50.
     */
    @Test
    public void testOpacityGroupsPdfUa1() throws Exception {
        assertTrue(run("pdfua-opacity"));
        assertMarkedContentReferencesResolve("pdfua-opacity");
    }

    /**
     * Blurred box shadows are decoration, and their masks carry no content.
     */
    @Test
    public void testBoxShadowBlurPdfUa1() throws Exception {
        assertTrue(run("box-shadow-blur"));
    }

    /**
     * The notes with the content of closed details elements are tagged, beside a link too.
     */
    @Test
    public void testDetailsNotePdfUa1() throws Exception {
        assertTrue(run("pdfua-details-note",
                builder -> builder.renderClosedDetails(PdfRendererBuilder.ClosedDetails.AS_ANNOTATION)));

        try (PDDocument doc = Loader.loadPDF(new File("target/test/pdf/pdfua-details-note--PDFUA_1.pdf"))) {
            List<String> types = new ArrayList<>();
            for (PDAnnotation annot : doc.getPage(0).getAnnotations()) {
                types.add(annot.getSubtype());
            }
            // The link comes last, so that it is above the note.
            assertEquals(java.util.Arrays.asList("Highlight", "Highlight", "Link"), types);
        }
    }

    /**
     * veraPDF does not check that a marked-content reference leads to the content it
     * stands for: this checks that each one names an MCID that draws something in
     * its stream (the page's, or the form's given by /Stm), and that the parent tree
     * entry of that stream maps the MCID back to the referring structure element.
     */
    private static void assertMarkedContentReferencesResolve(String resource) throws Exception {
        assertMarkedContentReferencesResolve(resource, true);
    }

    private static void assertMarkedContentReferencesResolve(String resource, boolean expectFormReferences) throws Exception {
        try (org.apache.pdfbox.pdmodel.PDDocument doc = org.apache.pdfbox.Loader.loadPDF(
                new File("target/test/pdf/" + resource + "--PDFUA_1.pdf"))) {
            MarkedContentChecker checker = new MarkedContentChecker(doc);
            checker.walk(doc.getDocumentCatalog().getStructureTreeRoot().getCOSObject());
            assertTrue("references checked", checker.references > 0);
            assertTrue("references into a form", !expectFormReferences || checker.formReferences > 0);
            assertTrue("broken references: " + checker.broken, checker.broken.isEmpty());
        }
    }

    private static class MarkedContentChecker {
        private final java.util.Map<Integer, org.apache.pdfbox.cos.COSArray> parentTree = new java.util.HashMap<>();
        private final java.util.Map<org.apache.pdfbox.cos.COSBase, java.util.Set<Integer>> drawn = new java.util.IdentityHashMap<>();
        private final List<String> broken = new java.util.ArrayList<>();
        private int references;
        private int formReferences;

        MarkedContentChecker(org.apache.pdfbox.pdmodel.PDDocument doc) {
            org.apache.pdfbox.cos.COSArray nums = doc.getDocumentCatalog().getStructureTreeRoot()
                    .getParentTree().getCOSObject().getCOSArray(org.apache.pdfbox.cos.COSName.NUMS);
            for (int i = 0; i < nums.size(); i += 2) {
                org.apache.pdfbox.cos.COSBase value = nums.getObject(i + 1);
                if (value instanceof org.apache.pdfbox.cos.COSArray) {
                    parentTree.put(((org.apache.pdfbox.cos.COSInteger) nums.getObject(i)).intValue(),
                            (org.apache.pdfbox.cos.COSArray) value);
                }
            }
        }

        void walk(org.apache.pdfbox.cos.COSDictionary node) throws IOException {
            org.apache.pdfbox.cos.COSBase k = node.getDictionaryObject(org.apache.pdfbox.cos.COSName.K);
            List<org.apache.pdfbox.cos.COSBase> kids = new java.util.ArrayList<>();
            if (k instanceof org.apache.pdfbox.cos.COSArray) {
                for (org.apache.pdfbox.cos.COSBase kid : (org.apache.pdfbox.cos.COSArray) k) {
                    kids.add(kid instanceof org.apache.pdfbox.cos.COSObject ? ((org.apache.pdfbox.cos.COSObject) kid).getObject() : kid);
                }
            } else if (k != null) {
                kids.add(k);
            }

            for (org.apache.pdfbox.cos.COSBase kid : kids) {
                if (kid instanceof org.apache.pdfbox.cos.COSInteger) {
                    check(node, (org.apache.pdfbox.cos.COSDictionary) node.getDictionaryObject(org.apache.pdfbox.cos.COSName.PG), null,
                            ((org.apache.pdfbox.cos.COSInteger) kid).intValue());
                } else if (kid instanceof org.apache.pdfbox.cos.COSDictionary) {
                    org.apache.pdfbox.cos.COSDictionary dict = (org.apache.pdfbox.cos.COSDictionary) kid;
                    org.apache.pdfbox.cos.COSName type = dict.getCOSName(org.apache.pdfbox.cos.COSName.TYPE);
                    if (org.apache.pdfbox.cos.COSName.MCR.equals(type)) {
                        org.apache.pdfbox.cos.COSDictionary page = (org.apache.pdfbox.cos.COSDictionary) (dict.containsKey(org.apache.pdfbox.cos.COSName.PG) ?
                                dict.getDictionaryObject(org.apache.pdfbox.cos.COSName.PG) : node.getDictionaryObject(org.apache.pdfbox.cos.COSName.PG));
                        check(node, page, (org.apache.pdfbox.cos.COSStream) dict.getDictionaryObject(org.apache.pdfbox.cos.COSName.getPDFName("Stm")),
                                dict.getInt(org.apache.pdfbox.cos.COSName.MCID));
                    } else if (!org.apache.pdfbox.cos.COSName.OBJR.equals(type)) {
                        walk(dict);
                    }
                }
            }
        }

        private void check(org.apache.pdfbox.cos.COSDictionary element, org.apache.pdfbox.cos.COSDictionary page,
                org.apache.pdfbox.cos.COSStream form, int mcid) throws IOException {
            references++;
            java.util.Set<Integer> mcids = new java.util.HashSet<>();
            org.apache.pdfbox.cos.COSDictionary owner;
            if (form != null) {
                formReferences++;
                owner = form;
                mcids.addAll(drawnMcids(form));
            } else {
                owner = page;
                java.util.Iterator<org.apache.pdfbox.pdmodel.common.PDStream> streams =
                        new org.apache.pdfbox.pdmodel.PDPage(page).getContentStreams();
                while (streams.hasNext()) {
                    mcids.addAll(drawnMcids(streams.next().getCOSObject()));
                }
            }

            org.apache.pdfbox.cos.COSArray parents = parentTree.get(owner.getInt(org.apache.pdfbox.cos.COSName.STRUCT_PARENTS, -1));
            boolean parentMatches = parents != null && mcid < parents.size() && parents.getObject(mcid) == element;
            if (!mcids.contains(mcid) || !parentMatches) {
                broken.add(element.getNameAsString(org.apache.pdfbox.cos.COSName.S) + " MCID " + mcid +
                        (form != null ? " in a form" : " on a page") +
                        (mcids.contains(mcid) ? "" : ", draws nothing") + (parentMatches ? "" : ", wrong parent"));
            }
        }

        /**
         * The MCIDs of the marked-content sequences in this stream that draw something.
         */
        private java.util.Set<Integer> drawnMcids(org.apache.pdfbox.cos.COSStream stream) throws IOException {
            java.util.Set<Integer> result = drawn.get(stream);
            if (result != null) {
                return result;
            }
            result = new java.util.HashSet<>();
            java.util.Set<String> painting = new java.util.HashSet<>(java.util.Arrays.asList(
                    "Tj", "TJ", "'", "\"", "Do", "f", "F", "f*", "S", "s", "B", "B*", "b", "b*", "sh"));
            java.util.Deque<Integer> open = new java.util.ArrayDeque<>();
            Object previous = null;
            for (Object token : new org.apache.pdfbox.pdfparser.PDFStreamParser(
                    new org.apache.pdfbox.pdmodel.common.PDStream(stream).toByteArray()).parse()) {
                if (token instanceof org.apache.pdfbox.contentstream.operator.Operator) {
                    String name = ((org.apache.pdfbox.contentstream.operator.Operator) token).getName();
                    if (name.equals("BDC")) {
                        open.push(previous instanceof org.apache.pdfbox.cos.COSDictionary &&
                                ((org.apache.pdfbox.cos.COSDictionary) previous).containsKey(org.apache.pdfbox.cos.COSName.MCID) ?
                                ((org.apache.pdfbox.cos.COSDictionary) previous).getInt(org.apache.pdfbox.cos.COSName.MCID) : -1);
                    } else if (name.equals("BMC")) {
                        open.push(-1);
                    } else if (name.equals("EMC")) {
                        if (!open.isEmpty()) {
                            open.pop();
                        }
                    } else if (painting.contains(name)) {
                        for (int id : open) {
                            if (id >= 0) {
                                result.add(id);
                            }
                        }
                    }
                }
                previous = token;
            }
            drawn.put(stream, result);
            return result;
        }
    }

    /**
     * A transformed cell is painted in its own layer; in a paginated table that
     * starts below page 1, its head is reached through the cell, before the table has a
     * structure element. The head and the table must still be tagged as THead and
     * Table (GH issue #294; this threw a NullPointerException).
     */
    @Test
    public void testTransformedCellInRepeatedTableHeadPdfUa1() throws Exception {
        assertTrue(run("pdfua-transformed-thead-cell"));
        assertMarkedContentReferencesResolve("pdfua-transformed-thead-cell", false);

        try (org.apache.pdfbox.pdmodel.PDDocument doc = org.apache.pdfbox.Loader.loadPDF(
                new File("target/test/pdf/pdfua-transformed-thead-cell--PDFUA_1.pdf"))) {
            List<String> tableKids = new java.util.ArrayList<>();
            collectTableKidTypes(doc.getDocumentCatalog().getStructureTreeRoot().getKids(), tableKids);
            assertEquals(java.util.Arrays.asList("THead", "TBody", "TFoot"), tableKids);
        }
    }

    private static void collectTableKidTypes(List<Object> kids, List<String> result) {
        for (Object kid : kids) {
            if (kid instanceof org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureElement) {
                org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureElement elem =
                        (org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureElement) kid;
                if ("Table".equals(elem.getStructureType())) {
                    for (Object tableKid : elem.getKids()) {
                        result.add(((org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureElement) tableKid).getStructureType());
                    }
                } else {
                    collectTableKidTypes(elem.getKids(), result);
                }
            }
        }
    }

    /**
     * Verifies that empty img elements (no src or broken src) do not cause
     * NPE in FigureStructualElement.finish() when building the PDF/UA
     * structure tree. The FigureContentItem may be null if no content was
     * painted for the replaced element.
     */
    @Test
    public void testEmptyFigureDoesNotCauseNpe() throws Exception {
        // Should not throw NPE — compliance is not required, just no crash.
        run("pdfua-figure-empty");
    }
}
