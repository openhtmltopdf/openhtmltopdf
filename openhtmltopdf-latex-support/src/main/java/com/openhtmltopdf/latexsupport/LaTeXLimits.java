package com.openhtmltopdf.latexsupport;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import uk.ac.ed.ph.snuggletex.SnuggleEngine;
import uk.ac.ed.ph.snuggletex.SnugglePackage;
import uk.ac.ed.ph.snuggletex.definitions.BuiltinCommand;
import uk.ac.ed.ph.snuggletex.definitions.CommandType;

/**
 * Checks LaTeX input before SnuggleTeX parses it. SnuggleTeX expands user-defined
 * commands without a budget, so <code>\newcommand{\x}{\x\x}</code> never ends and a few
 * commands that each repeat the one before grow exponentially; and it parses nested
 * groups and the arguments of commands recursively, so deep nesting overflows the stack.
 *
 * <p>This runs a simplified tokeniser over the input that only counts. Like SnuggleTeX
 * it works on the text: a user-defined command is replaced by its definition with the
 * arguments put in as text, and reading goes on from the start of the replacement, so
 * names pasted together from a definition and an argument or the text after it are
 * found as SnuggleTeX finds them. Command names, arguments and definitions are read by
 * the rules of SnuggleTeX's tokeniser. Nesting is counted over groups, environments,
 * math, <code>\left...\right</code> and the arguments of built-in commands, braced or
 * not. It works from a buffer and a stack of its own, so it can not overflow the stack
 * itself.</p>
 */
final class LaTeXLimits {
    // Characters expansion may add to the input; real formulas add a few hundred.
    private static final int MAX_ADDED_CHARS = 100_000;

    // Nesting of groups, environments, math, \left...\right and built-in command
    // arguments; real formulas nest a handful.
    private static final int MAX_NESTING = 100;

