/*
 * Breaker.java
 * Copyright (c) 2004, 2005 Torbjoern Gannholm,
 * Copyright (c) 2005 Wisconsin Court System
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public License
 * as published by the Free Software Foundation; either version 2.1
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA 02111-1307, USA.
 *
 */
package com.openhtmltopdf.layout;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

import com.openhtmltopdf.css.constants.IdentValue;
import com.openhtmltopdf.css.style.CalculatedStyle;
import com.openhtmltopdf.css.style.CssContext;
import com.openhtmltopdf.extend.FSTextBreaker;
import com.openhtmltopdf.layout.LineBreakContext.LineBreakResult;
import com.openhtmltopdf.render.FSFont;

/**
 * A utility class that scans the text of a single inline box, looking for the
 * next break point.
 * @author Torbjoern Gannholm
 */
public class Breaker {

    /**
     * The kerning at the join of two parts of one line, which are measured
     * separately but drawn as one string. See
     * {@link com.openhtmltopdf.extend.TextRenderer#getKerning}.
     */
    @FunctionalInterface
    interface PairKerning {
        PairKerning NONE = (text, index) -> 0;

        /**
         * The kerning between the character before <code>index</code> in
         * <code>text</code> and the one at <code>index</code>, in text renderer units.
         */
        int at(String text, int index);
    }

    private static PairKerning pairKerning(LayoutContext c, FSFont font, byte direction) {
        return (text, index) ->
            Math.round(c.getTextRenderer().getKerning(c.getFontContext(), font, text, index, direction));
    }

    public static void breakFirstLetter(LayoutContext c, LineBreakContext context,
            int avail, CalculatedStyle style) {
        FSFont font = style.getFSFont(c);
        TextSpacing spacing = TextSpacing.from(style, c);

        context.setEnd(getFirstLetterEnd(context.getMaster(), context.getStart()));
        context.setWidth(getTextWidthWithSpacing(
                c, font, context.getCalculatedSubstring(), spacing, context.getTextDirection()));

        if (context.getWidth() > avail) {
            context.setNeedsNewLine(true);
            context.setUnbreakable(true);
        }
    }

    private static int getFirstLetterEnd(String text, int start) {
        boolean letterFound = false;
        int end = text.length();
        int currentChar;
        for ( int i = start; i < end; ) {
            currentChar = text.codePointAt(i);
            if (!TextUtil.isFirstLetterSeparatorChar(currentChar)) {
                if (letterFound) {
                    return i;
                } else {
                    letterFound = true;
                }
            }
            i += Character.charCount(currentChar);
        }
        return end;
    }

    public enum BreakTextResult {
        /**
         * Has completely consumed the string.
         */
        FINISHED,

        /**
         * In char breaking mode, need a newline before continuing.
         * At least one character has been consumed.
         */
        CONTINUE_CHAR_BREAKING_ON_NL,

        /**
         * In word breaking mode, need a newline before continuing.
         * At least one word has been consumed.
         */
        CONTINUE_WORD_BREAKING_ON_NL,

        /**
         * Not a single char fitted, but we consumed one character anyway.
         */
        CHAR_UNBREAKABLE_BUT_CONSUMED,

        /**
         * Not a single word fitted, but we consumed a word anyway.
         * Only returned when word-wrap is not break-word.
         */
        WORD_UNBREAKABLE_BUT_CONSUMED,

        /**
         * DANGER: Last char did not fit and we are directing the
         * parent method to reconsume char on a newline.
         * Example, below floats.
         */
        DANGER_RECONSUME_CHAR_ON_NL,

        /**
         * DANGER: Last word did not fit and we are directing the
         * parent method to reconsume word on a newline.
         * Example, below floats.
         */
        DANGER_RECONSUME_WORD_ON_NL;
    }

