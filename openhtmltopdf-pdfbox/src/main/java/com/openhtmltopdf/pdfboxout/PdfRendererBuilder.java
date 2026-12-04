package com.openhtmltopdf.pdfboxout;

import com.openhtmltopdf.css.constants.IdentValue;
import com.openhtmltopdf.extend.FSCacheEx;
import com.openhtmltopdf.extend.FSCacheValue;
import com.openhtmltopdf.extend.FSSupplier;
import com.openhtmltopdf.extend.Hyphenator;
import com.openhtmltopdf.extend.NamespaceHandler;
import com.openhtmltopdf.extend.SVGDrawer;
import com.openhtmltopdf.extend.impl.FSNoOpCacheStore;
import com.openhtmltopdf.outputdevice.helper.*;
import com.openhtmltopdf.pdfboxout.PdfBoxFontResolver.FontGroup;
import com.openhtmltopdf.util.LogMessageId;
import com.openhtmltopdf.util.OpenUtil;
import com.openhtmltopdf.util.XRLog;
import org.apache.pdfbox.pdmodel.PDDocument;

import java.awt.*;
import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.util.EnumSet;
import java.util.logging.Level;

@SuppressWarnings({"UnusedReturnValue", "unused"}) // Return values are used by clients
public class PdfRendererBuilder extends BaseRendererBuilder<PdfRendererBuilder, PdfRendererBuilderState> {

    public PdfRendererBuilder() {
        super(new PdfRendererBuilderState());

        for (CacheStore cacheStore : CacheStore.values()) {
            // Use the flyweight pattern to initialize all caches with a no-op implementation to
            // avoid excessive null handling.
            state._caches.put(cacheStore, FSNoOpCacheStore.INSTANCE);
        }
    }

    /**
     * Run the XHTML/XML to PDF conversion and output to an output stream set by
     * toStream.
     */
    public void run() throws IOException {
        try (Closeable d = applyDiagnosticConsumer();
             PdfBoxRenderer renderer = this.buildPdfRenderer(d)) {
            renderer.createPDF();
        }
    }

    /**
     * Build a PdfBoxRenderer for further customization. Remember to call
     * {@link PdfBoxRenderer#close()} after use.
     */
    public PdfBoxRenderer buildPdfRenderer() {
        Closeable d = applyDiagnosticConsumer();
        try {
            return buildPdfRenderer(d);
        } catch (Throwable e) {
            OpenUtil.closeQuietly(d);
            throw e;
        }
    }

    public PdfBoxRenderer buildPdfRenderer(Closeable diagnosticConsumer) {
        UnicodeImplementation unicode = new UnicodeImplementation(state._reorderer, state._splitter, state._lineBreaker,
                state._unicodeToLowerTransformer, state._unicodeToUpperTransformer, state._unicodeToTitleTransformer, state._textDirection,
                state._charBreaker);

        PageDimensions pageSize = new PageDimensions(state._pageWidth, state._pageHeight, state._isPageSizeInches);

        BaseDocument doc = new BaseDocument(state._baseUri, state._html, state._document, state._file, state._uri);

        PdfBoxRenderer renderer = new PdfBoxRenderer(doc, unicode, pageSize, state, diagnosticConsumer);

        try {
            PdfBoxFontResolver resolver = renderer.getFontResolver();

            for (AddedFont font : state._fonts) {

                if (state._svgImpl != null &&
                        font.usedFor.contains(FSFontUseCase.SVG)) {
                    addFontToDrawer(state._svgImpl, font);
                }

                if (state._mathmlImpl != null &&
                        font.usedFor.contains(FSFontUseCase.MATHML)) {
                    addFontToDrawer(state._mathmlImpl, font);
                }

                if (font.usedFor.contains(FSFontUseCase.DOCUMENT) ||
                        font.usedFor.contains(FSFontUseCase.FALLBACK_PRE) ||
                        font.usedFor.contains(FSFontUseCase.FALLBACK_FINAL)) {
                    IdentValue fontStyle = null;

                    if (font.style != null) {
                        switch (font.style) {
                            case NORMAL:
                                fontStyle = IdentValue.NORMAL;
                                break;
                            case ITALIC:
                                fontStyle = IdentValue.ITALIC;
                                break;
                            case OBLIQUE:
                                fontStyle = IdentValue.OBLIQUE;
                                break;
                            default:
                                fontStyle = null;
                                break;
                        }
                    }

                    FontGroup group;
                    if (font.usedFor.contains(FSFontUseCase.FALLBACK_PRE)) {
                        group = FontGroup.PRE_BUILT_IN_FALLBACK;
                    } else if (font.usedFor.contains(FSFontUseCase.FALLBACK_FINAL)) {
                        group = FontGroup.FINAL_FALLBACK;
                    } else {
                        group = FontGroup.MAIN;
                    }

                    // use InputStream supplier
                    if (font.supplier != null) {
                        resolver.addFont(font.supplier, font.family, font.weight, fontStyle, font.subset, group);
                    }
                    // use PDFont supplier
                    else if (font.pdfontSupplier != null) {
                        resolver.addFont((PDFontSupplier) font.pdfontSupplier, font.family, font.weight, fontStyle, font.subset, group);
                    }
                    // load via font File
                    else {
                        try {
                            resolver.addFont(font.fontFile, font.family, font.weight, fontStyle, font.subset, group);
                        } catch (Exception e) {
                            XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.INIT_FONT_COULD_NOT_BE_LOADED, font.fontFile.getPath(), e);
                        }
                    }
                }
            }
        } catch (Throwable e) {
            OpenUtil.closeQuietly(renderer);
            throw e;
        }

