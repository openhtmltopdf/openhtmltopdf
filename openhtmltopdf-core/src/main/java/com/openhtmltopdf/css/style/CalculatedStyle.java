/*
 * CalculatedStyle.java
 * Copyright (c) 2004, 2005 Patrick Wright, Torbjoern Gannholm
 * Copyright (c) 2006 Wisconsin Court System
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
package com.openhtmltopdf.css.style;

import java.awt.Cursor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;
import java.util.stream.Collectors;

import com.openhtmltopdf.context.StyleReference;
import com.openhtmltopdf.css.constants.CSSName;
import com.openhtmltopdf.css.constants.IdentValue;
import com.openhtmltopdf.extend.FSImage;
import com.openhtmltopdf.css.newmatch.CascadedStyle;
import com.openhtmltopdf.css.parser.CSSParser;
import com.openhtmltopdf.css.parser.CSSPrimitiveValue;
import com.openhtmltopdf.css.parser.CSSVariableSubstitution;
import com.openhtmltopdf.css.parser.CounterData;
import com.openhtmltopdf.css.parser.FSColor;
import com.openhtmltopdf.css.parser.FSFunction;
import com.openhtmltopdf.css.parser.FSRGBColor;
import com.openhtmltopdf.css.parser.PropertyValue;
import com.openhtmltopdf.css.parser.property.PrimitivePropertyBuilders;
import com.openhtmltopdf.css.sheet.CustomPropertyDeclaration;
import com.openhtmltopdf.css.sheet.PendingVarPropertyDeclaration;
import com.openhtmltopdf.css.sheet.PropertyDeclaration;
import com.openhtmltopdf.css.sheet.Ruleset;
import com.openhtmltopdf.css.style.derived.BorderPropertySet;
import com.openhtmltopdf.css.style.derived.CountersValue;
import com.openhtmltopdf.css.style.derived.DerivedValueFactory;
import com.openhtmltopdf.css.style.derived.FSLinearGradient;
import com.openhtmltopdf.css.style.derived.FSRadialGradient;
import com.openhtmltopdf.css.style.derived.FunctionValue;
import com.openhtmltopdf.css.style.derived.LengthValue;
import com.openhtmltopdf.css.style.derived.ListValue;
import com.openhtmltopdf.css.style.derived.NumberValue;
import com.openhtmltopdf.css.style.derived.RectPropertySet;
import com.openhtmltopdf.css.value.FontSpecification;
import com.openhtmltopdf.layout.BoxBuilder;
import com.openhtmltopdf.layout.LayoutContext;
import com.openhtmltopdf.layout.SharedContext;
import com.openhtmltopdf.layout.counter.RootCounterContext;
import com.openhtmltopdf.newtable.TableBox;
import com.openhtmltopdf.render.Box;
import com.openhtmltopdf.render.FSFont;
import com.openhtmltopdf.render.FSFontMetrics;
import com.openhtmltopdf.render.RenderingContext;
import com.openhtmltopdf.util.LogMessageId;
import com.openhtmltopdf.util.ThreadCtx;
import com.openhtmltopdf.util.WebDoc;
import com.openhtmltopdf.util.WebDocLocations;
import com.openhtmltopdf.util.XRLog;
import com.openhtmltopdf.util.XRRuntimeException;


/**
 * A set of properties that apply to a single Element, derived from all matched
 * properties following the rules for CSS cascade, inheritance, importance,
 * specificity and sequence. A property retrieved by name should always have
 * exactly one value in this class (e.g. one-one map). Some methods to retrieve
 * property values from an instance of this class require a valid {@link
 * com.openhtmltopdf.layout.LayoutContext} be given to them.
 * <br><br>
 * This is the go to class for working with a resolved style. Generally, you can get a
 * instance for a box by calling:
 *
 * <ul>
 *   <li>{@link Box#getStyle()} after a box has been created by the {@link BoxBuilder}</li>
 *   <li>{@link SharedContext#getStyle(org.w3c.dom.Element)} for an element</li>
 *   <li>{@link StyleReference#getPseudoElementStyle(org.w3c.dom.Node, String)} for a pseudo
 *       element. StyleReference is available from {@link LayoutContext}</li>
 *   <li>{@link #deriveStyle(CascadedStyle)}</li> to create a child style (non-inherited
 *       property values will not be available from the child style</li>
 *   <li>{@link EmptyStyle} to start with nothing</li>
 * </ul>
 *
 * @author Torbjoern Gannholm
 * @author Patrick Wright
 */
public class CalculatedStyle {
    /**
     * The parent-style we inherit from
     */
    private CalculatedStyle _parent;

    /**
     * This element's effective CSS custom properties ({@code --*}): its own
     * custom declarations over its parent's, so custom properties inherit by
     * default. Shared with the parent when the element declares none.
     */
    private CustomProperties _customProperties = CustomProperties.NONE;

    /**
     * Characters var() substitution may still write for this element, see
     * {@link #MAX_VAR_SUBSTITUTION}.
     */
    private int _varBudget = MAX_VAR_SUBSTITUTION;

    /**
     * Counts var() resolutions that met the nesting limit, to tell which
     * resolved values depend on how deep they were reached.
     */
    private int _varTooDeep;

    /**
     * The characters var() substitution may write for one element, 512K: a few
     * values of the longest allowed. Each value is limited on its own, but an
     * element can use many of them, and every element substitutes anew.
     */
    private static final int MAX_VAR_SUBSTITUTION = 1 << 19;

    private BorderPropertySet _border;
    private RectPropertySet _margin;
    private RectPropertySet _padding;
    private List<BoxShadow> _boxShadows;

    private float _lineHeight;
    private boolean _lineHeightResolved;

    private FSFont _FSFont;
    private FSFontMetrics _FSFontMetrics;

    private boolean _marginsAllowed = true;
    private boolean _paddingAllowed = true;
    private boolean _bordersAllowed = true;

    /**
     * Cache child styles of this style that have the same cascaded properties
     */
    private final java.util.Map<String, CalculatedStyle> _childCache = new java.util.HashMap<>();

    /**
     * Our main array of property values defined in this style, keyed
     * by the CSSName assigned ID.
     */
    private final FSDerivedValue[] _derivedValuesById;

    public FSDerivedValue[] getderivedValuesById() {
		return _derivedValuesById;
	}

	/**
     * The derived Font for this style
     */
    private FontSpecification _font;


    /**
     * Default constructor; as the instance is immutable after use, don't use
     * this for class instantiation externally.
     */
    protected CalculatedStyle() {
        _derivedValuesById = new FSDerivedValue[CSSName.countCSSPrimitiveNames()];
    }


    /**
     * Constructor for the CalculatedStyle object. To get a derived style, use
     * the Styler objects getDerivedStyle which will cache styles
     *
     * @param parent  PARAM
     * @param matched PARAM
     */
    private CalculatedStyle(CalculatedStyle parent, CascadedStyle matched) {
        this();
        _parent = parent;

        init(matched);
    }


    private void init(CascadedStyle matched) {
        derive(matched);

        checkPaddingAllowed();
        checkMarginsAllowed();
        checkBordersAllowed();
    }

    private void checkPaddingAllowed() {
        IdentValue v = getIdent(CSSName.DISPLAY);
        if (v == IdentValue.TABLE_HEADER_GROUP || v == IdentValue.TABLE_ROW_GROUP ||
                v == IdentValue.TABLE_FOOTER_GROUP || v == IdentValue.TABLE_ROW) {
            _paddingAllowed = false;
        } else if ((v == IdentValue.TABLE || v == IdentValue.INLINE_TABLE) && isCollapseBorders()) {
            _paddingAllowed = false;
        }
    }

    private void checkMarginsAllowed() {
        IdentValue v = getIdent(CSSName.DISPLAY);
        if (v == IdentValue.TABLE_HEADER_GROUP || v == IdentValue.TABLE_ROW_GROUP ||
                v == IdentValue.TABLE_FOOTER_GROUP || v == IdentValue.TABLE_ROW ||
                v == IdentValue.TABLE_CELL) {
            _marginsAllowed = false;
        }
    }

    private void checkBordersAllowed() {
        IdentValue v = getIdent(CSSName.DISPLAY);
        if (v == IdentValue.TABLE_HEADER_GROUP || v == IdentValue.TABLE_ROW_GROUP ||
                v == IdentValue.TABLE_FOOTER_GROUP || v == IdentValue.TABLE_ROW) {
            _bordersAllowed = false;
        }
    }

    /**
     * Derives a <strong>child</strong> style from this style. Non-inherited properties
     * such as borders will be replaced compared to <code>this</code> which is used
     * as parent style.
     * <br><br>
     * Depends on the ability to return the identical CascadedStyle each time a child style is needed
     *
     * @param matched the CascadedStyle to apply
     * @return The derived child style
     */
    public CalculatedStyle deriveStyle(CascadedStyle matched) {
        String fingerprint = matched.getFingerprint();
        CalculatedStyle cs = _childCache.get(fingerprint);

        if (cs == null) {
            cs = new CalculatedStyle(this, matched);
            _childCache.put(fingerprint, cs);
        }

        RootCounterContext cc = ThreadCtx.get().sharedContext().getGlobalCounterContext();
        cc.resetCounterValue(cs);
        cc.incrementCounterValue(cs);

        return cs;
    }

    /**
     * Override this style with specified styles. This will NOT
     * create a child style, rather an exact copy with only the specified
     * properties overridden. Compare to {@link #deriveStyle(CascadedStyle)}.
     */
    public CalculatedStyle overrideStyle(CascadedStyle matched) {
        CalculatedStyle ret = new CalculatedStyle();

        ret._parent = this._parent;
        System.arraycopy(this._derivedValuesById, 0, ret._derivedValuesById, 0, ret._derivedValuesById.length);

        ret.init(matched);

        return ret;
    }