    public static BreakTextResult breakText(
            LayoutContext c,
            LineBreakContext context,
            int avail,
            CalculatedStyle style,
            boolean tryToBreakAnywhere,
            int lineWidth,
            boolean forceOutput) {

        FSFont font = style.getFSFont(c);
        IdentValue whitespace = style.getWhitespace();
        TextSpacing spacing = TextSpacing.from(style, c);

        // ====== handle nowrap
        if (whitespace == IdentValue.NOWRAP) {
            int width = Breaker.getTextWidthWithSpacing(c, font, context.getMaster(), spacing, context.getTextDirection());
            if (width <= avail || forceOutput) {
                c.setLineBreakedBecauseOfNoWrap(false);
                context.setEnd(context.getLast());
                context.setWidth(width);
                context.setNeedsNewLine(false);
                return BreakTextResult.FINISHED;
            } else if (!c.isLineBreakedBecauseOfNoWrap()) {
                c.setLineBreakedBecauseOfNoWrap(true);
                context.setEnd(context.getStart());
                context.setWidth(0);
                context.setNeedsNewLine(true);
                context.setUnbreakable(true);
                return BreakTextResult.DANGER_RECONSUME_WORD_ON_NL;
            } else {
                c.setLineBreakedBecauseOfNoWrap(false);
                context.setEnd(context.getLast());
                context.setWidth(width);
                context.setNeedsNewLine(false);
                return BreakTextResult.FINISHED;
            }
        }

        // Check if we should break on the next newline. Trailing spaces hang, so a line
        // can overflow by its trailing space alone: a hard break with nothing before it
        // (a <br>) ends the line it is on even when no width is left on it, rather than
        // moving to a new line and leaving an empty one.
        boolean bareNewline = false;
        if (whitespace == IdentValue.PRE ||
            whitespace == IdentValue.PRE_WRAP ||
            whitespace == IdentValue.BREAK_SPACES ||
            whitespace == IdentValue.PRE_LINE) {
            int n = context.indexOfLineFeedFromStart();
            if (n > -1) {
                context.setEnd(context.getStart() + n + 1);
                context.setWidth(widthToLineFeed(c, font, context, n, spacing, avail));
                context.setNeedsNewLine(true);
                context.setEndsOnNL(true);
                bareNewline = n == 0;
            } else if (whitespace == IdentValue.PRE) {
                context.setEnd(context.getLast());
                context.setWidth(Breaker.getTextWidthWithSpacing(c, font, context.getCalculatedSubstring(), spacing, context.getTextDirection()));
                context.setNeedsNewLine(false);
            }
        }

        // Check if we may wrap
        if (whitespace == IdentValue.PRE ||
            (context.isNeedsNewLine() && (context.getWidth() <= avail || bareNewline))) {
            return context.isNeedsNewLine() ?
                BreakTextResult.CONTINUE_WORD_BREAKING_ON_NL :
                BreakTextResult.FINISHED;
        }

        context.setEndsOnNL(false);

        if (style.getWordWrap() != IdentValue.BREAK_WORD || context.isAtomic()) {
            // Ordinary old word wrap which will overflow too long unbreakable words.
            return toBreakTextResult(
                    doBreakText(c, context, avail, style, tryToBreakAnywhere));
        } else {
            int originalStart = context.getStart();
            int totalWidth = 0;
            PairKerning kerning = pairKerning(c, font, context.getTextDirection());

            // The idea is we only break a word if it will not fit on a line by itself.

            LineBreakResult result;
            BreakTextResult breakResult;

            LOOP:
            while (true) {
                int savedEnd = context.getEnd();
                int partStart = context.getStart();

                // A part after the first one on this line is drawn in one string with
                // the parts before it, so the pair across the join is kerned.
                // Measured on this line only, so it never reaches into the previous one.
                // Only the characters around the join are looked at: copying the
                // rest of the text for each part made a long word quadratic.
                int join = partStart > originalStart ?
                        kerning.at(context.getMaster().substring(originalStart,
                                Math.min(context.getMaster().length(), partStart + 2)), partStart - originalStart) : 0;

                result = doBreakText(c, context, avail - join, style, tryToBreakAnywhere);

                if (join != 0 && context.getEnd() > partStart) {
                    context.setWidth(context.getWidth() + join);
                }

                switch (result) {
                case WORD_BREAKING_FINISHED: /* Fallthru */
                case CHAR_BREAKING_FINISHED:
                    totalWidth += context.getWidth();
                    breakResult = BreakTextResult.FINISHED;
                    break LOOP;

                case CHAR_BREAKING_NEED_NEW_LINE:
                    totalWidth += context.getWidth();
                    breakResult = BreakTextResult.CONTINUE_CHAR_BREAKING_ON_NL;
                    break LOOP;

                case CHAR_BREAKING_UNBREAKABLE:
                    if ((totalWidth == 0 && avail == lineWidth) ||
                        forceOutput) {
                        // We are at the start of the line but could not fit a single character!
                        totalWidth += context.getWidth();
                        breakResult = BreakTextResult.CHAR_UNBREAKABLE_BUT_CONSUMED;
                        break LOOP;
                    } else {
                        // We may be at the end of the line, so pick up at next line.
                        // FIXME: This is very dangerous and has led to infinite
                        // loops. Needs review.
                        context.setEnd(savedEnd);
                        context.setNeedsNewLine(true);
                        breakResult = BreakTextResult.DANGER_RECONSUME_CHAR_ON_NL;
                        break LOOP;
                    }

                case CHAR_BREAKING_FOUND_WORD_BREAK:
                    // We found a word break so resume normal word wrapping.
                    tryToBreakAnywhere = false;
                    break;

                case WORD_BREAKING_NEED_NEW_LINE:
                    // The next word goes on a new line, even if it is too long for that as
                    // well: a word is only broken where there is no other place to break
                    // the line (CSS Text 3, 5.5).
                    totalWidth += context.getWidth();
                    breakResult = BreakTextResult.CONTINUE_WORD_BREAKING_ON_NL;
                    break LOOP;

                case WORD_BREAKING_UNBREAKABLE: {
                    if (partStart > originalStart) {
                        // The end of a broken word is on this line, and the word after it
                        // does not fit.
                        context.setEnd(partStart);
                        context.setUnbreakable(false);
                        context.setNeedsNewLine(true);
                        breakResult = BreakTextResult.CONTINUE_WORD_BREAKING_ON_NL;
                        break LOOP;
                    } else if ((context.getWidth() >= lineWidth && !context.isAfterBreakOpportunity()) ||
                        context.isFirstCharInLine() ||
                        forceOutput) {
                        // If the word is too long to fit on a line by itself and there
                        // is no place to break the line before it, or if we are at the
                        // start of a line, retry in character breaking mode.
                        tryToBreakAnywhere = true;
                        context.setEnd(savedEnd);
                        continue LOOP;
                    } else {
                        // Else, retry it on a new line.
                        // FIXME: This is very dangerous and has led to infinite
                        // loops. Needs review.
                        context.setEnd(savedEnd);
                        breakResult = BreakTextResult.DANGER_RECONSUME_WORD_ON_NL;
                        break LOOP;
                    }
                }
                }

                context.setStart(context.getEnd());
                avail -= context.getWidth();
                totalWidth += context.getWidth();
            }

            context.setStart(originalStart);
            context.setWidth(totalWidth);

            // We need to know this for the next line.
            context.setFinishedInCharBreakingMode(tryToBreakAnywhere);
            return breakResult;
        }
    }

