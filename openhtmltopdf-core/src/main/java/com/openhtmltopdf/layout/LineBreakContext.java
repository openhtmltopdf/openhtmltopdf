/*
 * {{{ header & license
 * Copyright (c) 2005 Wisconsin Court System
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public License
 * as published by the Free Software Foundation; either version 2.1
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA 02111-1307, USA.
 * }}}
 */
package com.openhtmltopdf.layout;

import com.openhtmltopdf.bidi.BidiSplitter;
import com.openhtmltopdf.layout.Breaker.BreakTextResult;

/**
 * A bean which serves as a way for the layout code to pass information to the
 * line breaking code and for the line breaking code to pass instructions back
 * to the layout code.
 */
public class LineBreakContext {
    public enum LineBreakResult {
        CHAR_BREAKING_NEED_NEW_LINE,
        WORD_BREAKING_NEED_NEW_LINE,

        CHAR_BREAKING_UNBREAKABLE,
        WORD_BREAKING_UNBREAKABLE,

        CHAR_BREAKING_FOUND_WORD_BREAK,

        CHAR_BREAKING_FINISHED, 
        WORD_BREAKING_FINISHED;
    }

    private String _master;
    private int _start;
    private int _end;
    private int _savedEnd;
    private boolean _unbreakable;
    private boolean _needsNewLine;
    private int _width;
    private boolean _endsOnNL;
    private boolean _endsOnSoftHyphen;
    private int _nextWidth;
    private boolean _endsOnWordBreak;
    private boolean _finishedInCharBreakingMode;
    private boolean _endsInHangingSpace;
    private boolean _isFirstChar;
    private boolean _afterBreakOpportunity;
    private boolean _atomic;
    private int _followingGlueWidth;
    private byte _textDirection = BidiSplitter.LTR;

    // The first line feed in the master text at or after _lineFeedSearchedFrom, or -1.
    private int _lineFeedSearchedFrom = -1;
    private int _lineFeed = -1;

    // These keep track of our attempts to move to a newline
    // before outputting the same content.
    // Due to several infinite loop bugs, we only allow
    // a defined number of attempts before forcing the output of
    // text (with a log message).
    private int _lastNewLineStartPosition;
    private int _newlineAttemptsForLastStartPosition;

    public void reset() {
        _width = 0;
        _unbreakable = false;
        _needsNewLine = false;
        _endsOnNL = false;
        _endsOnSoftHyphen = false;
        _nextWidth = 0;
        _endsOnWordBreak = false;
        _finishedInCharBreakingMode = false;
        _endsInHangingSpace = false;
        _isFirstChar = false;
    }

    /**
     * Record a newline attempt. This should be called 
     * at each newline and then possibleEndlessLoop method can
     * be called to check if excessive attempts have been made to
     * output the same character on newlines.
     */
    public void newLine() {
        if (this.getStart() == _lastNewLineStartPosition) {
            _newlineAttemptsForLastStartPosition++;
        } else {
            _lastNewLineStartPosition = this.getStart();
            _newlineAttemptsForLastStartPosition = 1;
        }
    }

    /**
     * See {@link #newLine()}
     */
    public boolean possibleEndlessLoop() {
        return _newlineAttemptsForLastStartPosition > 5;
    }

    public int getLast() {
        return _master.length();
    }

    public int getEnd() {
        return _end;
    }
    
    public void setEnd(int end) {
        _end = end;
    }
    
    public String getMaster() {
        return _master;
    }
    
    public void setMaster(String master) {
        _master = master;
        _lineFeedSearchedFrom = -1;
    }
    
    public int getStart() {
        return _start;
    }
    
    public void setStart(int start) {
        _start = start;
    }
    
    /**
     * Copies the rest of the master text. Prefer {@link #getRemainingLength()},
     * {@link #charAtStart()} and {@link #remainingStartsWith(String)}, which do not
     * copy: a long text is broken into many lines.
     */
    public String getStartSubstring() {
        return _master.substring(_start);
    }

