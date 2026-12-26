package com.openhtmltopdf.layout;

import java.text.BreakIterator;
import com.openhtmltopdf.extend.FSTextBreaker;


/**
 * BreakIterator implementation that improves line breaking for URLs. Break points are supported
 * before path fragments.
 */
public class UrlAwareLineBreakIterator implements FSTextBreaker {

    private static final String BREAKING_CHARS = ".,:;!?- \n\r\t/";

    private final BreakIterator delegate;
    private String text;
    private Range currentRange;

    public UrlAwareLineBreakIterator(BreakIterator breaker) {
    	delegate = breaker;
    }
    
    @Override
    public int next() {
        int next = nextCandidate();
        while (next != BreakIterator.DONE && (isBreakBesideQuote(next) || isBreakInNumber(next))) {
            next = nextCandidate();
        }
        return next;
    }

    /**
     * The JDK breaker allows a break after a straight quote that is followed by
     * more text, as in {@code 256"57}. Unicode line breaking (UAX #14, LB19) does not
     * allow a break on either side of {@code "} or {@code '}, except after a space.
     */
    private boolean isBreakBesideQuote(int pos) {
        if (pos <= 0 || pos >= text.length()) {
            return false;
        }
        char before = text.charAt(pos - 1);
        char after = text.charAt(pos);
        return isQuote(before) || (isQuote(after) && !Character.isWhitespace(before));
    }

    /**
     * The JDK breaker allows a break inside a time or a ratio, as in {@code 19:|00}, and
     * between an amount and its currency sign, as in {@code 5|€}. Unicode line breaking
     * (UAX #14, LB25) does not.
     */
    private boolean isBreakInNumber(int pos) {
        if (pos <= 0 || pos >= text.length()) {
            return false;
        }
        char before = text.charAt(pos - 1);
        char after = text.charAt(pos);
        if (before == ':' || before == ';') {
            return pos > 1 && Character.isDigit(text.charAt(pos - 2)) && Character.isDigit(after);
        }
        return Character.isDigit(before) && Character.getType(after) == Character.CURRENCY_SYMBOL;
    }

    private static boolean isQuote(char c) {
        return c == '"' || c == '\'';
    }

    private int nextCandidate() {
        checkNotAheadOfDelegate();

        Range searchRange = currentRange; // the range in which we search for slashes

        if (isDelegateInSync()) {
            boolean reachedEnd = advanceDelegate();
            if (reachedEnd) {
                return BreakIterator.DONE;
            }

            if ("://".equals(substring(new Range(currentRange.getStop(), -1, 2)))) {
                searchRange = searchRange.withStart(currentRange.getStop() + 2);
                advanceDelegate(); // no reached-end check needed here, because there are at least two slashes ahead
            }
        }
        searchRange = searchRange.withStop(currentRange.getStop());

        searchRange = trimSearchRange(searchRange);
        int nextSlash = findSlashInRange(searchRange);
        currentRange = currentRange.withStart(nextSlash > -1 ? nextSlash : delegate.current());

        return currentRange.getStart();
    }


    private Range trimSearchRange(Range searchRange) {
        // Exclude leading breaking characters (should really only be slash).
        while (searchRange.getStart() < currentRange.getStop() && BREAKING_CHARS.indexOf(text.charAt(searchRange.getStart())) > -1) {
            searchRange = searchRange.incrementStart();
        }

        // Exclude trailing breaking characters.
        while (searchRange.getStop() > searchRange.getStart() && BREAKING_CHARS.indexOf(text.charAt(searchRange.getStop() - 1)) > -1) {
            searchRange = searchRange.decrementStop();
        }

        return searchRange;
    }


    private int findSlashInRange(Range searchRange) {
        int nextSlash = text.indexOf('/', searchRange.getStart());
        // A slash between digits is part of a number such as a date (274/15), not a path.
        while (nextSlash > 0 && nextSlash < searchRange.getStop() && nextSlash + 1 < text.length() &&
               Character.isDigit(text.charAt(nextSlash - 1)) && Character.isDigit(text.charAt(nextSlash + 1))) {
            nextSlash = text.indexOf('/', nextSlash + 1);
        }
        return nextSlash > -1 && nextSlash < searchRange.getStop() ? nextSlash : -1;
    }


    private String substring(Range range) {
        return text.substring(Math.max(0, range.getStart()), Math.min(text.length(), range.getStop()));
    }


    private void checkNotAheadOfDelegate() {
        // This is a sanity check. We should never be in this state.
        if (currentRange.getStart() > delegate.current()) {
            throw new IllegalStateException("Iterator ahead of delegate.");
        }
    }


    private boolean isDelegateInSync() {
        return currentRange.getStart() == delegate.current();
    }


    private boolean advanceDelegate() {
        int next = delegate.next();
        currentRange = currentRange.withStop(next);
        return next == BreakIterator.DONE;
    }

    @Override
    public void setText(String newText) {
        delegate.setText(newText);
        text = newText;
        currentRange = new Range(delegate.current(), delegate.current());
    }


    private static class Range {

        private final int start;
        private final int stop;

        public Range(int start, int stop) {
            this.start = start;
            this.stop = Math.max(start, stop);
        }

        public Range(int referencePoint, int startOffset, int stopOffset) {
            this(referencePoint + startOffset, referencePoint + stopOffset);
        }

        public Range withStart(int start) {
            return new Range(start, stop);
        }

        public Range withStop(int stop) {
            return new Range(start, stop);
        }

        public Range incrementStart() {
            int newStart = start + 1;
            return new Range(newStart, Math.max(newStart, stop));
        }

        public Range decrementStop() {
            int newStop = stop + -1;
            return new Range(Math.min(start, newStop), newStop);
        }

        public int getStart() {
            return start;
        }

        public int getStop() {
            return stop;
        }

        @Override
        public String toString() {
            return "[" + start + ", " + stop + ")";
        }
    }
}
