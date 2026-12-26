package com.openhtmltopdf.pdfboxout;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.fontbox.ttf.CmapLookup;
import org.apache.fontbox.ttf.model.GsubData;
import org.apache.fontbox.ttf.model.Language;
import org.apache.fontbox.ttf.model.ScriptFeature;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.util.StringUtil;

/**
 * Encodes text with the ligatures and other glyph substitutions of the font's
 * <code>GSUB</code> table, giving the same bytes as
 * {@link org.apache.pdfbox.pdmodel.PDPageContentStream#showText(String)}.
 *
 * <p>Up to version 3.0.8, PDFBox compiles a regular expression made of all the
 * substitutions of the font for every word it shows. With fonts such as Arial
 * that takes most of the time spent on a document. Here the substitutions are
 * looked up instead.
 *
 * <p>Covers the fonts PDFBox treats as Latin or as script neutral. The Indic
 * scripts also reorder glyphs and are left to PDFBox.
 *
 * <p>PDFBox 3.0.9 keeps the compiled expressions, so this class can probably go
 * once we depend on it.
 */
final class PdfBoxLigatures {
    // The features and their order are those of GsubWorkerForLatin and GsubWorkerForDflt.
    private static final List<String> LATIN_FEATURES = Arrays.asList("ccmp", "liga", "clig");
    private static final List<String> DEFAULT_FEATURES = Arrays.asList("ccmp", "liga", "clig", "calt");

    private final PDType0Font _font;
    private final CmapLookup _cmap;
    private final List<Substitutions> _substitutions;

    private PdfBoxLigatures(PDType0Font font, List<Substitutions> substitutions) {
        this._font = font;
        this._cmap = font.getCmapLookup();
        this._substitutions = substitutions;
    }

    /**
     * The substitutions of <code>font</code>, or null when its text must be
     * shown by PDFBox.
     */
    static PdfBoxLigatures of(PDFont font) {
        if (!(font instanceof PDType0Font)) {
            return null;
        }

        PDType0Font type0 = (PDType0Font) font;
        GsubData gsub = type0.getGsubData();

        if (gsub == null || gsub == GsubData.NO_DATA_FOUND || type0.getCmapLookup() == null) {
            return null;
        }

        List<String> names;
        if (gsub.getLanguage() == Language.LATIN) {
            names = LATIN_FEATURES;
        } else if (gsub.getLanguage() == Language.DFLT) {
            names = DEFAULT_FEATURES;
        } else {
            return null;
        }

        List<Substitutions> substitutions = new ArrayList<>(names.size());
        for (String name : names) {
            if (gsub.isFeatureSupported(name)) {
                substitutions.add(new Substitutions(gsub.getFeature(name)));
            }
        }

        return new PdfBoxLigatures(type0, substitutions);
    }

    /**
     * The character codes to show for <code>text</code>, or null when the font has
     * no glyph for one of its characters. Adds what is used to the font subset.
     */
    byte[] encode(String text) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(2 * text.length());
        Set<Integer> usedGlyphs = new HashSet<>();

        // PDFBox does not substitute across spaces.
        for (String word : StringUtil.tokenizeOnSpace(text)) {
            if (word.length() == 1 && Character.isWhitespace(word.charAt(0))) {
                out.write(_font.encode(word));
                continue;
            }

            List<Integer> glyphs = new ArrayList<>(word.length());
            for (int i = 0; i < word.length(); ) {
                int codePoint = word.codePointAt(i);
                int glyph = _cmap.getGlyphId(codePoint);
                if (glyph <= 0) {
                    return null;
                }
                glyphs.add(glyph);
                i += Character.charCount(codePoint);
            }

            for (Substitutions feature : _substitutions) {
                glyphs = feature.apply(glyphs);
            }

            for (Integer glyph : glyphs) {
                out.write(_font.encodeGlyphId(glyph));
            }
            usedGlyphs.addAll(glyphs);
        }

        if (_font.willBeSubset()) {
            _font.addGlyphsToSubset(usedGlyphs);
            text.codePoints().forEach(_font::addToSubset);
        }

        return out.toByteArray();
    }

    /**
     * The substitutions of one feature: each replaces a sequence of glyphs by one glyph.
     */
    static final class Substitutions {
        private final ScriptFeature _feature;
        // The length of the longest sequence that starts with a glyph.
        private final Map<Integer, Integer> _longest = new HashMap<>();

        Substitutions(ScriptFeature feature) {
            this._feature = feature;
            for (List<Integer> sequence : feature.getAllGlyphIdsForSubstitution()) {
                _longest.merge(sequence.get(0), sequence.size(), Math::max);
            }
        }

        /**
         * Replaces from left to right, the longest sequence first.
         */
        List<Integer> apply(List<Integer> glyphs) {
            List<Integer> result = null;

            for (int i = 0; i < glyphs.size(); ) {
                int length = matchAt(glyphs, i);

                if (length > 0 && result == null) {
                    result = new ArrayList<>(glyphs.size());
                    result.addAll(glyphs.subList(0, i));
                }

                if (length > 0) {
                    result.add(_feature.getReplacementForGlyphs(glyphs.subList(i, i + length)));
                    i += length;
                } else {
                    if (result != null) {
                        result.add(glyphs.get(i));
                    }
                    i++;
                }
            }

            return result != null ? result : glyphs;
        }

        private int matchAt(List<Integer> glyphs, int start) {
            int length = Math.min(_longest.getOrDefault(glyphs.get(start), 0), glyphs.size() - start);

            while (length > 0 && !_feature.canReplaceGlyphs(glyphs.subList(start, start + length))) {
                length--;
            }

            return length;
        }
    }
}
