package com.openhtmltopdf.css.parser;

import java.io.IOException;
import java.io.StringReader;
import java.util.List;

import com.openhtmltopdf.css.sheet.Ruleset;
import com.openhtmltopdf.css.sheet.Stylesheet;
import com.openhtmltopdf.css.sheet.StylesheetInfo;

/**
 * The condition of an <code>@supports</code> rule (CSS Conditional 3, 6.1, and 4, 2):
 * declarations in parentheses and <code>selector()</code>, joined by <code>and</code>,
 * <code>or</code> and <code>not</code>.
 *
 * <p>A declaration is supported if it parses here without an error. What is not understood,
 * such as another function, is not supported.
 */
final class SupportsCondition {
    /** A token of the condition with its text. */
    static final class Part {
        private final Token token;
        private final String text;

        Part(Token token, String text) {
            this.token = token;
            this.text = text;
        }

        private boolean isSpace() {
            return token == Token.TK_S;
        }

        private boolean isKeyword(String keyword) {
            return token == Token.TK_IDENT && keyword.equalsIgnoreCase(text);
        }

        private boolean opens() {
            return token == Token.TK_FUNCTION || (token.getType() == Token.OTHER && "(".equals(text));
        }

        private boolean closes() {
            return token == Token.TK_RPAREN;
        }
    }

    private final List<Part> parts;
    private final boolean cmykColors;
    private final int maxDepth;

    SupportsCondition(List<Part> parts, boolean cmykColors, int maxDepth) {
        this.parts = parts;
        this.cmykColors = cmykColors;
        this.maxDepth = maxDepth;
    }

    /**
     * @throws CSSParseException if it is not a condition
     */
    boolean isTrue() {
        return condition(0, parts.size(), 0);
    }

    // not <in-parens> | <in-parens> [ and <in-parens> ]* | <in-parens> [ or <in-parens> ]*
    private boolean condition(int start, int end, int depth) {
        if (depth > maxDepth) {
            throw invalid();
        }

        int pos = skipSpace(start, end);
        boolean not = pos < end && parts.get(pos).isKeyword("not");
        if (not) {
            pos = skipSpace(pos + 1, end);
        }

        int close = closing(pos, end);
        boolean result = inParens(pos, close, depth) != not;
        pos = skipSpace(close + 1, end);

        String operator = null;
        while (pos < end) {
            String found = parts.get(pos).isKeyword("and") ? "and" : parts.get(pos).isKeyword("or") ? "or" : null;
            // The two cannot be mixed without parentheses.
            if (not || found == null || (operator != null && !operator.equals(found))) {
                throw invalid();
            }
            operator = found;

            pos = skipSpace(pos + 1, end);
            close = closing(pos, end);
            boolean operand = inParens(pos, close, depth);
            result = "and".equals(operator) ? result & operand : result | operand;
            pos = skipSpace(close + 1, end);
        }

        return result;
    }

    // ( <condition> ) | ( <declaration> ) | selector( ... ) | <function>
    private boolean inParens(int open, int close, int depth) {
        Part first = parts.get(open);

        if (first.token == Token.TK_FUNCTION) {
            return "selector(".equalsIgnoreCase(first.text) && isSelectorSupported(text(open + 1, close));
        }

        int inner = skipSpace(open + 1, close);
        if (inner < close && (parts.get(inner).opens() || parts.get(inner).isKeyword("not"))) {
            return condition(inner, close, depth + 1);
        }
        return isDeclarationSupported(text(open + 1, close));
    }

    private int skipSpace(int start, int end) {
        int pos = start;
        while (pos < end && parts.get(pos).isSpace()) {
            pos++;
        }
        return pos;
    }

    /** The parenthesis that closes the one, or the function, at <code>open</code>. */
    private int closing(int open, int end) {
        if (open < end && parts.get(open).opens()) {
            int nested = 0;
            for (int i = open; i < end; i++) {
                if (parts.get(i).opens()) {
                    nested++;
                } else if (parts.get(i).closes() && --nested == 0) {
                    return i;
                }
            }
        }
        throw invalid();
    }

    private String text(int start, int end) {
        StringBuilder result = new StringBuilder();
        for (Part part : parts.subList(start, end)) {
            result.append(part.text);
        }
        return result.toString();
    }

    private static CSSParseException invalid() {
        return new CSSParseException("Invalid @supports condition", -1);
    }

    private boolean isDeclarationSupported(String declaration) {
        boolean[] failed = new boolean[1];
        Ruleset ruleset = parser(failed).parseDeclaration(StylesheetInfo.AUTHOR, declaration);

        return !failed[0] && ruleset.getInvalidPropertyDeclarations().isEmpty() &&
               !(ruleset.getPropertyDeclarations().isEmpty() && ruleset.getCustomPropertyDeclarations().isEmpty());
    }

    private boolean isSelectorSupported(String selector) {
        boolean[] failed = new boolean[1];
        try {
            Stylesheet sheet = parser(failed).parseStylesheet(
                    null, StylesheetInfo.AUTHOR, new StringReader(selector + "{color:red}"));
            return !failed[0] && !sheet.getContents().isEmpty();
        } catch (IOException e) {
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    private CSSParser parser(boolean[] failed) {
        CSSParser parser = new CSSParser((uri, message) -> failed[0] = true);
        parser.setSupportCMYKColors(cmykColors);
        return parser;
    }
}