    /**
     * The number of characters of the master text from the start on.
     */
    public int getRemainingLength() {
        return _master.length() - _start;
    }

    /**
     * The character at the start, which must be before the end of the master text.
     */
    public char charAtStart() {
        return _master.charAt(_start);
    }

    /**
     * Whether the master text continues with <code>prefix</code> from the start.
     */
    public boolean remainingStartsWith(String prefix) {
        return _master.startsWith(prefix, _start);
    }

    /**
     * The offset from the start of the next line feed in the master text, or -1 if
     * there is none. Remembered, so that a long text without one is searched once
     * rather than once per line.
     */
    public int indexOfLineFeedFromStart() {
        if (_lineFeedSearchedFrom < 0 || _start < _lineFeedSearchedFrom ||
            (_lineFeed >= 0 && _lineFeed < _start)) {
            _lineFeedSearchedFrom = _start;
            _lineFeed = _master.indexOf(WhitespaceStripper.EOLC, _start);
        }
        return _lineFeed < 0 ? -1 : _lineFeed - _start;
    }

    /**
     * Copies what breaking a piece of text sets from <code>other</code>, so that
     * {@link Breaker} can undo an attempt.
     */
    void copyBreakResult(LineBreakContext other) {
        _end = other._end;
        _width = other._width;
        _unbreakable = other._unbreakable;
        _needsNewLine = other._needsNewLine;
        _endsOnSoftHyphen = other._endsOnSoftHyphen;
        _nextWidth = other._nextWidth;
        _endsOnWordBreak = other._endsOnWordBreak;
        _endsInHangingSpace = other._endsInHangingSpace;
    }
    
    public String getCalculatedSubstring() {
        // mimic the calculation in InlineText.setSubstring to strip newlines for our width calculations
        // the original text width calculation in InlineBox.calcMaxWidthFromLineLength() excludes the newline character
        // so if we include them here we get spurious newlines
        // apparently newlines do take up some width in most fonts
        if (_end > 0 && _master.charAt(_end-1) == WhitespaceStripper.EOLC) {
            return _master.substring(_start, _end-1);
        }
        return _master.substring(_start, _end);
    }

    /**
     * Whether the master text must not be broken mid word, even under word-wrap: break-word.
     * Used for dynamic content functions, whose layout placeholder is substituted in full
     * by every InlineText it produces.
     * <p>
     * Deliberately not cleared by {@link #reset()}: it is a property of the master text,
     * not of the line currently being filled.
     */
    public boolean isAtomic() {
        return _atomic;
    }

    public void setAtomic(boolean atomic) {
        _atomic = atomic;
    }

    public boolean isUnbreakable() {
        return _unbreakable;
    }

    public void setUnbreakable(boolean unbreakable) {
        _unbreakable = unbreakable;
    }

    public boolean isNeedsNewLine() {
        return _needsNewLine;
    }

    public void setNeedsNewLine(boolean needsLineBreak) {
        _needsNewLine = needsLineBreak;
    }

    public int getWidth() {
        return _width;
    }

    public void setWidth(int width) {
        _width = width;
    }
    
    public boolean isFinished() {
        return _end == getMaster().length();
    }

    public void resetEnd() {
        _end = _savedEnd;
    }
    
    public void saveEnd() {
        _savedEnd = _end;
    }

    public boolean isEndsOnNL() {
        return _endsOnNL;
    }

    public void setEndsOnNL(boolean b) {
        _endsOnNL = b;
    }

    public boolean isEndsOnSoftHyphen() {
        return this._endsOnSoftHyphen;
    }
    
    public void setEndsOnSoftHyphen(boolean b) {
        this._endsOnSoftHyphen = b;
    }

    /**
     * If needs newline, returns the graphics width of the next unbreakable sequence.
     * We use this to test if we should actually put in a newline before a long word
     * when break-word is on. If getNextWidth would fit on an empty line we put in the 
     * new line else we split in the long word immediately.
     */
    public int getNextWidth() {
        return _nextWidth;
    }