    /**
     * Override this style with specified styles. This will NOT
     * create a child style, rather an exact copy with only the display
     * property overridden. Compare to {@link #createAnonymousStyle(IdentValue)}
     * which creates a child style.
     */
    public CalculatedStyle overrideStyle(IdentValue display) {
        CalculatedStyle ret = new CalculatedStyle();

        ret._parent = this._parent;
        System.arraycopy(this._derivedValuesById, 0, ret._derivedValuesById, 0, ret._derivedValuesById.length);

        ret.init(CascadedStyle.createAnonymousStyle(display));

        return ret;
    }

    /**
     * Returns the parent style.
     *
     * @return Returns the parent style
     */
    public CalculatedStyle getParent() {
        return _parent;
    }

    /**
     * Converts to a String representation of the object.
     *
     * @return The borderWidth value
     */
    @Override
    public String toString() {
        return genStyleKey();
    }

    public FSColor asColor(CSSName cssName) {
        FSDerivedValue prop = valueByName(cssName);
        if (prop == IdentValue.TRANSPARENT) {
            return FSRGBColor.TRANSPARENT;
        } else if (prop == IdentValue.CURRENT_COLOR) {
            return asCurrentColor(cssName);
        } else {
            return prop.asColor();
        }
    }

    /**
     * The <code>currentcolor</code> keyword: this element's own text color.
     *
     * <p>On the <code>color</code> property itself there would be no way out of
     * that, so there it means the inherited color, as the spec says.</p>
     */
    private FSColor asCurrentColor(CSSName cssName) {
        if (cssName != CSSName.COLOR) {
            return getColor();
        }

        return _parent != null
                ? _parent.getColor()
                : CSSName.initialDerivedValue(CSSName.COLOR).asColor();
    }

    /**
     * The <code>opacity</code> of this element, from 0 (transparent) to 1 (opaque).
     */
    public float getOpacity() {
        return asFloat(CSSName.OPACITY);
    }

    public float asFloat(CSSName cssName) {
        return valueByName(cssName).asFloat();
    }

    public String asString(CSSName cssName) {
        return valueByName(cssName).asString();
    }

    public String[] asStringArray(CSSName cssName) {
        return valueByName(cssName).asStringArray();
    }

    // TODO: doc
    public boolean hasAbsoluteUnit(CSSName cssName) {
        boolean isAbs = false;
        try {
            isAbs = valueByName(cssName).hasAbsoluteUnit();
        } catch (Exception e) {
            XRLog.log(Level.WARNING, LogMessageId.LogMessageId2Param.LAYOUT_CSS_PROPERTY_HAS_UNPROCESSABLE_ASSIGNMENT, cssName, e.getMessage());
            isAbs = false;
        }
        return isAbs;
    }

    /**
     * Gets the ident attribute of the CalculatedStyle object
     *
     * @param cssName PARAM
     * @param val     PARAM
     * @return The ident value
     */
    public boolean isIdent(CSSName cssName, IdentValue val) {
        return valueByName(cssName) == val;
    }

    /**
     * Gets the ident attribute of the CalculatedStyle object
     *
     * @param cssName PARAM
     * @return The ident value
     */
    public IdentValue getIdent(CSSName cssName) {
        return valueByName(cssName).asIdentValue();
    }

    /**
     * Convenience property accessor; returns a Color initialized with the
     * foreground color Uses the actual value (computed actual value) for this
     * element.
     *
     * @return The color value
     */
    public FSColor getColor() {
        return asColor(CSSName.COLOR);
    }

    /**
     * Convenience property accessor; returns a Color initialized with the
     * background color value; Uses the actual value (computed actual value) for
     * this element.
     *
     * @return The backgroundColor value
     */
    public FSColor getBackgroundColor() {
        FSDerivedValue prop = valueByName(CSSName.BACKGROUND_COLOR);
        if (prop == IdentValue.TRANSPARENT) {
            return null;
        } else {
            return asColor(CSSName.BACKGROUND_COLOR);
        }
    }

    public List<CounterData> getCounterReset() {
        FSDerivedValue value = valueByName(CSSName.COUNTER_RESET);

        if (value == IdentValue.NONE) {
            return null;
        } else {
            return ((CountersValue) value).getValues();
        }
    }

    public List<CounterData> getCounterIncrement() {
        FSDerivedValue value = valueByName(CSSName.COUNTER_INCREMENT);

        if (value == IdentValue.NONE) {
            return null;
        } else {
            return  ((CountersValue) value).getValues();
        }
    }

    public BorderPropertySet getBorder(CssContext ctx) {
        if (! _bordersAllowed) {
            return BorderPropertySet.EMPTY_BORDER;
        } else {
            BorderPropertySet b = getBorderProperty(this, ctx);
            return b;
        }
    }

    /**
     * The border as declared, even for elements which may not have a border of
     * their own such as table rows and row groups.
     * <br><br>
     * Those borders take part in the conflict resolution of the collapsing
     * borders model (CSS 2.1, 17.6.2) and so have to be visible to
     * {@link com.openhtmltopdf.newtable.TableCellBox}, while
     * {@link #getBorder(CssContext)} keeps returning an empty border so that
     * neither the layout nor the painting of the row itself is affected.
     */
    public BorderPropertySet getDeclaredBorder(CssContext ctx) {
        return getBorderProperty(this, ctx);
    }

    private List<BoxShadow> _textShadows;

    /**
     * @return the shadows of text-shadow, the first painted on top.
     */
    public List<BoxShadow> getTextShadows(CssContext ctx) {
        if (_textShadows == null) {
            _textShadows = BoxShadow.fromStyle(this, ctx, CSSName.TEXT_SHADOW);
        }
        return _textShadows;
    }

    public List<BoxShadow> getBoxShadows(CssContext ctx) {
        if (_boxShadows == null) {
            _boxShadows = BoxShadow.fromStyle(this, ctx);
        }
        return _boxShadows;
    }

    public FontSpecification getFont(CssContext ctx) {
        if (_font == null) {
            _font = new FontSpecification();

            _font.families = valueByName(CSSName.FONT_FAMILY).asStringArray();

            FSDerivedValue fontSize = valueByName(CSSName.FONT_SIZE);
            if (fontSize instanceof IdentValue) {
                PropertyValue replacement;
                IdentValue resolved = resolveAbsoluteFontSize();
                if (resolved != null) {
                    replacement = FontSizeHelper.resolveAbsoluteFontSize(resolved, _font.families);
                } else {
                    replacement = FontSizeHelper.getDefaultRelativeFontSize((IdentValue) fontSize);
                }
                _font.size = LengthValue.calcFloatProportionalValue(
                        this, CSSName.FONT_SIZE, replacement.getCssText(),
                        replacement.getFloatValue(), replacement.getPrimitiveType(), 0, ctx);
            } else {
                _font.size = getFloatPropertyProportionalTo(CSSName.FONT_SIZE, 0, ctx);
            }

            _font.fontWeight = getIdent(CSSName.FONT_WEIGHT);

            _font.fontStyle = getIdent(CSSName.FONT_STYLE);
            _font.variant = getIdent(CSSName.FONT_VARIANT);
            _font.kerning = getIdent(CSSName.FONT_KERNING);
        }
        return _font;
    }

    public FontSpecification getFontSpecification() {
    return _font;
    }

    private IdentValue resolveAbsoluteFontSize() {
        FSDerivedValue fontSize = valueByName(CSSName.FONT_SIZE);
        if (! (fontSize instanceof IdentValue)) {
            return null;
        }
        IdentValue fontSizeIdent = (IdentValue) fontSize;
        if (PrimitivePropertyBuilders.ABSOLUTE_FONT_SIZES.get(fontSizeIdent.FS_ID)) {
            return fontSizeIdent;
        }

        IdentValue parent = getParent().resolveAbsoluteFontSize();
        if (parent != null) {
            if (fontSizeIdent == IdentValue.SMALLER) {
                return FontSizeHelper.getNextSmaller(parent);
            } else if (fontSize == IdentValue.LARGER) {
                return FontSizeHelper.getNextLarger(parent);
            }
        }

        return null;
    }

    public float getFloatPropertyProportionalTo(CSSName cssName, float baseValue, CssContext ctx) {
        return valueByName(cssName).getFloatProportionalTo(cssName, baseValue, ctx);
    }

    /**
     * @param cssName
     * @param parentWidth
     * @param ctx
     * @return TODO
     */
    public float getFloatPropertyProportionalWidth(CSSName cssName, float parentWidth, CssContext ctx) {
        return valueByName(cssName).getFloatProportionalTo(cssName, parentWidth, ctx);
    }

    /**
     * @param cssName
     * @param parentHeight
     * @param ctx
     * @return TODO
     */
    public float getFloatPropertyProportionalHeight(CSSName cssName, float parentHeight, CssContext ctx) {
        return valueByName(cssName).getFloatProportionalTo(cssName, parentHeight, ctx);
    }

    public float getLineHeight(CssContext ctx) {
        if (! _lineHeightResolved) {
            if (isIdent(CSSName.LINE_HEIGHT, IdentValue.NORMAL)) {
                // Browsers space lines by the font's own design metrics, so use
                // ascent plus descent plus the line gap the font asks for.
                FSFontMetrics metrics = getFSFontMetrics(ctx);
                float lineHeight1 = (float) Math.ceil(
                        metrics.getAscent() + metrics.getDescent() + metrics.getLineGap());
                // The built-in PDF fonts describe themselves with an em box that
                // is a good deal shorter than their glyphs and carry no line gap,
                // so keep a floor to stop their lines from running together.
                float lineHeight2 = getFont(ctx).size * 1.1f;
                _lineHeight = Math.max(lineHeight1, lineHeight2);
            } else if (isLength(CSSName.LINE_HEIGHT)) {
                //could be more elegant, I suppose
                _lineHeight = getFloatPropertyProportionalHeight(CSSName.LINE_HEIGHT, 0, ctx);
            } else {
                //must be a number
                _lineHeight = getFont(ctx).size * valueByName(CSSName.LINE_HEIGHT).asFloat();
            }
            _lineHeightResolved = true;
        }
        return _lineHeight;
    }