    // Names SnuggleTeX does not let a document redefine.
    private static final Set<String> RESERVED = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "newcommand", "renewcommand", "newenvironment", "renewenvironment", "begin", "end", "(", ")", "[", "]")));

    private LaTeXLimits() {
    }

    /**
     * @return why the input is refused, or null if it can be parsed
     */
    static String check(String latex, SnuggleEngine engine) {
        return new Expander(latex, engine).run();
    }

    private static final class Macro {
        final int args;
        final String optionalDefault;
        final String body;
        final String endBody;

        Macro(int args, String optionalDefault, String body, String endBody) {
            this.args = args;
            this.optionalDefault = optionalDefault;
            this.body = body;
            this.endBody = endBody;
        }
    }

    // Kinds of entries on the nesting stack.
    private static final int GROUP = 0;
    private static final int ENVIRONMENT = 1;
    private static final int MATH = 2;
    private static final int DOLLAR_MATH = 3;
    private static final int LEFT = 4;
    private static final int OPTIONAL = 5;
    private static final int COMMAND = 6;

    /** An entry on the nesting stack; for COMMAND the arguments still to come. */
    private static final class Level {
        final int kind;
        int remaining;
        boolean optionalPending;

        Level(int kind, int remaining, boolean optionalPending) {
            this.kind = kind;
            this.remaining = remaining;
            this.optionalPending = optionalPending;
        }
    }

    private static final class Refused extends Exception {
        private static final long serialVersionUID = 1L;

        Refused(String message) {
            super(message, null, false, false);
        }
    }

    private static final class Expander {
        private final SnuggleEngine engine;
        // The text still to read, reversed: the next character is at the end.
        private final StringBuilder rest;
        private final int limit;
        private int created;
        private final Map<String, Macro> commands = new HashMap<>();
        private final Map<String, Macro> environments = new HashMap<>();
        private final Deque<String> openEnvironments = new ArrayDeque<>();
        private final Deque<Level> levels = new ArrayDeque<>();

        Expander(String latex, SnuggleEngine engine) {
            this.engine = engine;
            this.rest = new StringBuilder(latex).reverse();
            this.limit = latex.length() + MAX_ADDED_CHARS;
            this.created = latex.length();
        }

        String run() {
            try {
                loop();
                return null;
            } catch (Refused e) {
                return e.getMessage();
            }
        }

        private void loop() throws Refused {
            while (true) {
                int c = peek();
                if (c < 0) {
                    return;
                }
                if (Character.isWhitespace(c)) {
                    next();
                } else if (c == '%') {
                    skipComment();
                } else if (c == '\\') {
                    next();
                    controlSequence(readName());
                } else if (c == '{') {
                    next();
                    push(GROUP, 0, false);
                } else if (c == '}') {
                    next();
                    close(GROUP);
                } else if (c == '$') {
                    next();
                    if (!close(DOLLAR_MATH)) {
                        push(DOLLAR_MATH, 0, false);
                    }
                } else if (c == '[' && !levels.isEmpty() && levels.peek().optionalPending) {
                    next();
                    levels.peek().optionalPending = false;
                    push(OPTIONAL, 0, false);
                } else if (c == ']' && !levels.isEmpty() && levels.peek().kind == OPTIONAL) {
                    next();
                    levels.pop();
                } else {
                    skipRun();
                    unit();
                }
            }
        }

        private void controlSequence(String name) throws Refused {
            switch (name) {
            case "newcommand":
                defineCommand(false);
                return;
            case "renewcommand":
                defineCommand(true);
                return;
            case "newenvironment":
                defineEnvironment(false);
                return;
            case "renewenvironment":
                defineEnvironment(true);
                return;
            case "begin": {
                String env = readEnvironmentName();
                if (env == null) {
                    return;
                }
                Macro user = environments.get(env);
                if (user != null || builtinEnvironment(env)) {
                    openEnvironments.push(env);
                    push(ENVIRONMENT, 0, false);
                }
                if (user != null) {
                    expand(user, user.body);
                }
                return;
            }
            case "end": {
                String env = readEnvironmentName();
                if (env == null || openEnvironments.isEmpty() || !openEnvironments.peek().equals(env)) {
                    return;
                }
                openEnvironments.pop();
                close(ENVIRONMENT);
                Macro user = environments.get(env);
                if (user != null) {
                    prepend(user.endBody);
                }
                return;
            }
            case "verb":
            case "verb*":
                skipVerb();
                unit();
                return;
            case "(":
            case "[":
                push(MATH, 0, false);
                return;
            case ")":
            case "]":
                close(MATH);
                return;
            default:
            }

            // User-defined commands come before built-in ones, as in SnuggleTeX.
            Macro command = commands.get(name);
            if (command != null) {
                expand(command, command.body);
                return;
            }
            if ("left".equals(name)) {
                push(LEFT, 0, false);
                skipDelimiter();
                return;
            }
            if ("right".equals(name)) {
                skipDelimiter();
                close(LEFT);
                return;
            }
            BuiltinCommand builtin = builtin(name);
            if (builtin != null) {
                int args = builtin.getType() == CommandType.COMBINER ? 1 : builtin.getArgumentCount();
                boolean optional = builtin.isAllowingOptionalArgument();
                if (args > 0) {
                    push(COMMAND, args, optional);
                    return;
                }
            }
            unit();
        }

        // ---- nesting

        private void push(int kind, int remaining, boolean optional) throws Refused {
            levels.push(new Level(kind, remaining, optional));
            if (levels.size() > MAX_NESTING) {
                throw new Refused("nested more than " + MAX_NESTING + " levels deep");
            }
        }

        /** One argument's worth of input has been read. */
        private void unit() {
            while (!levels.isEmpty() && levels.peek().kind == COMMAND) {
                Level top = levels.peek();
                top.optionalPending = false;
                if (--top.remaining > 0) {
                    return;
                }
                levels.pop();
            }
        }

        /**
         * Closes the innermost level of this kind if only command arguments are open
         * above it; else, as a stray closer, it changes nothing.
         */
        private boolean close(int kind) {
            int above = 0;
            for (Level level : levels) {
                if (level.kind == kind) {
                    for (int i = 0; i <= above; i++) {
                        levels.pop();
                    }
                    unit();
                    return true;
                }
                if (level.kind != COMMAND && level.kind != OPTIONAL) {
                    return false;
                }
                above++;
            }
            return false;
        }

        // ---- definitions and expansion

        private void defineCommand(boolean replace) throws Refused {
            skipSpacesAndComments();
            boolean braced = false;
            if (peek() == '{') {
                next();
                braced = true;
                skipSpacesAndComments();
            }
            if (peek() != '\\') {
                return;
            }
            next();
            String name = readName();
            if (name.isEmpty() || RESERVED.contains(name)) {
                return;
            }
            if (braced) {
                skipSpacesAndComments();
                if (peek() != '}') {
                    return;
                }
                next();
            }
            int[] args = new int[1];
            String[] optional = new String[1];
            if (!readArgumentDefinition(args, optional)) {
                return;
            }
            if (peek() != '{') {
                return;
            }
            next();
            String body = readBraced();
            if (body == null) {
                return;
            }
            skipSpacesAndComments();
            boolean exists = commands.containsKey(name) || builtin(name) != null;
            if (replace == exists) {
                commands.put(name, new Macro(args[0], optional[0], body, null));
            }
        }

        private void defineEnvironment(boolean replace) throws Refused {
            String name = readEnvironmentName();
            if (name == null || RESERVED.contains(name)) {
                return;
            }
            skipSpacesAndComments();
            int[] args = new int[1];
            String[] optional = new String[1];
            if (!readArgumentDefinition(args, optional)) {
                return;
            }
            if (peek() != '{') {
                return;
            }
            next();
            String begin = readBraced();
            if (begin == null) {
                return;
            }
            skipSpacesAndComments();
            if (peek() != '{') {
                return;
            }
            next();
            String end = readBraced();
            if (end == null) {
                return;
            }
            boolean exists = environments.containsKey(name) || builtinEnvironment(name);
            if (replace == exists) {
                environments.put(name, new Macro(args[0], optional[0], begin, end));
            }
        }

        /** [n][default] of a definition; false if SnuggleTeX refuses it. */
        private boolean readArgumentDefinition(int[] args, String[] optional) {
            skipSpacesAndComments();
            if (peek() == '[') {
                next();
                String count = readSquare();
                if (count == null) {
                    return false;
                }
                try {
                    args[0] = Integer.parseInt(count.trim());
                } catch (NumberFormatException e) {
                    return false;
                }
                if (args[0] < 0 || args[0] > 9) {
                    return false;
                }
                skipSpacesAndComments();
                if (peek() == '[') {
                    next();
                    optional[0] = readSquare();
                    if (optional[0] == null || args[0] == 0) {
                        return false;
                    }
                }
            }
            skipSpacesAndComments();
            return true;
        }

        /** Reads the arguments that follow, substitutes them into the body and queues the result. */
        private void expand(Macro macro, String body) throws Refused {
            List<String> args = new ArrayList<>();
            int required = macro.args;
            if (required > 0 || macro.optionalDefault != null) {
                skipSpacesAndComments();
            }
            if (macro.optionalDefault != null) {
                required--;
                if (peek() == '[') {
                    next();
                    String given = readSquare();
                    if (given == null) {
                        return;
                    }
                    args.add(given);
                } else {
                    args.add(macro.optionalDefault);
                }
            }
            for (int i = 0; i < required; i++) {
                skipSpacesAndComments();
                int c = peek();
                if (c < 0 || c == '}') {
                    // SnuggleTeX reports a missing argument and does not expand.
                    return;
                }
                if (c != '{') {
                    // SnuggleTeX then takes the next token, which can be a whole built-in
                    // command with its arguments, a number or a run of text; not modelled.
                    throw new Refused("a user-defined command or environment has an argument without braces");
                }
                next();
                String arg = readBraced();
                if (arg == null) {
                    return;
                }
                args.add(arg);
            }

            StringBuilder result = new StringBuilder();
            boolean escaped = false;
            for (int i = 0; i < body.length(); i++) {
                char ch = body.charAt(i);
                if (escaped) {
                    result.append(ch);
                    escaped = false;
                } else if (ch == '\\') {
                    result.append(ch);
                    escaped = true;
                } else if (ch == '#') {
                    if (i + 1 < body.length() && Character.isDigit(body.charAt(i + 1))) {
                        int index = body.charAt(++i) - '1';
                        if (index >= 0 && index < args.size()) {
                            result.append(args.get(index));
                        }
                    }
                } else {
                    result.append(ch);
                }
                if (created + result.length() > limit) {
                    throw new Refused("user-defined commands expand to more than " + MAX_ADDED_CHARS + " additional characters");
                }
            }
            prepend(result);
        }

        private void prepend(CharSequence text) throws Refused {
            created += text.length();
            if (created > limit) {
                throw new Refused("user-defined commands expand to more than " + MAX_ADDED_CHARS + " additional characters");
            }
            for (int i = text.length() - 1; i >= 0; i--) {
                rest.append(text.charAt(i));
            }
        }

        // ---- reading, by the rules of SnuggleTeX's tokeniser

        private int peek() {
            int n = rest.length();
            return n == 0 ? -1 : rest.charAt(n - 1);
        }

        private int next() {
            int n = rest.length();
            if (n == 0) {
                return -1;
            }
            char c = rest.charAt(n - 1);
            rest.setLength(n - 1);
            return c;
        }

        private static boolean isAsciiLetter(int c) {
            return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
        }

        /** The name after a backslash: ASCII letters and an optional star, or one other character. */
        private String readName() {
            int c = peek();
            if (c < 0) {
                return "";
            }
            if (!isAsciiLetter(c)) {
                next();
                return String.valueOf((char) c);
            }
            StringBuilder name = new StringBuilder();
            while (isAsciiLetter(peek())) {
                name.append((char) next());
            }
            if (peek() == '*') {
                name.append((char) next());
            }
            return name.toString();
        }

        /** {name} right after \begin, \end or \newenvironment, or null. */
        private String readEnvironmentName() {
            skipSpacesAndComments();
            if (peek() != '{') {
                return null;
            }
            next();
            String name = readName();
            if (name.isEmpty() || peek() != '}') {
                return null;
            }
            next();
            return name;
        }

        private void skipComment() {
            while (peek() >= 0 && peek() != '\n') {
                next();
            }
        }

        private void skipSpacesAndComments() {
            while (true) {
                int c = peek();
                if (c == '%') {
                    skipComment();
                } else if (c >= 0 && Character.isWhitespace(c)) {
                    next();
                } else {
                    return;
                }
            }
        }

        /** After an opening brace: the text up to the matching one, which is taken too; null if there is none. */
        private String readBraced() {
            StringBuilder text = new StringBuilder();
            int depth = 1;
            boolean escaped = false;
            boolean comment = false;
            while (true) {
                int c = next();
                if (c < 0) {
                    return null;
                }
                if (escaped) {
                    escaped = false;
                } else if (comment) {
                    comment = c != '\n';
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '%') {
                    comment = true;
                } else if (c == '{') {
                    depth++;
                } else if (c == '}' && --depth == 0) {
                    return text.toString();
                }
                text.append((char) c);
            }
        }

        /** After an opening bracket: the text up to the closing one outside braces; null if there is none. */
        private String readSquare() {
            StringBuilder text = new StringBuilder();
            boolean escaped = false;
            boolean comment = false;
            while (true) {
                int c = next();
                if (c < 0) {
                    return null;
                }
                if (escaped) {
                    escaped = false;
                } else if (comment) {
                    comment = c != '\n';
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '%') {
                    comment = true;
                } else if (c == ']') {
                    return text.toString();
                } else if (c == '{') {
                    String inner = readBraced();
                    if (inner == null) {
                        return null;
                    }
                    text.append('{').append(inner).append('}');
                    continue;
                }
                text.append((char) c);
            }
        }

        private void skipVerb() {
            int delimiter = next();
            if (delimiter < 0 || Character.isWhitespace(delimiter)) {
                return;
            }
            while (true) {
                int c = next();
                if (c < 0 || c == delimiter || c == '\n') {
                    return;
                }
            }
        }

        /** The delimiter after \left or \right. */
        private void skipDelimiter() {
            skipSpacesAndComments();
            if (peek() == '\\') {
                next();
                readName();
            } else {
                next();
            }
        }

        /**
         * Text up to the next character with a meaning of its own, spaces included.
         * SnuggleTeX reads a number or a run of text as one token; taking the longest
         * run here never counts more arguments than it does.
         */
        private void skipRun() {
            next();
            while (true) {
                int c = peek();
                if (c < 0 || "\\{}$%[]#&^_~".indexOf(c) >= 0) {
                    return;
                }
                next();
            }
        }

        // ---- built-in definitions

        private BuiltinCommand builtin(String name) {
            for (SnugglePackage p : engine.getPackages()) {
                BuiltinCommand command = p.getBuiltinCommandByTeXName(name);
                if (command != null) {
                    return command;
                }
            }
            return null;
        }

        private boolean builtinEnvironment(String name) {
            for (SnugglePackage p : engine.getPackages()) {
                if (p.getBuiltinEnvironmentByTeXName(name) != null) {
                    return true;
                }
            }
            return false;
        }
    }
}
