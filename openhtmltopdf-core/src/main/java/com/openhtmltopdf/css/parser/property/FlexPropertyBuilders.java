package com.openhtmltopdf.css.parser.property;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;

import com.openhtmltopdf.css.constants.CSSName;
import com.openhtmltopdf.css.constants.IdentValue;
import com.openhtmltopdf.css.parser.CSSParseException;
import com.openhtmltopdf.css.parser.CSSPrimitiveValue;
import com.openhtmltopdf.css.parser.CSSValue;
import com.openhtmltopdf.css.parser.PropertyValue;
import com.openhtmltopdf.css.sheet.PropertyDeclaration;

/**
 * The properties of CSS Flexible Box Layout and the box alignment properties it uses.
 */
public class FlexPropertyBuilders {
    private FlexPropertyBuilders() {
    }

    private static PropertyDeclaration build(
            CSSName name, PropertyBuilder builder, PropertyValue value, int origin, boolean important) {
        return builder.buildDeclarations(
                name, Collections.singletonList(value), origin, important, true).get(0);
    }

    private static PropertyValue number(float number) {
        return new PropertyValue(CSSPrimitiveValue.CSS_NUMBER, number, String.valueOf(number));
    }

    private static abstract class Keyword extends PrimitivePropertyBuilders.SingleIdent {
        private final BitSet _allowed;

        Keyword(IdentValue... allowed) {
            _allowed = PrimitivePropertyBuilders.setFor(allowed);
        }

        @Override
        protected BitSet getAllowed() {
            return _allowed;
        }
    }

    public static class FlexDirection extends Keyword {
        public FlexDirection() {
            super(IdentValue.ROW, IdentValue.ROW_REVERSE, IdentValue.COLUMN, IdentValue.COLUMN_REVERSE);
        }
    }

    public static class FlexWrap extends Keyword {
        public FlexWrap() {
            super(IdentValue.NOWRAP, IdentValue.WRAP, IdentValue.WRAP_REVERSE);
        }
    }

    public static class JustifyContent extends Keyword {
        public JustifyContent() {
            super(IdentValue.NORMAL, IdentValue.STRETCH, IdentValue.FLEX_START, IdentValue.FLEX_END,
                  IdentValue.START, IdentValue.END, IdentValue.LEFT, IdentValue.RIGHT, IdentValue.CENTER,
                  IdentValue.SPACE_BETWEEN, IdentValue.SPACE_AROUND, IdentValue.SPACE_EVENLY);
        }
    }

    public static class AlignItems extends Keyword {
        public AlignItems() {
            super(IdentValue.NORMAL, IdentValue.STRETCH, IdentValue.FLEX_START, IdentValue.FLEX_END,
                  IdentValue.START, IdentValue.END, IdentValue.SELF_START, IdentValue.SELF_END,
                  IdentValue.CENTER, IdentValue.BASELINE);
        }
    }

    public static class AlignSelf extends Keyword {
        public AlignSelf() {
            super(IdentValue.AUTO, IdentValue.NORMAL, IdentValue.STRETCH,
                  IdentValue.FLEX_START, IdentValue.FLEX_END,
                  IdentValue.START, IdentValue.END, IdentValue.SELF_START, IdentValue.SELF_END,
                  IdentValue.CENTER, IdentValue.BASELINE);
        }
    }

    public static class AlignContent extends Keyword {
        public AlignContent() {
            super(IdentValue.NORMAL, IdentValue.STRETCH, IdentValue.FLEX_START, IdentValue.FLEX_END,
                  IdentValue.START, IdentValue.END, IdentValue.CENTER,
                  IdentValue.SPACE_BETWEEN, IdentValue.SPACE_AROUND, IdentValue.SPACE_EVENLY);
        }
    }