    /**
     * Converts a LineBreakResult returned from doBreakText in
     * word-wrapping mode to a BreakTextResult.
     * 
     * Throws a runtime exception if unexpected result found.
     */
    private static BreakTextResult toBreakTextResult(LineBreakResult res) {
        switch (res) {
        case WORD_BREAKING_FINISHED:
            return BreakTextResult.FINISHED;
        case WORD_BREAKING_NEED_NEW_LINE:
            return BreakTextResult.CONTINUE_WORD_BREAKING_ON_NL;
        case WORD_BREAKING_UNBREAKABLE:
            return BreakTextResult.WORD_UNBREAKABLE_BUT_CONSUMED;

        case CHAR_BREAKING_FINISHED:         // Fall-thru
        case CHAR_BREAKING_FOUND_WORD_BREAK: // Fall-thru
        case CHAR_BREAKING_NEED_NEW_LINE:    // Fall-thru
        case CHAR_BREAKING_UNBREAKABLE:      // Fall-thru
        default:
            throw new RuntimeException("PROGRAMMER ERROR: Unexpected LineBreakResult from word wrap");
        }
    }

    private static LineBreakResult doBreakText(
            LayoutContext c,
            LineBreakContext context,
            int avail,
            CalculatedStyle style,
            boolean tryToBreakAnywhere) {

        if (!tryToBreakAnywhere) {
            return doBreakText(c, context, avail, style, STANDARD_LINE_BREAKER);
        } else {
            FSFont font = style.getFSFont(c);

            TextSpacing spacing = TextSpacing.from(style, c);

            ToIntFunction<String> measurer = (str) ->
                   c.getTextRenderer().getWidth(c.getFontContext(), font, str, context.getTextDirection());

            PairKerning kerning = pairKerning(c, font, context.getTextDirection());
            LineBreakContext before = null;

            // Break only the start of the rest of the text, as one line never takes much
            // of a long word: building the breakers over all of it for every line made
            // such a word quadratic. See breaksWithinWindow.
            for (int size = BREAK_WINDOW; ; size = size > Integer.MAX_VALUE / 2 ? Integer.MAX_VALUE : size * 2) {
                String currentString = window(context, size);
                boolean whole = currentString.length() == context.getRemainingLength();
                FSTextBreaker lineIterator = STANDARD_LINE_BREAKER.getBreaker(currentString, c.getSharedContext());
                TrackingTextBreaker charIterator = new TrackingTextBreaker(
                        STANDARD_CHARACTER_BREAKER.getBreaker(currentString, c.getSharedContext()), currentString);

                if (!whole && before == null) {
                    before = new LineBreakContext();
                    before.copyBreakResult(context);
                }

                LineBreakResult result = doBreakCharacters(
                        currentString, lineIterator, charIterator, context, avail, spacing, measurer, kerning);

                // Only the characters looked at count: no word break within the window
                // means none before its end, whatever follows it.
                if (whole || breaksWithinWindow(context, currentString, charIterator)) {
                    return result;
                }
                context.copyBreakResult(before);
            }
        }
    }

    /**
     * The number of characters broken at first (see {@link #window}). Lines are
     * much shorter; a longer one breaks the text again with twice as many.
     */
    private static final int BREAK_WINDOW = 512;

    /**
     * The width of the text from the start to the line feed n characters on, or,
     * when that is long, of a part of it already more than twice avail: the text
     * is then too wide anyway, and measuring all of it for every line of a long
     * paragraph took time with the square of its length. Parts are measured
     * only without negative spacing, so that more text is never narrower.
     */
    private static int widthToLineFeed(
            LayoutContext c, FSFont font, LineBreakContext context, int n, TextSpacing spacing, int avail) {
        String master = context.getMaster();
        int start = context.getStart();
        if (n > BREAK_WINDOW && avail >= 0 && spacing.getLetterSpacing() >= 0 && spacing.getWordSpacing() >= 0) {
            for (int size = BREAK_WINDOW; size < n; size = size > n / 2 ? n : size * 2) {
                int end = start + size;
                if (Character.isHighSurrogate(master.charAt(end - 1))) {
                    end--;
                }
                int width = getTextWidthWithSpacing(
                        c, font, master.substring(start, end), spacing, context.getTextDirection());
                if (width / 2 > avail) {
                    return width;
                }
            }
        }
        return getTextWidthWithSpacing(c, font, context.getCalculatedSubstring(), spacing, context.getTextDirection());
    }

    /**
     * A break iterator may look a few characters ahead, so positions this close
     * to the end of a window may differ from those in the whole text.
     */
    private static final int BREAK_WINDOW_MARGIN = 32;

    /**
     * The rest of the text from the start, at most <code>size</code> characters of it.
     */
    private static String window(LineBreakContext context, int size) {
        int start = context.getStart();
        int end = context.getRemainingLength() <= size ? context.getLast() : start + size;
        return context.getMaster().substring(start, end);
    }

    /**
     * Whether breaking a window of the text gave what breaking all of it would
     * give: the result ends, and the breaker looked, well before the window's end.
     */
    private static boolean breaksWithinWindow(
            LineBreakContext context, String window, TrackingTextBreaker breaker) {
        int limit = window.length() - BREAK_WINDOW_MARGIN;
        return context.getEnd() - context.getStart() < limit && breaker.furthest < limit;
    }

