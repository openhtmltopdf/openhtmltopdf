/*
 * {{{ header & license
 * Copyright (c) 2007 Wisconsin Court System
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
 * }}}
 */
package com.openhtmltopdf.css.parser.property;

import com.openhtmltopdf.css.constants.CSSName;
import com.openhtmltopdf.css.constants.IdentValue;
import com.openhtmltopdf.css.parser.*;
import com.openhtmltopdf.css.sheet.PropertyDeclaration;

import java.util.*;

public class PrimitivePropertyBuilders {

    // none | hidden | dotted | dashed | solid | double | groove | ridge | inset | outset
    public static final BitSet BORDER_STYLES = setFor(
            new IdentValue[] { IdentValue.NONE, IdentValue.HIDDEN, IdentValue.DOTTED,
                    IdentValue.DASHED, IdentValue.SOLID, IdentValue.DOUBLE,
                    IdentValue.GROOVE, IdentValue.RIDGE, IdentValue.INSET,
                    IdentValue.OUTSET });

    // thin | medium | thick
    public static final BitSet BORDER_WIDTHS = setFor(
            new IdentValue[] { IdentValue.THIN, IdentValue.MEDIUM, IdentValue.THICK });
    
    public static final BitSet DIRECTIONS = setFor(
    		new IdentValue[] { IdentValue.LTR, IdentValue.RTL, IdentValue.AUTO });

    // normal | small-caps | inherit
    public static final BitSet FONT_VARIANTS = setFor(
            new IdentValue[] { IdentValue.NORMAL, IdentValue.SMALL_CAPS });

    public static final BitSet FONT_SUBSETS = setFor(
    		new IdentValue[] { IdentValue.SUBSET, IdentValue.COMPLETE_FONT });

    public static final BitSet CHECKBOX_STYLES = setFor(
    		new IdentValue[] { IdentValue.SQUARE, IdentValue.CIRCLE, IdentValue.DIAMOND, IdentValue.CHECK, IdentValue.CROSS, IdentValue.STAR });
    
    // auto | normal | none
    public static final BitSet FONT_KERNINGS = setFor(
            new IdentValue[] { IdentValue.AUTO, IdentValue.NORMAL, IdentValue.NONE });

    // normal | italic | oblique | inherit
    public static final BitSet FONT_STYLES = setFor(
            new IdentValue[] { IdentValue.NORMAL, IdentValue.ITALIC, IdentValue.OBLIQUE });

    public static final BitSet FONT_WEIGHTS = setFor(
            new IdentValue[] { IdentValue.NORMAL, IdentValue.BOLD, IdentValue.BOLDER, IdentValue.LIGHTER });

    public static final BitSet PAGE_ORIENTATIONS = setFor(
            new IdentValue[] { IdentValue.AUTO, IdentValue.PORTRAIT, IdentValue.LANDSCAPE });

    // inside | outside | inherit
    public static final BitSet LIST_STYLE_POSITIONS = setFor(new IdentValue[] {
            IdentValue.INSIDE, IdentValue.OUTSIDE });

    // disc | circle | square | decimal
    // | decimal-leading-zero | lower-roman | upper-roman
    // | lower-greek | lower-latin | upper-latin | armenian
    // | georgian | lower-alpha | upper-alpha | arabic-indic
    // | disclosure-open | disclosure-closed
    // | none | inherit
    public static final BitSet LIST_STYLE_TYPES = setFor(new IdentValue[] {
            IdentValue.DISC, IdentValue.CIRCLE, IdentValue.SQUARE,
            IdentValue.DECIMAL, IdentValue.DECIMAL_LEADING_ZERO,
            IdentValue.LOWER_ROMAN, IdentValue.UPPER_ROMAN,
            IdentValue.LOWER_GREEK, IdentValue.LOWER_LATIN,
            IdentValue.UPPER_LATIN, IdentValue.ARMENIAN,
            IdentValue.GEORGIAN, IdentValue.LOWER_ALPHA,
            IdentValue.UPPER_ALPHA, IdentValue.ARABIC_INDIC,
            IdentValue.DISCLOSURE_OPEN, IdentValue.DISCLOSURE_CLOSED,
            IdentValue.NONE });

    // repeat | repeat-x | repeat-y | no-repeat | inherit
    public static final BitSet BACKGROUND_REPEATS = setFor(
            new IdentValue[] {
                    IdentValue.REPEAT, IdentValue.REPEAT_X,
                    IdentValue.REPEAT_Y, IdentValue.NO_REPEAT });

    // scroll | fixed | inherit
    public static final BitSet BACKGROUND_ATTACHMENTS = setFor(
            new IdentValue[] { IdentValue.SCROLL
                    /*, IdentValue.FIXED - removed broken support for fixed in PR#650 by @danfickle */ });

    // left | right | top | bottom | center
    public static final BitSet BACKGROUND_POSITIONS = setFor(
            new IdentValue[] {
                    IdentValue.LEFT, IdentValue.RIGHT, IdentValue.TOP,
                    IdentValue.BOTTOM, IdentValue.CENTER });

    public static final BitSet ABSOLUTE_FONT_SIZES = setFor(
            new IdentValue[] {
                    IdentValue.XX_SMALL, IdentValue.X_SMALL, IdentValue.SMALL,
                    IdentValue.MEDIUM, IdentValue.LARGE, IdentValue.X_LARGE,
                    IdentValue.XX_LARGE });

    public static final BitSet RELATIVE_FONT_SIZES = setFor(
            new IdentValue[] {
                    IdentValue.SMALLER, IdentValue.LARGER });

    public static final PropertyBuilder COLOR = new GenericColor();
    public static final PropertyBuilder BORDER_STYLE = new GenericBorderStyle();
    public static final PropertyBuilder BORDER_WIDTH = new GenericBorderWidth();
    public static final PropertyBuilder BORDER_RADIUS = new NonNegativeLengthLike();
    public static final PropertyBuilder MARGIN = new LengthLikeWithAuto();
    public static final PropertyBuilder PADDING = new NonNegativeLengthLike();

    static BitSet setFor(IdentValue... values) {
        BitSet result = new BitSet(IdentValue.getIdentCount());
        for (int i = 0; i < values.length; i++) {
            IdentValue ident = values[i];
            result.set(ident.FS_ID);
        }
        return result;
    }

    static abstract class SingleIdent extends AbstractPropertyBuilder {
        protected abstract BitSet getAllowed();

        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            CSSPrimitiveValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkIdentType(cssName, value);
                IdentValue ident = checkIdent(cssName, value);