    /**
     * flex-grow and flex-shrink: a number, not negative.
     */
    public static class FlexFactor extends AbstractPropertyBuilder {
        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, values.size());
            PropertyValue value = values.get(0);
            checkInheritAllowed(value, inheritAllowed);
            if (value.getCssValueType() != CSSValue.CSS_INHERIT &&
                (value.getPrimitiveType() != CSSPrimitiveValue.CSS_NUMBER || value.getFloatValue() < 0)) {
                throw new CSSParseException("Value for " + cssName + " must be a number and not negative", -1);
            }
            return Collections.singletonList(new PropertyDeclaration(cssName, value, important, origin));
        }
    }

    /**
     * One of a set of keywords, or a length or percentage that is not negative.
     */
    private static abstract class KeywordOrSize extends AbstractPropertyBuilder {
        private final BitSet _allowed;

        KeywordOrSize(IdentValue... allowed) {
            _allowed = PrimitivePropertyBuilders.setFor(allowed);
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
                    checkValidity(cssName, _allowed, checkIdent(cssName, value));
                } else if (value.getFloatValue() < 0) {
                    throw new CSSParseException(cssName + " may not be negative", -1);
                }
            }
            return Collections.singletonList(new PropertyDeclaration(cssName, value, important, origin));
        }
    }

    public static class FlexBasis extends KeywordOrSize {
        public FlexBasis() {
            super(IdentValue.AUTO, IdentValue.CONTENT,
                  IdentValue.MIN_CONTENT, IdentValue.MAX_CONTENT, IdentValue.FIT_CONTENT);
        }
    }

    public static class Gap extends KeywordOrSize {
        public Gap() {
            super(IdentValue.NORMAL);
        }
    }

    /**
     * none | [ flex-grow flex-shrink? || flex-basis ]
     */
    public static class Flex extends AbstractPropertyBuilder {
        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, 3, values.size());

            PropertyValue first = values.get(0);
            PropertyValue grow = null;
            PropertyValue shrink = null;
            PropertyValue basis = null;

            if (first.getCssValueType() == CSSValue.CSS_INHERIT) {
                checkValueCount(cssName, 1, values.size());
                checkInheritAllowed(first, inheritAllowed);
                grow = shrink = basis = first;
            } else if (values.size() == 1 && isKeyword(first, IdentValue.NONE)) {
                grow = shrink = number(0);
                basis = new PropertyValue(IdentValue.AUTO);
            } else {
                boolean factorsDone = false;
                for (PropertyValue value : values) {
                    // 0 without a unit is a factor, as long as one is missing.
                    boolean number = value.getPrimitiveType() == CSSPrimitiveValue.CSS_NUMBER;
                    if (number && grow == null) {
                        grow = value;
                    } else if (number && shrink == null && !factorsDone) {
                        shrink = value;
                    } else if (basis == null) {
                        basis = value;
                        factorsDone = grow != null;
                    } else {
                        throw new CSSParseException("Invalid value for " + cssName, -1);
                    }
                }
                grow = grow == null ? number(1) : grow;
                shrink = shrink == null ? number(1) : shrink;
                basis = basis == null ? new PropertyValue(CSSPrimitiveValue.CSS_PERCENTAGE, 0f, "0%") : basis;
            }

            return Arrays.asList(
                    build(CSSName.FLEX_GROW, new FlexFactor(), grow, origin, important),
                    build(CSSName.FLEX_SHRINK, new FlexFactor(), shrink, origin, important),
                    build(CSSName.FLEX_BASIS, new FlexBasis(), basis, origin, important));
        }

        private boolean isKeyword(PropertyValue value, IdentValue ident) {
            return value.getPrimitiveType() == CSSPrimitiveValue.CSS_IDENT &&
                   ident.toString().equalsIgnoreCase(value.getStringValue());
        }
    }

    /**
     * flex-direction || flex-wrap
     */
    public static class FlexFlow extends AbstractPropertyBuilder {
        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, 2, values.size());

            FlexDirection directionBuilder = new FlexDirection();
            FlexWrap wrapBuilder = new FlexWrap();
            PropertyValue direction = null;
            PropertyValue wrap = null;

            if (values.get(0).getCssValueType() == CSSValue.CSS_INHERIT) {
                checkValueCount(cssName, 1, values.size());
                checkInheritAllowed(values.get(0), inheritAllowed);
                direction = wrap = values.get(0);
            } else {
                for (PropertyValue value : values) {
                    checkIdentType(cssName, value);
                    IdentValue ident = checkIdent(cssName, value);
                    if (direction == null && directionBuilder.getAllowed().get(ident.FS_ID)) {
                        direction = value;
                    } else if (wrap == null && wrapBuilder.getAllowed().get(ident.FS_ID)) {
                        wrap = value;
                    } else {
                        throw new CSSParseException("Invalid value for " + cssName, -1);
                    }
                }
                direction = direction == null ? new PropertyValue(IdentValue.ROW) : direction;
                wrap = wrap == null ? new PropertyValue(IdentValue.NOWRAP) : wrap;
            }

            return Arrays.asList(
                    build(CSSName.FLEX_DIRECTION, directionBuilder, direction, origin, important),
                    build(CSSName.FLEX_WRAP, wrapBuilder, wrap, origin, important));
        }
    }

    /**
     * row-gap column-gap?
     */
    public static class GapShorthand extends AbstractPropertyBuilder {
        @Override
        public List<PropertyDeclaration> buildDeclarations(
                CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
            checkValueCount(cssName, 1, 2, values.size());
            for (PropertyValue value : values) {
                checkInheritAllowed(value, inheritAllowed && values.size() == 1);
            }
            return Arrays.asList(
                    build(CSSName.ROW_GAP, new Gap(), values.get(0), origin, important),
                    build(CSSName.COLUMN_GAP, new Gap(), values.get(values.size() - 1), origin, important));
        }
    }
}