    /**
     * Convenience property accessor; returns a Border initialized with the
     * four-sided margin width. Uses the actual value (computed actual value)
     * for this element.
     *
     * @param cbWidth
     * @param ctx
     * @return The marginWidth value
     */
    public RectPropertySet getMarginRect(float cbWidth, CssContext ctx) {
        return getMarginRect(cbWidth, ctx, true);
    }

    public RectPropertySet getMarginRect(float cbWidth, CssContext ctx, boolean useCache) {
        if (! _marginsAllowed) {
            return RectPropertySet.ALL_ZEROS;
        } else {
            return getMarginProperty(
                    this, CSSName.MARGIN_SHORTHAND, CSSName.MARGIN_SIDE_PROPERTIES, cbWidth, ctx, useCache);
        }
    }

    /**
     * Convenience property accessor; returns a Border initialized with the
     * four-sided padding width. Uses the actual value (computed actual value)
     * for this element.
     *
     * @param cbWidth
     * @param ctx
     * @return The paddingWidth value
     */
    public RectPropertySet getPaddingRect(float cbWidth, CssContext ctx, boolean useCache) {
        if (! _paddingAllowed) {
            return RectPropertySet.ALL_ZEROS;
        } else {
            return getPaddingProperty(this, CSSName.PADDING_SHORTHAND, CSSName.PADDING_SIDE_PROPERTIES, cbWidth, ctx, useCache);
        }
    }

    public RectPropertySet getPaddingRect(float cbWidth, CssContext ctx) {
        return getPaddingRect(cbWidth, ctx, true);
    }

    /**
     * @param cssName
     * @return TODO
     */
    public String getStringProperty(CSSName cssName) {
        return valueByName(cssName).asString();
    }

    /**
     * TODO: doc
     */
    public boolean isLength(CSSName cssName) {
        FSDerivedValue val = valueByName(cssName);
        return val instanceof LengthValue;
    }

    public boolean isLengthOrNumber(CSSName cssName) {
        FSDerivedValue val = valueByName(cssName);
        return val instanceof NumberValue || val instanceof LengthValue;
    }

    /**
     * Returns a {@link FSDerivedValue} by name. Because we are a derived
     * style, the property will already be resolved at this point.
     * <br><br>
     * This will look up the ancestor tree for inherited properties and
     * use an initial value for unspecified properties which do not inherit.
     *
     * @param cssName The CSS property name, e.g. "font-family"
     */
    public FSDerivedValue valueByName(CSSName cssName) {
        FSDerivedValue val = _derivedValuesById[cssName.FS_ID];

        boolean needInitialValue = val == IdentValue.FS_INITIAL_VALUE;

        // but the property may not be defined for this Element
        if (val == null || needInitialValue) {
            // if it is inheritable (like color) and we are not root, ask our parent
            // for the value
            if (! needInitialValue && CSSName.propertyInherits(cssName)
                    && _parent != null
                    && (val = _parent.valueByName(cssName)) != null) {
                // Do nothing, val is already set
            } else {
                // otherwise, use the initial value (defined by the CSS2 Spec)
                String initialValue = CSSName.initialValue(cssName);
                if (initialValue == null) {
                    throw new XRRuntimeException("Property '" + cssName + "' has no initial values assigned. " +
                            "Check CSSName declarations.");
                }
                if (initialValue.charAt(0) == '=') {
                    CSSName ref = CSSName.getByPropertyName(initialValue.substring(1));
                    val = valueByName(ref);
                } else {
                    val = CSSName.initialDerivedValue(cssName);
                }
            }
            _derivedValuesById[cssName.FS_ID] = val;
        }

        return val;
    }

    /**
     * This method should result in the element for this style having a
     * derived value for all specified (in stylesheets, style attribute, other non
     * CSS attrs, etc) primitive CSS properties. Other properties are picked up
     * from an ancestor (if they inherit) or their initial values (if
     * they don't inherit). See {@link #valueByName(CSSName)}.
     * <br><br>
     * The implementation is based on the notion that
     * the matched styles are given to us in a perfectly sorted order, such that
     * properties appearing later in the rule-set always override properties
     * appearing earlier.
     * <br><br>
     * The current implementation makes no attempt to check
     * this assumption. When this method exits, the derived property
     * list for this class will be populated with the properties defined for
     * this element, properly cascaded.
     */
    private void derive(CascadedStyle matched) {
        if (matched == null) {
            return;
        }

        // Build this element's custom property environment before resolving any
        // var() references, since a reference can resolve against an own or an
        // inherited custom property.
        deriveCustomProperties(matched);

        Collection<PropertyDeclaration> declarations = matched.getCascadedPropertyDeclarations();

        if (matched.hasPendingVarProperties()) {
            // Apply in ascending cascade priority so the highest-priority writer
            // of each longhand wins. This only matters when a var()-bearing
            // shorthand (kept under the shorthand CSSName, e.g. "padding") and an
            // explicit longhand (e.g. "padding-left") both target the same
            // longhand, which the per-CSSName cascade can't order. See
            // CascadedStyle#getMatchSequence.
            //
            // Without a pending declaration every entry writes a distinct
            // _derivedValuesById slot (the cascade is keyed by CSSName), so the
            // order cannot matter and we skip the copy and the sort.
            List<PropertyDeclaration> ordered = new ArrayList<>(declarations);
            ordered.sort(Comparator.comparingInt(d -> matched.getMatchSequence(d.getCSSName())));
            declarations = ordered;
        }

        // The cascade only knows a declaration with var() by its own name, such as
        // border-inline-start. This has the place in the cascade of the longhands it sets.
        Map<CSSName, Integer> varSequence = new HashMap<>();

        for (PropertyDeclaration pd : declarations) {
            if (pd instanceof PendingVarPropertyDeclaration) {
                int sequence = matched.getMatchSequence(pd.getCSSName());
                for (CSSName longhand : resolvePendingVar((PendingVarPropertyDeclaration) pd)) {
                    varSequence.put(longhand, sequence);
                }
            } else {
                FSDerivedValue val = deriveValue(pd.getCSSName(), pd.getValue());
                _derivedValuesById[pd.getCSSName().FS_ID] = val;
            }
        }

        applyLogicalProperties(matched, varSequence);
    }

    /**
     * The logical properties of the inline direction, each with the physical
     * property it applies to in left-to-right and in right-to-left text.
     */
    private static CSSName[][] logicalInlineProperties;

    public static CSSName[][] getLogicalInlineProperties() {
        if (logicalInlineProperties == null) {
            logicalInlineProperties = new CSSName[][] {
                { CSSName.PADDING_INLINE_START, CSSName.PADDING_LEFT, CSSName.PADDING_RIGHT },
                { CSSName.PADDING_INLINE_END, CSSName.PADDING_RIGHT, CSSName.PADDING_LEFT },
                { CSSName.MARGIN_INLINE_START, CSSName.MARGIN_LEFT, CSSName.MARGIN_RIGHT },
                { CSSName.MARGIN_INLINE_END, CSSName.MARGIN_RIGHT, CSSName.MARGIN_LEFT },
                { CSSName.INSET_INLINE_START, CSSName.LEFT, CSSName.RIGHT },
                { CSSName.INSET_INLINE_END, CSSName.RIGHT, CSSName.LEFT },
                { CSSName.BORDER_INLINE_START_WIDTH, CSSName.BORDER_LEFT_WIDTH, CSSName.BORDER_RIGHT_WIDTH },
                { CSSName.BORDER_INLINE_START_STYLE, CSSName.BORDER_LEFT_STYLE, CSSName.BORDER_RIGHT_STYLE },
                { CSSName.BORDER_INLINE_START_COLOR, CSSName.BORDER_LEFT_COLOR, CSSName.BORDER_RIGHT_COLOR },
                { CSSName.BORDER_INLINE_END_WIDTH, CSSName.BORDER_RIGHT_WIDTH, CSSName.BORDER_LEFT_WIDTH },
                { CSSName.BORDER_INLINE_END_STYLE, CSSName.BORDER_RIGHT_STYLE, CSSName.BORDER_LEFT_STYLE },
                { CSSName.BORDER_INLINE_END_COLOR, CSSName.BORDER_RIGHT_COLOR, CSSName.BORDER_LEFT_COLOR },
            };
        }
        return logicalInlineProperties;
    }

    /**
     * Applies the logical properties of the inline direction (padding-inline-start,
     * margin-inline-end, inset-inline-start, border-inline-start-width, ...) to the
     * left or right side, by the direction of this element: start is left in
     * left-to-right text, right in right-to-left text. A logical property and the
     * physical one it maps to share a value, so whichever comes later in the cascade
     * wins.
     */
    private void applyLogicalProperties(CascadedStyle matched, Map<CSSName, Integer> varSequence) {
        CSSName[][] table = getLogicalInlineProperties();

        boolean any = false;
        for (CSSName[] row : table) {
            if (matched.hasProperty(row[0]) || varSequence.containsKey(row[0])) {
                any = true;
                break;
            }
        }
        if (!any) {
            return;
        }

        boolean rtl = valueByName(CSSName.DIRECTION) == IdentValue.RTL;

        for (CSSName[] row : table) {
            applyLogicalProperty(matched, varSequence, row[0], rtl ? row[2] : row[1]);
        }
    }