    public void setNextWidth(int nextWidth) {
        this._nextWidth = nextWidth;
    }

    /**
     * The width of the content after this text (in following inline boxes) that a
     * line break may not separate from its end, for example the word after an
     * opening parenthesis or the closing parenthesis after a word. The last word
     * of this text only fits on a line if this content fits there too.
     */
    public int getFollowingGlueWidth() {
        return _followingGlueWidth;
    }

    public void setFollowingGlueWidth(int followingGlueWidth) {
        this._followingGlueWidth = followingGlueWidth;
    }

    public boolean isEndsOnWordBreak() {
        return _endsOnWordBreak;
    }

    public void setEndsOnWordBreak(boolean _endsOnWordBreak) {
        this._endsOnWordBreak = _endsOnWordBreak;
    }

    public void setFinishedInCharBreakingMode(boolean mode) {
        this._finishedInCharBreakingMode = mode;
    }

    public void setEndsInHangingSpace(boolean endsInHangingSpace) {
        this._endsInHangingSpace = endsInHangingSpace;
    }

    /**
     * If this is true, the text finished on the line only because the spaces that
     * end it hang: the line is full, and anything after it that takes width must
     * start the next line.
     */
    public boolean isEndsInHangingSpace() {
        return _endsInHangingSpace;
    }

    /**
     * If this is true, it means we finished in char breaking mode because
     * a word was too large. The next line should begin in char breaking mode.
     */
    public boolean isFinishedInCharBreakingMode() {
        return _finishedInCharBreakingMode;
    }

    /**
     * Whether the text follows other content on its line and the line may be broken
     * between the two.
     */
    public boolean isAfterBreakOpportunity() {
        return _afterBreakOpportunity;
    }

    public void setAfterBreakOpportunity(boolean afterBreakOpportunity) {
        _afterBreakOpportunity = afterBreakOpportunity;
    }

    /**
     * @return true if this is the first non-trimmed character
     * in a line.
     */
    public boolean isFirstCharInLine() {
        return _isFirstChar;
    }

    /**
     * @param isFirstChar set to true if this is the first non-trimmable
     * character in a line.
     */
    public void setFirstCharInLine(boolean isFirstChar) {
        _isFirstChar = isFirstChar;
    }

    /**
     * Given the result of text breaking, makes some sanity preserving
     * asserts to check the state of this object.
     */
    public void checkConsistency(
            BreakTextResult breakResult) {

        switch (breakResult) {
        case CONTINUE_CHAR_BREAKING_ON_NL:
            assert this.getStart() < this.getEnd();
            assert !this.isUnbreakable();
            assert this.isNeedsNewLine();
            break;
        case CONTINUE_WORD_BREAKING_ON_NL:
            assert this.getStart() < this.getEnd();
            assert !this.isUnbreakable();
            assert this.isNeedsNewLine();
            break;
        case DANGER_RECONSUME_CHAR_ON_NL:
            assert this.isUnbreakable();
            assert this.getStart() <= this.getEnd();
            break;
        case DANGER_RECONSUME_WORD_ON_NL:
            assert this.isUnbreakable();
            assert this.getStart() <= this.getEnd();
            break;
        case FINISHED:
            assert this.isFinished();
            assert this.getStart() < this.getEnd();
            assert !this.isUnbreakable();
            assert !this.isNeedsNewLine();
            break;
        case WORD_UNBREAKABLE_BUT_CONSUMED:
            assert this.isUnbreakable();
            assert this.getStart() < this.getEnd();
            break;
        case CHAR_UNBREAKABLE_BUT_CONSUMED:
            assert this.isUnbreakable();
            assert this.getStart() < this.getEnd();
            break;
        }
    }


    /**
     * The direction of the run being broken, {@link BidiSplitter#LTR} or
     * {@link BidiSplitter#RTL}: text is measured with it, as a text renderer may
     * kern one direction and not the other.
     */
    public byte getTextDirection() {
        return _textDirection;
    }

    public void setTextDirection(byte textDirection) {
        _textDirection = textDirection;
    }
}