                checkValidity(cssName, getAllowed(), ident);
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));

        }
    }

    static abstract class LSTSingleIndent extends SingleIdent {
        protected abstract BitSet getAllowed();

        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            CSSPrimitiveValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);

            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkIdentOrStringType(cssName, value);

                if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
                    IdentValue ident = checkIdent(cssName, value);
                    checkValidity(cssName, getAllowed(), ident);
                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));

        }
    }

    static class GenericColor extends AbstractPropertyBuilder {
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.CURRENT_COLOR, IdentValue.TRANSPARENT });

        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            CSSPrimitiveValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkIdentOrColorType(cssName, value);

                if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
                    FSRGBColor color = Conversions.getColor(value.getStringValue());
                    if (color != null) {
                        return Collections.singletonList(
                                new PropertyDeclaration(
                                        cssName,
                                        new PropertyValue(color),
                                        important,
                                        origin));
                    }

                    IdentValue ident = checkIdent(cssName, value);
                    checkValidity(cssName, ALLOWED, ident);
                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));
        }
    }

    private static class GenericBorderStyle extends SingleIdent {
        @Override
        protected BitSet getAllowed() {
            return BORDER_STYLES;
        }
    }
    
    public static class Direction extends SingleIdent {
		@Override
		protected BitSet getAllowed() {
			return DIRECTIONS;
		}
    }

    private static class GenericBorderWidth extends AbstractPropertyBuilder {
        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            PropertyValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkIdentOrLengthType(cssName, value);

                if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
                    IdentValue ident = checkIdent(cssName, value);
                    checkValidity(cssName, BORDER_WIDTHS, ident);

                    return Collections.singletonList(
                            new PropertyDeclaration(
                                    cssName, Conversions.getBorderWidth(ident.toString()), important, origin));
                } else {
                    if (value.getFloatValue() < 0.0f) {
                        throw new CSSParseException(cssName + " may not be negative", -1);
                    }
                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));
        }
    }
    
    private static class GenericBorderCornerRadius extends AbstractPropertyBuilder  {
    	@Override
        public List<PropertyDeclaration> buildDeclarations(CSSName cssName, List<PropertyValue> values, int origin,
                boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, 2, values.size());
            
            PropertyValue first = values.get(0);
            PropertyValue second = null;
            if (values.size() == 2) {
                second = values.get(1);
            }

            checkInheritAllowed(first, inheritAllowed);

            if (second != null) {
                checkInheritAllowed(second, false);
            }

            checkLengthOrPercentType(cssName, first);
             if (second == null) {
                 return createTwoValueResponse(cssName, first, first, origin, important);
             } else {
                 checkLengthOrPercentType(cssName, second);
                 return createTwoValueResponse(cssName, first, second, origin, important);
             }
        }
    }

    private static abstract class LengthWithIdent extends AbstractPropertyBuilder {
        protected abstract BitSet getAllowed();

        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            PropertyValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkIdentOrLengthType(cssName, value);

                if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
                    IdentValue ident = checkIdent(cssName, value);
                    checkValidity(cssName, getAllowed(), ident);
                } else if (! isNegativeValuesAllowed() && value.getFloatValue() < 0.0f) {
                    throw new CSSParseException(cssName + " may not be negative", -1);
                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));

        }

        protected boolean isNegativeValuesAllowed() {
            return true;
        }
    }

    private static abstract class LengthLikeWithIdent extends AbstractPropertyBuilder {
        protected abstract BitSet getAllowed();

        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            PropertyValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkIdentLengthOrPercentType(cssName, value);

                if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
                    IdentValue ident = checkIdent(cssName, value);
                    checkValidity(cssName, getAllowed(), ident);
                } else if (! isNegativeValuesAllowed() && value.getFloatValue() < 0.0f) {
                    throw new CSSParseException(cssName + " may not be negative", -1);
                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));

        }

        protected boolean isNegativeValuesAllowed() {
            return true;
        }
    }

    private static class LengthLike extends AbstractPropertyBuilder {
        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            PropertyValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkLengthOrPercentType(cssName, value);

                if (! isNegativeValuesAllowed() && value.getFloatValue() < 0.0f) {
                    throw new CSSParseException(cssName + " may not be negative", -1);
                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));

        }

        protected boolean isNegativeValuesAllowed() {
            return true;
        }
    }

    private static class NonNegativeLengthLike extends LengthLike {
        @Override
        protected boolean isNegativeValuesAllowed() {
            return false;
        }
    }

    private static class ColOrRowSpan extends AbstractPropertyBuilder {
        @Override
        public List<PropertyDeclaration> buildDeclarations(CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            PropertyValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkNumberType(cssName, value);

                if (value.getFloatValue() < 1) {
                    throw new CSSParseException("colspan/rowspan must be greater than zero", -1);
                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));
        }
    }

    private static class PlainInteger extends AbstractPropertyBuilder {
        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            PropertyValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkInteger(cssName, value);

                if (! isNegativeValuesAllowed() && value.getFloatValue() < 0.0f) {
                    throw new CSSParseException(cssName + " may not be negative", -1);
                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));

        }

        protected boolean isNegativeValuesAllowed() {
            return true;
        }
    }

    private static class Length extends AbstractPropertyBuilder {
        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            PropertyValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkLengthType(cssName, value);

                if (! isNegativeValuesAllowed() && value.getFloatValue() < 0.0f) {
                    throw new CSSParseException(cssName + " may not be negative", -1);
                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));

        }

        protected boolean isNegativeValuesAllowed() {
            return true;
        }
    }

    /*
    private static class SingleString extends AbstractPropertyBuilder {
        public List buildDeclarations(
                CSSName cssName, List values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            CSSPrimitiveValue value = (CSSPrimitiveValue)values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSPrimitiveValue.CSS_INHERIT) {
                checkStringType(cssName, value);
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));

        }
    }
    */

    /*
    private static abstract class SingleStringWithIdent extends AbstractPropertyBuilder {
        protected abstract BitSet getAllowed();

        public List buildDeclarations(
                CSSName cssName, List values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            CSSPrimitiveValue value = (CSSPrimitiveValue)values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSPrimitiveValue.CSS_INHERIT) {
                checkIdentOrString(cssName, value);

                if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
                    IdentValue ident = checkIdent(cssName, value);

                    checkValidity(cssName, getAllowed(), ident);
                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));

        }
    }
    */

    /*
    private static class SingleStringWithNone extends SingleStringWithIdent {
        private static final BitSet ALLOWED = setFor(new IdentValue[] { IdentValue.NONE });

        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }
    */

    private static class LengthLikeWithAuto extends LengthLikeWithIdent {
        // <length> | <percentage> | auto | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.AUTO });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    private static class LengthWithNormal extends LengthWithIdent {
        // <length> | normal | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.NORMAL });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    private static class LengthLikeWithNone extends LengthLikeWithIdent {
        // <length> | <percentage> | none | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.NONE });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    static class GenericURIWithNone extends AbstractPropertyBuilder {
        // <uri> | none | inherit
        private static final BitSet ALLOWED = setFor(new IdentValue[] { IdentValue.NONE });

        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            CSSPrimitiveValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkIdentOrURIType(cssName, value);

                if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
                    IdentValue ident = checkIdent(cssName, value);
                    checkValidity(cssName, ALLOWED, ident);
                }
            }
            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));
        }
    }

    public static class BorderCollapse extends SingleIdent {
        // collapse | separate | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.COLLAPSE, IdentValue.SEPARATE });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class FSBorderRendering extends SingleIdent {
        final BitSet ALLOWED = setFor(IdentValue.AUTO, IdentValue.NO_BEVEL);

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }


    public static class BorderTopColor extends GenericColor {
    }

    public static class BorderRightColor extends GenericColor {
    }

    public static class BorderBottomColor extends GenericColor {
    }

    public static class BorderLeftColor extends GenericColor {
    }

    public static class BorderTopStyle extends GenericBorderStyle {
    }

    public static class BorderRightStyle extends GenericBorderStyle {
    }

    public static class BorderBottomStyle extends GenericBorderStyle {
    }

    public static class BorderLeftStyle extends GenericBorderStyle {
    }

    public static class BorderTopWidth extends GenericBorderWidth {
    }

    public static class BorderRightWidth extends GenericBorderWidth {
    }

    public static class BorderBottomWidth extends GenericBorderWidth {
    }

    public static class BorderLeftWidth extends GenericBorderWidth {
    }
    
    public static class BorderTopLeftRadius extends GenericBorderCornerRadius {
    }
    
    public static class BorderTopRightRadius extends GenericBorderCornerRadius {
    }
    
    public static class BorderBottomRightRadius extends GenericBorderCornerRadius {
    }
    
    public static class BorderBottomLeftRadius extends GenericBorderCornerRadius {
    }

    public static class Bottom extends LengthLikeWithAuto {
    }

    public static class CaptionSide extends SingleIdent {
        // top | bottom | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.TOP, IdentValue.BOTTOM });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class Clear extends SingleIdent {
        // none | left | right | both | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.NONE, IdentValue.LEFT, IdentValue.RIGHT, IdentValue.BOTH });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class Color extends GenericColor {
    }

    public static class Cursor extends SingleIdent {
        // [ [<uri> ,]* [ auto | crosshair | default | pointer | move | e-resize
        // | ne-resize | nw-resize | n-resize | se-resize | sw-resize | s-resize
        // | w-resize | text | wait | help | progress ] ] | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] {
                        IdentValue.AUTO, IdentValue.CROSSHAIR,
                        IdentValue.DEFAULT, IdentValue.POINTER,
                        IdentValue.MOVE, IdentValue.E_RESIZE,
                        IdentValue.NE_RESIZE, IdentValue.NW_RESIZE,
                        IdentValue.N_RESIZE, IdentValue.SE_RESIZE,
                        IdentValue.SW_RESIZE, IdentValue.S_RESIZE,
                        IdentValue.W_RESIZE, IdentValue.TEXT,
                        IdentValue.WAIT, IdentValue.HELP,
                        IdentValue.PROGRESS});

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class Display extends SingleIdent {
        // inline | block | list-item | run-in | inline-block | table | inline-table
        // | table-row-group | table-header-group
        // | table-footer-group | table-row | table-column-group | table-column
        // | table-cell | table-caption | flex | inline-flex | none | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] {
                        IdentValue.INLINE, IdentValue.BLOCK,
                        IdentValue.LIST_ITEM, /* IdentValue.RUN_IN, */
                        IdentValue.INLINE_BLOCK, IdentValue.TABLE,
                        IdentValue.INLINE_TABLE, IdentValue.TABLE_ROW_GROUP,
                        IdentValue.TABLE_HEADER_GROUP, IdentValue.TABLE_FOOTER_GROUP,
                        IdentValue.TABLE_ROW, IdentValue.TABLE_COLUMN_GROUP,
                        IdentValue.TABLE_COLUMN, IdentValue.TABLE_CELL,
                        IdentValue.TABLE_CAPTION, IdentValue.FLEX,
                        IdentValue.INLINE_FLEX, IdentValue.NONE });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class EmptyCells extends SingleIdent {
        // show | hide | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.SHOW, IdentValue.HIDE });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class Float extends SingleIdent {
        // left | right | none | inherit
        // bottom | footnote
        private static final BitSet ALLOWED = setFor(
          new IdentValue[] {
            IdentValue.LEFT, IdentValue.RIGHT, IdentValue.NONE,
            IdentValue.BOTTOM, IdentValue.FOOTNOTE });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class FontFamily extends AbstractPropertyBuilder {
        // [[ <family-name> | <generic-family> ] [, <family-name>| <generic-family>]* ] | inherit

        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            if (values.size() == 1) {
                CSSPrimitiveValue value = values.get(0);
                checkInheritAllowed(value, inheritAllowed);
                if (value.getCssValueType() == CSSValue.CSS_INHERIT) {
                    return Collections.singletonList(
                            new PropertyDeclaration(cssName, value, important, origin));
                }
            }

            // Both Opera and Firefox parse "Century Gothic" Arial sans-serif as
            // [Century Gothic], [Arial sans-serif] (i.e. the comma is assumed
            // after a string).  Seems wrong per the spec, but FF (at least)
            // does it in standards mode so we do too.
            List<String> consecutiveIdents = new ArrayList<>();
            List<String> normalized = new ArrayList<>(values.size());
            for (Iterator<PropertyValue> i = values.iterator(); i.hasNext(); ) {
                PropertyValue value = i.next();

                Token operator = value.getOperator();
                if (operator != null && operator != Token.TK_COMMA) {
                    throw new CSSParseException("Invalid font-family definition", -1);
                }

                if (operator != null) {
                    if (consecutiveIdents.size() > 0) {
                        normalized.add(concat(consecutiveIdents, ' '));
                        consecutiveIdents.clear();
                    }
                }

                checkInheritAllowed(value, false);
                short type = value.getPrimitiveType();
                if (type == CSSPrimitiveValue.CSS_STRING) {
                    if (consecutiveIdents.size() > 0) {
                        normalized.add(concat(consecutiveIdents, ' '));
                        consecutiveIdents.clear();
                    }
                    normalized.add(value.getStringValue());
                } else if (type == CSSPrimitiveValue.CSS_IDENT) {
                    consecutiveIdents.add(value.getStringValue());
                } else {
                    throw new CSSParseException("Invalid font-family definition", -1);
                }
            }
            if (consecutiveIdents.size() > 0) {
                normalized.add(concat(consecutiveIdents, ' '));
            }

            String text = concat(normalized, ',');
            PropertyValue result = new PropertyValue(
                    CSSPrimitiveValue.CSS_STRING, text, text);  // HACK cssText can be wrong
            result.setStringArrayValue(normalized.toArray(new String[normalized.size()]));

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, result, important, origin));
        }

        private String concat(List<String> strings, char separator) {
            StringBuilder buf = new StringBuilder(64);
            for (Iterator<String> i = strings.iterator(); i.hasNext(); ) {
                String s = i.next();
                buf.append(s);
                if (i.hasNext()) {
                    buf.append(separator);
                }
            }
            return buf.toString();
        }
    }

    public static class FontSize extends AbstractPropertyBuilder {
        // <absolute-size> | <relative-size> | <length> | <percentage> | inherit
        private static final BitSet ALLOWED;

        static {
            ALLOWED = new BitSet(IdentValue.getIdentCount());
            ALLOWED.or(ABSOLUTE_FONT_SIZES);
            ALLOWED.or(RELATIVE_FONT_SIZES);
        }

        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            PropertyValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkIdentLengthOrPercentType(cssName, value);

                if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
                    IdentValue ident = checkIdent(cssName, value);
                    checkValidity(cssName, ALLOWED, ident);
                } else if (value.getFloatValue() < 0.0f) {
                    throw new CSSParseException("font-size may not be negative", -1);
                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));

        }
    }

    public static class FontStyle extends SingleIdent {
        @Override
        protected BitSet getAllowed() {
            return FONT_STYLES;
        }
    }

    public static class FontKerning extends SingleIdent {
        @Override
        protected BitSet getAllowed() {
            return FONT_KERNINGS;
        }
    }

    public static class FontVariant extends SingleIdent {
        @Override
        protected BitSet getAllowed() {
            return FONT_VARIANTS;
        }
    }

    public static class FontWeight extends AbstractPropertyBuilder {
        // normal | bold | bolder | lighter | 100 | 200 | 300 | 400 | 500 | 600 | 700 | 800 | 900 | inherit
        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            PropertyValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkIdentOrNumberType(cssName, value);

                short type = value.getPrimitiveType();
                if (type == CSSPrimitiveValue.CSS_IDENT) {
                    checkIdentType(cssName, value);
                    IdentValue ident = checkIdent(cssName, value);

                    checkValidity(cssName, getAllowed(), ident);
                } else if (type == CSSPrimitiveValue.CSS_NUMBER) {
                    IdentValue weight = Conversions.getNumericFontWeight(value.getFloatValue());
                    if (weight == null) {
                        throw new CSSParseException(value + " is not a valid font weight", -1);
                    }

                    PropertyValue replacement = new PropertyValue(
                            CSSPrimitiveValue.CSS_IDENT, weight.toString(), weight.toString());
                    replacement.setIdentValue(weight);
                    return Collections.singletonList(
                            new PropertyDeclaration(cssName, replacement, important, origin));

                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));
        }

        private BitSet getAllowed() {
            return FONT_WEIGHTS;
        }
    }

    public static class FSBorderSpacingHorizontal extends Length {
    }

    public static class FSBorderSpacingVertical extends Length {
    }

    public static class FSFontSubset extends SingleIdent {
		@Override
		protected BitSet getAllowed() {
			return FONT_SUBSETS;
		}
    }

    public static class FSCheckboxStyle extends SingleIdent {
		@Override
		protected BitSet getAllowed() {
			return CHECKBOX_STYLES;
		}
    }
    
    public static class FSPageHeight extends LengthLikeWithAuto {
        @Override
        protected boolean isNegativeValuesAllowed() {
            return false;
        }
    }

    public static class FSPageWidth extends LengthLikeWithAuto {
        @Override
        protected boolean isNegativeValuesAllowed() {
            return false;
        }
    }

    public static class FSPageSequence extends SingleIdent {
        // start | auto
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.START, IdentValue.AUTO });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class FSPageOrientation extends SingleIdent {
        @Override
        protected BitSet getAllowed() {
            return PAGE_ORIENTATIONS;
        }
    }

    public static class FSPDFFontEmbed extends SingleIdent {
        // auto | embed
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.AUTO, IdentValue.EMBED });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class FSPDFFontEncoding extends AbstractPropertyBuilder {
        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            CSSPrimitiveValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkIdentOrString(cssName, value);

                if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
                    // Convert to string
                    return Collections.singletonList(
                            new PropertyDeclaration(
                                    cssName,
                                    new PropertyValue(
                                            CSSPrimitiveValue.CSS_STRING,
                                            value.getStringValue(),
                                            value.getCssText()),
                                    important,
                                    origin));
                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));
        }
    }

    public static class FSTableCellColspan extends ColOrRowSpan {
    }

    public static class FSTableCellRowspan extends ColOrRowSpan {
    }

    public static class FSTablePaginate extends SingleIdent {
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.PAGINATE, IdentValue.AUTO });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
     }

    public static class FSTextDecorationExtent extends SingleIdent {
       private static final BitSet ALLOWED = setFor(
               new IdentValue[] { IdentValue.LINE, IdentValue.BLOCK });

       @Override
    protected BitSet getAllowed() {
           return ALLOWED;
       }
    }

    public static class FSFitImagesToWidth extends LengthLikeWithAuto {
        @Override
        protected boolean isNegativeValuesAllowed() {
            return false;
        }
     }

    public static class Height extends LengthLikeWithAuto {
        @Override
        protected boolean isNegativeValuesAllowed() {
            return false;
        }
    }

    public static class FSDynamicAutoWidth extends SingleIdent {
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.DYNAMIC, IdentValue.STATIC });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class FSKeepWithInline extends SingleIdent {
        // auto | keep
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.AUTO, IdentValue.KEEP });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class FSNamedDestination extends SingleIdent {
        // none | create
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.NONE, IdentValue.CREATE });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class Left extends LengthLikeWithAuto {
    }

    public static class LetterSpacing extends LengthWithNormal {
    }

    public static class LineHeight extends AbstractPropertyBuilder {
        // normal | <number> | <length> | <percentage> | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.NORMAL });

        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            PropertyValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkIdentLengthNumberOrPercentType(cssName, value);

                if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
                    IdentValue ident = checkIdent(cssName, value);
                    checkValidity(cssName, ALLOWED, ident);
                } else if (value.getFloatValue() < 0.0) {
                    throw new CSSParseException("line-height may not be negative", -1);
                }
            }
            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));
        }
    }

    public static class ListStyleImage extends GenericURIWithNone {
    }

    public static class ListStylePosition extends SingleIdent {
        @Override
        protected BitSet getAllowed() {
            return LIST_STYLE_POSITIONS;
        }
    }

    public static class ListStyleType extends LSTSingleIndent {
        @Override
        protected BitSet getAllowed() {
            return LIST_STYLE_TYPES;
        }
    }

    public static class MarginTop extends LengthLikeWithAuto {
    }

    public static class MarginRight extends LengthLikeWithAuto {
    }

    public static class MarginBottom extends LengthLikeWithAuto {
    }

    public static class MarginLeft extends LengthLikeWithAuto {
    }

    public static class MaxHeight extends LengthLikeWithNone {
        @Override
        protected boolean isNegativeValuesAllowed() {
            return false;
        }
    }

    public static class MaxWidth extends LengthLikeWithNone {
        @Override
        protected boolean isNegativeValuesAllowed() {
            return false;
        }
    }

    public static class MinHeight extends MinSize {
    }

    /**
     * auto | length | percentage, where auto is 0 except for flex items.
     */
    private static abstract class MinSize extends LengthLikeWithIdent {
        private static final BitSet ALLOWED = setFor(new IdentValue[] { IdentValue.AUTO });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }

        @Override
        protected boolean isNegativeValuesAllowed() {
            return false;
        }
    }

    public static class MinWidth extends MinSize {
    }

    public static class FSPageBreakMinHeight extends NonNegativeLengthLike {
    }
    
    public static class FSMaxJustificationInterWord extends NonNegativeLengthLike {
    }

    public static class FSMaxJustificationInterChar extends NonNegativeLengthLike {
    }

    public static class Orphans extends PlainInteger {
        @Override
        protected boolean isNegativeValuesAllowed() {
            return false;
        }
    }

    public static class Overflow extends SingleIdent {
        // visible | hidden | scroll | auto | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] {
                        IdentValue.VISIBLE, IdentValue.HIDDEN,
                        /* IdentValue.SCROLL, IdentValue.AUTO, */ });

        // We only support visible or hidden for now

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class Hyphens extends SingleIdent {
        // auto | none | manual
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.AUTO, IdentValue.NONE, IdentValue.MANUAL });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class PaddingTop extends NonNegativeLengthLike {
    }

    public static class PaddingRight extends NonNegativeLengthLike {
    }

    public static class PaddingBottom extends NonNegativeLengthLike {
    }

    public static class PaddingLeft extends NonNegativeLengthLike {
    }

    // auto | avoid | always | page | left | right | avoid-page | column | avoid-column
    private static final BitSet BREAK_BETWEEN = setFor(
            new IdentValue[] {
                    IdentValue.AUTO, IdentValue.AVOID, IdentValue.ALWAYS,
                    IdentValue.PAGE, IdentValue.LEFT, IdentValue.RIGHT,
                    IdentValue.AVOID_PAGE, IdentValue.COLUMN, IdentValue.AVOID_COLUMN });

    public static class BreakBefore extends SingleIdent {
        @Override
        protected BitSet getAllowed() {
            return BREAK_BETWEEN;
        }
    }

    public static class BreakAfter extends SingleIdent {
        @Override
        protected BitSet getAllowed() {
            return BREAK_BETWEEN;
        }
    }

    public static class BreakInside extends SingleIdent {
        // auto | avoid | avoid-page | avoid-column
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] {
                        IdentValue.AUTO, IdentValue.AVOID,
                        IdentValue.AVOID_PAGE, IdentValue.AVOID_COLUMN });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    /**
     * The CSS 2 page-break-* properties, legacy shorthands for the break-* longhand
     * they name (CSS Fragmentation Level 3, section 3.4): <code>always</code> sets
     * <code>page</code>, every other value carries over unchanged.
     */
    static abstract class LegacyPageBreak extends AbstractPropertyBuilder {
        protected abstract CSSName getLonghand();

        protected abstract BitSet getAllowed();

        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            PropertyValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkIdentType(cssName, value);
                IdentValue ident = checkIdent(cssName, value);

                checkValidity(cssName, getAllowed(), ident);

                if (ident == IdentValue.ALWAYS) {
                    value = new PropertyValue(IdentValue.PAGE);
                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(getLonghand(), value, important, origin));
        }
    }

    public static class PageBreakBefore extends LegacyPageBreak {
        // auto | always | avoid | left | right
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] {
                        IdentValue.AUTO, IdentValue.ALWAYS,
                        IdentValue.AVOID, IdentValue.LEFT,
                        IdentValue.RIGHT });

        @Override
        protected CSSName getLonghand() {
            return CSSName.BREAK_BEFORE;
        }

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class PageBreakAfter extends LegacyPageBreak {
        // auto | always | avoid | left | right
        private static final BitSet ALLOWED = PageBreakBefore.ALLOWED;

        @Override
        protected CSSName getLonghand() {
            return CSSName.BREAK_AFTER;
        }

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class PageBreakInside extends LegacyPageBreak {
        // auto | avoid
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.AUTO, IdentValue.AVOID });

        @Override
        protected CSSName getLonghand() {
            return CSSName.BREAK_INSIDE;
        }

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class Page extends AbstractPropertyBuilder {
        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            CSSPrimitiveValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkIdentType(cssName, value);

                if (! value.getStringValue().equals("auto")) {
                    // Treat as string since it won't be a proper IdentValue
                    value = new PropertyValue(
                            CSSPrimitiveValue.CSS_STRING, value.getStringValue(), value.getCssText());
                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));


        }
    }

    public static class Position extends AbstractPropertyBuilder {
        // static | relative | absolute | fixed | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] {
                        IdentValue.STATIC, IdentValue.RELATIVE,
                        IdentValue.ABSOLUTE, IdentValue.FIXED });

        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            PropertyValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
                    checkIdentType(cssName, value);
                    IdentValue ident = checkIdent(cssName, value);

                    checkValidity(cssName, getAllowed(), ident);
                } else if (value.getPropertyValueType() == PropertyValue.VALUE_TYPE_FUNCTION) {
                    FSFunction function = value.getFunction();
                    if (function.getName().equals("running")) {
                        List<PropertyValue> params = function.getParameters();
                        if (params.size() == 1) {
                            PropertyValue param = params.get(0);
                            if (param.getPrimitiveType() != CSSPrimitiveValue.CSS_IDENT) {
                                throw new CSSParseException("The running function takes an identifier as a parameter", -1);
                            }
                        } else {
                            throw new CSSParseException("The running function takes one parameter", -1);
                        }
                    } else {
                        throw new CSSParseException("Only the running function is supported here", -1);
                    }
                } else {
                    throw new CSSParseException("Value for " + cssName + " must be an identifier or function", -1);
                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));

        }

        private BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class Right extends LengthLikeWithAuto {
    }

    public static class Src extends GenericURIWithNone {
        @Override
        public List<PropertyDeclaration> buildDeclarations(CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            if (values.size() == 1) {
                return super.buildDeclarations(cssName, values, origin, important, inheritAllowed);    
            }
            
            for (int i = 0; i < values.size(); i++) {
                PropertyValue value = values.get(i);
                PropertyValue next = (i + 1 < values.size()) ? values.get(i + 1) : null;

                if (value.getPrimitiveType() != CSSPrimitiveValue.CSS_URI ||
                    next == null ||
                    next.getPropertyValueType() != PropertyValue.VALUE_TYPE_FUNCTION ||
                    !"format".equals(next.getFunction().getName()) ||
                    next.getFunction().getParameters().size() < 1 ||
                    !"truetype".equals(next.getFunction().getParameters().get(0).getStringValue())) {
                    continue;
                } else {
                    return super.buildDeclarations(cssName, Collections.singletonList(value), origin, important, inheritAllowed); 
                }
            }
            
            throw new CSSParseException("Could not find font src with format(truetype) in list (" + values.toString() + ") of fonts", -1);
        }
    }

    public static class TabSize extends PlainInteger {
        @Override
        protected boolean isNegativeValuesAllowed() {
            return false;
        }
    }

    public static class Top extends LengthLikeWithAuto {
    }

    public static class TableLayout extends SingleIdent {
        // auto | fixed | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] {
                        IdentValue.AUTO, IdentValue.FIXED });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class TextAlign extends SingleIdent {
        // left | right | center | justify | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] {
                        IdentValue.LEFT, IdentValue.RIGHT,
                        IdentValue.CENTER, IdentValue.JUSTIFY, IdentValue.START });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class TextDecoration extends AbstractPropertyBuilder {
        // none | [ underline || overline || line-through || blink ] | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] {
                        /* IdentValue.NONE, */ IdentValue.UNDERLINE,
                        IdentValue.OVERLINE, IdentValue.LINE_THROUGH,
                        /* IdentValue.BLINK */ });

        private BitSet getAllowed() {
            return ALLOWED;
        }

        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            if (values.size() == 1) {
                PropertyValue value = values.get(0);

                if (value.getCssValueType() == CSSValue.CSS_INHERIT) {
                    // Every longhand the shorthand stands for inherits, the color
                    // included.
                    List<PropertyDeclaration> inherited = new ArrayList<>(2);
                    inherited.add(new PropertyDeclaration(cssName, value, important, origin));
                    inherited.add(new PropertyDeclaration(
                            CSSName.TEXT_DECORATION_COLOR, value, important, origin));
                    inherited.add(new PropertyDeclaration(
                            CSSName.TEXT_DECORATION_STYLE, value, important, origin));
                    inherited.add(new PropertyDeclaration(
                            CSSName.TEXT_DECORATION_THICKNESS, value, important, origin));
                    return inherited;
                }

                // A lone color (eg. text-decoration: red;) is a valid, if
                // pointless, declaration: it asks for no line at all. Leave it
                // to the loop below, which turns it into an empty line list
                // plus a decoration color.
                if (asColorOrNull(value) == null) {
                    checkIdentType(CSSName.TEXT_DECORATION, value);
                    IdentValue ident = checkIdent(cssName, value);

                    if (ident == IdentValue.NONE) {
                        return Collections.singletonList(
                                new PropertyDeclaration(cssName, value, important, origin));
                    }
                }
            }

            List<PropertyValue> lines = new ArrayList<>(values.size());
            PropertyValue color = null;
            PropertyValue lineStyle = null;
            PropertyValue thickness = null;

            for (Iterator<PropertyValue> i = values.iterator(); i.hasNext(); ) {
                PropertyValue value = i.next();
                checkInheritAllowed(value, false);

                // text-decoration is a shorthand that also allows a color
                // component (eg. text-decoration: underline red;). Such a value
                // is not one of the line-type idents, it sets the longhand
                // text-decoration-color instead.
                PropertyValue valueColor = asColorOrNull(value);
                if (valueColor != null) {
                    if (color == null) {
                        color = valueColor;
                    }
                    // A second color makes the declaration invalid per the spec.
                    // We are lenient and keep the first, so that at least the
                    // lines asked for are still drawn.
                    continue;
                }

                if (value.getPrimitiveType() != CSSPrimitiveValue.CSS_IDENT &&
                    (isLength(value) || value.getPrimitiveType() == CSSPrimitiveValue.CSS_PERCENTAGE)) {
                    // text-decoration-thickness
                    thickness = value;
                    continue;
                }

                checkIdentType(cssName, value);
                IdentValue ident = checkIdent(cssName, value);
                if (ident == IdentValue.NONE) {
                    throw new CSSParseException("Value none may not be used in this position", -1);
                }
                if (TextDecorationStyle.ALLOWED.get(ident.FS_ID)) {
                    lineStyle = value;
                    continue;
                }
                if (ident == IdentValue.FROM_FONT) {
                    thickness = value;
                    continue;
                }
                checkValidity(cssName, getAllowed(), ident);
                lines.add(value);
            }

            // As a shorthand, text-decoration also resets the color longhand
            // when no color of its own was given.
            PropertyValue colorValue = color != null
                    ? color
                    : new PropertyValue(IdentValue.CURRENT_COLOR);

            List<PropertyDeclaration> result = new ArrayList<>(4);
            result.add(new PropertyDeclaration(cssName, new PropertyValue(lines), important, origin));
            result.add(new PropertyDeclaration(
                    CSSName.TEXT_DECORATION_COLOR, colorValue, important, origin));
            // ... and the style and thickness longhands.
            result.add(new PropertyDeclaration(CSSName.TEXT_DECORATION_STYLE,
                    lineStyle != null ? lineStyle : new PropertyValue(IdentValue.SOLID), important, origin));
            result.add(new PropertyDeclaration(CSSName.TEXT_DECORATION_THICKNESS,
                    thickness != null ? thickness : new PropertyValue(IdentValue.AUTO), important, origin));

            return result;
        }

        /**
         * Returns the value to give the text-decoration-color longhand if this
         * value is a color - specified directly (eg. #ff0000, rgb(...)), as a
         * named color (eg. red), or as one of the color keywords - or null if
         * it isn't a color at all.
         */
        private PropertyValue asColorOrNull(PropertyValue value) {
            if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_RGBCOLOR) {
                return value;
            }

            if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
                IdentValue ident = IdentValue.valueOf(value.getStringValue());
                if (ident == IdentValue.CURRENT_COLOR || ident == IdentValue.TRANSPARENT) {
                    return new PropertyValue(ident);
                }

                FSRGBColor named = Conversions.getColor(value.getStringValue());
                if (named != null) {
                    return new PropertyValue(named);
                }
            }

            return null;
        }
    }

    /**
     * The color of the line(s) asked for by text-decoration, either set
     * directly with the text-decoration-color longhand or as part of the
     * text-decoration shorthand.
     *
     * <p>Its initial value, <code>currentcolor</code>, means the element's own
     * text color, resolved when the decoration is painted.</p>
     */
    public static class TextDecorationColor extends GenericColor {
    }

    public static class TextIndent extends LengthLike {
    }

    public static class TextUnderlinePosition extends SingleIdent {
        // auto | under
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.AUTO, IdentValue.UNDER });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class TextDecorationStyle extends SingleIdent {
        // solid | double | dotted | dashed | wavy
        static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.SOLID, IdentValue.DOUBLE, IdentValue.DOTTED,
                                   IdentValue.DASHED, IdentValue.WAVY });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class TextDecorationThickness extends LengthLikeWithIdent {
        // auto | from-font | <length> | <percentage>
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.AUTO, IdentValue.FROM_FONT });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }

        @Override
        protected boolean isNegativeValuesAllowed() {
            return false;
        }
    }

    public static class TextOverflow extends SingleIdent {
        // clip | ellipsis
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.CLIP, IdentValue.ELLIPSIS });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class TextUnderlineOffset extends LengthLikeWithAuto {
        // auto | <length> | <percentage>
    }

    public static class TextTransform extends SingleIdent {
       // capitalize | uppercase | lowercase | none | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] {
                        IdentValue.CAPITALIZE, IdentValue.UPPERCASE,
                        IdentValue.LOWERCASE, IdentValue.NONE });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class VerticalAlign extends LengthLikeWithIdent {
        // baseline | sub | super | top | text-top | middle
        // | bottom | text-bottom | <percentage> | <length> | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] {
                        IdentValue.BASELINE, IdentValue.SUB,
                        IdentValue.SUPER, IdentValue.TOP,
                        IdentValue.TEXT_TOP, IdentValue.MIDDLE,
                        IdentValue.BOTTOM, IdentValue.TEXT_BOTTOM });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class Visibility extends SingleIdent {
        // visible | hidden | collapse | inherit | -fs-table-paginate-repeated-visible
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] {
                        IdentValue.VISIBLE, IdentValue.HIDDEN, IdentValue.COLLAPSE,
                        IdentValue.FS_TABLE_PAGINATE_REPEATED_VISIBLE });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class WhiteSpace extends SingleIdent {
        // normal | pre | nowrap | pre-wrap | break-spaces | pre-line | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] {
                        IdentValue.NORMAL, IdentValue.PRE, IdentValue.NOWRAP,
                        IdentValue.PRE_WRAP, IdentValue.BREAK_SPACES, IdentValue.PRE_LINE});

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class WordWrap extends SingleIdent {
        // normal | break-word | anywhere
        // The last two only differ in the min-content width; ours is always that of anywhere.
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] {
                        IdentValue.NORMAL, IdentValue.BREAK_WORD, IdentValue.ANYWHERE});

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class WordBreak extends SingleIdent {
        // normal | break-all | break-word
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] {
                        IdentValue.NORMAL, IdentValue.BREAK_ALL, IdentValue.BREAK_WORD});

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }


    public static class Widows extends PlainInteger {
        @Override
        protected boolean isNegativeValuesAllowed() {
            return false;
        }
    }

    public static class Width extends LengthLikeWithIdent {
        // auto | fit-content | min-content | max-content | <length> | <percentage>
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.AUTO, IdentValue.FIT_CONTENT,
                                   IdentValue.MIN_CONTENT, IdentValue.MAX_CONTENT });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }

        @Override
        protected boolean isNegativeValuesAllowed() {
            return false;
        }
    }

    public static class WordSpacing extends LengthWithNormal {
    }

    /**
     * <code>opacity</code>: a number or a percentage, clamped to 0 to 1 (CSS Color 4,
     * 3.2). A percentage is stored as the number it stands for.
     */
    public static class Opacity extends AbstractPropertyBuilder {
        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            PropertyValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                short type = value.getPrimitiveType();
                float number;
                if (type == CSSPrimitiveValue.CSS_NUMBER) {
                    number = value.getFloatValue();
                } else if (type == CSSPrimitiveValue.CSS_PERCENTAGE) {
                    number = value.getFloatValue() / 100f;
                } else {
                    throw new CSSParseException("Value for " + cssName + " must be a number or a percentage", -1);
                }
                float clamped = Math.max(0f, Math.min(1f, number));
                value = new PropertyValue(CSSPrimitiveValue.CSS_NUMBER, clamped, String.valueOf(clamped));
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));
        }
    }

    public static class ZIndex extends AbstractPropertyBuilder {
        // auto | <integer> | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.AUTO });

        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            CSSPrimitiveValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkIdentOrIntegerType(cssName, value);

                if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
                    IdentValue ident = checkIdent(cssName, value);
                    checkValidity(cssName, ALLOWED, ident);
                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));
        }
    }
    
    public static class ColumnCount extends AbstractPropertyBuilder {
        // auto | <integer> | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.AUTO });

        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            CSSPrimitiveValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT) {
                checkIdentOrIntegerType(cssName, value);

                if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
                    IdentValue ident = checkIdent(cssName, value);
                    checkValidity(cssName, ALLOWED, ident);
                } else if (value.getFloatValue(CSSPrimitiveValue.CSS_NUMBER) < 1) {
                	throw new CSSParseException("column-count must be one or greater", -1);
                }
            }

            return Collections.singletonList(
                    new PropertyDeclaration(cssName, value, important, origin));
        }
    }
    
    public static class ColumnGap extends LengthLikeWithIdent {
    	// length || normal
    	private static final BitSet ALLOWED = setFor(
    			new IdentValue[] { IdentValue.NORMAL });

    	@Override
		protected BitSet getAllowed() {
			return ALLOWED;
		}

        @Override
        protected boolean isNegativeValuesAllowed() {
            return false;
        }
    }
    

    static List<PropertyDeclaration> createTwoValueResponse(CSSName cssName, PropertyValue value1, PropertyValue value2,
            int origin, boolean important) {
        List<PropertyValue> values = new ArrayList<>(2);
        values.add(value1);
        values.add(value2);

        PropertyDeclaration result = new PropertyDeclaration(
                cssName,
                new PropertyValue(values), important, origin);

        return Collections.singletonList(result);
    }


    public static class TransformPropertyBuilder extends AbstractPropertyBuilder {
        private static final BitSet ALLOWED = setFor(new IdentValue[] { IdentValue.NONE });

        @Override
        public List<PropertyDeclaration> buildDeclarations(CSSName cssName, List<PropertyValue> values, int origin, boolean important,
                                      boolean inheritAllowed) {
            checkValueCount(cssName, 1, Integer.MAX_VALUE, values.size());
            checkInheritAllowed(values.get(0), inheritAllowed);
            
            if (values.get(0).getCssValueType() == CSSValue.CSS_INHERIT) {
            	return Collections.singletonList(new PropertyDeclaration(cssName, values.get(0), important, origin));
            }
            
            if(values.size() == 1) {
                CSSPrimitiveValue value = values.get(0);
                if(value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
                    IdentValue ident = checkIdent(cssName, value);
                    checkValidity(cssName, ALLOWED, ident);
                    return Collections.singletonList(new PropertyDeclaration(CSSName.TRANSFORM, value,
                            important, origin));
                }
            }
            
            for (Object v : values) {
            	PropertyValue value = (PropertyValue) v;
            	
            	if (value.getPropertyValueType() != PropertyValue.VALUE_TYPE_FUNCTION) {
            		throw new CSSParseException("One or more functions must be provided for transform property", -1);
            	}
            	
            	String fName = value.getFunction().getName();
            	
            	int expected = 0;
            	if (fName.equalsIgnoreCase("matrix")) {
            		expected = 6;
            		for (Object p : value.getFunction().getParameters()) {
            			checkNumberType(cssName, (CSSPrimitiveValue) p);
            		}
            	} else if (fName.equalsIgnoreCase("translate")) {
            		// translate(x) or translate(x, y)
            		expected = value.getFunction().getParameters().size() == 1 ? 1 : 2;
            		for (Object p : value.getFunction().getParameters()) {
            			checkLengthOrPercentType(cssName, (CSSPrimitiveValue) p);
            		}
            	} else if (fName.equalsIgnoreCase("translateX")) {
            		expected = 1;
            		for (Object p : value.getFunction().getParameters()) {
            			checkLengthOrPercentType(cssName, (CSSPrimitiveValue) p);
            		}
            	} else if (fName.equalsIgnoreCase("translateY")) {
            		expected = 1;
            		for (Object p : value.getFunction().getParameters()) {
            			checkLengthOrPercentType(cssName, (CSSPrimitiveValue) p);
            		}
            	} else if (fName.equalsIgnoreCase("scale")) {
            		expected = 2;
            		for (Object p : value.getFunction().getParameters()) {
            			checkNumberType(cssName, (CSSPrimitiveValue) p);
            		}
                    if (value.getFunction().getParameters().size() == 1)
                        expected = 1;
            	} else if (fName.equalsIgnoreCase("scaleX")) {
            		expected = 1;
            		for (Object p : value.getFunction().getParameters()) {
            			checkNumberType(cssName, (CSSPrimitiveValue) p);
            		}
            	} else if (fName.equalsIgnoreCase("scaleY")) {
            		expected = 1;
            		for (Object p : value.getFunction().getParameters()) {
            			checkNumberType(cssName, (CSSPrimitiveValue) p);
            		}
                } else if (fName.equalsIgnoreCase("skew")) {
                    expected = 2;
                    for (Object p : value.getFunction().getParameters()) {
                        checkAngleType(cssName, (CSSPrimitiveValue) p);
                    }
                    if (value.getFunction().getParameters().size() == 1)
                        expected = 1;
                } else if (fName.equalsIgnoreCase("skewX")) {
                    expected = 1;
                    for (Object p : value.getFunction().getParameters()) {
                        checkAngleType(cssName, (CSSPrimitiveValue) p);
                    }
                } else if (fName.equalsIgnoreCase("skewY")) {
                    expected = 1;
                    for (Object p : value.getFunction().getParameters()) {
                        checkAngleType(cssName, (CSSPrimitiveValue) p);
                    }
            	} else if (fName.equalsIgnoreCase("rotate")) {
            		expected = 1;
            		for (Object p : value.getFunction().getParameters()) {
            			checkAngleType(cssName, (CSSPrimitiveValue) p);
            		}
            	} else {
            		throw new CSSParseException("Unsupported function provided in transform property: " + fName, -1);
            	}
            
            	checkValueCount(cssName, expected, value.getFunction().getParameters().size());
            }
            
            return Collections.singletonList(new PropertyDeclaration(CSSName.TRANSFORM, new PropertyValue(values),
                    important, origin));
        }
    }
    
    // 0 | left | right | center | length | percentage
    public static class TransformOriginX extends AbstractPropertyBuilder {
    	private static final BitSet ALLOWED = setFor(new IdentValue[] { IdentValue.LEFT, IdentValue.CENTER, IdentValue.RIGHT });
    	
    	@Override
    	public List<PropertyDeclaration> buildDeclarations(CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
    		checkValueCount(cssName, 1, values.size());
    		CSSPrimitiveValue value = values.get(0);
    		checkInheritAllowed(value, inheritAllowed);
    		
    		if (value.getCssValueType() == CSSValue.CSS_INHERIT) {
    			return Collections.singletonList(new PropertyDeclaration(cssName, value, important, origin));
    		}
    		
    		if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
    			IdentValue ident = checkIdent(cssName, value);
    			checkValidity(cssName, ALLOWED, ident);
    			if (ident == IdentValue.LEFT) {
    				return Collections.singletonList(new PropertyDeclaration(cssName, new PropertyValue(CSSPrimitiveValue.CSS_PERCENTAGE, 0f, "0%"), important, origin));
    			} else if (ident == IdentValue.CENTER) {
    				return Collections.singletonList(new PropertyDeclaration(cssName, new PropertyValue(CSSPrimitiveValue.CSS_PERCENTAGE, 50f, "50%"), important, origin));
    			} else { // if (ident == IdentValue.RIGHT)
    			    return Collections.singletonList(new PropertyDeclaration(cssName, new PropertyValue(CSSPrimitiveValue.CSS_PERCENTAGE, 100f, "100%"), important, origin));	
    			}
    		} else {
    			checkLengthOrPercentType(cssName, value);
    			return Collections.singletonList(new PropertyDeclaration(cssName, value, important, origin)); 
    		}
    	}
    }
    
    // 0 | top | bottom | center | length | percentage
    public static class TransformOriginY extends AbstractPropertyBuilder {
    	private static final BitSet ALLOWED = setFor(new IdentValue[] { IdentValue.TOP, IdentValue.CENTER, IdentValue.BOTTOM });
    	
    	@Override
    	public List<PropertyDeclaration> buildDeclarations(CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
    		checkValueCount(cssName, 1, values.size());
    		CSSPrimitiveValue value = values.get(0);
    		checkInheritAllowed(value, inheritAllowed);
    		
    		if (value.getCssValueType() == CSSValue.CSS_INHERIT) {
    			return Collections.singletonList(new PropertyDeclaration(cssName, value, important, origin));
    		}
    		
    		if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
    			IdentValue ident = checkIdent(cssName, value);
    			checkValidity(cssName, ALLOWED, ident);
    			if (ident == IdentValue.TOP) {
    				return Collections.singletonList(new PropertyDeclaration(cssName, new PropertyValue(CSSPrimitiveValue.CSS_PERCENTAGE, 0f, "0%"), important, origin));
    			} else if (ident == IdentValue.CENTER) {
    				return Collections.singletonList(new PropertyDeclaration(cssName, new PropertyValue(CSSPrimitiveValue.CSS_PERCENTAGE, 50f, "50%"), important, origin));
    			} else { // if (ident == IdentValue.BOTTOM)
    			    return Collections.singletonList(new PropertyDeclaration(cssName, new PropertyValue(CSSPrimitiveValue.CSS_PERCENTAGE, 100f, "100%"), important, origin));	
    			}
    		} else {
    			checkLengthOrPercentType(cssName, value);
    			return Collections.singletonList(new PropertyDeclaration(cssName, value, important, origin)); 
    		}
    	}
    }

    public static class TransformOriginPropertyBuilder extends AbstractPropertyBuilder {
        @Override
        public List<PropertyDeclaration> buildDeclarations(CSSName cssName, List<PropertyValue> values, int origin, boolean important,
                                      boolean inheritAllowed) {
            checkValueCount(cssName, 2, 3, values.size());
            PropertyValue x = values.get(0);
            PropertyValue y = values.get(1);

            return Arrays.asList(
               new TransformOriginX().buildDeclarations(CSSName.FS_TRANSFORM_ORIGIN_X, Collections.singletonList(x), origin, important).get(0),
               new TransformOriginY().buildDeclarations(CSSName.FS_TRANSFORM_ORIGIN_Y, Collections.singletonList(y), origin, important).get(0)
            );
        }
    }

    public static class ImageRenderingBuilder extends SingleIdent {
        // left | right | center | justify | inherit
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] {
                        IdentValue.AUTO, IdentValue.PIXELATED,
                        IdentValue.CRISP_EDGES });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }
    
    public static class ImageOrientationBuilder extends SingleIdent {
        // from-image | none
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.FROM_IMAGE, IdentValue.NONE });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    /**
     * aspect-ratio: auto | ratio | auto ratio, where ratio is a number or two numbers
     * separated by a slash. Built as the ident auto, or as the number width / height,
     * negative for "auto ratio" (the natural ratio of an image wins over it).
     */
    public static class AspectRatioBuilder extends AbstractPropertyBuilder {
        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, 4, values.size());

            boolean auto = false;
            List<PropertyValue> numbers = new ArrayList<>(2);
            for (PropertyValue value : values) {
                if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT) {
                    checkInheritAllowed(value, inheritAllowed);
                    if (value.getCssValueType() == CSSValue.CSS_INHERIT) {
                        return Collections.singletonList(new PropertyDeclaration(cssName, value, important, origin));
                    }
                    if (auto || checkIdent(cssName, value) != IdentValue.AUTO) {
                        throw new CSSParseException("Invalid aspect-ratio", -1);
                    }
                    auto = true;
                } else if (value.getPrimitiveType() == CSSPrimitiveValue.CSS_NUMBER && value.getFloatValue() >= 0) {
                    numbers.add(value);
                } else {
                    throw new CSSParseException("Value for aspect-ratio must be auto or a ratio", -1);
                }
            }

            if (numbers.size() > 2 || (numbers.size() == 2 && numbers.get(1).getOperator() != Token.TK_VIRGULE)) {
                throw new CSSParseException("Invalid ratio for aspect-ratio", -1);
            }

            float ratio = 0;
            if (numbers.size() == 1) {
                ratio = numbers.get(0).getFloatValue();
            } else if (numbers.size() == 2 && numbers.get(1).getFloatValue() > 0) {
                ratio = numbers.get(0).getFloatValue() / numbers.get(1).getFloatValue();
            }

            if (ratio <= 0 || java.lang.Float.isInfinite(ratio)) {
                // auto, or a degenerate ratio, which behaves as auto.
                return Collections.singletonList(
                        new PropertyDeclaration(cssName, new PropertyValue(IdentValue.AUTO), important, origin));
            }

            float stored = auto ? -ratio : ratio;
            return Collections.singletonList(new PropertyDeclaration(cssName,
                    new PropertyValue(CSSPrimitiveValue.CSS_NUMBER, stored, java.lang.Float.toString(stored)), important, origin));
        }
    }

    /**
     * The individual transform properties translate, rotate and scale (CSS Transforms 2),
     * built as the transform function they stand for, in a list like transform.
     */
    public static class IndividualTransformBuilder extends AbstractPropertyBuilder {
        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, 4, values.size());
            PropertyValue first = values.get(0);
            checkInheritAllowed(first, inheritAllowed);

            if (values.size() == 1 && first.getCssValueType() == CSSValue.CSS_INHERIT) {
                return Collections.singletonList(new PropertyDeclaration(cssName, first, important, origin));
            }
            if (values.size() == 1 && first.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT &&
                checkIdent(cssName, first) == IdentValue.NONE) {
                return Collections.singletonList(new PropertyDeclaration(cssName, first, important, origin));
            }

            List<PropertyValue> params = new ArrayList<>();
            String function;
            if (cssName == CSSName.TRANSLATE) {
                // x [y [z]]; z is ignored, as there are no 3D transforms.
                checkValueCount(cssName, 1, 3, values.size());
                for (int i = 0; i < Math.min(2, values.size()); i++) {
                    checkLengthOrPercentType(cssName, values.get(i));
                    params.add(values.get(i));
                }
                function = "translate";
            } else if (cssName == CSSName.SCALE) {
                // x [y [z]], numbers or percentages.
                checkValueCount(cssName, 1, 3, values.size());
                for (int i = 0; i < Math.min(2, values.size()); i++) {
                    PropertyValue v = values.get(i);
                    if (v.getPrimitiveType() == CSSPrimitiveValue.CSS_PERCENTAGE) {
                        params.add(new PropertyValue(CSSPrimitiveValue.CSS_NUMBER, v.getFloatValue() / 100f,
                                java.lang.Float.toString(v.getFloatValue() / 100f)));
                    } else {
                        checkNumberType(cssName, v);
                        params.add(v);
                    }
                }
                function = "scale";
            } else {
                // angle, or z angle: only turning in the plane of the page.
                PropertyValue angle = values.get(values.size() - 1);
                if (values.size() == 2) {
                    if (first.getPrimitiveType() != CSSPrimitiveValue.CSS_IDENT ||
                        !"z".equalsIgnoreCase(first.getStringValue())) {
                        throw new CSSParseException("Only rotate: z <angle> is supported for " + cssName, -1);
                    }
                } else if (values.size() != 1) {
                    throw new CSSParseException("Only rotation around the z axis is supported for " + cssName, -1);
                }
                checkAngleType(cssName, angle);
                params.add(angle);
                function = "rotate";
            }

            PropertyValue fn = new PropertyValue(new FSFunction(function, params));
            return Collections.singletonList(new PropertyDeclaration(cssName,
                    new PropertyValue(Collections.singletonList(fn)), important, origin));
        }
    }

    public static class ObjectFitBuilder extends SingleIdent {
        // fill | contain | cover | none | scale-down
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] { IdentValue.FILL, IdentValue.CONTAIN, IdentValue.COVER,
                                   IdentValue.NONE, IdentValue.SCALE_DOWN });

        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }

    public static class BoxSizing extends SingleIdent {
        // border-box | content-box
        private static final BitSet ALLOWED = setFor(
                new IdentValue[] {
                        IdentValue.BORDER_BOX, IdentValue.CONTENT_BOX });
         @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }
    
    public static class FSMaxOverflowPages extends PlainInteger {
        @Override
        protected boolean isNegativeValuesAllowed() {
            return false;
        }
    }
    
    public static class FSOverflowPagesDirection extends SingleIdent {
        private static final BitSet ALLOWED = setFor(new IdentValue[] { IdentValue.LTR, IdentValue.RTL });
        
        @Override
        protected BitSet getAllowed() {
            return ALLOWED;
        }
    }
    
}