    /**
     * Remembers the furthest position a break iterator returned, the end of the
     * text once it returned {@link java.text.BreakIterator#DONE}.
     */
    static final class TrackingTextBreaker implements FSTextBreaker {
        private final FSTextBreaker delegate;
        private final int length;
        int furthest;

        TrackingTextBreaker(FSTextBreaker delegate, String text) {
            this.delegate = delegate;
            this.length = text.length();
        }

        @Override
        public int next() {
            int next = delegate.next();
            furthest = Math.max(furthest, next < 0 ? length : next);
            return next;
        }

        @Override
        public void setText(String newText) {
            delegate.setText(newText);
        }

        /** Notes that the text was used up to its end, without the iterator. */
        void reachedEnd() {
            furthest = length;
        }
    }

    /**
     * Breaks at most one word (until the next word break) going character by character to see
     * what will fit in.
     */
    static LineBreakResult doBreakCharacters(
            String currentString,
            FSTextBreaker lineIterator,
            FSTextBreaker charIterator,
            LineBreakContext context,
            int avail,
            TextSpacing spacing,
            ToIntFunction<String> measurer) {
        return doBreakCharacters(currentString, lineIterator, charIterator, context, avail, spacing, measurer,
                PairKerning.NONE);
    }

    static LineBreakResult doBreakCharacters(
            String currentString,
            FSTextBreaker lineIterator,
            FSTextBreaker charIterator,
            LineBreakContext context,
            int avail,
            TextSpacing spacing,
            ToIntFunction<String> measurer,
            PairKerning kerning) {

        // The next word break opportunity. We don't want to go past this
        // because we want to resume (if possible) normal word breaking after this
        // too long word has been broken anywhere to fit.
        int nextWordBreak = lineIterator.next();
        if (nextWordBreak == 0) {
            nextWordBreak = lineIterator.next();
        }
        if (nextWordBreak < 0) {
            // No word breaking opportunity, use end of the string.
            nextWordBreak = currentString.length();
        }
        
        // Next character break opportunity. Working variable.
        int nextCharBreak = charIterator.next();
        if (nextCharBreak < 0) {
            nextCharBreak = nextWordBreak;
        }
        
        // Working vars for current graphics length which may go over the 
        // available length.
        int graphicsLength = 0;
        
        // Working var to denote the first position, after which we are looking
        // for break opportunities. This will change as we go past each break
        // opportunity that fits.
        int left = 0;
        
        // Maintain a record of the last good wrap index and the last good graphics length.
        int lastGoodWrap = 0;
        int lastGoodGraphicsLength = 0;
        
        // While we've found a another break opportunity and its in our range (ie. before
        // the next word break) and fits keep going.
        while (nextCharBreak >= 0 &&
               nextCharBreak <= nextWordBreak &&
               graphicsLength < avail) {
            String subString = currentString.substring(left, nextCharBreak);
            float extraSpacing = spacing.extra(currentString, left, nextCharBreak);
            
            int splitWidth = (int) (measurer.applyAsInt(subString) + extraSpacing);
            int join = left > 0 ? kerning.at(currentString, left) : 0;
            
            lastGoodWrap = left;
            left = nextCharBreak;
            
            lastGoodGraphicsLength = graphicsLength;
            
            graphicsLength += join + splitWidth;
            nextCharBreak = charIterator.next();
        }
        
        if (graphicsLength == avail &&
            graphicsLength > 0) {
            // Exact fit..
            boolean needNewLine = currentString.length() > left;

            context.setNeedsNewLine(needNewLine);
            context.setEnd(left + context.getStart());
            context.setWidth(graphicsLength);
            context.setUnbreakable(false);

            if (left >= currentString.length()) {
                return LineBreakResult.CHAR_BREAKING_FINISHED;
            } else if (left >= nextWordBreak) {
                return LineBreakResult.CHAR_BREAKING_FOUND_WORD_BREAK;
            } else {
                return LineBreakResult.CHAR_BREAKING_NEED_NEW_LINE;
            }
        }

        if (nextCharBreak < 0) {
            nextCharBreak = nextWordBreak;
        }
               
        if (graphicsLength < avail) {
            // Try for the last bit too!
            lastGoodWrap = nextCharBreak;
            lastGoodGraphicsLength = graphicsLength;
            
            nextCharBreak = nextWordBreak;
            
            float extraSpacing = spacing.extra(currentString, left, nextCharBreak);
            int splitWidth = (int) (measurer.applyAsInt(currentString.substring(left, nextCharBreak)) + extraSpacing);
            int join = left > 0 && left < nextCharBreak ? kerning.at(currentString, left) : 0;

            graphicsLength += join + splitWidth;
        }

        if (graphicsLength <= avail &&
            graphicsLength > 0) {
            // The entire word fit.
            context.setWidth(graphicsLength);
            context.setEnd(nextCharBreak + context.getStart());
            context.setEndsOnWordBreak(nextCharBreak == nextWordBreak);
            context.setUnbreakable(false);
            
            if (nextCharBreak >= currentString.length()) {
                // The word-breaking attempt that handed us this word may have left
                // needsNewLine set; the whole word has been consumed, so nothing is
                // pending (see LineBreakContext.checkConsistency, FINISHED).
                context.setNeedsNewLine(false);
                return LineBreakResult.CHAR_BREAKING_FINISHED;
            } else if (nextCharBreak >= nextWordBreak) {
                return LineBreakResult.CHAR_BREAKING_FOUND_WORD_BREAK;
            } else {
                return LineBreakResult.CHAR_BREAKING_NEED_NEW_LINE;
            }
        }
        
        // We need a newline for this word.
        context.setNeedsNewLine(true);
        
        if (lastGoodWrap != 0) {
            // We found a wrap point in which to wrap this word.
            context.setWidth(lastGoodGraphicsLength);
            context.setEnd(lastGoodWrap + context.getStart());
            context.setEndsOnWordBreak(lastGoodWrap == nextWordBreak);
            context.setUnbreakable(false);

            if (lastGoodWrap >= currentString.length()) {
                context.setNeedsNewLine(false);
                return LineBreakResult.CHAR_BREAKING_FINISHED;
            } else if (lastGoodWrap >= nextWordBreak) {
                return LineBreakResult.CHAR_BREAKING_FOUND_WORD_BREAK;
            } else {
                return LineBreakResult.CHAR_BREAKING_NEED_NEW_LINE;
            }
        } else if (!currentString.isEmpty()) {
            // Not even one character fit!
            int end = 1;
            float extraSpacing = spacing.extra(currentString, 0, end);
            int splitWidth = (int) (measurer.applyAsInt(currentString.substring(0, end)) + extraSpacing); 

            context.setUnbreakable(true);
            context.setEnd(end + context.getStart());
            context.setEndsOnWordBreak(end == nextWordBreak);
            context.setWidth(splitWidth);
            context.setNeedsNewLine(end < currentString.length());

            return LineBreakResult.CHAR_BREAKING_UNBREAKABLE;
        } else {
            // Empty string.
            context.setEnd(context.getStart());
            context.setWidth(0);
            context.setNeedsNewLine(false);
            context.setUnbreakable(false);

            return LineBreakResult.CHAR_BREAKING_FINISHED;
        }
    }
    