    private void applyLogicalProperty(
            CascadedStyle matched, Map<CSSName, Integer> varSequence, CSSName logical, CSSName physical) {
        if ((matched.hasProperty(logical) || varSequence.containsKey(logical)) &&
            matchSequence(matched, varSequence, logical) > matchSequence(matched, varSequence, physical)) {
            _derivedValuesById[physical.FS_ID] = valueByName(logical);
        }
    }

    private static int matchSequence(CascadedStyle matched, Map<CSSName, Integer> varSequence, CSSName name) {
        return Math.max(matched.getMatchSequence(name), varSequence.getOrDefault(name, Integer.MIN_VALUE));
    }

    /**
     * Builds {@link #_customProperties}: the inherited ones overlaid with this
     * element's own {@code --*} declarations (handling initial/inherit/unset).
     */
    private void deriveCustomProperties(CascadedStyle matched) {
        Map<String, CustomPropertyDeclaration> own = matched.getCustomProperties();
        CustomProperties inherited =
                _parent != null ? _parent._customProperties : CustomProperties.NONE;

        if (own.isEmpty()) {
            // Share the parent's; they are read-only.
            _customProperties = inherited;
            return;
        }

        // Only the own declarations: copying the inherited ones on every level
        // took the number of levels times the number of properties.
        Map<String, String> map = new HashMap<>();
        for (CustomPropertyDeclaration decl : own.values()) {
            String raw = decl.getValueText().trim();
            if (raw.equalsIgnoreCase("initial")) {
                // Custom property initial value is the guaranteed-invalid value.
                map.put(decl.getName(), null);
            } else if (raw.equalsIgnoreCase("inherit") || raw.equalsIgnoreCase("unset")) {
                // Custom properties inherit, so both keep the inherited value.
            } else {
                map.put(decl.getName(), decl.getValueText());
            }
        }
        _customProperties = map.isEmpty() ? inherited : new CustomProperties(inherited, map);
    }

    /**
     * The custom properties of an element: its own over its parent's, and the
     * values resolved so far, which hold for every element sharing them.
     */
    private static final class CustomProperties {
        static final CustomProperties NONE = new CustomProperties(null, Collections.<String, String>emptyMap());

        /** Marks a resolved value that is invalid at computed-value time. */
        static final String INVALID = new String("invalid");

        final CustomProperties parent;
        /** Own raw values; null for one set to initial. */
        final Map<String, String> own;
        /** Values with var() substituted, or INVALID; null until one is resolved. */
        Map<String, String> resolved;
        /**
         * Like resolved, keyed by depth and name, for values whose resolution met
         * the nesting limit: reached less deep, they may resolve otherwise.
         */
        Map<String, String> resolvedAtDepth;

        CustomProperties(CustomProperties parent, Map<String, String> own) {
            this.parent = parent;
            this.own = own;
        }

        String raw(String name) {
            for (CustomProperties p = this; p != null; p = p.parent) {
                if (p.own.containsKey(name)) {
                    return p.own.get(name);
                }
            }
            return null;
        }
    }

    /**
     * Resolves a {@code var()}-bearing declaration: substitutes the references,
     * then re-parses the result so shorthands and multi-value properties expand
     * normally. On failure the property is left unset (inherits/initial), per CSS
     * "invalid at computed-value time".
     */
    private List<CSSName> resolvePendingVar(PendingVarPropertyDeclaration pd) {
        List<CSSName> names = new ArrayList<>();
        String substituted = substitutePendingVar(pd);
        if (substituted == null) {
            // Known limitation: when a var()-bearing shorthand wins the cascade but
            // is invalid at computed-value time, we leave the longhands as-is instead
            // of unsetting them. So a lower-priority explicit longhand applied earlier
            // (e.g. "padding-left: 5px; padding: var(--undefined)") survives, whereas
            // per spec the whole shorthand should compute to unset. Rare in practice.
            return names;
        }

        String declarationText = pd.getPropertyName() + ": " + substituted;
        try {
            Ruleset ruleset = newVarCssParser().parseDeclaration(pd.getOrigin(), declarationText);
            for (PropertyDeclaration newPd : ruleset.getPropertyDeclarations()) {
                if (newPd instanceof PendingVarPropertyDeclaration) {
                    // Should not occur once fully substituted; ignore defensively.
                    continue;
                }
                FSDerivedValue val = deriveValue(newPd.getCSSName(), newPd.getValue());
                _derivedValuesById[newPd.getCSSName().FS_ID] = val;
                names.add(newPd.getCSSName());
            }
        } catch (RuntimeException e) {
            XRLog.log(Level.INFO, LogMessageId.LogMessageId2Param.CSS_PARSE_GENERIC_MESSAGE,
                    "var() substitution",
                    "Could not parse resolved declaration '" + declarationText +
                            "'; treating it as unset.");
        }
        return names;
    }

