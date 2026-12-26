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
package com.openhtmltopdf.css.parser;

import com.openhtmltopdf.css.parser.property.AbstractPropertyBuilder;

import com.openhtmltopdf.css.constants.CSSName;
import com.openhtmltopdf.css.constants.IdentValue;
import com.openhtmltopdf.css.constants.MarginBoxName;
import com.openhtmltopdf.css.constants.SVGProperty;
import com.openhtmltopdf.css.extend.TreeResolver;
import com.openhtmltopdf.css.newmatch.ComplexSelector;
import com.openhtmltopdf.css.newmatch.Selector;
import com.openhtmltopdf.css.parser.property.PropertyBuilder;
import com.openhtmltopdf.css.sheet.*;
import com.openhtmltopdf.util.LogMessageId;
import com.openhtmltopdf.util.ThreadCtx;
import com.openhtmltopdf.util.XRLog;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.util.*;
import java.util.logging.Level;

public class CSSParser {
    private static final Set<String> SUPPORTED_PSEUDO_ELEMENTS;
    private static final Set<String> CSS21_PSEUDO_ELEMENTS;

    static {
        SUPPORTED_PSEUDO_ELEMENTS = new HashSet<>();
        SUPPORTED_PSEUDO_ELEMENTS.add("first-line");
        SUPPORTED_PSEUDO_ELEMENTS.add("first-letter");
        SUPPORTED_PSEUDO_ELEMENTS.add("before");
        SUPPORTED_PSEUDO_ELEMENTS.add("after");
        SUPPORTED_PSEUDO_ELEMENTS.add("marker");

        SUPPORTED_PSEUDO_ELEMENTS.add("footnote-call");
        SUPPORTED_PSEUDO_ELEMENTS.add("footnote-marker");

        CSS21_PSEUDO_ELEMENTS = new HashSet<>();
        CSS21_PSEUDO_ELEMENTS.add("first-line");
        CSS21_PSEUDO_ELEMENTS.add("first-letter");
        CSS21_PSEUDO_ELEMENTS.add("before");
        CSS21_PSEUDO_ELEMENTS.add("after");
    }

    private Token _saved;
    private Lexer _lexer;

    private CSSErrorHandler _errorHandler;
    private String _URI;

    /** The full name of the cascade layer whose block is being parsed, or null. */
    private String _layer;

    /** Numbers the anonymous cascade layers, which are all distinct. */
    private static final java.util.concurrent.atomic.AtomicInteger ANONYMOUS_LAYERS =
            new java.util.concurrent.atomic.AtomicInteger();

    private Map<String, String> _namespaces = new HashMap<>();
    private boolean _supportCMYKColors;

    /**
     * How deep functions, parentheses, factors of a product, selector functions and
     * the compound selectors of a selector may nest. Parsing and matching recurse
     * per level; 64 is far beyond real style sheets and well within a default stack.
     */
    private static final int MAX_NESTING = 64;

    /** The current nesting, see {@link #MAX_NESTING}. */
    private int _nesting;

    /** Whether the argument of a :has() is being parsed. */
    private boolean _inHas;

    public CSSParser(CSSErrorHandler errorHandler) {
        _lexer = new Lexer(new StringReader(""));
        _errorHandler = errorHandler;
    }

    public Stylesheet parseStylesheet(String uri, int origin, Reader reader) throws IOException {
        _URI = uri;
        reset(reader);

        Stylesheet stylesheet = new Stylesheet(uri, origin);
        _layer = null;
        stylesheet(stylesheet);

        return stylesheet;
    }