    /**
     * The part of <code>piece</code>'s width that is its trailing ASCII spaces: exactly
     * what is trimmed from the end of a finished line. Other space characters are kept
     * there, so they count toward the fit as before.
     */
    private static int trailingWhitespaceWidth(String piece, int pieceWidth, TextSpacing spacing,
            ToIntFunction<String> measurer) {
        int end = piece.length();
        while (end > 0 && piece.charAt(end - 1) == ' ') {
            end--;
        }
        if (end == piece.length()) {
            return 0;
        }
        String trimmed = piece.substring(0, end);
        int trimmedWidth = (int) (measurer.applyAsInt(trimmed) + spacing.extra(trimmed));
        return Math.max(0, pieceWidth - trimmedWidth);
    }

    public static final char SOFT_HYPHEN = '\u00ad';
    
    private static class AppBreakOpportunity {
        int left;
        int right;
        int graphicsLength;
        int withHyphenGraphicsLength;
        boolean isSoftHyphenBreak;
        // The width of the whitespace that ends the last piece, which hangs if the
        // line ends there; zero unless trailing whitespace hangs.
        int hangingWidth;
        
        void copyTo(AppBreakOpportunity other) {
            other.left = left;
            other.right = right;
            other.graphicsLength = graphicsLength;
            other.withHyphenGraphicsLength = withHyphenGraphicsLength;
            other.isSoftHyphenBreak = isSoftHyphenBreak;
            other.hangingWidth = hangingWidth;
        }

        /** The width the fit test sees: the line, less the whitespace that would hang at its end. */
        int fitLength() {
            return graphicsLength - hangingWidth;
        }
    }

    public static LineBreakResult doBreakText(
            LayoutContext c,
            LineBreakContext context,
            int avail,
            CalculatedStyle style,
            TextBreakerSupplier lineBreaker) {

        FSFont font = style.getFSFont(c);

        TextSpacing spacing = TextSpacing.from(style, c);

        ToIntFunction<String> measurer = (str) ->
               c.getTextRenderer().getWidth(c.getFontContext(), font, str, context.getTextDirection());

        IdentValue whitespace = style.getWhitespace();

        // Spaces hang only where LineBox.trimTrailingSpace trims them from the end of
        // a line, or, as pre-wrap keeps them, lets them hang there. Under break-spaces
        // they never hang: they take room on the line like any other character.
        boolean hangTrailingWhitespace = whitespace == IdentValue.NORMAL || whitespace == IdentValue.NOWRAP ||
                whitespace == IdentValue.PRE_LINE || whitespace == IdentValue.PRE_WRAP;

        PairKerning kerning = pairKerning(c, font, context.getTextDirection());
        LineBreakContext before = null;
        LineBreakResult result;

        // As in character breaking, break only the start of the rest of the text,
        // rather than copying and breaking all of it for every line.
        for (int size = BREAK_WINDOW; ; size = size > Integer.MAX_VALUE / 2 ? Integer.MAX_VALUE : size * 2) {
            String currentString = window(context, size);
            boolean whole = currentString.length() == context.getRemainingLength();
            FSTextBreaker lineIterator = lineBreaker.getBreaker(currentString, c.getSharedContext());
            if (whitespace == IdentValue.BREAK_SPACES) {
                lineIterator = new BreakSpacesTextBreaker(lineIterator, currentString);
            }
            TrackingTextBreaker tracking = new TrackingTextBreaker(lineIterator, currentString);

            if (!whole && before == null) {
                before = new LineBreakContext();
                before.copyBreakResult(context);
            }

            result = doBreakTextWords(currentString, context, avail, tracking, spacing, measurer,
                    kerning, hangTrailingWhitespace);

            boolean filled = style.isWordBreakAll() && lineBreaker == STANDARD_LINE_BREAKER &&
                    (result == LineBreakResult.WORD_BREAKING_NEED_NEW_LINE || result == LineBreakResult.WORD_BREAKING_UNBREAKABLE);
            if (filled) {
                result = breakAll(c, currentString, context, avail, result, spacing, measurer, kerning);
            }

            // The word after a line filled by break-all may well run past the window.
            if (whole || breaksWithinWindow(context, currentString, tracking) ||
                (filled && context.getEnd() - context.getStart() < currentString.length() - BREAK_WINDOW_MARGIN)) {
                break;
            }
            context.copyBreakResult(before);
        }

        if (whitespace == IdentValue.BREAK_SPACES && !context.isEndsOnSoftHyphen() &&
            (result == LineBreakResult.WORD_BREAKING_FINISHED || result == LineBreakResult.WORD_BREAKING_NEED_NEW_LINE)) {
            // Every space is a piece of its own here, and each piece's width is rounded
            // up, so their sum grows along the line: measure the text that is placed whole.
            String placed = context.getCalculatedSubstring();
            context.setWidth((int) (measurer.applyAsInt(placed) + spacing.extra(placed)));
        }
        return result;
    }