    /**
     * Like {@link #resolvePendingVar} but returns the resolved value as a single
     * {@link PropertyValue} (or {@code null}). Used for values read directly
     * rather than via {@link #valueByName(CSSName)}, such as {@code content}.
     */
    public PropertyValue resolvePendingVarPropertyValue(PendingVarPropertyDeclaration pd) {
        String substituted = substitutePendingVar(pd);
        if (substituted == null) {
            return null;
        }
        try {
            return newVarCssParser().parsePropertyValue(pd.getCSSName(), pd.getOrigin(), substituted);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Substitutes the {@code var()} references in a pending declaration against
     * this element's environment, or returns {@code null} if any is unresolved.
     */
    private String substitutePendingVar(PendingVarPropertyDeclaration pd) {
        if (_varBudget <= 0) {
            // Out of budget for this element: every further value is invalid.
            return null;
        }
        List<String> resolving = new ArrayList<>();
        CSSVariableSubstitution.Result result = CSSVariableSubstitution.substitute(
                pd.getValueText(), (name, depth) -> resolveCustomProperty(name, depth, resolving), 0, _varBudget);
        _varBudget -= Math.min(_varBudget, result.getWritten());

        if (!result.isResolved()) {
            XRLog.log(Level.INFO, LogMessageId.LogMessageId2Param.CSS_PARSE_GENERIC_MESSAGE,
                    "var() substitution",
                    "Unresolved var() in '" + pd.getPropertyName() + ": " + pd.getValueText() +
                            "'; treating the declaration as unset.");
            return null;
        }
        return result.getText();
    }

    /**
     * Resolves a custom property name to its fully-substituted value text, or
     * {@code null} if it is undefined, part of a reference cycle, nested too
     * deep or too long. Resolved values are kept: a property referring to
     * another several times took time and memory exponential in the chain.
     */
    private String resolveCustomProperty(String name, int depth, List<String> resolving) {
        CustomProperties env = _customProperties;
        String raw = env.raw(name);
        if (raw == null) {
            return null;
        }
        if (!CSSVariableSubstitution.containsVar(raw)) {
            return raw;
        }
        if (env.resolved == null) {
            env.resolved = new HashMap<>();
        }
        int onStack = resolving.indexOf(name);
        if (onStack >= 0) {
            // A cycle: every property on it is invalid at computed-value time.
            for (int i = onStack; i < resolving.size(); i++) {
                env.resolved.put(resolving.get(i), CustomProperties.INVALID);
            }
            return null;
        }
        String known = env.resolved.get(name);
        if (known == null && env.resolvedAtDepth != null) {
            known = env.resolvedAtDepth.get(depth + " " + name);
            if (known != null) {
                _varTooDeep++;
            }
        }
        if (known != null) {
            return known == CustomProperties.INVALID ? null : known;
        }
        if (_varBudget <= 0) {
            return null;
        }
        int tooDeepBefore = _varTooDeep;

        // The stack holds a name only while it is resolved, so a value like
        // "var(--a) var(--a)" is no cycle.
        resolving.add(name);
        CSSVariableSubstitution.Result r;
        try {
            r = CSSVariableSubstitution.substitute(
                    raw, (n, d) -> resolveCustomProperty(n, d, resolving), depth, _varBudget);
        } finally {
            resolving.remove(resolving.size() - 1);
        }
        _varBudget -= Math.min(_varBudget, r.getWritten());
        if (r.isTooDeep()) {
            _varTooDeep++;
        }

        if (env.resolved.get(name) == CustomProperties.INVALID) {
            // Found to be on a cycle meanwhile.
            return null;
        }
        if (_varBudget <= 0) {
            // Out of budget for this element, which says nothing of the value.
            return null;
        }
        String value = r.isResolved() ? r.getText() : CustomProperties.INVALID;
        if (_varTooDeep != tooDeepBefore) {
            // Met the nesting limit, here or in a property it refers to: the value
            // holds only when reached this deep. Kept per depth, so each property
            // is resolved at most once per level.
            if (env.resolvedAtDepth == null) {
                env.resolvedAtDepth = new HashMap<>();
            }
            env.resolvedAtDepth.put(depth + " " + name, value);
        } else {
            env.resolved.put(name, value);
        }
        return r.isResolved() ? r.getText() : null;
    }

    private static CSSParser newVarCssParser() {
        return new CSSParser((uri, message) ->
                XRLog.log(Level.INFO, LogMessageId.LogMessageId2Param.CSS_PARSE_GENERIC_MESSAGE, uri, message));
    }

    private FSDerivedValue deriveValue(CSSName cssName, CSSPrimitiveValue value) {
        return DerivedValueFactory.newDerivedValue(this, cssName, (PropertyValue) value);
    }

    private String genStyleKey() {
        StringBuilder  sb = new StringBuilder();
        for (int i = 0; i < _derivedValuesById.length; i++) {
            CSSName name = CSSName.getByID(i);
            FSDerivedValue val = _derivedValuesById[i];
            if (val != null) {
                sb.append(name.toString());
            } else {
                sb.append("(no prop assigned in this pos)");
            }
            sb.append("|\n");
        }
        return sb.toString();

    }

    public RectPropertySet getCachedPadding() {
        if (_padding == null) {
            throw new XRRuntimeException("No padding property cached yet; should have called getPropertyRect() at least once before.");
        } else {
            return _padding;
        }
    }

    public RectPropertySet getCachedMargin() {
        if (_margin == null) {
            throw new XRRuntimeException("No margin property cached yet; should have called getMarginRect() at least once before.");
        } else {
            return _margin;
        }
    }

    private static RectPropertySet getPaddingProperty(CalculatedStyle style,
                                                      CSSName shorthandProp,
                                                      CSSName.CSSSideProperties sides,
                                                      float cbWidth,
                                                      CssContext ctx,
                                                      boolean useCache) {
        if (! useCache) {
            return newRectInstance(style, shorthandProp, sides, cbWidth, ctx);
        } else {
            if (style._padding == null) {
                RectPropertySet result = newRectInstance(style, shorthandProp, sides, cbWidth, ctx);
                boolean allZeros = result.isAllZeros();

                if (allZeros) {
                    result = RectPropertySet.ALL_ZEROS;
                }

                style._padding = result;

                if (! allZeros && style._padding.hasNegativeValues()) {
                    style._padding.resetNegativeValues();
                }
            }

            return style._padding;
        }
    }

    private static RectPropertySet getMarginProperty(CalculatedStyle style,
                                                     CSSName shorthandProp,
                                                     CSSName.CSSSideProperties sides,
                                                     float cbWidth,
                                                     CssContext ctx,
                                                     boolean useCache) {
        if (! useCache) {
            return newRectInstance(style, shorthandProp, sides, cbWidth, ctx);
        } else {
            if (style._margin == null) {
                RectPropertySet result = newRectInstance(style, shorthandProp, sides, cbWidth, ctx);
                if (result.isAllZeros()) {
                    result = RectPropertySet.ALL_ZEROS;
                }
                style._margin = result;
            }

            return style._margin;
        }
    }

    private static RectPropertySet newRectInstance(CalculatedStyle style,
                                                   CSSName shorthand,
                                                   CSSName.CSSSideProperties sides,
                                                   float cbWidth,
                                                   CssContext ctx) {
        RectPropertySet rect;
        rect = RectPropertySet.newInstance(style,
                shorthand,
                sides,
                cbWidth,
                ctx);
        return rect;
    }

    private static BorderPropertySet getBorderProperty(CalculatedStyle style,
                                                       CssContext ctx) {
        if (style._border == null) {
            BorderPropertySet result = BorderPropertySet.newInstance(style, ctx);

            boolean allZeros = result.isAllZeros();
            if (allZeros && ! result.hasHidden() && !result.hasBorderRadius()) {
                result = BorderPropertySet.EMPTY_BORDER;
            }

            style._border = result;

            if (! allZeros && style._border.hasNegativeValues()) {
                style._border.resetNegativeValues();
            }
        }
        return style._border;
    }

    public static final int LEFT = 1;
    public static final int RIGHT = 2;

    public static final int TOP = 3;
    public static final int BOTTOM = 4;

    public int getMarginBorderPadding(
            CssContext cssCtx, int cbWidth, int which) {
        BorderPropertySet border = getBorder(cssCtx);
        RectPropertySet margin = getMarginRect(cbWidth, cssCtx);
        RectPropertySet padding = getPaddingRect(cbWidth, cssCtx);

        switch (which) {
            case LEFT:
                return (int) (margin.left() + border.left() + padding.left());
            case RIGHT:
                return (int) (margin.right() + border.right() + padding.right());
            case TOP:
                return (int) (margin.top() + border.top() + padding.top());
            case BOTTOM:
                return (int) (margin.bottom() + border.bottom() + padding.bottom());
            default:
                throw new IllegalArgumentException();
        }
    }

    public IdentValue getWhitespace() {
        return getIdent(CSSName.WHITE_SPACE);
    }

    public FSFont getFSFont(CssContext cssContext) {
        if (_FSFont == null) {
            _FSFont = cssContext.getFont(getFont(cssContext));
        }
        return _FSFont;
    }

    public FSFontMetrics getFSFontMetrics(CssContext c) {
        if (_FSFontMetrics == null) {
            _FSFontMetrics = c.getFSFontMetrics(getFSFont(c));
        }
        return _FSFontMetrics;
    }

    /**
     * Whether a word that does not fit on a line may break anywhere: <code>normal</code> or
     * <code>break-word</code>, which <code>overflow-wrap: anywhere</code> and the older
     * <code>word-break: break-word</code> also give.
     */
    public IdentValue getWordWrap() {
        return isIdent(CSSName.WORD_WRAP, IdentValue.NORMAL) &&
               !isIdent(CSSName.WORD_BREAK, IdentValue.BREAK_WORD) ?
                IdentValue.NORMAL : IdentValue.BREAK_WORD;
    }

    /**
     * Whether a line may break inside a word wherever it is full (CSS Text 3, 5.2).
     */
    public boolean isWordBreakAll() {
        return isIdent(CSSName.WORD_BREAK, IdentValue.BREAK_ALL);
    }

    public boolean isClearLeft() {
        IdentValue clear = getIdent(CSSName.CLEAR);
        return clear == IdentValue.LEFT || clear == IdentValue.BOTH;
    }

    public boolean isClearRight() {
        IdentValue clear = getIdent(CSSName.CLEAR);
        return clear == IdentValue.RIGHT || clear == IdentValue.BOTH;
    }

    public boolean isCleared() {
        return ! isIdent(CSSName.CLEAR, IdentValue.NONE);
    }

    public IdentValue getBackgroundRepeat(PropertyValue value) {
        return value.getIdentValue();
    }

    public boolean isInline() {
        return isIdent(CSSName.DISPLAY, IdentValue.INLINE) &&
                ! (isFloated() || isAbsolute() || isFixed() || isRunning());
    }

    public boolean isInlineBlock() {
        return isIdent(CSSName.DISPLAY, IdentValue.INLINE_BLOCK);
    }

    public boolean isTable() {
        return isIdent(CSSName.DISPLAY, IdentValue.TABLE);
    }

    public boolean isInlineTable() {
        return isIdent(CSSName.DISPLAY, IdentValue.INLINE_TABLE);
    }

    public boolean isTableCell() {
        return isIdent(CSSName.DISPLAY, IdentValue.TABLE_CELL);
    }

    public boolean isTableSection() {
        IdentValue display = getIdent(CSSName.DISPLAY);

        return display == IdentValue.TABLE_ROW_GROUP ||
                display == IdentValue.TABLE_HEADER_GROUP ||
                display == IdentValue.TABLE_FOOTER_GROUP;
    }

    public boolean isTableCaption() {
        return isIdent(CSSName.DISPLAY, IdentValue.TABLE_CAPTION);
    }

    public boolean isTableHeader() {
        return isIdent(CSSName.DISPLAY, IdentValue.TABLE_HEADER_GROUP);
    }

    public boolean isTableFooter() {
        return isIdent(CSSName.DISPLAY, IdentValue.TABLE_FOOTER_GROUP);
    }

    public boolean isTableRow() {
        return isIdent(CSSName.DISPLAY, IdentValue.TABLE_ROW);
    }

    public boolean isDisplayNone() {
        return isIdent(CSSName.DISPLAY, IdentValue.NONE);
    }

    public boolean isFlex() {
        return isIdent(CSSName.DISPLAY, IdentValue.FLEX);
    }

    public boolean isInlineFlex() {
        return isIdent(CSSName.DISPLAY, IdentValue.INLINE_FLEX);
    }

    public boolean isFlexContainer() {
        return isFlex() || isInlineFlex();
    }

    public boolean isSpecifiedAsBlock() {
        return isIdent(CSSName.DISPLAY, IdentValue.BLOCK);
    }

    public boolean isBlockEquivalent() {
        if (isFloated() || isAbsolute() || isFixed()) {
            return true;
        } else {
            IdentValue display = getIdent(CSSName.DISPLAY);
            if (display == IdentValue.INLINE) {
                return false;
            } else {
                return display == IdentValue.BLOCK || display == IdentValue.LIST_ITEM ||
                        display == IdentValue.RUN_IN || display == IdentValue.INLINE_BLOCK ||
                        display == IdentValue.FLEX || display == IdentValue.INLINE_FLEX ||
                        display == IdentValue.TABLE || display == IdentValue.INLINE_TABLE;
            }
        }
    }

    public boolean isLayedOutInInlineContext() {
        if (isFloated() || isAbsolute() || isFixed() || isRunning()) {
            return true;
        } else {
            IdentValue display = getIdent(CSSName.DISPLAY);
            return display == IdentValue.INLINE || display == IdentValue.INLINE_BLOCK ||
                    display == IdentValue.INLINE_TABLE || display == IdentValue.INLINE_FLEX;
        }
    }

    public boolean isNeedAutoMarginResolution() {
        return ! (isAbsolute() || isFixed() || isFloated() || isInlineBlock() || isInlineFlex());
    }

    public boolean isAbsolute() {
        return isIdent(CSSName.POSITION, IdentValue.ABSOLUTE);
    }

    public boolean isFixed() {
        return isIdent(CSSName.POSITION, IdentValue.FIXED);
    }

    public boolean isFloated() {
        IdentValue floatVal = getIdent(CSSName.FLOAT);
        return floatVal == IdentValue.LEFT || floatVal == IdentValue.RIGHT;
    }

    public boolean isFloatedLeft() {
        return isIdent(CSSName.FLOAT, IdentValue.LEFT);
    }

    public boolean isFloatedRight() {
        return isIdent(CSSName.FLOAT, IdentValue.RIGHT);
    }

    public boolean isFootnote() {
        return isIdent(CSSName.FLOAT, IdentValue.FOOTNOTE);
    }

    public boolean isFootnoteBody() {
        return isIdent(CSSName.DISPLAY, IdentValue.FS_FOOTNOTE_BODY);
    }

    public boolean isRelative() {
        return isIdent(CSSName.POSITION, IdentValue.RELATIVE);
    }

    public boolean isPostionedOrFloated() {
        return isAbsolute() || isFixed() || isFloated() || isRelative();
    }

    public boolean isPositioned() {
        return isAbsolute() || isFixed() || isRelative();
    }

    /**
     * @return whether the width is auto, or one of the keywords fit-content,
     * min-content and max-content, which start out as auto and are then shrunk to
     * the content, see {@link #getIntrinsicWidth()}.
     */
    public boolean isAutoWidth() {
        FSDerivedValue width = valueByName(CSSName.WIDTH);
        return width == IdentValue.AUTO || width == IdentValue.FIT_CONTENT ||
               width == IdentValue.MIN_CONTENT || width == IdentValue.MAX_CONTENT;
    }

    /**
     * @return fit-content, min-content or max-content when the width is one of
     * them, else null.
     */
    public IdentValue getIntrinsicWidth() {
        FSDerivedValue width = valueByName(CSSName.WIDTH);
        return width == IdentValue.FIT_CONTENT || width == IdentValue.MIN_CONTENT ||
               width == IdentValue.MAX_CONTENT ? (IdentValue) width : null;
    }

    public boolean isAbsoluteWidth() {
        return valueByName(CSSName.WIDTH).hasAbsoluteUnit();
    }

    public boolean isAutoHeight() {
        return isIdent(CSSName.HEIGHT, IdentValue.AUTO);
    }

    public boolean isAutoLeftMargin() {
        return isIdent(CSSName.MARGIN_LEFT, IdentValue.AUTO);
    }

    public boolean isAutoRightMargin() {
        return isIdent(CSSName.MARGIN_RIGHT, IdentValue.AUTO);
    }

    public boolean isAutoZIndex() {
        return isIdent(CSSName.Z_INDEX, IdentValue.AUTO);
    }

    public boolean establishesBFC() {
        if (hasColumns()) {
            return true;
        }
        
        FSDerivedValue value = valueByName(CSSName.POSITION);

        if (value instanceof FunctionValue) {  // running(header)
            return false;
        } else {
            IdentValue display = getIdent(CSSName.DISPLAY);
            IdentValue position = (IdentValue)value;

            return isFloated() ||
                    position == IdentValue.ABSOLUTE || position == IdentValue.FIXED ||
                    display == IdentValue.FLEX || display == IdentValue.INLINE_FLEX ||
                    display == IdentValue.INLINE_BLOCK || display == IdentValue.TABLE_CELL ||
                    ! isIdent(CSSName.OVERFLOW, IdentValue.VISIBLE);
        }
    }

    /**
     * @return whether transform or one of translate, rotate and scale is set.
     */
    public boolean hasTransform() {
        return !isIdent(CSSName.TRANSFORM, IdentValue.NONE) ||
               !isIdent(CSSName.TRANSLATE, IdentValue.NONE) ||
               !isIdent(CSSName.ROTATE, IdentValue.NONE) ||
               !isIdent(CSSName.SCALE, IdentValue.NONE);
    }

    /**
     * @return the transform functions to apply, in order: translate, rotate, scale and
     * then those of transform.
     */
    public List<PropertyValue> getTransformFunctions() {
        List<PropertyValue> result = new ArrayList<>();
        for (CSSName name : new CSSName[] { CSSName.TRANSLATE, CSSName.ROTATE, CSSName.SCALE, CSSName.TRANSFORM }) {
            FSDerivedValue value = valueByName(name);
            if (value instanceof ListValue) {
                result.addAll(((ListValue) value).getValues());
            }
        }
        return result;
    }

    public boolean requiresLayer() {
        if (isIdent(CSSName.DISPLAY, IdentValue.INLINE)) {
            // Layers must be block or block derived (including inline-block)
            // according to modern html standards.
            return false;
        }

        if (hasTransform()) {
            return true;
        }

        if (getOpacity() < 1f) {
            // Opacity applies to the element and its content as a group, which
            // makes it a stacking context (CSS Color 4, 3.2).
            return true;
        }

        FSDerivedValue value = valueByName(CSSName.POSITION);

        if (value instanceof FunctionValue) {  // running(header)
            return false;
        } else {
            IdentValue position = getIdent(CSSName.POSITION);

            if (position == IdentValue.ABSOLUTE ||
                    position == IdentValue.RELATIVE || position == IdentValue.FIXED) {
                return true;
            }

            IdentValue overflow = getIdent(CSSName.OVERFLOW);
            return (overflow == IdentValue.SCROLL || overflow == IdentValue.AUTO) &&
                    isOverflowApplies();
        }
    }

    public boolean isRunning() {
        FSDerivedValue value = valueByName(CSSName.POSITION);
        return value instanceof FunctionValue;
    }

    public String getRunningName() {
        FunctionValue value = (FunctionValue)valueByName(CSSName.POSITION);
        FSFunction function = value.getFunction();

        PropertyValue param = function.getParameters().get(0);

        return param.getStringValue();
    }

    public boolean isOverflowApplies() {
        IdentValue display = getIdent(CSSName.DISPLAY);
        return display == IdentValue.BLOCK || display == IdentValue.LIST_ITEM ||
                display == IdentValue.FLEX || display == IdentValue.INLINE_FLEX ||
                display == IdentValue.TABLE || display == IdentValue.INLINE_BLOCK ||
                display == IdentValue.TABLE_CELL;
    }

    public boolean isOverflowVisible() {
        return valueByName(CSSName.OVERFLOW) == IdentValue.VISIBLE;
    }

    public boolean isHorizontalBackgroundRepeat(PropertyValue value) {
        return value.getIdentValue() == IdentValue.REPEAT_X || value.getIdentValue() == IdentValue.REPEAT;
    }

    public boolean isVerticalBackgroundRepeat(PropertyValue value) {
        return value.getIdentValue() == IdentValue.REPEAT_Y || value.getIdentValue() == IdentValue.REPEAT;
    }

    public boolean isTopAuto() {
        return isIdent(CSSName.TOP, IdentValue.AUTO);

    }

    public boolean isBottomAuto() {
        return isIdent(CSSName.BOTTOM, IdentValue.AUTO);
    }

    public boolean isListItem() {
        return isIdent(CSSName.DISPLAY, IdentValue.LIST_ITEM);
    }
    
    public boolean hasColumns() {
        return !isFlexContainer() && !isIdent(CSSName.COLUMN_COUNT, IdentValue.AUTO) && asFloat(CSSName.COLUMN_COUNT) > 1;
    }
    
    public int columnCount() {
    	return (int) asFloat(CSSName.COLUMN_COUNT);
    }
    
    public int fsMaxOverflowPages() {
        return (int) asFloat(CSSName.FS_MAX_OVERFLOW_PAGES);
    }

	/**
     * Determine if the element is visible. This is normaly the case
     * if visibility == visible. Only when visibilty is
     * -fs-table-paginate-repeated-visible and we are in a repeated table header
     * the element will also be visible. This allows to only show an element in the table header
     * after a page break.
     * @param renderingContext null or the current renderingContext. If null,
     *                         then the -fs-table-paginate-repeated-visible logic
     *                         will not work.
	 * @param thisElement the element for which the visibility should be determined. Only required if
     * -fs-table-paginate-repeated-visible is specified.
     * @return true if the element is visible
     */
    public boolean isVisible(RenderingContext renderingContext, Box thisElement) {
        IdentValue val = getIdent(CSSName.VISIBILITY);
		if (val == IdentValue.VISIBLE)
			return true;
		if (renderingContext != null) {
			if (val == IdentValue.FS_TABLE_PAGINATE_REPEATED_VISIBLE) {
				/*
				 * We need to find the parent TableBox which has a
				 * ContentLimitContainer and can be repeated.
				 */
				Box parentElement = thisElement.getParent();
				while (parentElement != null
						&& !(parentElement.getStyle().isTable()
                                && ((TableBox) parentElement).hasContentLimitContainer()))
					parentElement = parentElement.getDocumentParent();

				if (parentElement != null) {
				    TableBox tableBox = (TableBox) parentElement;
                    return !tableBox.isTableRenderedOnFirstPage(renderingContext);
				}
			}
		}
        return false;
    }

    public boolean isForcePageBreakBefore() {
        return isForcedPageBreak(getIdent(CSSName.BREAK_BEFORE));
    }

    public boolean isForcePageBreakAfter() {
        return isForcedPageBreak(getIdent(CSSName.BREAK_AFTER));
    }

    /**
     * Whether a break-before or break-after value forces a page break.
     */
    public static boolean isForcedPageBreak(IdentValue val) {
        return val == IdentValue.PAGE || val == IdentValue.ALWAYS
                || val == IdentValue.LEFT || val == IdentValue.RIGHT;
    }

    /**
     * Whether a break-before, break-after or break-inside value avoids a page break.
     * <code>avoid-column</code> does not: it only avoids column breaks.
     */
    public static boolean isAvoidPageBreak(IdentValue val) {
        return val == IdentValue.AVOID || val == IdentValue.AVOID_PAGE;
    }
    
    public boolean isColumnBreakBefore() {
        return isIdent(CSSName.BREAK_BEFORE, IdentValue.COLUMN);
    }
    
    public boolean isColumnBreakAfter() {
        return isIdent(CSSName.BREAK_AFTER, IdentValue.COLUMN);
    }

    public boolean isAvoidPageBreakInside() {
        return isAvoidPageBreak(getIdent(CSSName.BREAK_INSIDE));
    }

    /**
     * This method derives a style for an anonymous child box with an overriden
     * value for the display property.
     * <br><br>
     * NOTE: All non-inherited properties of <code>this</code> will be lost as
     * the returned style is for a child box.
     */
    public CalculatedStyle createAnonymousStyle(IdentValue display) {
        return deriveStyle(CascadedStyle.createAnonymousStyle(display));
    }

    public boolean mayHaveFirstLine() {
        IdentValue display = getIdent(CSSName.DISPLAY);
        return display == IdentValue.BLOCK ||
                display == IdentValue.LIST_ITEM ||
                display == IdentValue.RUN_IN ||
                display == IdentValue.TABLE ||
                display == IdentValue.TABLE_CELL ||
                display == IdentValue.TABLE_CAPTION ||
                display == IdentValue.INLINE_BLOCK;
    }

    public boolean mayHaveFirstLetter() {
        IdentValue display = getIdent(CSSName.DISPLAY);
        return display == IdentValue.BLOCK ||
                display == IdentValue.LIST_ITEM ||
                display == IdentValue.TABLE_CELL ||
                display == IdentValue.TABLE_CAPTION ||
                display == IdentValue.INLINE_BLOCK;
    }

    public boolean isNonFlowContent() {
        return isFloated() || isAbsolute() || isFixed() || isRunning();
    }

    public boolean isMayCollapseMarginsWithChildren() {
        return isIdent(CSSName.OVERFLOW, IdentValue.VISIBLE) &&
                ! (isFloated() || isAbsolute() || isFixed() || isInlineBlock() || isFlexContainer());
    }

    public boolean isAbsFixedOrInlineBlockEquiv() {
        return isAbsolute() || isFixed() || isInlineBlock() || isInlineTable() || isInlineFlex();
    }

    public boolean isMaxWidthNone() {
        return isIdent(CSSName.MAX_WIDTH, IdentValue.NONE);
    }

    public boolean isMaxHeightNone() {
        return isIdent(CSSName.MAX_HEIGHT, IdentValue.NONE);
    }

    public boolean isImageRenderingPixelated() {
        return isIdent(CSSName.IMAGE_RENDERING, IdentValue.PIXELATED) || isIdent(CSSName.IMAGE_RENDERING, IdentValue.CRISP_EDGES);
    }
    public boolean isImageRenderingInterpolate(){
        return !isImageRenderingPixelated();
    }

    /**
     * @return whether images keep the orientation they are stored in, ignoring the one
     * in their EXIF data (image-orientation: none).
     */
    /**
     * @return the preferred ratio of width to height from aspect-ratio: 0 for auto,
     * negative for "auto ratio", whose ratio an image's own ratio overrides.
     */
    public float getAspectRatio() {
        FSDerivedValue value = valueByName(CSSName.ASPECT_RATIO);
        return value instanceof IdentValue ? 0 : value.asFloat();
    }

    public boolean isImageOrientationNone() {
        return isIdent(CSSName.IMAGE_ORIENTATION, IdentValue.NONE);
    }

    /**
     * @return image as image-orientation asks for it to be shown.
     */
    public FSImage applyImageOrientation(FSImage image) {
        return image != null && isImageOrientationNone() ? image.withoutImageOrientation() : image;
    }

    public int getMinWidth(CssContext c, int cbWidth) {
        if (isIdent(CSSName.MIN_WIDTH, IdentValue.AUTO)) {
            return 0;
        }
        return (int) getFloatPropertyProportionalTo(CSSName.MIN_WIDTH, cbWidth, c);
    }

    public int getMaxWidth(CssContext c, int cbWidth) {
        return (int) getFloatPropertyProportionalTo(CSSName.MAX_WIDTH, cbWidth, c);
    }

    public int getMinHeight(CssContext c, int cbHeight) {
        if (isIdent(CSSName.MIN_HEIGHT, IdentValue.AUTO)) {
            return 0;
        }
        return (int) getFloatPropertyProportionalTo(CSSName.MIN_HEIGHT, cbHeight, c);
    }

    public int getMaxHeight(CssContext c, int cbHeight) {
        return (int) getFloatPropertyProportionalTo(CSSName.MAX_HEIGHT, cbHeight, c);
    }

    public boolean isCollapseBorders() {
    	// The second part of this condition was commented out by @danfickle because seems unneccessary
    	// See https://github.com/danfickle/openhtmltopdf/issues/97
    	
        return isIdent(CSSName.BORDER_COLLAPSE, IdentValue.COLLAPSE); // && ! isPaginateTable();
    }

    public int getBorderHSpacing(CssContext c) {
        return isCollapseBorders() ? 0 : (int) getFloatPropertyProportionalTo(CSSName.FS_BORDER_SPACING_HORIZONTAL, 0, c);
    }

    public int getBorderVSpacing(CssContext c) {
        return isCollapseBorders() ? 0 : (int) getFloatPropertyProportionalTo(CSSName.FS_BORDER_SPACING_VERTICAL, 0, c);
    }

    /**
     * The largest rowspan HTML allows; larger values are clamped to it (HTML, 4.9.12
     * Processing model). Keeps a huge rowspan from allocating a grid row per spanned row.
     */
    public static final int MAX_ROWSPAN = 65534;

    /**
     * The largest colspan HTML allows; larger values are clamped to it.
     */
    public static final int MAX_COLSPAN = 1000;

    public int getRowSpan() {
        int result = (int) asFloat(CSSName.FS_ROWSPAN);
        return result > 0 ? Math.min(result, MAX_ROWSPAN) : 1;
    }

    public int getColSpan() {
        int result = (int) asFloat(CSSName.FS_COLSPAN);
        return result > 0 ? Math.min(result, MAX_COLSPAN) : 1;
    }

    public float getFSPageBreakMinHeight(CssContext c){
        return getFloatPropertyProportionalTo(CSSName.FS_PAGE_BREAK_MIN_HEIGHT, 0, c);
    }

    public Length asLength(CssContext c, CSSName cssName) {
        Length result = new Length();

        FSDerivedValue value = valueByName(cssName);
        if (value instanceof LengthValue && ((LengthValue) value).getCalc() != null &&
            ((LengthValue) value).getCalc().hasPercentage()) {
            // Neither a fixed length nor a plain percentage: left as auto.
            return result;
        }

        if (value instanceof LengthValue || value instanceof NumberValue) {
            if (value.hasAbsoluteUnit()) {
                result.setValue((int) value.getFloatProportionalTo(cssName, 0, c));
                result.setType(Length.FIXED);
            } else {
                result.setValue((int) value.asFloat());
                result.setType(Length.PERCENT);
            }
        }

        return result;
    }

    public boolean isShowEmptyCells() {
        return isCollapseBorders() || isIdent(CSSName.EMPTY_CELLS, IdentValue.SHOW);
    }

    public List<IdentValue> getTextDecorations() {
        FSDerivedValue value = valueByName(CSSName.TEXT_DECORATION);
        if (value == IdentValue.NONE) {
            return null;
        } else {
            List<PropertyValue> idents = ((ListValue) value).getValues();
            return idents.stream()
                    .map(val -> (IdentValue) DerivedValueFactory.newDerivedValue(this, CSSName.TEXT_DECORATION, val))
                    .collect(Collectors.toList());
        }
    }

    /**
     * The color to paint the text decoration in, set either with the
     * <code>text-decoration-color</code> longhand or as part of the
     * <code>text-decoration</code> shorthand (eg.
     * <code>text-decoration: underline red;</code>).
     *
     * <p>Returns <code>null</code> for the initial value,
     * <code>currentcolor</code>, meaning the decoration takes the element's own
     * text color.</p>
     */
    public FSColor getTextDecorationColor() {
        if (valueByName(CSSName.TEXT_DECORATION_COLOR) == IdentValue.CURRENT_COLOR) {
            return null;
        }

        return asColor(CSSName.TEXT_DECORATION_COLOR);
    }

    public IdentValue getTextUnderlinePosition() {
        return getIdent(CSSName.TEXT_UNDERLINE_POSITION);
    }

    public FSDerivedValue getTextUnderlineOffset() {
        return valueByName(CSSName.TEXT_UNDERLINE_OFFSET);
    }

    public Cursor getCursor() {
        FSDerivedValue value = valueByName(CSSName.CURSOR);

        if (value == IdentValue.AUTO || value == IdentValue.DEFAULT) {
            return Cursor.getDefaultCursor();
        } else if (value == IdentValue.CROSSHAIR) {
            return Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR);
        } else if (value == IdentValue.POINTER) {
            return Cursor.getPredefinedCursor(Cursor.HAND_CURSOR);
        } else if (value == IdentValue.MOVE) {
            return Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR);
        } else if (value == IdentValue.E_RESIZE) {
            return Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR);
        } else if (value == IdentValue.NE_RESIZE) {
            return Cursor.getPredefinedCursor(Cursor.NE_RESIZE_CURSOR);
        } else if (value == IdentValue.NW_RESIZE) {
            return Cursor.getPredefinedCursor(Cursor.NW_RESIZE_CURSOR);
        } else if (value == IdentValue.N_RESIZE) {
            return Cursor.getPredefinedCursor(Cursor.N_RESIZE_CURSOR);
        } else if (value == IdentValue.SE_RESIZE) {
            return Cursor.getPredefinedCursor(Cursor.SE_RESIZE_CURSOR);
        } else if (value == IdentValue.SW_RESIZE) {
            return Cursor.getPredefinedCursor(Cursor.SW_RESIZE_CURSOR);
        } else if (value == IdentValue.S_RESIZE) {
            return Cursor.getPredefinedCursor(Cursor.S_RESIZE_CURSOR);
        } else if (value == IdentValue.W_RESIZE) {
            return Cursor.getPredefinedCursor(Cursor.W_RESIZE_CURSOR);
        } else if (value == IdentValue.TEXT) {
            return Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR);
        } else if (value == IdentValue.WAIT) {
            return Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR);
        } else if (value == IdentValue.HELP) {
            // We don't have a cursor for this by default, maybe we need
            // a custom one for this (but I don't like it).
            return Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR);
        } else if (value == IdentValue.PROGRESS) {
            // We don't have a cursor for this by default, maybe we need
            // a custom one for this (but I don't like it).
            return Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR);
        }

        return null;
    }

    public boolean isPaginateTable() {
        return isIdent(CSSName.FS_TABLE_PAGINATE, IdentValue.PAGINATE);
    }

    public boolean isTextJustify() {
        return isIdent(CSSName.TEXT_ALIGN, IdentValue.JUSTIFY) &&
                ! (isIdent(CSSName.WHITE_SPACE, IdentValue.PRE) ||
                        isIdent(CSSName.WHITE_SPACE, IdentValue.PRE_LINE));
    }

    public IdentValue getTextAlign() {
        return getIdent(CSSName.TEXT_ALIGN);
    }


    public boolean isListMarkerInside() {
        return isIdent(CSSName.LIST_STYLE_POSITION, IdentValue.INSIDE);
    }

    public boolean isKeepWithInline() {
        return isIdent(CSSName.FS_KEEP_WITH_INLINE, IdentValue.KEEP);
    }

    public boolean isDynamicAutoWidth() {
        return isIdent(CSSName.FS_DYNAMIC_AUTO_WIDTH, IdentValue.DYNAMIC);
    }

    public boolean isDynamicAutoWidthApplicable() {
        return isDynamicAutoWidth() && isAutoWidth() && ! isCanBeShrunkToFit();
    }

    public boolean isCanBeShrunkToFit() {
        return isInlineBlock() || isInlineFlex() || isFloated() || isAbsolute() || isFixed();
    }
    
    public boolean isDirectionLTR() {
    	return isIdent(CSSName.DIRECTION, IdentValue.LTR);
    }
    
    public boolean isDirectionRTL() {
    	return isIdent(CSSName.DIRECTION, IdentValue.RTL);
    }
    
    public boolean isDirectionAuto() {
    	return isIdent(CSSName.DIRECTION, IdentValue.AUTO);
    }

	public IdentValue getDirection() {
        // note: if a 'dir' attribute is used on an HTML element, this method will return IdentValue.AUTO for it,
        // even though 'auto' is not a permitted value for the 'direction' CSS property.
		return getIdent(CSSName.DIRECTION);
	}
	
	public boolean hasLetterSpacing() {
	    return !isIdent(CSSName.LETTER_SPACING, IdentValue.NORMAL);
	}

	public boolean hasWordSpacing() {
	    return !isIdent(CSSName.WORD_SPACING, IdentValue.NORMAL);
	}
	
	public boolean isParagraphContainerForBidi() {
		IdentValue display = getIdent(CSSName.DISPLAY);
		
		return (display != IdentValue.INLINE &&
				display != IdentValue.INLINE_BLOCK &&
				display != IdentValue.INLINE_TABLE) ||
				isNonFlowContent();
	}
	
	/**
	 * @return true for border-box, false for content-box.
	 */
    public boolean isBorderBox() {
        return isIdent(CSSName.BOX_SIZING, IdentValue.BORDER_BOX);
    }
	
	/**
	 * Aims to get the correct resolved max-width for a box in dots unit.
	 * Returns -1 if there is no max-width defined.
	 * Assumptions: box has a containing block.
	 */
	public static int getCSSMaxWidth(CssContext c, Box box) {
		if (box.getStyle().isMaxWidthNone()) {
			return -1;
		}
		
	    return box.getStyle().getMaxWidth(c, box.getContainingBlock().getContentWidth());
	}

	/**
	 * Aims to get the correct resolved max-height for a box in dots unit.
	 * returns -1 if there is no max-height defined.
	 * Assumptions: box has a containing block.
	 */
	public static int getCSSMaxHeight(CssContext c, Box box) {
		if (box.getStyle().isMaxHeightNone()) {
			return -1;
		}
		
		Length cssMaxHeight = box.getStyle().asLength(c, CSSName.MAX_HEIGHT);

		/* 	MDN says:
		 *  The percentage is calculated with respect to the height of the generated box's containing block.
		 *  If the height of the containing block is not specified explicitly (i.e., it depends on content height),
		 *  and this element is not absolutely positioned, the percentage value is treated as none.*/
		
		if (cssMaxHeight.isPercent() &&
			box.getContainingBlock().getStyle().hasAbsoluteUnit(CSSName.HEIGHT)) {
			return (int) (cssMaxHeight.value() * box.getContainingBlock().getStyle().asLength(c, CSSName.HEIGHT).value() / 100f);
		} else if (cssMaxHeight.isPercent()) {
			return -1;
		} else {
			return (int) cssMaxHeight.value();
		}
	}

    public boolean isHasBackground() {
        return !isIdent(CSSName.BACKGROUND_COLOR, IdentValue.TRANSPARENT) ||
               isHasBackgroundImage();
    }

    public boolean isHasBackgroundImage() {
        List<PropertyValue> backgroundImages = ((ListValue) valueByName(CSSName.BACKGROUND_IMAGE)).getValues();

        if (backgroundImages.size() == 1) {
            return backgroundImages.get(0).getIdentValue() != IdentValue.NONE;
        } else {
            return backgroundImages.stream().anyMatch(val -> val.getIdentValue() != IdentValue.NONE);
        }
    }

    public enum BackgroundImageType {
        URI, GRADIENT, NONE;
    }

    public static class BackgroundContainer {
        public BackgroundImageType type;
        public PropertyValue imageGradientOrNone;

        public BackgroundPosition backgroundPosition;
        public BackgroundSize backgroundSize;
        public PropertyValue backgroundRepeat;
    }

    public boolean isLinearGradient(PropertyValue value) {
        return value.getPropertyValueType() == PropertyValue.VALUE_TYPE_FUNCTION &&
               (Objects.equals(value.getFunction().getName(), "linear-gradient") ||
                Objects.equals(value.getFunction().getName(), "repeating-linear-gradient"));
    }

    public boolean isRadialGradient(PropertyValue value) {
        return value.getPropertyValueType() == PropertyValue.VALUE_TYPE_FUNCTION &&
               (Objects.equals(value.getFunction().getName(), "radial-gradient") ||
                Objects.equals(value.getFunction().getName(), "repeating-radial-gradient"));
    }

    /**
     * @return whether name is one of the gradient functions supported as an image.
     */
    public static boolean isGradientFunction(String name) {
        return "linear-gradient".equals(name) || "repeating-linear-gradient".equals(name) ||
               "radial-gradient".equals(name) || "repeating-radial-gradient".equals(name);
    }

    public FSRadialGradient getRadialGradient(
            PropertyValue value, CssContext cssContext, int boxWidth, int boxHeight) {
        if (!isRadialGradient(value)) {
            return null;
        }
        return new FSRadialGradient(this, value.getFunction(), boxWidth, boxHeight, cssContext);
    }

    public FSLinearGradient getLinearGradient(
            PropertyValue value, CssContext cssContext, int boxWidth, int boxHeight) {

        if (!isLinearGradient(value)) {
            return null;
        }

        return new FSLinearGradient(this, value.getFunction(), boxWidth, boxHeight, cssContext);
    }

    /**
     * Gets the values of the background properties and combines in a list
     * of BackgroundContainer values.
     */
    @WebDoc(WebDocLocations.CSS_BACKGROUND_PROPERTIES)
    public List<BackgroundContainer> getBackgroundImages() {
        List<PropertyValue> images = ((ListValue) valueByName(CSSName.BACKGROUND_IMAGE)).getValues();
        List<PropertyValue> positions = ((ListValue) valueByName(CSSName.BACKGROUND_POSITION)).getValues();
        List<PropertyValue> repeats = ((ListValue) valueByName(CSSName.BACKGROUND_REPEAT)).getValues();
        List<PropertyValue> sizes = ((ListValue) valueByName(CSSName.BACKGROUND_SIZE)).getValues();

        assert positions.size() % 2 == 0;
        assert sizes.size() % 2 == 0;

        List<BackgroundPosition> posPairs = new ArrayList<>(positions.size() / 2);
        for (int i = 0; i < positions.size(); i += 2) {
            posPairs.add(new BackgroundPosition(positions.get(i), positions.get(i + 1)));
        }

        List<BackgroundSize> sizePairs = new ArrayList<>(sizes.size() / 2);
        for (int i = 0; i < sizes.size(); i += 2) {
            sizePairs.add(new BackgroundSize(sizes.get(i), sizes.get(i + 1)));
        }

        List<BackgroundContainer> backgrounds = new ArrayList<>(images.size());

        for (int i = 0; i < images.size(); i++) {
            BackgroundContainer bg = new BackgroundContainer();
            PropertyValue img = images.get(i);

            if (isLinearGradient(img) || isRadialGradient(img)) {
                bg.type = BackgroundImageType.GRADIENT;
            } else if (img.getIdentValue() == IdentValue.NONE) {
                bg.type = BackgroundImageType.NONE;
            } else {
                bg.type = BackgroundImageType.URI;
            }

            bg.imageGradientOrNone = img;

            // If less background-position values are provided than images,
            // they must repeat.
            bg.backgroundPosition = posPairs.get(i % posPairs.size());
            bg.backgroundSize = sizePairs.get(i % sizePairs.size());
            bg.backgroundRepeat = repeats.get(i % repeats.size());

            backgrounds.add(bg);
        }

        // Pre-reverse the images, from back to front.
        Collections.reverse(backgrounds);
        return backgrounds;
    }
}
