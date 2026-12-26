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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

import com.openhtmltopdf.css.constants.CSSName;
import com.openhtmltopdf.css.constants.IdentValue;
import com.openhtmltopdf.css.parser.CSSParseException;
import com.openhtmltopdf.css.parser.CSSPrimitiveValue;
import com.openhtmltopdf.css.parser.FSRGBColor;
import com.openhtmltopdf.css.parser.PropertyValue;
import com.openhtmltopdf.css.parser.Token;
import com.openhtmltopdf.css.sheet.PropertyDeclaration;
import com.openhtmltopdf.css.style.CalculatedStyle;
import com.openhtmltopdf.util.WebDoc;
import com.openhtmltopdf.util.WebDocLocations;

@WebDoc(WebDocLocations.CSS_BACKGROUND_PROPERTIES)
public class BackgroundPropertyBuilder extends AbstractPropertyBuilder {
    // <layer> [ , <layer> ]* | inherit, where <layer> is
    // <'background-image'> || <'background-position'> [ / <'background-size'> ]? ||
    // <'background-repeat'> || <'background-attachment'> || <'background-color'>
    // and only the last layer may have a color.
    private static final CSSName[] ALL = {
        CSSName.BACKGROUND_COLOR, CSSName.BACKGROUND_IMAGE, CSSName.BACKGROUND_REPEAT,
        CSSName.BACKGROUND_ATTACHMENT, CSSName.BACKGROUND_POSITION, CSSName.BACKGROUND_SIZE };

    /** The values of one layer, null where it does not set one. */
    private static class Layer {
        private PropertyValue image;
        private PropertyValue repeat;
        private PropertyValue attachment;
        private List<PropertyValue> position;
        private List<PropertyValue> size;
    }

    private static boolean isIn(BitSet idents, PropertyValue value) {
        if (value.getPrimitiveType() != CSSPrimitiveValue.CSS_IDENT) {
            return false;
        }
        IdentValue ident = IdentValue.valueOf(value.getStringValue());
        return ident != null && idents.get(ident.FS_ID);
    }

    private boolean isLengthOrPercentage(PropertyValue value) {
        return isLength(value) || value.getPrimitiveType() == CSSPrimitiveValue.CSS_PERCENTAGE;
    }

    private boolean isPosition(PropertyValue value) {
        return isLengthOrPercentage(value) || isIn(PrimitivePropertyBuilders.BACKGROUND_POSITIONS, value);
    }

    private boolean isSize(PropertyValue value) {
        return isLengthOrPercentage(value) || isIn(SIZES, value);
    }

    private static final BitSet SIZES = PrimitivePropertyBuilders.setFor(
            new IdentValue[] { IdentValue.AUTO, IdentValue.CONTAIN, IdentValue.COVER });

    private static boolean isGradient(PropertyValue value) {
        return value.getPropertyValueType() == PropertyValue.VALUE_TYPE_FUNCTION &&
               CalculatedStyle.isGradientFunction(value.getFunction().getName());
    }

    private static void checkNotSet(Object current, CSSName cssName) {
        if (current != null) {
            throw new CSSParseException("A " + cssName + " value cannot be set twice", -1);
        }
    }

    /**
     * Reads one or two values with the builder of <code>cssName</code>, which gives a pair.
     */
    private static List<PropertyValue> pair(CSSName cssName, List<PropertyValue> values, int origin, boolean important) {
        List<PropertyDeclaration> built = CSSName.getPropertyBuilder(cssName)
                .buildDeclarations(cssName, values, origin, important);
        return ((PropertyValue) built.get(0).getValue()).getValues();
    }