        return renderer;
    }

    /**
     * Registers a font with a SVG or MathML drawer. Fonts added as a PDFont supplier are
     * skipped, as those drawers can not make use of a PDFont.
     */
    private static void addFontToDrawer(SVGDrawer drawer, AddedFont font) {
        try {
            if (font.fontFile != null) {
                drawer.addFontFile(font.fontFile, font.family, font.weight, font.style);
            } else if (font.supplier != null) {
                drawer.addFontStream(font.supplier, font.family, font.weight, font.style);
            }
        } catch (IOException | FontFormatException e) {
            XRLog.log(Level.WARNING, LogMessageId.LogMessageId1Param.INIT_FONT_COULD_NOT_BE_LOADED,
                    font.fontFile != null ? font.fontFile.getPath() : font.family, e);
        }
    }

    /**
     * An output stream to output the resulting PDF. The caller is required to close
     * the output stream after calling run.
     */
    public PdfRendererBuilder toStream(OutputStream out) {
        state._os = out;
        return this;
    }

    /**
     * Set the PDF version, typically we use 1.7. If you set a lower version, it is
     * your responsibility to make sure no more recent PDF features are used.
     */
    public PdfRendererBuilder usePdfVersion(float version) {
        state._pdfVersion = version;
        return this;
    }

    /**
     * Set the PDF/A conformance, typically we use PDF/A-1
     * <p>
     * Note: PDF/A documents require fonts to be embedded. So if this is not set to NONE,
     * the built-in fonts will not be available and currently any text without a
     * specified and embedded font will cause the renderer to crash with an exception.
     */
    public PdfRendererBuilder usePdfAConformance(PdfAConformance pdfAConformance) {
        this.state._pdfAConformance = pdfAConformance;
        if (pdfAConformance.getPdfVersion() != 0f) {
            this.state._pdfVersion = pdfAConformance.getPdfVersion();
        }
        return this;
    }

    /**
     * Whether to conform to PDF/UA or Accessible PDF. False by default.
     *
     * @see PdfRendererBuilder#usePdfUaAccessibility
     * @deprecated Misspelled method name
     */
    @SuppressWarnings("SpellCheckingInspection")
    @Deprecated
    public PdfRendererBuilder usePdfUaAccessbility(boolean pdfUaAccessibility) {
        return usePdfUaAccessibility(pdfUaAccessibility);
    }

    /**
     * Whether to conform to PDF/UA or Accessible PDF. False by default.
     */
    public PdfRendererBuilder usePdfUaAccessibility(boolean pdfUaAccessibility) {
        this.state._pdfUaConform = pdfUaAccessibility;
        return this;
    }

    /**
     * Whether text with <code>font-kerning: auto</code>, the initial value, is
     * kerned. <code>font-kerning: normal</code> and <code>none</code> turn kerning
     * on and off for an element regardless of this setting.
     * <p>
     * Kerning moves the glyphs of a kerned pair closer together or further apart,
     * both when lines are laid out and when text is drawn, so lines may wrap
     * differently with it. The pairs come from the font's OpenType <code>GPOS</code>
     * table (pair adjustment lookups of the <code>kern</code> feature) or, without
     * one, from its TrueType <code>kern</code> table (horizontal subtable, format 0).
     * Only fonts with TrueType outlines added through this builder are kerned.
     * <p>
     * Scope: pair kerning for left-to-right runs, except list markers. Right-to-left
     * runs are not kerned, and no pair touching a character that is not drawn (a
     * soft hyphen, the object replacement character) is. The shrink-to-fit width
     * ignores kerning at word joins, so it can differ slightly from the drawn text
     * (wider where a join pair is negative, narrower where it is positive).
     * <p>
     * False by default, which leaves the output exactly as without this setting.
     */
    public PdfRendererBuilder useFontKerning(boolean fontKerning) {
        this.state._useFontKerning = fontKerning;
        return this;
    }

    /**
     * Whether the 14 standard PDF fonts (Times, Helvetica, Courier, Symbol and
     * ZapfDingbats) may be used: for the CSS families <code>serif</code>,
     * <code>sans-serif</code> and <code>monospace</code>, the families named after
     * them, and as the last fallback for characters no other font has. They are not
     * embedded, the PDF viewer supplies them.
     * <p>
     * Pass false if every font the document uses is added through this builder. As in
     * PDF/A documents, a character none of those fonts has is then drawn as
     * <code>#</code>, and text whose <code>font-family</code> names no added font is
     * left out. The first time a standard font is drawn with in a JVM, PDFBox
     * scans the system fonts and writes its font cache, which takes from a few hundred
     * milliseconds to seconds; with false no text triggers that. (Checkbox, radio and
     * other form controls still use Helvetica and ZapfDingbats.)
     * <p>
     * True by default. PDF/A and PDF/UA documents never use the standard fonts, as
     * every font in them must be embedded.
     */
    public PdfRendererBuilder useStandard14Fonts(boolean useStandard14Fonts) {
        this.state._useStandard14Fonts = useStandard14Fonts;
        return this;
    }

    /**
     * How many output dots, of the renderer's internal resolution, a CSS pixel
     * (<code>px</code>) is laid out and drawn as. A PDF page is 72 points per inch
     * and the renderer works at 26.67 dots per point, so one CSS pixel measures
     * <code>dotsPerPixel / 26.67</code> points:
     * <ul>
     * <li>20, the default: 1px = 0.75pt, the 96 pixels per inch of CSS and of
     * browsers;</li>
     * <li>16: 1px = 0.6pt, a smaller pixel, as some other HTML to PDF tools use;</li>
     * <li>a lower value draws everything given in <code>px</code> smaller, so more
     * pixels fit across a page.</li>
     * </ul>
     * <p>
     * Lengths in absolute units are not affected: a <code>pt</code>, <code>mm</code>,
     * <code>cm</code> or <code>in</code> <code>@page</code> size or margin keeps its
     * physical size, so the default A4 page is still A4. A page size or margin given
     * in <code>px</code> does change. A PDF embedded with <code>&lt;img&gt;</code>
     * keeps the size of its page; raster images and SVG, sized in pixels, follow the
     * setting.
     * <p>
     * Must be at least 1. Being a whole number, it changes the pixel in steps of 5%
     * of the default.
     * <p>
     * 20 by default, which leaves the output exactly as without this setting.
     *
     * @throws IllegalArgumentException if <code>dotsPerPixel</code> is less than 1
     */
    public PdfRendererBuilder useDotsPerPixel(int dotsPerPixel) {
        if (dotsPerPixel < 1) {
            throw new IllegalArgumentException("dotsPerPixel must be at least 1, was " + dotsPerPixel);
        }
        this.state._dotsPerPixel = dotsPerPixel;
        return this;
    }

    /**
     * Sets the color profile, written to the PDF as an OutputIntent so
     * viewers know how to interpret the device colors (e.g. display them
     * like a browser displays the equivalent HTML). Needed for PDF/A
     * conformance, but also honored for all other documents.
     * <p>
     * You can use the sRGB.icc from <a href="https://svn.apache.org/viewvc/pdfbox/trunk/examples/src/main/resources/org/apache/pdfbox/resources/pdfa/">Apache PdfBox</a>
     */
    public PdfRendererBuilder useColorProfile(byte[] colorProfile) {
        this.state._colorProfile = colorProfile;
        return this;
    }

    /**
     * By default, this project creates an entirely in-memory <code>PDDocument</code>.
     * The user can use this method to create a document either entirely on-disk
     * or a mix of in-memory and on-disk using the <code>PDDocument</code> constructor
     * that takes a <code>MemoryUsageSetting</code>.
     *
     * @param doc a (usually empty) PDDocument
     * @return this for method chaining
     */
    public PdfRendererBuilder usePDDocument(PDDocument doc) {
        state.pddocument = doc;
        return this;
    }

    /**
     * Like {@link BaseRendererBuilder#useFont(FSSupplier, String, Integer, FontStyle, boolean)} but
     * allows to supply a PDFont directly. Subclass {@link PDFontSupplier} if you need
     * special font-loading rules (like using a font-cache).
     */
    public PdfRendererBuilder useFont(PDFontSupplier supplier, String fontFamily, Integer fontWeight,
                                      FontStyle fontStyle, boolean subset) {
        state._fonts.add(new AddedFont(supplier, fontWeight, fontFamily, subset, fontStyle, EnumSet.of(FSFontUseCase.DOCUMENT)));
        return this;
    }

    /**
     * Simpler overload for
     * {@link #useFont(PDFontSupplier, String, Integer, FontStyle, boolean)}
     */
    public PdfRendererBuilder useFont(PDFontSupplier supplier, String fontFamily) {
        return this.useFont(supplier, fontFamily, 400, FontStyle.NORMAL, true);
    }

    /**
     * Set a producer on the output document
     *
     * @param producer the name of the producer to set defaults to openhtmltopdf.com
     * @return this for method chaining
     */
    public PdfRendererBuilder withProducer(String producer) {
        state._producer = producer;
        return this;
    }

    /**
	  * Provide a custom auto-hyphenator, that will be used, if the 'hyphens' is being used in css
	  * @param hyphenator custom hyphenator, that should be used
	  */
	  public PdfRendererBuilder useHyphenation(Hyphenator hyphenator) {
		  state._hyphenator = hyphenator;
		  return this;
	  }

    /**
     * List of caches available.
     */
    public enum CacheStore {

        /**
         * Caches font metrics, based on a combined key of family name, weight and style.
         * Using this cache avoids loading fallback fonts if the metrics are already in the cache
         * and the previous fonts contain the needed characters.
         */
        PDF_FONT_METRICS;
    }

    /**
     * Use a specific cache. Cache values should be thread safe, so provided your cache store itself
     * is thread safe can be used across threads.
     *
     * @return this for method chaining.
     * @see CacheStore
     */
    public PdfRendererBuilder useCacheStore(CacheStore which, FSCacheEx<String, FSCacheValue> cache) {
        state._caches.put(which, cache);
        return this;
    }

    /**
     * Set a PageSupplier that is called whenever a new page is needed.
     *
     * @param pageSupplier {@link PageSupplier} to use
     * @return this for method chaining.
     */
    public PdfRendererBuilder usePageSupplier(PageSupplier pageSupplier) {
        state._pageSupplier = pageSupplier;
        return this;
    }

    /**
     * Customize the {@link NamespaceHandler}.
     *
     * @param namespaceHandler {@link NamespaceHandler} to use
     * @return this for method chaining.
     */
    public PdfRendererBuilder useNamespaceHandler(NamespaceHandler namespaceHandler) {
        state._namespaceHandler = namespaceHandler;
        return this;
    }

    /**
     * Various level of PDF/A conformance:
     * PDF/A-1, PDF/A-2 and PDF/A-3
     */
    public enum PdfAConformance {
        NONE(-1, "", 0f),
        PDFA_1_A(1, "A", 1.4f), PDFA_1_B(1, "B", 1.4f),
        PDFA_2_A(2, "A", 1.7f), PDFA_2_B(2, "B", 1.7f), PDFA_2_U(2, "U", 1.7f),
        PDFA_3_A(3, "A", 1.7f), PDFA_3_B(3, "B", 1.7f), PDFA_3_U(3, "U", 1.7f);

        PdfAConformance(int part, String value, float pdfVersion) {
            this.part = part;
            this.value = value;
            this.pdfVersion = pdfVersion;
        }

        private final int part;
        private final String value;
        private final float pdfVersion;

        public String getConformanceValue() {
            return this.value;
        }

        public int getPart() {
            return this.part;
        }

        public float getPdfVersion() {
            return this.pdfVersion;
        }
    }
}