    /**
     * Under <code>word-break: break-all</code>, fills the line with as much as fits of the word
     * that ordinary line breaking would have moved to the next line, or let overflow.
     *
     * @param words the result of ordinary line breaking, which left a word over
     */
    private static LineBreakResult breakAll(
            LayoutContext c, String currentString, LineBreakContext context, int avail, LineBreakResult words,
            TextSpacing spacing, ToIntFunction<String> measurer, PairKerning kerning) {

        boolean wrapped = words == LineBreakResult.WORD_BREAKING_NEED_NEW_LINE;
        if (wrapped && context.isEndsOnSoftHyphen()) {
            return words;
        }

        int wordStart = wrapped ? context.getEnd() - context.getStart() : 0;
        int used = wrapped ? context.getWidth() : 0;
        FSTextBreaker wordBreaker = getLineBreakStream(currentString, c.getSharedContext());
        int wordEnd = wordBreaker.next();
        while (wordEnd >= 0 && wordEnd <= wordStart) {
            wordEnd = wordBreaker.next();
        }
        if (wordEnd < 0) {
            wordEnd = currentString.length();
        }

        List<Integer> breaks = getBreakAllPositions(currentString.substring(wordStart, wordEnd), c.getSharedContext());
        int join = wordStart > 0 ? kerning.at(currentString, wordStart) : 0;
        ToIntFunction<Integer> widthTo = position -> {
            String part = currentString.substring(wordStart, wordStart + position);
            return (int) (measurer.applyAsInt(part) + spacing.extra(part)) + join;
        };

        // The number of positions that fit. Doubling the step first keeps the text that
        // is measured to about twice a line, however long the word is.
        int fitting = 0;
        int step = 1;
        while (fitting + step <= breaks.size() && used + widthTo.applyAsInt(breaks.get(fitting + step - 1)) <= avail) {
            fitting += step;
            step *= 2;
        }
        for (; step > 0; step /= 2) {
            if (fitting + step <= breaks.size() && used + widthTo.applyAsInt(breaks.get(fitting + step - 1)) <= avail) {
                fitting += step;
            }
        }

        if (fitting == 0 && (wrapped || breaks.isEmpty())) {
            return words;
        }

        // At least one character goes on the line, as with any text that is too wide.
        int end = breaks.get(Math.max(0, fitting - 1));
        int next = Math.max(1, fitting) < breaks.size() ? breaks.get(Math.max(1, fitting)) : wordEnd - wordStart;
        context.setEnd(context.getStart() + wordStart + end);
        context.setWidth(used + widthTo.applyAsInt(end));
        context.setNextWidth(widthTo.applyAsInt(next) - widthTo.applyAsInt(end));
        context.setNeedsNewLine(true);
        context.setUnbreakable(fitting == 0);
        return fitting == 0 ? LineBreakResult.WORD_BREAKING_UNBREAKABLE : LineBreakResult.WORD_BREAKING_NEED_NEW_LINE;
    }

    /**
     * Where <code>word-break: break-all</code> lets a word break.
     */
    public static List<Integer> getBreakAllPositions(String word, SharedContext shared) {
        List<Integer> result = new ArrayList<>();
        FSTextBreaker characters = getCharacterBreakStream(word, shared);
        for (int position = characters.next(); position >= 0 && position < word.length(); position = characters.next()) {
            if (position > 0 && isBreakAllPosition(word.codePointBefore(position), word.codePointAt(position))) {
                result.add(position);
            }
        }
        return result;
    }

    /**
     * The pairs that may be split if letters and digits break like ideographs, after the line
     * breaking classes of Unicode (UAX 14): not after an opening bracket, a quote or a currency
     * sign, and not before closing punctuation.
     */
    static boolean isBreakAllPosition(int before, int after) {
        return endsBreakAllPart(before) && startsBreakAllPart(after) &&
               !(isRegionalIndicator(before) && isRegionalIndicator(after));
    }

    private static boolean endsBreakAllPart(int codePoint) {
        switch (Character.getType(codePoint)) {
            case Character.NON_SPACING_MARK:
            case Character.COMBINING_SPACING_MARK:
            case Character.ENCLOSING_MARK:
            case Character.MODIFIER_SYMBOL:
            case Character.CONNECTOR_PUNCTUATION:
            case Character.DASH_PUNCTUATION:
            case Character.END_PUNCTUATION:
            case Character.OTHER_SYMBOL:
                return codePoint != 0x2011; // non-breaking hyphen
            case Character.MATH_SYMBOL:
                return codePoint != '+' && codePoint != 0xB1;
            case Character.OTHER_PUNCTUATION:
                return codePoint != '"' && codePoint != '\'' && codePoint != '\\' &&
                       codePoint != 0xA1 && codePoint != 0xBF; // inverted ! and ?
            default:
                return Character.isLetterOrDigit(codePoint);
        }
    }

