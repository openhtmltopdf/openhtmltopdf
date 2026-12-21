package com.openhtmltopdf.latexsupport;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Checks LaTeX input before SnuggleTeX parses it. SnuggleTeX expands user-defined
 * commands without a budget, so <code>\newcommand{\x}{\x\x}</code> never ends and a few
 * commands that each repeat the one before grow exponentially; and it parses nested
 * groups recursively, so deep nesting overflows the stack.
 *
 * <p>This runs a simplified expansion of the input that only counts: user-defined
 * commands and environments are substituted as SnuggleTeX would, everything else is
 * passed over. It works from a queue, so it can not overflow the stack itself.</p>
 */
final class LaTeXLimits {
    // Tokens expansion may add to the input; real formulas add a few hundred.
    private static final int MAX_ADDED_TOKENS = 100_000;

    // Nesting of groups, environments and \left...\right; real formulas nest a handful.
    private static final int MAX_NESTING = 100;

    private LaTeXLimits() {
    }

    /**
     * @return why the input is refused, or null if it can be parsed
     */
    static String check(String latex) {
        List<String> input = tokenise(latex);
        return new Expander(input).run();
    }

    /**
     * Splits into control sequences (with their backslash), parameters (#1), single
     * characters and nothing for comments and white space after a control word.
     */
    static List<String> tokenise(String s) {
        List<String> tokens = new ArrayList<>();
        int i = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < n) {
                int start = i++;
                if (Character.isLetter(s.charAt(i))) {
                    while (i < n && Character.isLetter(s.charAt(i))) {
                        i++;
                    }
                    tokens.add(s.substring(start, i));
                    while (i < n && Character.isWhitespace(s.charAt(i))) {
                        i++;
                    }
                } else {
                    tokens.add(s.substring(start, ++i));
                }
            } else if (c == '%') {
                while (i < n && s.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '#' && i + 1 < n && Character.isDigit(s.charAt(i + 1))) {
                tokens.add(s.substring(i, i + 2));
                i += 2;
            } else {
                tokens.add(String.valueOf(c));
                i++;
            }
        }
        return tokens;
    }

    private static final class Macro {
        final int args;
        final List<String> optionalDefault;
        final List<String> body;
        final List<String> endBody;

        Macro(int args, List<String> optionalDefault, List<String> body, List<String> endBody) {
            this.args = args;
            this.optionalDefault = optionalDefault;
            this.body = body;
            this.endBody = endBody;
        }
    }

    private static final class Expander {
        private final Deque<String> queue;
        private final int limit;
        private final Map<String, Macro> commands = new HashMap<>();
        private final Map<String, Macro> environments = new HashMap<>();
        // Tokens of the input plus every token expansion has queued; bounds all the work.
        private int created;
        private int nesting;

        Expander(List<String> input) {
            this.queue = new ArrayDeque<>(input);
            this.limit = input.size() + MAX_ADDED_TOKENS;
            this.created = input.size();
        }

        String run() {
            while (!queue.isEmpty()) {
                String t = queue.poll();
                switch (t) {
                case "\\newcommand":
                    defineCommand(false);
                    break;
                case "\\renewcommand":
                    defineCommand(true);
                    break;
                case "\\newenvironment":
                    defineEnvironment(false);
                    break;
                case "\\renewenvironment":
                    defineEnvironment(true);
                    break;
                case "{":
                case "\\left":
                    nesting++;
                    break;
                case "}":
                case "\\right":
                    nesting = Math.max(0, nesting - 1);
                    break;
                case "\\begin": {
                    nesting++;
                    Macro env = environments.get(join(peekGroup()));
                    if (env != null) {
                        readArgument();
                        expand(env, env.body);
                    }
                    break;
                }
                case "\\end": {
                    nesting = Math.max(0, nesting - 1);
                    Macro env = environments.get(join(peekGroup()));
                    if (env != null) {
                        readArgument();
                        prepend(env.endBody);
                    }
                    break;
                }
                default:
                    Macro command = commands.get(t);
                    if (command != null) {
                        expand(command, command.body);
                    }
                }
                if (created > limit) {
                    return "user-defined commands expand to more than " + MAX_ADDED_TOKENS + " additional tokens";
                }
                if (nesting > MAX_NESTING) {
                    return "nested more than " + MAX_NESTING + " levels deep";
                }
            }
            return null;
        }

        // \newcommand keeps an existing definition, as SnuggleTeX does; \renewcommand
        // replaces it, defined before or not, so nothing SnuggleTeX expands is missed.
        private void defineCommand(boolean replace) {
            if ("*".equals(queue.peek())) {
                queue.poll();
            }
            List<String> name = readArgument();
            int args = readArgCount();
            List<String> optional = readOptional();
            List<String> body = readArgument();
            if (name.size() == 1 && (replace || !commands.containsKey(name.get(0)))) {
                commands.put(name.get(0), new Macro(args, optional, body, null));
            }
        }

        private void defineEnvironment(boolean replace) {
            String name = join(readArgument());
            int args = readArgCount();
            List<String> optional = readOptional();
            List<String> begin = readArgument();
            List<String> end = readArgument();
            if (replace || !environments.containsKey(name)) {
                environments.put(name, new Macro(args, optional, begin, end));
            }
        }

        private int readArgCount() {
            List<String> count = readOptional();
            if (count == null) {
                return 0;
            }
            try {
                return Math.min(9, Integer.parseInt(join(count).trim()));
            } catch (NumberFormatException e) {
                return 0;
            }
        }

        /** Substitutes the arguments that follow into the body and queues the result. */
        private void expand(Macro macro, List<String> body) {
            List<List<String>> args = new ArrayList<>();
            int remaining = macro.args;
            if (macro.optionalDefault != null && remaining > 0) {
                List<String> given = readOptional();
                args.add(given != null ? given : macro.optionalDefault);
                remaining--;
            }
            for (int i = 0; i < remaining; i++) {
                args.add(readArgument());
            }

            List<String> result = new ArrayList<>();
            for (String t : body) {
                if (t.length() == 2 && t.charAt(0) == '#' && Character.isDigit(t.charAt(1))) {
                    int index = t.charAt(1) - '1';
                    if (index >= 0 && index < args.size()) {
                        result.addAll(args.get(index));
                    }
                } else {
                    result.add(t);
                }
                if (created + result.size() > limit) {
                    break;
                }
            }
            prepend(result);
        }

        private void prepend(List<String> tokens) {
            created += tokens.size();
            for (int i = tokens.size() - 1; i >= 0; i--) {
                queue.push(tokens.get(i));
            }
        }

        private void skipSpaces() {
            while (!queue.isEmpty() && queue.peek().trim().isEmpty()) {
                queue.poll();
            }
        }

        /** A braced group without its braces, or else a single token. */
        private List<String> readArgument() {
            skipSpaces();
            List<String> group = new ArrayList<>();
            String first = queue.poll();
            if (first == null) {
                return group;
            }
            if (!"{".equals(first)) {
                group.add(first);
                return group;
            }
            int depth = 1;
            while (!queue.isEmpty()) {
                String t = queue.poll();
                if ("{".equals(t)) {
                    depth++;
                } else if ("}".equals(t) && --depth == 0) {
                    break;
                }
                group.add(t);
            }
            return group;
        }

        /** The content of [...] if one follows, else null. */
        private List<String> readOptional() {
            skipSpaces();
            if (!"[".equals(queue.peek())) {
                return null;
            }
            queue.poll();
            List<String> content = new ArrayList<>();
            int depth = 0;
            while (!queue.isEmpty()) {
                String t = queue.poll();
                if ("{".equals(t)) {
                    depth++;
                } else if ("}".equals(t)) {
                    depth--;
                } else if ("]".equals(t) && depth == 0) {
                    break;
                }
                content.add(t);
            }
            return content;
        }

        /** The content of the braced group that follows, without taking it. */
        private List<String> peekGroup() {
            List<String> group = new ArrayList<>();
            int depth = 0;
            int scanned = 0;
            for (String t : queue) {
                // Environment names are short; do not scan the rest of the input.
                if (++scanned > 100) {
                    return new ArrayList<>();
                }
                if ("{".equals(t)) {
                    if (depth++ == 0) {
                        continue;
                    }
                } else if ("}".equals(t) && --depth == 0) {
                    break;
                } else if (depth == 0 && !t.trim().isEmpty()) {
                    break;
                }
                if (depth > 0) {
                    group.add(t);
                }
            }
            return group;
        }

        private static String join(List<String> tokens) {
            StringBuilder sb = new StringBuilder();
            for (String t : tokens) {
                sb.append(t);
            }
            return sb.toString();
        }
    }
}