    @Override
    public List<PropertyDeclaration> buildDeclarations(
            CSSName cssName, List<PropertyValue> values, int origin, boolean important, boolean inheritAllowed) {
        List<PropertyDeclaration> result = checkInheritAll(ALL, values, origin, important, inheritAllowed);
        if (result != null) {
            return result;
        }

        PropertyValue color = null;
        List<Layer> layers = new ArrayList<>(1);
        Layer layer = new Layer();
        layers.add(layer);

        for (int i = 0; i < values.size(); i++) {
            PropertyValue value = values.get(i);
            checkInheritAllowed(value, false);

            if (i > 0 && value.getOperator() == Token.TK_COMMA) {
                if (color != null) {
                    throw new CSSParseException("Only the last background layer can have a color", -1);
                }
                layer = new Layer();
                layers.add(layer);
            } else if (value.getOperator() == Token.TK_VIRGULE) {
                // A size is read with the position before it.
                throw new CSSParseException("A background-size value must follow a background-position value", -1);
            }

            short type = value.getPrimitiveType();

            if (isPosition(value)) {
                checkNotSet(layer.position, CSSName.BACKGROUND_POSITION);
                int end = i + 1;
                if (end < values.size() && values.get(end).getOperator() == null && isPosition(values.get(end))) {
                    end++;
                }
                layer.position = pair(CSSName.BACKGROUND_POSITION, values.subList(i, end), origin, important);

                if (end < values.size() && values.get(end).getOperator() == Token.TK_VIRGULE) {
                    int sizeStart = end;
                    end++;
                    if (end < values.size() && values.get(end).getOperator() == null && isSize(values.get(end))) {
                        end++;
                    }
                    layer.size = pair(CSSName.BACKGROUND_SIZE, values.subList(sizeStart, end), origin, important);
                }
                i = end - 1;
            } else if (type == CSSPrimitiveValue.CSS_IDENT) {
                FSRGBColor named = Conversions.getColor(value.getStringValue());
                if (named != null) {
                    checkNotSet(color, CSSName.BACKGROUND_COLOR);
                    color = new PropertyValue(named);
                    continue;
                }

                IdentValue ident = checkIdent(CSSName.BACKGROUND_SHORTHAND, value);

                if (isIn(PrimitivePropertyBuilders.BACKGROUND_REPEATS, value)) {
                    checkNotSet(layer.repeat, CSSName.BACKGROUND_REPEAT);
                    layer.repeat = value;
                } else if (isIn(PrimitivePropertyBuilders.BACKGROUND_ATTACHMENTS, value)) {
                    checkNotSet(layer.attachment, CSSName.BACKGROUND_ATTACHMENT);
                    layer.attachment = value;
                } else if (ident == IdentValue.TRANSPARENT || ident == IdentValue.CURRENT_COLOR) {
                    checkNotSet(color, CSSName.BACKGROUND_COLOR);
                    color = value;
                } else if (ident == IdentValue.NONE) {
                    checkNotSet(layer.image, CSSName.BACKGROUND_IMAGE);
                    layer.image = value;
                }
            } else if (type == CSSPrimitiveValue.CSS_RGBCOLOR) {
                checkNotSet(color, CSSName.BACKGROUND_COLOR);
                color = value;
            } else if (type == CSSPrimitiveValue.CSS_URI || isGradient(value)) {
                checkNotSet(layer.image, CSSName.BACKGROUND_IMAGE);
                layer.image = value;
            } else if (value.getPropertyValueType() == PropertyValue.VALUE_TYPE_FUNCTION) {
                throw new CSSParseException(
                        "The function " + value.getFunction().getName() + "() is not supported in background", -1);
            }
        }

        List<PropertyValue> images = new ArrayList<>(layers.size());
        List<PropertyValue> repeats = new ArrayList<>(layers.size());
        List<PropertyValue> attachments = new ArrayList<>(layers.size());
        List<PropertyValue> positions = new ArrayList<>(2 * layers.size());
        List<PropertyValue> sizes = new ArrayList<>(2 * layers.size());

        for (Layer l : layers) {
            images.add(l.image != null ? l.image : new PropertyValue(IdentValue.NONE));
            repeats.add(l.repeat != null ? l.repeat : new PropertyValue(IdentValue.REPEAT));
            attachments.add(l.attachment != null ? l.attachment : new PropertyValue(IdentValue.SCROLL));
            positions.addAll(l.position != null ? l.position : Arrays.asList(
                    new PropertyValue(CSSPrimitiveValue.CSS_PERCENTAGE, 0.0f, "0%"),
                    new PropertyValue(CSSPrimitiveValue.CSS_PERCENTAGE, 0.0f, "0%")));
            sizes.addAll(l.size != null ? l.size : Arrays.asList(
                    new PropertyValue(IdentValue.AUTO), new PropertyValue(IdentValue.AUTO)));
        }

        return Arrays.asList(
            new PropertyDeclaration(CSSName.BACKGROUND_COLOR,
                    color != null ? color : new PropertyValue(IdentValue.TRANSPARENT), important, origin),
            new PropertyDeclaration(CSSName.BACKGROUND_IMAGE, new PropertyValue(images), important, origin),
            new PropertyDeclaration(CSSName.BACKGROUND_REPEAT, new PropertyValue(repeats), important, origin),
            new PropertyDeclaration(CSSName.BACKGROUND_ATTACHMENT, new PropertyValue(attachments), important, origin),
            new PropertyDeclaration(CSSName.BACKGROUND_POSITION, new PropertyValue(positions), important, origin),
            new PropertyDeclaration(CSSName.BACKGROUND_SIZE, new PropertyValue(sizes), important, origin));
    }
}