    private static boolean startsBreakAllPart(int codePoint) {
        switch (Character.getType(codePoint)) {
            case Character.CONNECTOR_PUNCTUATION:
            case Character.CURRENCY_SYMBOL:
            case Character.START_PUNCTUATION:
            case Character.MATH_SYMBOL:
                return codePoint != '|';
            case Character.OTHER_SYMBOL:
                return codePoint != 0xB0; // degree sign
            case Character.OTHER_PUNCTUATION:
                return "#&*@\\\u00A1\u00BF".indexOf(codePoint) >= 0;
            default:
                return Character.isLetterOrDigit(codePoint);
        }
    }

    private static boolean isRegionalIndicator(int codePoint) {
        return codePoint >= 0x1F1E6 && codePoint <= 0x1F1FF;
    }

    static LineBreakResult doBreakTextWords(
            String currentString,
            LineBreakContext context,
            int avail,
            FSTextBreaker iterator,
            TextSpacing spacing,
            ToIntFunction<String> measurer) {
        return doBreakTextWords(currentString, context, avail, iterator, spacing, measurer, PairKerning.NONE);
    }

    static LineBreakResult doBreakTextWords(
            String currentString,
            LineBreakContext context,
            int avail,
            FSTextBreaker iterator,
            TextSpacing spacing,
            ToIntFunction<String> measurer,
            PairKerning kerning) {
        return doBreakTextWords(currentString, context, avail, iterator, spacing, measurer, kerning, false);
    }

    /**
     * @param hangTrailingWhitespace whether the ASCII spaces that end a line hang: they
     * do not count toward the fit test, as in CSS, except at a soft-hyphen break. The width
     * the line is given still includes them; the line's trailing space is trimmed when the
     * line is finished.
     */
    static LineBreakResult doBreakTextWords(
            String currentString,
            LineBreakContext context,
            int avail,
            FSTextBreaker iterator,
            TextSpacing spacing,
            ToIntFunction<String> measurer,
            PairKerning kerning,
            boolean hangTrailingWhitespace) {

        int lastWrap = 0;
        
        AppBreakOpportunity current = new AppBreakOpportunity();
        AppBreakOpportunity prev = new AppBreakOpportunity();
        
        current.right = iterator.next();
        if (current.right == 0) {
            current.right = iterator.next();
        }

        int nextUnfittableSplitWidth = 0;
        
        while (current.right > 0 && current.fitLength() <= avail) {
            current.copyTo(prev);
            
            String subString = currentString.substring(current.left, current.right);
            float extraSpacing = spacing.extra(currentString, current.left, current.right);
            
            int normalSplitWidth = (int) (measurer.applyAsInt(subString) + extraSpacing);
            // The pair across the break opportunity is kerned when the line is drawn,
            // but belongs to neither piece; a piece that starts the next line has none.
            int join = current.left > 0 ? kerning.at(currentString, current.left) : 0;

            if (current.right == currentString.length()) {
                normalSplitWidth += followingGlueIfOverflowing(context, current.graphicsLength + join + normalSplitWidth, avail);
            }

            if (currentString.charAt(current.right - 1) == SOFT_HYPHEN) {
                current.isSoftHyphenBreak = true;
                int withTrailingHyphenSplitWidth = (int)
                     (measurer.applyAsInt(subString + '-') + 
                        extraSpacing + spacing.getLetterSpacing());
                current.withHyphenGraphicsLength = current.graphicsLength + join + withTrailingHyphenSplitWidth;
                
                if (current.withHyphenGraphicsLength >= avail &&
                    current.right != currentString.length()) {
                    current.graphicsLength = current.withHyphenGraphicsLength;
                    // The line ends at the soft hyphen: the space before this piece is
                    // inside the line, and nothing hangs.
                    current.hangingWidth = 0;
                    lastWrap = current.left;
                    current.left = current.right;
                    current.right = iterator.next();
                    break;
                }
            } else {
                current.isSoftHyphenBreak = false;
                current.withHyphenGraphicsLength += join + normalSplitWidth;
            }
            
            current.graphicsLength += join + normalSplitWidth;
            current.hangingWidth = hangTrailingWhitespace ?
                    trailingWhitespaceWidth(subString, normalSplitWidth, spacing, measurer) : 0;
            nextUnfittableSplitWidth = normalSplitWidth;
            lastWrap = current.left;
            current.left = current.right;
            current.right = iterator.next();
        }
        
        if (current.fitLength() <= avail) {
            if (iterator instanceof TrackingTextBreaker) {
                // The last bit runs to the end of the text, which may be only that of
                // a window of it.
                ((TrackingTextBreaker) iterator).reachedEnd();
            }
            // Try for the last bit too!
            lastWrap = current.left;
            current.copyTo(prev);
            current.right = currentString.length();
            float extraSpacing = spacing.extra(currentString, current.left, current.right);
            String lastBit = currentString.substring(current.left);
            int splitWidth = (int) (measurer.applyAsInt(lastBit) + extraSpacing);
            int join = current.left > 0 && current.left < currentString.length() ?
                    kerning.at(currentString, current.left) : 0;
            if (current.left < currentString.length()) {
                // The spaces that end this text hang like those that end a piece; with
                // none left over, those of the last piece still do.
                current.hangingWidth = hangTrailingWhitespace ?
                        trailingWhitespaceWidth(lastBit, splitWidth, spacing, measurer) : 0;
                splitWidth += followingGlueIfOverflowing(context, current.graphicsLength + join + splitWidth, avail);
            }
            current.graphicsLength += join + splitWidth;
            nextUnfittableSplitWidth = splitWidth;
        }

        // When only the spaces that end the text overflow, the text still finishes on
        // this line, spaces included: whatever follows it then starts the next line, or a
        // hard break ends this one, and the spaces are trimmed with the line's end. Ending
        // the line inside the text here would add a line break before a hard break.
        if (current.fitLength() <= avail) {
            context.setWidth(current.graphicsLength);
            context.setEnd(context.getMaster().length());
            context.setNeedsNewLine(false);
            context.setEndsInHangingSpace(current.graphicsLength > avail);
            // It all fit!
            return LineBreakResult.WORD_BREAKING_FINISHED;
        }

        context.setNeedsNewLine(true);

        if (lastWrap != 0) {
            // Found a place to wrap
            if (prev.isSoftHyphenBreak) {
                context.setEndsOnSoftHyphen(true);
                context.setWidth(prev.withHyphenGraphicsLength);
            } else {
                context.setWidth(prev.graphicsLength);
            }
            
            context.setNextWidth(nextUnfittableSplitWidth);
            context.setEnd(context.getStart() + lastWrap);
            
            return LineBreakResult.WORD_BREAKING_NEED_NEW_LINE;
        } else {
            // Unbreakable string
            if (current.left == 0) {
                current.left = currentString.length();
            }

            context.setEnd(context.getStart() + current.left);
            context.setUnbreakable(true);

            if (current.isSoftHyphenBreak) {
                context.setWidth(current.withHyphenGraphicsLength);
            } else if (current.left == currentString.length()) {
                String text = context.getCalculatedSubstring();
                float extraSpacing = spacing.extra(text);
                context.setWidth((int) (measurer.applyAsInt(text) + extraSpacing));
            } else {
                context.setWidth(current.graphicsLength);
            }
            return LineBreakResult.WORD_BREAKING_UNBREAKABLE;
        }
    }
    