    public Ruleset parseDeclaration(int origin, String text) {
        try {
            _URI = ThreadCtx.get().sharedContext().getBaseURL();
            reset(new StringReader(text));

            skip_whitespace();

            Ruleset result = new Ruleset(origin);

            try {
                declaration_list(result, true, false, false);
            } catch (CSSParseException e) {
                // ignore, already handled
            }

            return result;
        } catch (IOException e) {
            // "Shouldn't" happen
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    public PropertyValue parsePropertyValue(CSSName cssName, int origin, String expr) {
        _URI = cssName + " property value";
        try {
            reset(new StringReader(expr));
            List<PropertyValue> values = expr(
                    cssName == CSSName.FONT_FAMILY ||
                            cssName == CSSName.FONT_SHORTHAND ||
                            cssName == CSSName.FS_PDF_FONT_ENCODING);

            PropertyBuilder builder = CSSName.getPropertyBuilder(cssName);
            List<PropertyDeclaration> props;
            try {
                props = builder.buildDeclarations(cssName, values, origin, false);
            } catch (CSSParseException e) {
                e.setLine(getCurrentLine());
                throw e;
            }

            if (props.size() != 1) {
                throw new CSSParseException(
                        "Builder created " + props.size() + "properties, expected 1", getCurrentLine());
            }

            PropertyDeclaration decl = props.get(0);

            return (PropertyValue) decl.getValue();
        } catch (IOException e) {
            // "Shouldn't" happen
            throw new RuntimeException(e.getMessage(), e);
        } catch (CSSParseException e) {
            error(e, "property value", false);
            return null;
        }
    }

    //    stylesheet
//    : [ CHARSET_SYM S* STRING S* ';' ]?
//      [S|CDO|CDC]* [ import [S|CDO|CDC]* ]*
//      [ namespace [S|CDO|CDC]* ]*
//      [ [ ruleset | media | page | font_face ] [S|CDO|CDC]* ]*
    private void stylesheet(Stylesheet stylesheet) throws IOException {
        //System.out.println("stylesheet()");
        Token token = nextWithSave();
        try {
            /* March 2024: https://archive.is/MRe2d
            "The @charset rule must be the first element in the style sheet and not be preceded by any character" */
            if (token == Token.TK_CHARSET_SYM) {
                try {
                    token = next();
                    skip_whitespace();
                    token = next();
                    if (token == Token.TK_STRING) {
                        /* String charset = getTokenValue(t); */

                        skip_whitespace();
                        token = next();
                        if (token != Token.TK_SEMICOLON) {
                            save(token);
                            throw new CSSParseException(token, Token.TK_SEMICOLON, getCurrentLine());
                        }

                        // Do something
                    } else {
                        save(token);
                        throw new CSSParseException(token, Token.TK_STRING, getCurrentLine());
                    }
                } catch (CSSParseException e) {
                    error(e, "@charset rule", true);
                    recover(false, false);
                }
            }
            skip_whitespace_and_cdocdc();

            /* March 2024: https://archive.ph/tMcxr
            "An @import rule must be defined at the top of the stylesheet, before any other at-rule (except @charset and @layer) and style declarations, or it will be ignored." */
            // An @layer statement may come before and between the @import rules (CSS
            // Cascade 5, 6.4.2); an @layer block ends them, as any other rule does.
            boolean layerBlock = false;
            while (!layerBlock) {
                token = nextWithSave();
                if (token == Token.TK_IMPORT_SYM) {
                    import_rule(stylesheet);
                    skip_whitespace_and_cdocdc();
                } else if (isLayerRule(token)) {
                    layerBlock = !layer(stylesheet);
                    skip_whitespace_and_cdocdc();
                } else {
                    break;
                }
            }

            /* March 2024: https://archive.is/Yreun
            "Any @namespace rules must follow all @charset and @import rules, and precede all other at-rules and style declarations in a style sheet." */
            while (!layerBlock) {
                token = nextWithSave();
                if (token == Token.TK_NAMESPACE_SYM) {
                    namespace();
                    skip_whitespace_and_cdocdc();
                } else {
                    break;
                }
            }

            while (true) {
                token = nextWithSave();
                if (token == Token.TK_EOF) {
                    break;
                }
                switch (token.getType()) {
                    case Token.PAGE_SYM:
                        page(stylesheet);
                        break;
                    case Token.MEDIA_SYM:
                        media(stylesheet);
                        break;
                    case Token.FONT_FACE_SYM:
                        font_face(stylesheet);
                        break;
                    case Token.IMPORT_SYM:
                        next();
                        error(new CSSParseException("@import not allowed here", getCurrentLine()),
                                "@import rule", true);
                        recover(false, false);
                        break;
                    case Token.NAMESPACE_SYM:
                        next();
                        error(new CSSParseException("@namespace not allowed here", getCurrentLine()),
                                "@namespace rule", true);
                        recover(false, false);
                        break;
                    case Token.AT_RULE:
                        if (isLayerRule(token)) {
                            layer(stylesheet);
                            break;
                        } else if (isSupportsRule(token)) {
                            supports(stylesheet, stylesheet);
                            break;
                        }
                        next();
                        error(new CSSParseException(
                                "Invalid at-rule", getCurrentLine()), "at-rule", true);
                        recover(false, false);
                        break;
                    default:
                        ruleset(stylesheet);
                }
                skip_whitespace_and_cdocdc();
            }
        } catch (CSSParseException e) {
            // "shouldn't" happen
            if (!e.isCallerNotified()) {
                error(e, "stylesheet", false);
            }
        }
    }

    /**
     * Whether this token, just read, is the start of an <code>@layer</code> rule.
     */
    private boolean isLayerRule(Token t) {
        return t.getType() == Token.AT_RULE && "layer".equals(getTokenValue(t));
    }

    /**
     * The longest full name of a layer, with the names of the layers around it. Every
     * nested block keeps its own copy of the name, so a long name around many nested
     * blocks would otherwise take memory of their product.
     */
    private static int maxLayerNameLength() {
        return ThreadCtx.limits().getMaxLayerNameLength();
    }

    /**
     * Qualifies a layer name like {@link Selector#qualifyLayer(String, String)}, and rejects
     * the rule if the result is too long. The token <code>t</code> that ends the rule's
     * prelude is put back, so that error recovery skips the whole rule.
     */
    private String qualifyLayer(String outer, String name, Token t) {
        String qualified = Selector.qualifyLayer(outer, name);
        if (qualified != null && qualified.length() > maxLayerNameLength()) {
            save(t);
        }
        return checkLayerLength(qualified);
    }

    /**
     * Rejects the rule being parsed if this full layer name is longer than the limit.
     */
    private String checkLayerLength(String qualified) {
        if (qualified != null && qualified.length() > maxLayerNameLength()) {
            throw new CSSParseException(
                "A layer name, with the layers around it, may not be longer than " +
                maxLayerNameLength() + " characters", getCurrentLine());
        }
        return qualified;
    }

    //  layer
    //  : LAYER_SYM S* layer_name [ COMMA S* layer_name ]* ';' S*
    //  | LAYER_SYM S* layer_name? LBRACE S* [ rule S* ]* '}' S*
    //  ;
    /**
     * Parses an <code>@layer</code> statement, which names layers, or block, whose rules
     * are in the layer it names, or in a new anonymous one (CSS Cascade 5, 6.4.2).
     *
     * @return whether it was a statement
     */
    private boolean layer(Stylesheet stylesheet) throws IOException {
        next();
        try {
            skip_whitespace();
            List<String> names = new ArrayList<>();
            Token t = nextWithSave();
            if (t == Token.TK_IDENT) {
                names.add(layerName());
                while (true) {
                    skip_whitespace();
                    t = nextWithSave();
                    if (t != Token.TK_COMMA) {
                        break;
                    }
                    next();
                    skip_whitespace();
                    names.add(layerName());
                }
            }

            t = next();
            if (t == Token.TK_SEMICOLON && !names.isEmpty()) {
                List<String> full = new ArrayList<>();
                for (String name : names) {
                    full.add(qualifyLayer(_layer, name, t));
                }
                stylesheet.addContent(new LayerStatement(full));
                skip_whitespace();
                return true;
            } else if (t == Token.TK_LBRACE && names.size() <= 1) {
                String outer = _layer;
                String qualified = qualifyLayer(outer, names.isEmpty() ? anonymousLayerName() : names.get(0), t);
                // Each nested block recurses; the layer name limit may be raised.
                try {
                    enterNesting();
                } catch (CSSParseException e) {
                    save(t);
                    throw e;
                }
                _layer = qualified;
                stylesheet.addContent(new LayerStatement(Collections.singletonList(_layer)));
                try {
                    layerBlockContents(stylesheet);
                } finally {
                    _layer = outer;
                    leaveNesting(1);
                }
                return false;
            } else {
                save(t);
                throw new CSSParseException(t, names.size() > 1 ?
                        new Token[] { Token.TK_SEMICOLON } :
                        new Token[] { Token.TK_SEMICOLON, Token.TK_LBRACE }, getCurrentLine());
            }
        } catch (CSSParseException e) {
            error(e, "@layer rule", true);
            recover(false, false);
            return true;
        }
    }

    private boolean isSupportsRule(Token t) {
        return t.getType() == Token.AT_RULE && "supports".equals(getTokenValue(t));
    }

    //  supports
    //  : SUPPORTS_SYM S* condition LBRACE S* [ rule S* ]* '}' S*
    //  ;
    /**
     * Parses an <code>@supports</code> rule (CSS Conditional 3, 6): its rules are used if
     * the condition holds here, and skipped if not.
     *
     * @param container where the rules go: the style sheet, or the <code>@media</code> rule
     * the block is in, which takes only style rules
     */
    private void supports(Stylesheet stylesheet, RulesetContainer container) throws IOException {
        next();
        try {
            List<SupportsCondition.Part> condition = new ArrayList<>();
            Token t;
            while (true) {
                t = next();
                if (t == Token.TK_LBRACE) {
                    break;
                } else if (t == Token.TK_EOF || t == Token.TK_SEMICOLON || t == Token.TK_RBRACE) {
                    save(t);
                    throw new CSSParseException(t, Token.TK_LBRACE, getCurrentLine());
                }
                condition.add(new SupportsCondition.Part(t, getRawTokenValue()));
            }

            boolean supported;
            try {
                supported = isSupported(condition);
                enterNesting();
            } catch (CSSParseException e) {
                save(t);
                throw e;
            }
            try {
                if (!supported) {
                    save(t);
                    recover(true, false);
                } else if (container == stylesheet) {
                    layerBlockContents(stylesheet);
                } else {
                    supportsInMedia(stylesheet, container);
                }
            } finally {
                leaveNesting(1);
            }
        } catch (CSSParseException e) {
            error(e, "@supports rule", true);
            recover(false, false);
        }
    }

    private void supportsInMedia(Stylesheet stylesheet, RulesetContainer container) throws IOException {
        skip_whitespace();
        while (true) {
            Token t = nextWithSave();
            if (t == Token.TK_EOF) {
                return;
            } else if (t == Token.TK_RBRACE) {
                next();
                skip_whitespace();
                return;
            } else if (isSupportsRule(t)) {
                supports(stylesheet, container);
            } else {
                ruleset(container);
            }
        }
    }

    private boolean isSupported(List<SupportsCondition.Part> condition) {
        try {
            return new SupportsCondition(condition, isSupportCMYKColors(), MAX_NESTING).isTrue();
        } catch (CSSParseException e) {
            e.setLine(getCurrentLine());
            throw e;
        }
    }

    /**
     * The rules of a block that may hold any of them, such as that of <code>@layer</code>,
     * up to and including its closing brace.
     */
    private void layerBlockContents(Stylesheet stylesheet) throws IOException {
        skip_whitespace();
        while (true) {
            Token t = nextWithSave();
            if (t == Token.TK_EOF) {
                return;
            }
            switch (t.getType()) {
                case Token.RBRACE:
                    next();
                    skip_whitespace();
                    return;
                case Token.MEDIA_SYM:
                    media(stylesheet);
                    break;
                case Token.PAGE_SYM:
                    page(stylesheet);
                    break;
                case Token.FONT_FACE_SYM:
                    font_face(stylesheet);
                    break;
                case Token.AT_RULE:
                    if (isLayerRule(t)) {
                        layer(stylesheet);
                        break;
                    } else if (isSupportsRule(t)) {
                        supports(stylesheet, stylesheet);
                        break;
                    }
                    next();
                    error(new CSSParseException("Invalid at-rule", getCurrentLine()), "at-rule", true);
                    recover(false, false);
                    break;
                default:
                    ruleset(stylesheet);
            }
            skip_whitespace();
        }
    }

    //  layer_name
    //  : IDENT [ '.' IDENT ]*
    //  ;
    private String layerName() throws IOException {
        Token t = next();
        if (t != Token.TK_IDENT) {
            save(t);
            throw new CSSParseException(t, Token.TK_IDENT, getCurrentLine());
        }
        StringBuilder name = new StringBuilder(getTokenValue(t, true));
        while (true) {
            t = nextWithSave();
            if (t != Token.TK_PERIOD) {
                return name.toString();
            }
            next();
            t = next();
            if (t != Token.TK_IDENT) {
                save(t);
                throw new CSSParseException(t, Token.TK_IDENT, getCurrentLine());
            }
            name.append('.').append(getTokenValue(t, true));
        }
    }

    private static String anonymousLayerName() {
        // Not a valid identifier, so it never meets a named layer.
        return "#anonymous-" + ANONYMOUS_LAYERS.incrementAndGet();
    }

    //  import
//  : IMPORT_SYM S*
//    [STRING|URI] S* [ medium [ COMMA S* medium]* ]? ';' S*
//  ;
    private void import_rule(Stylesheet stylesheet) throws IOException {
        //System.out.println("import()");
        try {
            Token t = next();
            if (t == Token.TK_IMPORT_SYM) {
                StylesheetInfo info = new StylesheetInfo();
                boolean supported = true;
                info.setOrigin(stylesheet.getOrigin());
                info.setType("text/css");

                skip_whitespace();
                t = next();
                switch (t.getType()) {
                    case Token.STRING:
                    case Token.URI:
                        String uri = getTokenValue(t);
                        String baseUri = stylesheet.getURI();

                        String resolved = ThreadCtx.get().sharedContext().getUserAgentCallback().resolveUri(baseUri, uri);

                        if (resolved == null) {
                            XRLog.log(Level.INFO, LogMessageId.LogMessageId1Param.LOAD_URI_RESOLVER_REJECTED_RESOLVING_CSS_IMPORT_AT_URI, uri);
                        }

                        info.setUri(resolved);

                        skip_whitespace();
                        supported = importLayerAndSupports(info);
                        t = nextWithSave();
                        if (t == Token.TK_IDENT) {
                            info.addMedium(medium());
                            while (true) {
                                t = nextWithSave();
                                if (t == Token.TK_COMMA) {
                                    next();
                                    skip_whitespace();
                                    t = nextWithSave();
                                    if (t == Token.TK_IDENT) {
                                        info.addMedium(medium());
                                    } else {
                                        throw new CSSParseException(
                                                t, Token.TK_IDENT, getCurrentLine());
                                    }
                                } else {
                                    break;
                                }
                            }
                        }
                        t = next();
                        if (t == Token.TK_SEMICOLON) {
                            skip_whitespace();
                        } else {
                            save(t);
                            throw new CSSParseException(
                                    t, Token.TK_SEMICOLON, getCurrentLine());
                        }
                        break;
                    default:
                        save(t);
                        throw new CSSParseException(
                                t, new Token[]{Token.TK_STRING, Token.TK_URI}, getCurrentLine());
                }

                if (info.getMedia().isEmpty()) {
                    info.addMedium("all");
                }
                if (supported) {
                    stylesheet.addImportRule(info);
                }
            } else {
                save(t);
                throw new CSSParseException(
                        t, Token.TK_IMPORT_SYM, getCurrentLine());
            }
        } catch (CSSParseException e) {
            error(e, "@import rule", true);
            recover(false, false);
        }
    }

    /**
     * Reads what may follow the URL of an <code>@import</code> before its media list:
     * <code>layer</code>, which imports into a new anonymous layer, or
     * <code>layer(name)</code>, into the named layer, and a <code>supports(...)</code>
     * condition.
     *
     * @return whether the condition holds, or there is none
     */
    private boolean importLayerAndSupports(StylesheetInfo info) throws IOException {
        Token t = nextWithSave();
        if (t == Token.TK_IDENT && "layer".equals(getTokenValue(t))) {
            next();
            info.setLayer(checkLayerLength(Selector.qualifyLayer(_layer, anonymousLayerName())));
            skip_whitespace();
        } else if (t == Token.TK_FUNCTION && "layer(".equals(getTokenValue(t))) {
            next();
            skip_whitespace();
            info.setLayer(checkLayerLength(Selector.qualifyLayer(_layer, layerName())));
            skip_whitespace();
            t = next();
            if (t != Token.TK_RPAREN) {
                save(t);
                throw new CSSParseException(t, Token.TK_RPAREN, getCurrentLine());
            }
            skip_whitespace();
        }

        t = nextWithSave();
        if (t == Token.TK_FUNCTION && "supports(".equals(getTokenValue(t))) {
            next();
            // A condition, or a declaration without the parentheses around it.
            List<SupportsCondition.Part> condition = new ArrayList<>();
            condition.add(new SupportsCondition.Part(Token.createOtherToken("("), "("));
            int depth = 1;
            while (depth > 0) {
                t = next();
                if (t == Token.TK_EOF) {
                    save(t);
                    throw new CSSParseException(t, Token.TK_RPAREN, getCurrentLine());
                } else if (t == Token.TK_FUNCTION ||
                        (t != Token.TK_STRING && t != Token.TK_URI && "(".equals(getTokenValue(t)))) {
                    depth++;
                } else if (t == Token.TK_RPAREN) {
                    depth--;
                }
                condition.add(new SupportsCondition.Part(t, getRawTokenValue()));
            }
            skip_whitespace();
            return isSupported(condition);
        }
        return true;
    }

    //  namespace
//  : NAMESPACE_SYM S* [namespace_prefix S*]? [STRING|URI] S* ';' S*
//  ;
//  namespace_prefix
//  : IDENT
//  ;
    private void namespace() throws IOException {
        try {
            Token t = next();
            if (t == Token.TK_NAMESPACE_SYM) {
                String prefix = null;
                String url = null;

                skip_whitespace();
                t = next();

                if (t == Token.TK_IDENT) {
                    prefix = getTokenValue(t);
                    skip_whitespace();
                    t = next();
                }

                if (t == Token.TK_STRING || t == Token.TK_URI) {
                    url = getTokenValue(t);
                } else {
                    throw new CSSParseException(
                            t, new Token[]{Token.TK_STRING, Token.TK_URI}, getCurrentLine());
                }

                skip_whitespace();

                t = next();
                if (t == Token.TK_SEMICOLON) {
                    skip_whitespace();

                    _namespaces.put(prefix, url);
                } else {
                    throw new CSSParseException(
                            t, Token.TK_SEMICOLON, getCurrentLine());
                }
            } else {
                throw new CSSParseException(t, Token.TK_NAMESPACE_SYM, getCurrentLine());
            }
        } catch (CSSParseException e) {
            error(e, "@namespace rule", true);
            recover(false, false);
        }
    }

    //  media
//  : MEDIA_SYM S* medium [ COMMA S* medium ]* LBRACE S* ruleset* '}' S*
//  ;
    private void media(Stylesheet stylesheet) throws IOException {
        //System.out.println("media()");
        Token t = next();
        try {
            if (t == Token.TK_MEDIA_SYM) {
                MediaRule mediaRule = new MediaRule(stylesheet.getOrigin());
                skip_whitespace();
                t = nextWithSave();
                if (t == Token.TK_IDENT) {
                    mediaRule.addMedium(medium());
                    while (true) {
                        t = nextWithSave();
                        if (t == Token.TK_COMMA) {
                            next();
                            skip_whitespace();
                            t = nextWithSave();
                            if (t == Token.TK_IDENT) {
                                mediaRule.addMedium(medium());
                            } else {
                                throw new CSSParseException(t, Token.TK_IDENT, getCurrentLine());
                            }
                        } else {
                            break;
                        }
                    }
                    t = next();
                    if (t == Token.TK_LBRACE) {
                        skip_whitespace();
                        while (true) {
                            t = nextWithSave();
                            if (t == null) {
                                break;
                            }
                            if (t.getType() == Token.RBRACE) {
                                next();
                                break;
                            } else if (isSupportsRule(t)) {
                                supports(stylesheet, mediaRule);
                            } else {
                                ruleset(mediaRule);
                            }
                        }
                        skip_whitespace();
                    } else {
                        save(t);
                        throw new CSSParseException(t, Token.TK_LBRACE, getCurrentLine());
                    }
                } else {
                    throw new CSSParseException(t, Token.TK_IDENT, getCurrentLine());
                }

                stylesheet.addContent(mediaRule);
            } else {
                save(t);
                throw new CSSParseException(t, Token.TK_MEDIA_SYM, getCurrentLine());
            }
        } catch (CSSParseException e) {
            error(e, "@media rule", true);
            recover(false, false);
        }
    }

    //  medium
//  : IDENT S*
//  ;
    private String medium() throws IOException {
        //System.out.println("medium()");
        String result = null;
        Token t = next();
        if (t == Token.TK_IDENT) {
            result = getTokenValue(t);
            skip_whitespace();
        } else {
            save(t);
            throw new CSSParseException(t, Token.TK_IDENT, getCurrentLine());
        }
        return result;
    }

    //  font_face
//    : FONT_FACE_SYM S*
//      '{' S* declaration [ ';' S* declaration ]* '}' S*
//    ;
    private void font_face(Stylesheet stylesheet) throws IOException {
//        System.out.println(font_face()");
        Token t = next();
        try {
            FontFaceRule fontFaceRule = new FontFaceRule(stylesheet.getOrigin());
            if (t == Token.TK_FONT_FACE_SYM) {
                skip_whitespace();

                Ruleset ruleset = new Ruleset(stylesheet.getOrigin());

                skip_whitespace();
                t = next();
                if (t == Token.TK_LBRACE) {
                    // Prevent runaway threads with a max loop/counter
                    int maxLoops = 1 * 1024 * 1024; // 1M is too much, 1K is probably too...
                    int i = 0;
                    while (true) {
                        if (++i >= maxLoops)
                            throw new CSSParseException(t, Token.TK_RBRACE, getCurrentLine());
                        skip_whitespace();
                        t = nextWithSave();
                        if (t == Token.TK_RBRACE) {
                            next();
                            skip_whitespace();
                            break;
                        } else {
                            declaration_list(ruleset, false, true, true);
                        }
                    }
                } else {
                    save(t);
                    throw new CSSParseException(t, Token.TK_LBRACE, getCurrentLine());
                }

                fontFaceRule.addContent(ruleset);
                stylesheet.addFontFaceRule(fontFaceRule);
            } else {
                save(t);
                throw new CSSParseException(t, Token.TK_FONT_FACE_SYM, getCurrentLine());
            }
        } catch (CSSParseException e) {
            error(e, "@font-face rule", true);
            recover(false, false);
        }
    }

    //  page :
//    PAGE_SYM S* IDENT? pseudo_page? S* 
//    '{' S* [ declaration | margin ]? [ ';' S* [ declaration | margin ]? ]* '}' S*
//
    private void page(Stylesheet stylesheet) throws IOException {
        //System.out.println("page()");
        Token t = next();
        try {
            PageRule pageRule = new PageRule(stylesheet.getOrigin());
            if (t == Token.TK_PAGE_SYM) {
                skip_whitespace();
                t = nextWithSave();
                if (t == Token.TK_IDENT) {
                    String pageName = getTokenValue(t);
                    if (pageName.equals("auto")) {
                        throw new CSSParseException("page name may not be auto", getCurrentLine());
                    }
                    next();
                    pageRule.setName(pageName);
                    t = nextWithSave();
                }
                if (t == Token.TK_COLON) {
                    pageRule.setPseudoPage(pseudo_page());
                }
                Ruleset ruleset = new Ruleset(stylesheet.getOrigin());

                skip_whitespace();
                t = next();
                if (t == Token.TK_LBRACE) {
                    while (true) {
                        skip_whitespace();
                        t = nextWithSave();
                        if (t == Token.TK_RBRACE) {
                            next();
                            skip_whitespace();
                            break;
                        } else if (t == Token.TK_AT_RULE) {
                            margin(stylesheet, pageRule);
                        } else {
                            declaration_list(ruleset, false, true, false);
                        }
                    }
                } else {
                    save(t);
                    throw new CSSParseException(t, Token.TK_LBRACE, getCurrentLine());
                }

                pageRule.addContent(ruleset);
                stylesheet.addContent(pageRule);
            } else {
                save(t);
                throw new CSSParseException(t, Token.TK_PAGE_SYM, getCurrentLine());
            }
        } catch (CSSParseException e) {
            error(e, "@page rule", true);
            recover(false, false);
        }
    }

    //  margin :
//    margin_sym S* '{' declaration [ ';' S* declaration? ]* '}' S*
//    ;
    private void margin(Stylesheet stylesheet, PageRule pageRule) throws IOException {
        Token t = next();
        if (t != Token.TK_AT_RULE) {
            error(new CSSParseException(t, Token.TK_AT_RULE, getCurrentLine()), "at rule", true);
            recover(true, false);
            return;
        }
        String name = getTokenValue(t);
        MarginBoxName marginBoxName = MarginBoxName.valueOf(name);
        if (marginBoxName == null && !"footnote".equals(name)) {
            error(new CSSParseException(name + " is not a valid margin box name", getCurrentLine()), "at rule", true);
            recover(true, false);
            return;
        }

        boolean isFootnoteRule = "footnote".equals(name);

        skip_whitespace();
        try {
            t = next();
            if (t == Token.TK_LBRACE) {
                skip_whitespace();
                Ruleset ruleset = new Ruleset(stylesheet.getOrigin());
                declaration_list(ruleset, false, false, false);
                t = next();
                if (t != Token.TK_RBRACE) {
                    save(t);
                    throw new CSSParseException(t, Token.TK_RBRACE, getCurrentLine());
                }

                if (isFootnoteRule) {
                    pageRule.addFootnoteAreaProperties(ruleset.getPropertyDeclarations());
                } else {
                    pageRule.addMarginBoxProperties(marginBoxName, ruleset.getPropertyDeclarations());
                }
            } else {
                save(t);
                throw new CSSParseException(t, Token.TK_LBRACE, getCurrentLine());
            }
        } catch (CSSParseException e) {
            error(e, "margin box", true);
            recover(false, false);
        }
    }


    //  pseudo_page
//    : ':' IDENT
//    ;
    private String pseudo_page() throws IOException {
        //System.out.println("pseudo_page()");
        String result = null;
        Token t = next();
        if (t == Token.TK_COLON) {
            t = next();
            if (t == Token.TK_IDENT) {
                result = getTokenValue(t);
                if (!(result.equals("first") || result.equals("left") || result.equals("right"))) {
                    throw new CSSParseException("Pseudo page must be one of first, left, or right", getCurrentLine());
                }
            } else {
                save(t);
                throw new CSSParseException(t, Token.TK_IDENT, getCurrentLine());
            }
        } else {
            save(t);
            throw new CSSParseException(t, Token.TK_COLON, getCurrentLine());
        }
        return result;
    }

    //  operator
//    : '/' S* | COMMA S* | /* empty */
//    ;
    private void operator() throws IOException {
        //System.out.println("operator()");
        Token t = nextWithSave();
        switch (t.getType()) {
            case Token.VIRGULE:
            case Token.COMMA:
                next();
                skip_whitespace();
                break;
        }
    }

    //  combinator
//    : PLUS S*
//    | GREATER S*
//    | S
//    ;
    private Token combinator() throws IOException {
        //System.out.println("combinator()");
        Token t = next();
        if (t == Token.TK_S && isTilde(nextWithSave())) {
            t = next();
        }
        if (isTilde(t)) {
            skip_whitespace();
            return TK_TILDE;
        }
        if (t == Token.TK_PLUS || t == Token.TK_GREATER) {
            skip_whitespace();
        } else if (t != Token.TK_S) {
            save(t);
            throw new CSSParseException(
                    t,
                    new Token[]{Token.TK_PLUS, Token.TK_GREATER, Token.TK_S},
                    getCurrentLine());
        }
        return t;
    }

    //  unary_operator
//    : '-' | PLUS
//    ;
    private int unary_operator() throws IOException {
        //System.out.println("unary_operator()");
        Token t = next();
        if (!(t == Token.TK_MINUS || t == Token.TK_PLUS)) {
            save(t);
            throw new CSSParseException(
                    t, new Token[]{Token.TK_MINUS, Token.TK_PLUS}, getCurrentLine());
        }
        if (t == Token.TK_MINUS) {
            return -1;
        } else { /* t == Token.TK_PLUS */
            return 1;
        }
    }

    //  property
//    : IDENT S*
//    ;
    private String property() throws IOException {
        //System.out.println("property()");
        Token t = next();
        String result;
        if (t == Token.TK_IDENT) {
            result = getTokenValue(t);
            skip_whitespace();
        } else {
            save(t);
            throw new CSSParseException(
                    t, Token.TK_IDENT, getCurrentLine());
        }

        return result;
    }

    //  declaration_list
//    : [ declaration ';' S* ]*
    private void declaration_list(
            Ruleset ruleset, boolean expectEOF, boolean expectAtRule, boolean inFontFace) throws IOException {
        //System.out.println("declaration_list()");
        Token t;
        LOOP:
        while (true) {
            t = nextWithSave();
            switch (t.getType()) {
                case Token.SEMICOLON:
                    next();
                    skip_whitespace();
                    continue;
                case Token.RBRACE:
                    break LOOP;
                case Token.AT_RULE:
                    if (expectAtRule) {
                        break LOOP;
                    } else {
                        declaration(ruleset, inFontFace);
                    }
                    // FIXME: intentional fall-thru here?
                case Token.EOF:
                    if (expectEOF) {
                        break LOOP;
                    }
                    // fall through
                default:
                    declaration(ruleset, inFontFace);
            }
        }
    }

    //  ruleset
//    : selector [ COMMA S* selector ]*
//      LBRACE S* [ declaration ';' S* ]* '}' S*
//    ;
    private void ruleset(RulesetContainer container) throws IOException {
        //System.out.println("ruleset()");
        try {
            Ruleset ruleset = new Ruleset(container.getOrigin());
            ruleset.setLayer(_layer);

            selector(ruleset);
            Token t;
            while (true) {
                t = nextWithSave();
                if (t == Token.TK_COMMA) {
                    next();
                    skip_whitespace();
                    selector(ruleset);
                } else {
                    break;
                }
            }
            t = next();
            if (t == Token.TK_LBRACE) {
                skip_whitespace();
                declaration_list(ruleset, false, false, false);
                t = next();
                if (t == Token.TK_RBRACE) {
                    skip_whitespace();
                } else {
                    save(t);
                    throw new CSSParseException(t, Token.TK_RBRACE, getCurrentLine());
                }
            } else {
                save(t);
                throw new CSSParseException(
                        t, new Token[]{Token.TK_COMMA, Token.TK_LBRACE}, getCurrentLine());
            }

            if (!ruleset.getPropertyDeclarations().isEmpty() ||
                    !ruleset.getInvalidPropertyDeclarations().isEmpty() ||
                    !ruleset.getCustomPropertyDeclarations().isEmpty()) {
                container.addContent(ruleset);
            }
        } catch (CSSParseException e) {
            error(e, "ruleset", true);
            recover(true, false);
        }
    }

    //  selector
//    : simple_selector [ combinator simple_selector ]*
//    ;
    private void selector(Ruleset ruleset) throws IOException {
        //System.out.println("selector()");
        List<Selector> selectors = new ArrayList<>();
        List<Token> combinators = new ArrayList<>();
        selectors.add(simple_selector(ruleset));
        int entered = 0;
        try {
            LOOP:
            while (true) {
                Token t = nextWithSave();
                switch (isTilde(t) ? Token.PLUS : t.getType()) {
                    case Token.PLUS:
                    case Token.GREATER:
                    case Token.S:
                        combinators.add(combinator());
                        t = nextWithSave();
                        switch (t.getType()) {
                            case Token.IDENT:
                            case Token.ASTERISK:
                            case Token.HASH:
                            case Token.PERIOD:
                            case Token.LBRACKET:
                            case Token.COLON:
                                // The chain of compounds is walked recursively.
                                enterNesting();
                                entered++;
                                selectors.add(simple_selector(ruleset));
                                break;
                            default:
                                throw new CSSParseException(t, new Token[]{Token.TK_IDENT,
                                        Token.TK_ASTERISK, Token.TK_HASH, Token.TK_PERIOD,
                                        Token.TK_LBRACKET, Token.TK_COLON}, getCurrentLine());
                        }
                        break;
                    default:
                        break LOOP;
                }
            }
        } finally {
            leaveNesting(entered);
        }
        ruleset.addFSSelector(mergeSimpleSelectors(selectors, combinators));
    }

    /** The subsequent-sibling combinator ~, which the tokenizer gives as an OTHER token. */
    private static final Token TK_TILDE = Token.createOtherToken("~");

    private boolean isTilde(Token t) {
        return t == TK_TILDE || (t.getType() == Token.OTHER && "~".equals(getTokenValue(t)));
    }

    /**
     * A comma separated list of complex selectors, the argument of :is(), :where(),
     * :not(), :has() or the S of :nth-child(An+B of S). Leaves the closing
     * parenthesis.
     */
    private List<ComplexSelector> complexSelectorList(Ruleset ruleset, boolean relative) throws IOException {
        List<ComplexSelector> result = new ArrayList<>();
        skip_whitespace();
        result.add(complexSelector(ruleset, relative));
        while (nextWithSave() == Token.TK_COMMA) {
            next();
            skip_whitespace();
            result.add(complexSelector(ruleset, relative));
        }
        return result;
    }

    private ComplexSelector complexSelector(Ruleset ruleset, boolean relative) throws IOException {
        int leading = -1;
        if (relative) {
            leading = ComplexSelector.DESCENDANT;
            int c = combinatorType(nextWithSave());
            if (c >= 0) {
                next();
                skip_whitespace();
                leading = c;
            }
        }

        List<Selector> compounds = new ArrayList<>();
        List<Integer> combinators = new ArrayList<>();
        compounds.add(simple_selector(ruleset));

        int entered = 0;
        try {
            while (true) {
                Token t = nextWithSave();
                int c;
                if (t == Token.TK_S) {
                    next();
                    t = nextWithSave();
                    if (t == Token.TK_COMMA || t == Token.TK_RPAREN) {
                        break;
                    }
                    c = combinatorType(t);
                    if (c >= 0) {
                        next();
                        skip_whitespace();
                    } else {
                        c = ComplexSelector.DESCENDANT;
                    }
                } else {
                    c = combinatorType(t);
                    if (c < 0) {
                        break;
                    }
                    next();
                    skip_whitespace();
                }
                combinators.add(c);
                // Matching recurses from compound to compound.
                enterNesting();
                entered++;
                compounds.add(simple_selector(ruleset));
            }
        } finally {
            leaveNesting(entered);
        }

        return new ComplexSelector(compounds, combinators, leading);
    }

    /**
     * @return the combinator t is (but whitespace), see {@link ComplexSelector}, or -1.
     */
    private int combinatorType(Token t) {
        if (t == Token.TK_GREATER) {
            return ComplexSelector.CHILD;
        } else if (t == Token.TK_PLUS) {
            return ComplexSelector.NEXT_SIBLING;
        } else if (isTilde(t)) {
            return ComplexSelector.SUBSEQUENT_SIBLING;
        }
        return -1;
    }

    private Selector mergeSimpleSelectors(List<Selector> selectors, List<Token> combinators) {
        int count = selectors.size();
        if (count == 1) {
            return selectors.get(0);
        }

        int lastDescendantOrChildAxis = Selector.DESCENDANT_AXIS;
        Selector result = null;
        for (int i = 0; i < count - 1; i++) {
            Selector first = selectors.get(i);
            Selector second = selectors.get(i + 1);
            Token combinator = combinators.get(i);

            if (first.getPseudoElement() != null) {
                throw new CSSParseException(
                        "A simple selector with a pseudo element cannot be " +
                                "combined with another simple selector", getCurrentLine());
            }

            boolean sibling = false;
            if (combinator == Token.TK_S) {
                second.setAxis(Selector.DESCENDANT_AXIS);
                lastDescendantOrChildAxis = Selector.DESCENDANT_AXIS;
            } else if (combinator == Token.TK_GREATER) {
                second.setAxis(Selector.CHILD_AXIS);
                lastDescendantOrChildAxis = Selector.CHILD_AXIS;
            } else if (combinator == Token.TK_PLUS) {
                first.setAxis(Selector.IMMEDIATE_SIBLING_AXIS);
                sibling = true;
            } else if (combinator == TK_TILDE) {
                first.setAxis(Selector.SUBSEQUENT_SIBLING_AXIS);
                sibling = true;
            }

            second.setSpecificityB(second.getSpecificityB() + first.getSpecificityB());
            second.setSpecificityC(second.getSpecificityC() + first.getSpecificityC());
            second.setSpecificityD(second.getSpecificityD() + first.getSpecificityD());

            if (!sibling) {
                if (result == null) {
                    result = first;
                }
                first.setChainedSelector(second);
                second.setAncestorSelector(first);
            } else {
                second.setSiblingSelector(first);
                if (result == null || result == first) {
                    result = second;
                }
                if (i > 0) {
                    for (int j = i - 1; j >= 0; j--) {
                        Selector selector = selectors.get(j);
                        if (selector.getChainedSelector() == first) {
                            selector.setChainedSelector(second);
                            second.setAxis(lastDescendantOrChildAxis);
                            break;
                        }
                    }
                }
            }
        }

        return result;
    }

    //  simple_selector
//    : typed_value [ HASH | class | attrib | pseudo ]*
//    | [ HASH | class | attrib | pseudo ]+
//    ;
    private Selector simple_selector(Ruleset ruleset) throws IOException {
        //System.out.println("simple_selector()");
        Selector selector = new Selector();
        selector.setParent(ruleset);
        Token t = nextWithSave();
        switch (t.getType()) {
            case Token.ASTERISK:
            case Token.IDENT:
            case Token.VERTICAL_BAR:
                NamespacePair pair = typed_value(false);
                selector.setNamespaceURI(pair.getNamespaceURI());
                selector.setName(pair.getName());

                LOOP:
                while (true) {
                    t = nextWithSave();
                    switch (t.getType()) {
                        case Token.HASH:
                            t = next();
                            selector.addIDCondition(getTokenValue(t, true));
                            break;
                        case Token.PERIOD:
                            class_selector(selector);
                            break;
                        case Token.LBRACKET:
                            attrib(selector);
                            break;
                        case Token.COLON:
                            pseudo(selector);
                            break;
                        default:
                            break LOOP;
                    }
                }
                break;
            default:
                boolean found = false;
                LOOP:
                while (true) {
                    t = nextWithSave();
                    switch (t.getType()) {
                        case Token.HASH:
                            t = next();
                            selector.addIDCondition(getTokenValue(t, true));
                            found = true;
                            break;
                        case Token.PERIOD:
                            class_selector(selector);
                            found = true;
                            break;
                        case Token.LBRACKET:
                            attrib(selector);
                            found = true;
                            break;
                        case Token.COLON:
                            pseudo(selector);
                            found = true;
                            break;
                        default:
                            if (!found) {
                                throw new CSSParseException(t, new Token[]{Token.TK_HASH,
                                        Token.TK_PERIOD, Token.TK_LBRACKET, Token.TK_COLON},
                                        getCurrentLine());
                            }
                            break LOOP;
                    }
                }
        }
        return selector;
    }

    //    type_selector
//    : [ namespace_prefix ]? element_name | IDENT
//    ;
//    namespace_prefix
//    : [ IDENT | '*' ]? '|'
//    ;
    private NamespacePair typed_value(boolean matchAttribute) throws IOException {
        String prefix = null;
        String name = null;

        Token t = nextWithSave();
        if (t == Token.TK_ASTERISK || t == Token.TK_IDENT) {
            next();
            if (t == Token.TK_IDENT) {
                name = getTokenValue(t, true);
            }
            t = nextWithSave();
        } else if (t == Token.TK_VERTICAL_BAR) {
            prefix = TreeResolver.NO_NAMESPACE;
        } else {
            throw new CSSParseException(
                    t, new Token[]{Token.TK_ASTERISK, Token.TK_IDENT, Token.TK_VERTICAL_BAR},
                    getCurrentLine());
        }

        if (t == Token.TK_VERTICAL_BAR) {
            next();
            t = next();
            if (t == Token.TK_ASTERISK || t == Token.TK_IDENT) {
                if (prefix == null) {
                    prefix = name;
                }
                if (t == Token.TK_IDENT) {
                    name = getTokenValue(t, true);
                }
            } else {
                throw new CSSParseException(
                        t, new Token[]{Token.TK_ASTERISK, Token.TK_IDENT}, getCurrentLine());
            }
        }

        String namespaceURI = null;
        if (prefix != null && prefix != TreeResolver.NO_NAMESPACE) {
            namespaceURI = _namespaces.get(prefix.toLowerCase());
            if (namespaceURI == null) {
                throw new CSSParseException("There is no namespace with prefix " + prefix + " defined",
                        getCurrentLine());
            }
        } else if (prefix == null && !matchAttribute) {
            namespaceURI = _namespaces.get(null);
        }

        if (matchAttribute && name == null) {
            throw new CSSParseException("An attribute name is required", getCurrentLine());
        }

        return new NamespacePair(namespaceURI, name);
    }

    //  class
//    : '.' IDENT
//    ;
    private void class_selector(Selector selector) throws IOException {
        //System.out.println("class_selector()");
        Token t = next();
        if (t == Token.TK_PERIOD) {
            t = next();
            if (t == Token.TK_IDENT) {
                selector.addClassCondition(getTokenValue(t, true));
            } else {
                save(t);
                throw new CSSParseException(t, Token.TK_IDENT, getCurrentLine());
            }
        } else {
            save(t);
            throw new CSSParseException(t, Token.TK_PERIOD, getCurrentLine());
        }
    }

//  element_name
//    : IDENT | '*'
//    ;
    /*
    private String element_name() throws IOException {
        //System.out.println("element_name()");
        Token t = next();
        if (t == Token.TK_IDENT || t == Token.TK_ASTERISK) {
            return getTokenValue(t, true);
        } else {
            push(t);
            throw new CSSParseException(
                    t, new Token[] { Token.TK_IDENT, Token.TK_ASTERISK }, getCurrentLine());
        }
    }
    */

    //    attrib
//    : '[' S* [ namespace_prefix ]? IDENT S*
//          [ [ PREFIXMATCH |
//              SUFFIXMATCH |
//              SUBSTRINGMATCH |
//              '=' |
//              INCLUDES |
//              DASHMATCH ] S* [ IDENT | STRING ] S*
//          ]? ']'
//    ;
    private void attrib(Selector selector) throws IOException {
        //System.out.println("attrib()");
        Token t = next();
        if (t == Token.TK_LBRACKET) {
            skip_whitespace();
            t = nextWithSave();
            if (t == Token.TK_IDENT || t == Token.TK_ASTERISK || t == Token.TK_VERTICAL_BAR) {
                boolean existenceMatch = true;
                NamespacePair pair = typed_value(true);
                String attrNamespaceURI = pair.getNamespaceURI();
                String attrName = pair.getName();
                skip_whitespace();
                t = nextWithSave();
                switch (t.getType()) {
                    case Token.EQUALS:
                    case Token.INCLUDES:
                    case Token.DASHMATCH:
                    case Token.PREFIXMATCH:
                    case Token.SUFFIXMATCH:
                    case Token.SUBSTRINGMATCH:
                        existenceMatch = false;
                        Token selectorType = next();
                        skip_whitespace();
                        t = next();
                        if (t == Token.TK_IDENT || t == Token.TK_STRING) {
                            String value = getTokenValue(t, true);
                            switch (selectorType.getType()) {
                                case Token.EQUALS:
                                    selector.addAttributeEqualsCondition(attrNamespaceURI, attrName, value);
                                    break;
                                case Token.DASHMATCH:
                                    selector.addAttributeMatchesFirstPartCondition(attrNamespaceURI, attrName, value);
                                    break;
                                case Token.INCLUDES:
                                    selector.addAttributeMatchesListCondition(attrNamespaceURI, attrName, value);
                                    break;
                                case Token.PREFIXMATCH:
                                    selector.addAttributePrefixCondition(attrNamespaceURI, attrName, value);
                                    break;
                                case Token.SUFFIXMATCH:
                                    selector.addAttributeSuffixCondition(attrNamespaceURI, attrName, value);
                                    break;
                                case Token.SUBSTRINGMATCH:
                                    selector.addAttributeSubstringCondition(attrNamespaceURI, attrName, value);
                                    break;
                            }
                            skip_whitespace();
                        } else {
                            save(t);
                            throw new CSSParseException(t,
                                    new Token[]{Token.TK_IDENT, Token.TK_STRING},
                                    getCurrentLine());
                        }
                        skip_whitespace();
                        t = nextWithSave();
                        break;
                }
                if (existenceMatch) {
                    selector.addAttributeExistsCondition(attrNamespaceURI, attrName);
                }
                if (t == Token.TK_RBRACKET) {
                    next();
                } else {
                    throw new CSSParseException(t, new Token[]{Token.TK_EQUALS,
                            Token.TK_INCLUDES, Token.TK_DASHMATCH, Token.TK_PREFIXMATCH,
                            Token.TK_SUFFIXMATCH, Token.TK_SUBSTRINGMATCH, Token.TK_RBRACKET},
                            getCurrentLine());
                }
            } else {
                throw new CSSParseException(
                        t, new Token[]{Token.TK_IDENT, Token.TK_ASTERISK}, getCurrentLine());
            }
        } else {
            save(t);
            throw new CSSParseException(t, Token.TK_LBRACKET, getCurrentLine());
        }
    }

    private void addPseudoClassOrElement(Token t, Selector selector) {
        String value = getTokenValue(t);
        if (value.equals("link")) {
            selector.addLinkCondition();
        } else if (value.equals("visited")) {
            selector.setPseudoClass(Selector.VISITED_PSEUDOCLASS);
        } else if (value.equals("hover")) {
            selector.setPseudoClass(Selector.HOVER_PSEUDOCLASS);
        } else if (value.equals("focus")) {
            selector.setPseudoClass(Selector.FOCUS_PSEUDOCLASS);
        } else if (value.equals("marker")) {
            selector.setPseudoClass(Selector.MARKER_PSEUDOCLASS);
        } else if (value.equals("active")) {
            selector.setPseudoClass(Selector.ACTIVE_PSEUDOCLASS);
        } else if (value.equals("first-child")) {
            selector.addFirstChildCondition();
        } else if (value.equals("root")) {
            selector.addRootCondition();
        } else if (value.equals("even")) {
            selector.addEvenChildCondition();
        } else if (value.equals("odd")) {
            selector.addOddChildCondition();
        } else if (value.equals("last-child")) {
            selector.addLastChildCondition();
        } else if (value.equals("-fs-first-fragment")) {
            selector.setPseudoClass(Selector.FIRST_FRAGMENT_PSEUDOCLASS);
        } else if (value.equals("-fs-last-fragment")) {
            selector.setPseudoClass(Selector.LAST_FRAGMENT_PSEUDOCLASS);
        } else if (CSS21_PSEUDO_ELEMENTS.contains(value)) {
            selector.setPseudoElement(value);
        } else {
            throw new CSSParseException(value + " is not a recognized pseudo-class", getCurrentLine());
        }
    }

    private void addPseudoClassOrElementFunction(Token t, Selector selector) throws IOException {
        enterNesting();
        try {
            pseudoFunction(t, selector);
        } finally {
            leaveNesting(1);
        }
    }

    private void pseudoFunction(Token t, Selector selector) throws IOException {
        String f = getTokenValue(t);
        f = f.substring(0, f.length() - 1);

        if (f.equals("lang")) {
            skip_whitespace();
            t = next();
            if (t == Token.TK_IDENT) {
                String lang = getTokenValue(t);
                selector.addLangCondition(lang);
                skip_whitespace();
                t = next();
            } else {
                save(t);
                throw new CSSParseException(t, Token.TK_IDENT, getCurrentLine());
            }
        } else if (f.equals("is") || f.equals("matches") || f.equals("where") || f.equals("not")) {
            List<ComplexSelector> selectors = complexSelectorList(selector.getRuleset(), false);
            selector.addSelectorListCondition(f.equals("matches") ? "is" : f, selectors);
            t = next();
        } else if (f.equals("has")) {
            if (_inHas) {
                // Selectors Level 4: :has() is not valid within :has(); a nested one
                // also searched a subtree per element of the subtree.
                throw new CSSParseException(":has() is not allowed within :has()", getCurrentLine());
            }
            List<ComplexSelector> selectors;
            _inHas = true;
            try {
                selectors = complexSelectorList(selector.getRuleset(), true);
            } finally {
                _inHas = false;
            }
            selector.addHasCondition(selectors);
            t = next();
        } else if (f.equals("nth-child")) {
            StringBuilder number = new StringBuilder();
            List<ComplexSelector> of = null;
            while ((t = next()) != null && (t == Token.TK_IDENT || t == Token.TK_S || t == Token.TK_NUMBER || t == Token.TK_DIMENSION || t == Token.TK_PLUS || t == Token.TK_MINUS)) {
                if (t == Token.TK_IDENT && "of".equalsIgnoreCase(getTokenValue(t))) {
                    // :nth-child(An+B of S)
                    of = complexSelectorList(selector.getRuleset(), false);
                    t = next();
                    break;
                }
                number.append(getTokenValue(t));
            }

            try {
                if (of != null) {
                    selector.addNthChildCondition(number.toString(), of);
                } else {
                    selector.addNthChildCondition(number.toString());
                }
            } catch (CSSParseException e) {
                e.setLine(getCurrentLine());
                save(t);
                throw e;
            }
        } else {
            save(t);
            throw new CSSParseException(f + " is not a valid function in this context", getCurrentLine());
        }

        if (t != Token.TK_RPAREN) {
            save(t);
            throw new CSSParseException(t, Token.TK_RPAREN, getCurrentLine());
        }
    }

    private void addPseudoElement(Token t, Selector selector) {
        String value = getTokenValue(t);
        if (SUPPORTED_PSEUDO_ELEMENTS.contains(value)) {
            selector.setPseudoElement(value);
        } else {
            throw new CSSParseException(value + " is not a recognized psuedo-element", getCurrentLine());
        }
    }

    //  pseudo
//    : ':' ':'? [ IDENT | FUNCTION S* IDENT? S* ')' ]
//    ;
    private void pseudo(Selector selector) throws IOException {
        //System.out.println("pseudo()");
        Token t = next();
        if (t == Token.TK_COLON) {
            t = next();
            switch (t.getType()) {
                case Token.COLON:
                    t = next();
                    addPseudoElement(t, selector);
                    break;
                case Token.IDENT:
                    addPseudoClassOrElement(t, selector);
                    break;
                case Token.FUNCTION:
                    addPseudoClassOrElementFunction(t, selector);
                    break;
                default:
                    save(t);
                    throw new CSSParseException(t,
                            new Token[]{Token.TK_IDENT, Token.TK_FUNCTION}, getCurrentLine());
            }
        } else {
            save(t);
            throw new CSSParseException(t, Token.TK_COLON, getCurrentLine());
        }
    }

    private boolean checkCSSName(CSSName cssName, String propertyName) {
        if (cssName == null) {
            if (!SVGProperty.properties().contains(propertyName)) {
                _errorHandler.error(
                        _URI,
                        propertyName + " is an unrecognized CSS property at line "
                                + getCurrentLine() + ". Ignoring declaration.");
            }
            return false;
        }

        if (!CSSName.isImplemented(cssName)) {
            _errorHandler.error(
                    _URI,
                    propertyName + " is not implemented at line "
                            + getCurrentLine() + ". Ignoring declaration.");
            return false;
        }

        PropertyBuilder builder = CSSName.getPropertyBuilder(cssName);
        if (builder == null) {
            _errorHandler.error(
                    _URI,
                    "(bug) No property builder defined for " + propertyName
                            + " at line " + getCurrentLine() + ". Ignoring declaration.");
            return false;
        }

        return true;
    }

    /**
     * Handles the CSS-wide keywords {@code initial} and {@code unset}, which the
     * property builders don't know about. The builder expands {@code inherit}
     * (so shorthands yield their longhands), then each longhand is set to
     * {@link IdentValue#FS_INITIAL_VALUE}, which is resolved to the property's
     * initial value when the style is computed. {@code unset} keeps
     * {@code inherit} for inherited properties.
     *
     * @return the declarations, or null if the value is not one of these keywords
     */
    private List<PropertyDeclaration> buildCssWideKeywordDeclarations(
            PropertyBuilder builder, CSSName cssName, List<PropertyValue> values,
            int origin, boolean important, boolean inheritAllowed) {
        if (values.size() != 1 || values.get(0).getPrimitiveType() != CSSPrimitiveValue.CSS_IDENT) {
            return null;
        }

        String keyword = values.get(0).getStringValue();
        boolean unset = "unset".equalsIgnoreCase(keyword);
        if (!unset && !"initial".equalsIgnoreCase(keyword)) {
            return null;
        }

        PropertyValue inherit = new PropertyValue(IdentValue.INHERIT);
        List<PropertyDeclaration> inherited = builder.buildDeclarations(
                cssName, Collections.singletonList(inherit), origin, important, inheritAllowed);
        if (inherited.isEmpty()) {
            // Builders for content and quotes drop inherit entirely.
            inherited = Collections.singletonList(new PropertyDeclaration(cssName, inherit, important, origin));
        }

        List<PropertyDeclaration> result = new ArrayList<>(inherited.size());
        for (PropertyDeclaration decl : inherited) {
            if (unset && CSSName.propertyInherits(decl.getCSSName())) {
                result.add(decl);
            } else {
                result.add(new PropertyDeclaration(
                        decl.getCSSName(), new PropertyValue(IdentValue.FS_INITIAL_VALUE), important, origin));
            }
        }
        return result;
    }

    //  declaration
//    : property ':' S* expr prio?
//    ;
    private void declaration(Ruleset ruleset, boolean inFontFace) throws IOException {
        //System.out.println("declaration()");
        try {
            Token t = nextWithSave();
            {
                String propertyName;
                if (t == Token.TK_IDENT) {
                    propertyName = property();
                } else if (t == Token.TK_MINUS) {
                    // A CSS custom property name ("--foo"). The lexer splits the
                    // leading "--" into a MINUS token followed by an IDENT, so
                    // rejoin them here.
                    propertyName = customPropertyName();
                    if (propertyName == null) {
                        throw new CSSParseException(t, Token.TK_IDENT, getCurrentLine());
                    }
                } else {
                    throw new CSSParseException(t, Token.TK_IDENT, getCurrentLine());
                }

                // A "--" property is a custom property: author-defined (not a
                // CSSName) and resolved per element at compute time, so we don't
                // look it up or warn here.
                boolean customProperty = propertyName.startsWith("--");

                CSSName cssName = customProperty ? null : CSSName.getByPropertyName(propertyName);

                boolean valid = !customProperty && checkCSSName(cssName, propertyName);

                t = next();
                if (t == Token.TK_COLON) {
                    skip_whitespace();

                    List<PropertyValue> values = expr(
                            cssName == CSSName.FONT_FAMILY ||
                                    cssName == CSSName.FONT_SHORTHAND ||
                                    cssName == CSSName.FS_PDF_FONT_ENCODING);
                    boolean important = false;

                    t = nextWithSave();
                    if (t == Token.TK_IMPORTANT_SYM) {
                        next();
                        skip_whitespace();
                        important = true;
                    }

                    t = nextWithSave();
                    if (!(t == Token.TK_SEMICOLON || t == Token.TK_RBRACE || t == Token.TK_EOF)) {
                        throw new CSSParseException(
                                t,
                                new Token[]{Token.TK_SEMICOLON, Token.TK_RBRACE},
                                getCurrentLine());
                    }

                    if (customProperty) {
                        ruleset.addCustomProperty(
                                new CustomPropertyDeclaration(
                                        propertyName, CSSValueText.toCSS(values), important, ruleset.getOrigin()));
                    } else if (valid && CSSValueText.containsVarFunction(values)) {
                        // Defer validation/building: the value references custom
                        // properties only resolvable per element at compute time.
                        ruleset.addProperty(
                                new PendingVarPropertyDeclaration(
                                        cssName, CSSValueText.toCSS(values), important, ruleset.getOrigin()));
                    } else if (valid) {
                        if (cssName == CSSName.FS_NAMED_DESTINATION && values.stream().anyMatch(propertyValue -> IdentValue.valueOf(propertyValue.getStringValue()) == IdentValue.CREATE)) {
                            ThreadCtx.get().sharedContext().setUsingFsNamedDestination(true);
                        }

                        try {
                            PropertyBuilder builder = CSSName.getPropertyBuilder(cssName);
                            List<PropertyDeclaration> decls = buildCssWideKeywordDeclarations(
                                    builder, cssName, values, ruleset.getOrigin(), important, !inFontFace);
                            if (decls == null) {
                                decls = builder.buildDeclarations(
                                        cssName, values, ruleset.getOrigin(), important, !inFontFace);
                            }
                            ruleset.addAllProperties(decls);
                        } catch (CSSParseException e) {
                            e.setLine(getCurrentLine());
                            error(e, "declaration", true);
                        }
                    } else {
                        // We need to keep invalid properties in case they are used by SVG, etc.
                        ruleset.addInvalidProperty(
                                new InvalidPropertyDeclaration(
                                        propertyName, values, ruleset.getOrigin(), important,
                                        ruleset.getPropertyDeclarations().size() + ruleset.getInvalidPropertyDeclarations().size()));
                    }
                } else {
                    save(t);
                    throw new CSSParseException(t, Token.TK_COLON, getCurrentLine());
                }
            }
        } catch (CSSParseException e) {
            error(e, "declaration", true);
            recover(false, true);
        }
    }

    /**
     * Reads a CSS custom property name ("--foo") when the leading "--" has been
     * lexed as a MINUS token (already consumed/saved). The lexer tokenizes
     * "--foo" as MINUS followed by IDENT("-foo"); this rejoins them, preserving
     * case (custom property names are case-sensitive). Returns {@code null} if
     * what follows is not a custom property name.
     *
     * <p>A spec-compliant tokenizer would lex "--foo" as a single ident; that
     * would remove this rejoin (and the matching one in {@code function()}) but
     * needs the JFlex lexer regenerated, so we handle it in the parser.</p>
     */
    private String customPropertyName() throws IOException {
        next(); // consume the leading MINUS (saved by the caller)
        Token t = next();
        if (t == Token.TK_IDENT) {
            String identText = getTokenValue(t, true);
            if (identText.startsWith("-")) {
                skip_whitespace();
                return "-" + identText;
            }
        }
        save(t);
        return null;
    }

    //  expr
//    : term [ operator term ]*
//    ;
    private List<PropertyValue> expr(boolean literal) throws IOException {
        //System.out.println("expr()");
        List<PropertyValue> result = new ArrayList<>(10);
        result.add(term(literal));
        LOOP:
        while (true) {
            Token t = nextWithSave();
            boolean operator = false;
            Token operatorToken = null;
            switch (t.getType()) {
                case Token.VIRGULE:
                case Token.COMMA:
                    operatorToken = t;
                    operator();
                    t = nextWithSave();
                    operator = true;
                    break;
            }
            switch (t.getType()) {
                case Token.PLUS:
                case Token.MINUS:
                case Token.NUMBER:
                case Token.PERCENTAGE:
                case Token.PX:
                case Token.CM:
                case Token.MM:
                case Token.IN:
                case Token.PT:
                case Token.PC:
                case Token.EMS:
                case Token.EXS:
                case Token.ANGLE:
                case Token.TIME:
                case Token.FREQ:
                case Token.STRING:
                case Token.IDENT:
                case Token.URI:
                case Token.HASH:
                case Token.FUNCTION:
                case Token.DIMENSION:
                    PropertyValue term = term(literal);
                    if (operatorToken != null) {
                        term.setOperator(operatorToken);
                    }
                    result.add(term);
                    break;
                default:
                    if (operator) {
                        throw new CSSParseException(t, new Token[]{
                                Token.TK_NUMBER, Token.TK_PLUS, Token.TK_MINUS,
                                Token.TK_PERCENTAGE, Token.TK_PX, Token.TK_EMS, Token.TK_EXS,
                                Token.TK_PC, Token.TK_MM, Token.TK_CM, Token.TK_IN, Token.TK_PT,
                                Token.TK_ANGLE, Token.TK_TIME, Token.TK_FREQ, Token.TK_STRING,
                                Token.TK_IDENT, Token.TK_URI, Token.TK_HASH, Token.TK_FUNCTION},
                                getCurrentLine());
                    } else {
                        break LOOP;
                    }
            }
        }

        return result;
    }

    private String extractNumber(Token t) {
        String token = getTokenValue(t);

        int offset = 0;
        char[] ch = token.toCharArray();
        for (int i = 0; i < ch.length; i++) {
            char c = ch[i];
            if (c < '0' || c > '9') {
                break;
            }
            offset++;
        }
        if (ch[offset] == '.') {
            offset++;

            for (int i = offset; i < ch.length; i++) {
                char c = ch[i];
                if (c < '0' || c > '9') {
                    break;
                }
                offset++;
            }
        }

        return token.substring(0, offset);
    }

    private String extractUnit(Token t) {
        String s = extractNumber(t);
        return getTokenValue(t).substring(s.length());
    }

    private String sign(float sign) {
        return sign == -1.0f ? "-" : "";
    }

    //  term
//    : unary_operator?
//      [ NUMBER S* | PERCENTAGE S* | LENGTH S* | EMS S* | EXS S* | ANGLE S* |
//        TIME S* | FREQ S* ]
//    | STRING S* | IDENT S* | URI S* | hexcolor | function
//    ;
    /**
     * @return the unit of a dimension the tokenizer has no token type for, or
     * CSS_UNKNOWN.
     */
    private static short unitForDimension(String unit) {
        switch (unit.toLowerCase(Locale.ROOT)) {
        case "rem": return CSSPrimitiveValue.CSS_REMS;
        case "ch": return CSSPrimitiveValue.CSS_CH;
        case "vw": return CSSPrimitiveValue.CSS_VW;
        case "vh": return CSSPrimitiveValue.CSS_VH;
        case "vmin": return CSSPrimitiveValue.CSS_VMIN;
        case "vmax": return CSSPrimitiveValue.CSS_VMAX;
        default: return CSSPrimitiveValue.CSS_UNKNOWN;
        }
    }

    private PropertyValue term(boolean literal) throws IOException {
        //System.out.println("term()");
        float sign = 1;
        Token t = nextWithSave();
        boolean minusConsumed = false;
        if (t == Token.TK_PLUS || t == Token.TK_MINUS) {
            minusConsumed = t == Token.TK_MINUS;
            sign = unary_operator();
            t = nextWithSave();
        }
        PropertyValue result = null;
        switch (t.getType()) {
            case Token.TIME:
            case Token.FREQ:
            case Token.DIMENSION:
                String unitType = extractUnit(t);

                short dimensionUnit = unitForDimension(unitType);
                if (dimensionUnit != CSSPrimitiveValue.CSS_UNKNOWN) {
                    result = new PropertyValue(
                            dimensionUnit,
                            sign * Float.parseFloat(extractNumber(t)),
                            sign(sign) + getTokenValue(t));
                    next();
                    skip_whitespace();
                } else {
                    throw new CSSParseException("Unsupported CSS unit " + unitType, getCurrentLine());
                }
                break;
            case Token.NUMBER:
                result = new PropertyValue(
                        CSSPrimitiveValue.CSS_NUMBER,
                        sign * Float.parseFloat(getTokenValue(t)),
                        sign(sign) + getTokenValue(t));
                next();
                skip_whitespace();
                break;
            case Token.ANGLE:
                String unit = extractUnit(t);
                short type = CSSPrimitiveValue.CSS_UNKNOWN;

                if ("deg".equals(unit))
                    type = CSSPrimitiveValue.CSS_DEG;
                else if ("rad".equals(unit))
                    type = CSSPrimitiveValue.CSS_RAD;
                else if ("grad".equals(unit))
                    type = CSSPrimitiveValue.CSS_GRAD;

                result = new PropertyValue(
                        type,
                        sign * Float.parseFloat(extractNumber(t)),
                        sign(sign) + getTokenValue(t));
                next();
                skip_whitespace();
                break;
            case Token.PERCENTAGE:
                result = new PropertyValue(
                        CSSPrimitiveValue.CSS_PERCENTAGE,
                        sign * Float.parseFloat(extractNumber(t)),
                        sign(sign) + getTokenValue(t));
                next();
                skip_whitespace();
                break;
            case Token.EMS:
                result = new PropertyValue(
                        CSSPrimitiveValue.CSS_EMS,
                        sign * Float.parseFloat(extractNumber(t)),
                        sign(sign) + getTokenValue(t));
                next();
                skip_whitespace();
                break;
            case Token.EXS:
                result = new PropertyValue(
                        CSSPrimitiveValue.CSS_EXS,
                        sign * Float.parseFloat(extractNumber(t)),
                        sign(sign) + getTokenValue(t));
                next();
                skip_whitespace();
                break;
            case Token.PX:
                result = new PropertyValue(
                        CSSPrimitiveValue.CSS_PX,
                        sign * Float.parseFloat(extractNumber(t)),
                        sign(sign) + getTokenValue(t));
                next();
                skip_whitespace();
                break;
            case Token.CM:
                result = new PropertyValue(
                        CSSPrimitiveValue.CSS_CM,
                        sign * Float.parseFloat(extractNumber(t)),
                        sign(sign) + getTokenValue(t));
                next();
                skip_whitespace();
                break;
            case Token.MM:
                result = new PropertyValue(
                        CSSPrimitiveValue.CSS_MM,
                        sign * Float.parseFloat(extractNumber(t)),
                        sign(sign) + getTokenValue(t));
                next();
                skip_whitespace();
                break;
            case Token.IN:
                result = new PropertyValue(
                        CSSPrimitiveValue.CSS_IN,
                        sign * Float.parseFloat(extractNumber(t)),
                        sign(sign) + getTokenValue(t));
                next();
                skip_whitespace();
                break;
            case Token.PT:
                result = new PropertyValue(
                        CSSPrimitiveValue.CSS_PT,
                        sign * Float.parseFloat(extractNumber(t)),
                        sign(sign) + getTokenValue(t));
                next();
                skip_whitespace();
                break;
            case Token.PC:
                result = new PropertyValue(
                        CSSPrimitiveValue.CSS_PC,
                        sign * Float.parseFloat(extractNumber(t)),
                        sign(sign) + getTokenValue(t));
                next();
                skip_whitespace();
                break;
            case Token.STRING:
                String s = getTokenValue(t);
                result = new PropertyValue(
                        CSSPrimitiveValue.CSS_STRING,
                        s,
                        getRawTokenValue());
                next();
                skip_whitespace();
                break;
            case Token.IDENT: {
                String value;
                String caseSensitive = getTokenValue(t, true);
                if (minusConsumed && caseSensitive.startsWith("-")) {
                    // A custom property reference such as "--foo" (e.g. inside
                    // var(--foo)). The lexer split the leading "--" into a MINUS
                    // and an IDENT("-foo"); rejoin, preserving case.
                    value = "-" + caseSensitive;
                } else {
                    value = getTokenValue(t, literal);
                }
                result = new PropertyValue(
                        CSSPrimitiveValue.CSS_IDENT,
                        value,
                        value);
                next();
                skip_whitespace();
                break;
            }
            case Token.URI:
                result = new PropertyValue(
                        CSSPrimitiveValue.CSS_URI,
                        getTokenValue(t),
                        getRawTokenValue());
                next();
                skip_whitespace();
                break;
            case Token.HASH:
                result = hexcolor();
                break;
            case Token.FUNCTION:
                result = function();
                break;
            default:
                throw new CSSParseException(t, new Token[]{Token.TK_NUMBER,
                        Token.TK_PERCENTAGE, Token.TK_PX, Token.TK_EMS, Token.TK_EXS,
                        Token.TK_PC, Token.TK_MM, Token.TK_CM, Token.TK_IN, Token.TK_PT,
                        Token.TK_ANGLE, Token.TK_TIME, Token.TK_FREQ, Token.TK_STRING,
                        Token.TK_IDENT, Token.TK_URI, Token.TK_HASH, Token.TK_FUNCTION},
                        getCurrentLine());
        }
        return result;
    }

    //  function
//    : FUNCTION S* expr ')' S*
//    ;
    private PropertyValue function() throws IOException {
        Token t = next();
        if (t == Token.TK_FUNCTION) {
            enterNesting();
            try {
                return functionBody(getTokenValue(t));
            } finally {
                leaveNesting(1);
            }
        } else {
            save(t);
            throw new CSSParseException(t, Token.TK_FUNCTION, getCurrentLine());
        }
    }

    /**
     * The arguments and closing parenthesis of the function f, the function token
     * itself already read.
     */
    private PropertyValue functionBody(String f) throws IOException {
        PropertyValue result;
        Token t;
        skip_whitespace();

        if (CalcExpression.isMathFunction(f)) {
            // Parsed with its own grammar, up to and including the closing parenthesis.
            result = mathFunction(f);
            skip_whitespace();
            return result;
        }

        List<PropertyValue> params = expr(false);
        t = next();
        if (t != Token.TK_RPAREN) {
            save(t);
            throw new CSSParseException(t, Token.TK_RPAREN, getCurrentLine());
        }

        if (CSSValueText.containsVarFunction(params)) {
            // A parameter references a custom property, so the function
            // cannot be evaluated yet. Keep it as a generic function; the
            // whole declaration becomes pending and is re-parsed (and then
            // evaluated here) once the var() references are substituted.
            result = new PropertyValue(new FSFunction(f.substring(0, f.length() - 1), params));
        } else if (f.equals("rgb(") || f.equals("rgba(")) {
            result = new PropertyValue(createRGBColorFromFunction(params));
        } else if (f.equals("hsl(") || f.equals("hsla(")) {
            result = new PropertyValue(createRGBColorFromHSLFunction(params));
        } else if (f.equalsIgnoreCase("color-mix(")) {
            result = new PropertyValue(ColorMix.mix(params, getCurrentLine()));
        } else if (f.equals("cmyk(")) {
            if (!isSupportCMYKColors()) {
                throw new CSSParseException(
                        "The current output device does not support CMYK colors", getCurrentLine());
            }
            //in accordance to http://www.w3.org/TR/css3-gcpm/#cmyk-colors
            result = new PropertyValue(createCMYKColorFromFunction(params));
        } else {
            result = new PropertyValue(new FSFunction(f.substring(0, f.length() - 1), params));
        }

        skip_whitespace();

        return result;
    }

    /**
     * Parses the arguments of calc(), min(), max() or clamp() and the closing
     * parenthesis (CSS Values 4, 10. Mathematical Expressions).
     */
    private PropertyValue mathFunction(String functionToken) throws IOException {
        String name = functionToken.substring(0, functionToken.length() - 1).toLowerCase(Locale.ROOT);

        CalcExpression expression;
        if (name.equals("calc")) {
            expression = new CalcExpression.Calc(mathSum());
        } else {
            List<CalcExpression> arguments = new ArrayList<>();
            arguments.add(mathSum());
            while (nextWithSave() == Token.TK_COMMA) {
                next();
                skip_whitespace();
                arguments.add(mathSum());
            }
            if (name.equals("clamp") && arguments.size() != 3) {
                throw new CSSParseException("clamp() takes three arguments", getCurrentLine());
            }
            expression = new CalcExpression.Comparison(name, arguments);
        }

        Token t = next();
        if (t != Token.TK_RPAREN) {
            save(t);
            throw new CSSParseException(t, Token.TK_RPAREN, getCurrentLine());
        }

        if (expression.varReferences().isEmpty()) {
            String error = CalcExpression.typeError(expression);
            if (error != null) {
                throw new CSSParseException(error + " in " + expression.toCSS(), getCurrentLine());
            }
        }

        return new PropertyValue(expression);
    }

    private CalcExpression mathSum() throws IOException {
        List<CalcExpression> terms = new ArrayList<>();
        List<Boolean> subtract = new ArrayList<>();
        terms.add(mathProduct());

        while (true) {
            Token t = nextWithSave();
            if (t != Token.TK_PLUS && t != Token.TK_MINUS) {
                break;
            }
            next();
            skip_whitespace();
            subtract.add(t == Token.TK_MINUS);
            terms.add(mathProduct());
        }

        return terms.size() == 1 ? terms.get(0) : new CalcExpression.Sum(terms, subtract);
    }

    private CalcExpression mathProduct() throws IOException {
        CalcExpression left = mathValue();

        int entered = 0;
        try {
            while (true) {
                Token t = nextWithSave();
                if (t != Token.TK_ASTERISK && t != Token.TK_VIRGULE) {
                    break;
                }
                next();
                skip_whitespace();
                // A product is a left-leaning tree, one level deeper per factor.
                enterNesting();
                entered++;
                left = new CalcExpression.Product(left, mathValue(), t == Token.TK_VIRGULE);
            }
        } finally {
            leaveNesting(entered);
        }

        return left;
    }

    private CalcExpression mathValue() throws IOException {
        Token t = nextWithSave();
        if (t.getType() == Token.OTHER && "(".equals(getTokenValue(t))) {
            next();
            skip_whitespace();
            CalcExpression inner;
            enterNesting();
            try {
                inner = mathSum();
            } finally {
                leaveNesting(1);
            }
            Token close = next();
            if (close != Token.TK_RPAREN) {
                save(close);
                throw new CSSParseException(close, Token.TK_RPAREN, getCurrentLine());
            }
            skip_whitespace();
            return inner;
        }

        PropertyValue value = term(false);

        if (value.getCalc() != null) {
            // A nested calc(), min(), max() or clamp().
            return value.getCalc();
        }

        if (value.getPropertyValueType() == PropertyValue.VALUE_TYPE_FUNCTION &&
            value.getFunction() != null && "var".equalsIgnoreCase(value.getFunction().getName())) {
            return new CalcExpression.VarReference(value);
        }

        short type = value.getPrimitiveType();
        if (type == CSSPrimitiveValue.CSS_NUMBER) {
            return new CalcExpression.Leaf(value, CalcExpression.Kind.NUMBER);
        } else if (type == CSSPrimitiveValue.CSS_PERCENTAGE ||
                   AbstractPropertyBuilder.isLengthHelper(value)) {
            return new CalcExpression.Leaf(value, CalcExpression.Kind.LENGTH);
        }

        throw new CSSParseException(value.getCssText() + " is not allowed in a math function", getCurrentLine());
    }

    private FSCMYKColor createCMYKColorFromFunction(List<PropertyValue> params) {
        if (params.size() != 4) {
            throw new CSSParseException(
                    "The cmyk() function must have exactly four parameters",
                    getCurrentLine());
        }

        float[] colorComponents = new float[4];

        for (int i = 0; i < params.size(); i++) {
            colorComponents[i] = parseCMYKColorComponent(params.get(i), (i + 1)); //Warning on the truncation?
        }

        return new FSCMYKColor(colorComponents[0], colorComponents[1], colorComponents[2], colorComponents[3]);

    }

    private float parseCMYKColorComponent(PropertyValue value, int paramNo) {
        short type = value.getPrimitiveType();
        float result;
        if (type == CSSPrimitiveValue.CSS_NUMBER) {
            result = value.getFloatValue();
        } else if (type == CSSPrimitiveValue.CSS_PERCENTAGE) {
            result = value.getFloatValue() / 100.0f;
        } else {
            throw new CSSParseException(
                    "Parameter " + paramNo + " to the cmyk() function is " +
                            "not a number or a percentage", getCurrentLine());
        }

        if (result < 0.0f || result > 1.0f) {
            throw new CSSParseException(
                    "Parameter " + paramNo + " to the cmyk() function must be between zero and one", getCurrentLine());
        }

        return result;
    }

    private FSRGBColor createRGBColorFromFunction(List<PropertyValue> params) {
        if (params.size() != 3 && params.size() != 4) {
            throw new CSSParseException(
                    "The rgb()/rgba() function must have three or four parameters",
                    getCurrentLine());
        }

        int red = 0;
        int green = 0;
        int blue = 0;
        for (int i = 0; i < 3; i++) {
            PropertyValue value = params.get(i);
            short type = value.getPrimitiveType();
            if (type != CSSPrimitiveValue.CSS_PERCENTAGE &&
                    type != CSSPrimitiveValue.CSS_NUMBER) {
                throw new CSSParseException(
                        "Parameter " + (i + 1) + " to the rgb()/rgba() function is " +
                                "not a number or percentage", getCurrentLine());
            }

            float f = value.getFloatValue();
            if (type == CSSPrimitiveValue.CSS_PERCENTAGE) {
                f = f / 100 * 255;
            }
            if (f < 0) {
                f = 0;
            } else if (f > 255) {
                f = 255;
            }

            switch (i) {
                case 0:
                    red = (int) f;
                    break;
                case 1:
                    green = (int) f;
                    break;
                case 2:
                    blue = (int) f;
                    break;
            }
        }

        if (params.size() == 4) {
            return new FSRGBColor(red, green, blue, parseAlphaComponent(params.get(3), "rgb()/rgba()"));
        }
        return new FSRGBColor(red, green, blue);
    }

    /**
     * Parses the optional fourth (alpha) parameter of the rgb()/rgba() and
     * hsl()/hsla() functions: either a number (0..1) or a percentage
     * (0%..100%), clamped to that range as defined in
     * <a href="https://www.w3.org/TR/css-color-4/#alpha-syntax">CSS Color Module Level 4</a>.
     */
    private float parseAlphaComponent(PropertyValue value, String function) {
        short type = value.getPrimitiveType();
        float result;
        if (type == CSSPrimitiveValue.CSS_NUMBER) {
            result = value.getFloatValue();
        } else if (type == CSSPrimitiveValue.CSS_PERCENTAGE) {
            result = value.getFloatValue() / 100.0f;
        } else {
            throw new CSSParseException(
                    "The alpha parameter to the " + function + " function is " +
                    "not a number or percentage", getCurrentLine());
        }

        if (result < 0f) {
            result = 0f;
        } else if (result > 1f) {
            result = 1f;
        }

        return result;
    }

    private FSRGBColor createRGBColorFromHSLFunction(List<PropertyValue> params) {
        if (params.size() != 3 && params.size() != 4) {
            throw new CSSParseException(
                    "The hsl()/hsla() function must have three or four parameters",
                    getCurrentLine());
        }

        PropertyValue hueValue = params.get(0);
        float hue;
        switch (hueValue.getPrimitiveType()) {
            case CSSPrimitiveValue.CSS_NUMBER:
            case CSSPrimitiveValue.CSS_DEG:
                hue = hueValue.getFloatValue();
                break;
            case CSSPrimitiveValue.CSS_RAD:
                hue = (float) Math.toDegrees(hueValue.getFloatValue());
                break;
            case CSSPrimitiveValue.CSS_GRAD:
                hue = hueValue.getFloatValue() * 0.9f;
                break;
            default:
                throw new CSSParseException(
                        "Parameter 1 to the hsl() function is " +
                        "not a number or angle", getCurrentLine());
        }

        float saturation = parseHSLColorComponent(params.get(1), 2);
        float lightness = parseHSLColorComponent(params.get(2), 3);

        FSRGBColor color = FSRGBColor.fromHSL(hue, saturation, lightness);
        if (params.size() == 4) {
            return color.withAlpha(parseAlphaComponent(params.get(3), "hsl()/hsla()"));
        }
        return color;
    }

    private float parseHSLColorComponent(PropertyValue value, int paramNo) {
        short type = value.getPrimitiveType();
        if (type != CSSPrimitiveValue.CSS_NUMBER &&
            type != CSSPrimitiveValue.CSS_PERCENTAGE) {
            throw new CSSParseException(
                    "Parameter " + paramNo + " to the hsl() function is " +
                    "not a number or percentage", getCurrentLine());
        }

        float result = value.getFloatValue() / 100.0f;
        if (result < 0f) {
            result = 0f;
        } else if (result > 1f) {
            result = 1f;
        }

        return result;
    }

    //  /*
//  * There is a constraint on the color that it must
//  * have either 3 or 6 hex-digits (i.e., [0-9a-fA-F])
//  * after the "#"; e.g., "#000" is OK, but "#abcd" is not.
//  */
// hexcolor
//   : HASH S*
//   ;
    private PropertyValue hexcolor() throws IOException {
        //System.out.println("hexcolor()");
        PropertyValue result = null;
        Token t = next();
        if (t == Token.TK_HASH) {
            String s = getTokenValue(t);
            int len = s.length();
            if ((len != 3 && len != 4 && len != 6 && len != 8) || !isHexString(s)) {
                save(t);
                throw new CSSParseException('#' + s + " is not a valid color definition", getCurrentLine());
            }
            FSRGBColor color = null;
            if (len == 3 || len == 4) {
                // #rgb, #rgba: each digit doubled.
                int alpha = len == 4 ? convertToInteger(s.charAt(3), s.charAt(3)) : 255;
                color = new FSRGBColor(
                        convertToInteger(s.charAt(0), s.charAt(0)),
                        convertToInteger(s.charAt(1), s.charAt(1)),
                        convertToInteger(s.charAt(2), s.charAt(2)),
                        alpha / 255f);
            } else { /* #rrggbb, #rrggbbaa */
                int alpha = len == 8 ? convertToInteger(s.charAt(6), s.charAt(7)) : 255;
                color = new FSRGBColor(
                        convertToInteger(s.charAt(0), s.charAt(1)),
                        convertToInteger(s.charAt(2), s.charAt(3)),
                        convertToInteger(s.charAt(4), s.charAt(5)),
                        alpha / 255f);
            }
            result = new PropertyValue(color);
            skip_whitespace();
        } else {
            save(t);
            throw new CSSParseException(t, Token.TK_HASH, getCurrentLine());
        }

        return result;
    }

    private boolean isHexString(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (!isHexChar(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private int convertToInteger(char hexchar1, char hexchar2) {
        int result = convertToInteger(hexchar1);
        result <<= 4;
        result |= convertToInteger(hexchar2);
        return result;
    }

    private int convertToInteger(char hexchar1) {
        if (hexchar1 >= '0' && hexchar1 <= '9') {
            return hexchar1 - '0';
        } else if (hexchar1 >= 'a' && hexchar1 <= 'f') {
            return hexchar1 - 'a' + 10;
        } else { /* if (hexchar1 >= 'A' && hexchar1 <= 'F') */
            return hexchar1 - 'A' + 10;
        }
    }

    private void skip_whitespace() throws IOException {
        Token t;
        while ((t = next()) == Token.TK_S) {
            // skip
        }
        save(t);
    }

    private void skip_whitespace_and_cdocdc() throws IOException {
        Token t;
        while (true) {
            t = next();
            if (!(t == Token.TK_S || t == Token.TK_CDO || t == Token.TK_CDC)) {
                break;
            }
        }
        save(t);
    }

    private Token next() throws IOException {
        if (_saved != null) {
            Token result = _saved;
            _saved = null;
            return result;
        } else {
            return _lexer.yylex();
        }
    }

    private void save(Token t) {
        if (_saved != null) {
            throw new RuntimeException("saved must be null");
        }
        _saved = t;
    }

    private Token nextWithSave() throws IOException {
        Token result = next();
        save(result);
        return result;
    }

    /**
     * Enters one level of nesting; the caller leaves it with {@link #leaveNesting}
     * in a finally block. Past {@link #MAX_NESTING} the declaration or rule is
     * dropped.
     */
    private void enterNesting() {
        if (_nesting >= MAX_NESTING) {
            throw new CSSParseException("Nested deeper than " + MAX_NESTING + " levels", getCurrentLine());
        }
        _nesting++;
    }

    private void leaveNesting(int levels) {
        _nesting -= levels;
    }

    private void error(CSSParseException e, String what, boolean rethrowEOF) {
        if (!e.isCallerNotified()) {
            String message = e.getMessage() + " Skipping " + what + ".";
            _errorHandler.error(_URI, message);
        }
        e.setCallerNotified(true);
        if (e.isEOF() && rethrowEOF) {
            throw e;
        }
    }

    private void recover(boolean needBlock, boolean stopBeforeBlockClose) throws IOException {
        int braces = 0;
        boolean foundBlock = false;
        LOOP:
        while (true) {
            Token t = next();
            if (t == Token.TK_EOF) {
                return;
            }
            switch (t.getType()) {
                case Token.LBRACE:
                    foundBlock = true;
                    braces++;
                    break;
                case Token.RBRACE:
                    if (braces == 0) { // todo: zach: is this condition satisfiable?
                        if (stopBeforeBlockClose) {
                            save(t);
                            break LOOP;
                        }
                    } else {
                        braces--;
                        if (braces == 0) {
                            break LOOP;
                        }
                    }
                    break;
                case Token.SEMICOLON:
                    if (braces == 0 && ((!needBlock) || foundBlock)) {
                        break LOOP;
                    }
                    break;
            }
        }
        skip_whitespace();
    }

    public void reset(Reader r) {
        _saved = null;
        _nesting = 0;
        _inHas = false;
        _namespaces.clear();
        _lexer.yyreset(r);
        _lexer.setyyline(0);
    }

    public CSSErrorHandler getErrorHandler() {
        return _errorHandler;
    }

    public void setErrorHandler(CSSErrorHandler errorHandler) {
        _errorHandler = errorHandler;
    }

    private String getRawTokenValue() {
        return _lexer.yytext();
    }

    private String getTokenValue(Token t) {
        return getTokenValue(t, false);
    }

    private String getTokenValue(Token t, boolean literal) {
        int start;
        int count;
        switch (t.getType()) {
            case Token.STRING:
                count = _lexer.yylength();
                return processEscapes(_lexer.yytext().toCharArray(), 1, count - 1);
            case Token.HASH:
                count = _lexer.yylength();
                return processEscapes(_lexer.yytext().toCharArray(), 1, count);
            case Token.URI:
                char[] ch = _lexer.yytext().toCharArray();
                start = 4;
                while (ch[start] == '\t' || ch[start] == '\r' ||
                        ch[start] == '\n' || ch[start] == '\f') {
                    start++;
                }
                if (ch[start] == '\'' || ch[start] == '"') {
                    start++;
                }
                int end = ch.length - 2;
                while (ch[end] == '\t' || ch[end] == '\r' ||
                        ch[end] == '\n' || ch[end] == '\f') {
                    end--;
                }
                if (ch[end] == '\'' || ch[end] == '"') {
                    end--;
                }

                String uriResult = processEscapes(ch, start, end + 1);
                String uriResolved = ThreadCtx.get().sharedContext().getUserAgentCallback().resolveUri(_URI, uriResult);

                if (uriResolved == null) {
                    XRLog.log(Level.INFO, LogMessageId.LogMessageId1Param.LOAD_URI_RESOLVER_REJECTED_RESOLVING_URI_AT_URI_IN_CSS_STYLESHEET, uriResult);
                }

                return uriResolved == null ? "" : uriResolved;
            case Token.AT_RULE:
            case Token.IDENT:
            case Token.FUNCTION:
                start = t.getType() == Token.AT_RULE ? 1 : 0;
                count = _lexer.yylength();
                String result = processEscapes(_lexer.yytext().toCharArray(), start, count);
                if (!literal) {
                    result = result.toLowerCase();
                }
                return result;
            default:
                return _lexer.yytext();
        }
    }

    private int getCurrentLine() {
        return _lexer.yyline();
    }

    private static boolean isHexChar(char c) {
        return (c >= '0' && c <= '9') || (c >= 'A' && c <= 'F') || (c >= 'a' && c <= 'f');
    }

    private static String processEscapes(char[] ch, int start, int end) {
        StringBuilder result = new StringBuilder(ch.length + 10);

        for (int i = start; i < end; i++) {
            char c = ch[i];

            if (c == '\\') {
                // eat escaped newlines and handle te\st == test situations
                if (i < end - 2 && (ch[i + 1] == '\r' && ch[i + 2] == '\n')) {
                    i += 2;
                    continue;
                } else {
                    if ((i + 1) < ch.length && (ch[i + 1] == '\n' || ch[i + 1] == '\r' || ch[i + 1] == '\f')) {
                        i++;
                        continue;
                    } else if ((i + 1) >= ch.length) {
                        // process \ escaped (\\)
                        result.append(c);
                        continue;
                    } else if (!isHexChar(ch[i + 1])) {
                        continue;
                    }
                }

                // Unicode escapes
                int current = ++i;
                while (i < end && isHexChar(ch[i]) && i - current < 6) {
                    i++;
                }

                int cvalue = Integer.parseInt(new String(ch, current, i - current), 16);
                if (cvalue < 0xFFFF) {
                    result.append((char) cvalue);
                }

                i--;

                if (i < end - 2 && (ch[i + 1] == '\r' && ch[i + 2] == '\n')) {
                    i += 2;
                } else if (i < end - 1 &&
                        (ch[i + 1] == ' ' || ch[i + 1] == '\t' ||
                                ch[i + 1] == '\n' || ch[i + 1] == '\r' ||
                                ch[i + 1] == '\f')) {
                    i++;
                }
            } else {
                result.append(c);
            }
        }

        return result.toString();
    }

    public boolean isSupportCMYKColors() {
        return _supportCMYKColors;
    }

    public void setSupportCMYKColors(boolean b) {
        _supportCMYKColors = b;
    }

    private static class NamespacePair {
        private final String _namespaceURI;
        private final String _name;

        public NamespacePair(String namespaceURI, String name) {
            _namespaceURI = namespaceURI;
            _name = name;
        }

        public String getNamespaceURI() {
            return _namespaceURI;
        }

        public String getName() {
            return _name;
        }
    }
}