    /**
     * The last word of a text has to share its line with the content of the following
     * inline boxes that no line break may separate from it. Returns the width of that
     * content if the last word, ending at {@code width}, would fit without it but not
     * with it, so that the caller treats the word as overflowing and moves it to the next
     * line. Otherwise returns 0, so the measured width stays the width of the text alone.
     */
    private static int followingGlueIfOverflowing(LineBreakContext context, int width, int avail) {
        int glue = context.getFollowingGlueWidth();
        return width <= avail && width + glue > avail ? glue : 0;
    }

    public interface TextBreakerSupplier {
    	public FSTextBreaker getBreaker(String str, SharedContext sharedContext);
    }
    
    private static class CharacterBreakerSupplier implements TextBreakerSupplier {
		@Override
		public FSTextBreaker getBreaker(String str, SharedContext sharedContext) {
			return getCharacterBreakStream(str, sharedContext);
		}
    }

    private static class LineBreakerSupplier implements TextBreakerSupplier {
		@Override
		public FSTextBreaker getBreaker(String str, SharedContext sharedContext) {
			return getLineBreakStream(str, sharedContext);
		}
    }
    
    public static final TextBreakerSupplier STANDARD_CHARACTER_BREAKER = new CharacterBreakerSupplier();
    public static final TextBreakerSupplier STANDARD_LINE_BREAKER = new LineBreakerSupplier();
    
	public static FSTextBreaker getCharacterBreakStream(String currentString, SharedContext sharedContext) {
		FSTextBreaker i = sharedContext.getCharacterBreaker();
		i.setText(currentString);
		return i;
	}

	public static FSTextBreaker getLineBreakStream(String s, SharedContext shared) {
		FSTextBreaker i = shared.getLineBreaker();
		i.setText(s);
		return i;
	}

    /**
     * As {@link #getLineBreakStream(String, SharedContext)}, with the extra line break
     * opportunities of <code>white-space: break-spaces</code>: after every space,
     * including between spaces (CSS Text 3, 3).
     */
    public static FSTextBreaker getBreakSpacesLineBreakStream(String s, SharedContext shared) {
        return new BreakSpacesTextBreaker(getLineBreakStream(s, shared), s);
    }

	/**
	 * Gets the width of a string with letter and word spacing factored in.
	 * Favor this method over using the text renderer directly.
	 */
    public static int getTextWidthWithSpacing(CssContext c, FSFont font, String text, TextSpacing spacing) {
        return (int) (c.getTextRenderer().getWidth(c.getFontContext(), font, text) + spacing.extra(text));
    }

    /**
     * As {@link #getTextWidthWithSpacing(CssContext, FSFont, String, TextSpacing)}, for text in a
     * run of the given direction ({@link com.openhtmltopdf.bidi.BidiSplitter#LTR} or
     * {@link com.openhtmltopdf.bidi.BidiSplitter#RTL}).
     */
    public static int getTextWidthWithSpacing(CssContext c, FSFont font, String text, TextSpacing spacing, byte direction) {
        return (int) (c.getTextRenderer().getWidth(c.getFontContext(), font, text, direction) + spacing.extra(text));
    }

	/**
	 * @deprecated Use {@link #getTextWidthWithSpacing(CssContext, FSFont, String, TextSpacing)},
	 * which accounts for word-spacing as well. This method will be removed in a future release.
	 */
	@Deprecated
    public static int getTextWidthWithLetterSpacing(CssContext c, FSFont font, String text, float letterSpacing) {
        return getTextWidthWithSpacing(c, font, text, TextSpacing.of(letterSpacing, 0f));
    }
}
