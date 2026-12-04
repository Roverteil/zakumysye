package com.example.backrooms.config;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Dependency-free YAML parser for map-based configuration files.
 *
 * Supported subset:
 * - nested maps: {@code key:} followed by children indented by two spaces;
 * - {@code key: value} scalars: true/false, decimal numbers, null/~, strings;
 * - single- or double-quoted strings (escapes \\, \', \", \n, \t);
 * - {@code #} comments on their own line or after a space outside quotes.
 *
 * Unsupported: tabs, {@code -} lists, {@code |}/{@code >} blocks, document markers,
 * anchors and aliases, {@code !} tags, flow syntax, and multiline values.
 * Keys are unquoted with no spaces. Numbers are Long or BigDecimal, not Double.
 * Invalid or unsupported nodes warn and are skipped with their children.
 * Valid siblings are kept. For duplicate keys, the last valid value wins.
 */
public class YamlMini {
    private YamlMini() {
    }

    /** Parse YAML text; an empty file returns an empty map. */
    public static Map<String, Object> read(String text, String origin) {
        return read(text, origin, BackroomsConfig::warn);
    }

    /** Accept a diagnostic sink so the parser can be tested in isolation. */
    static Map<String, Object> read(String text, String origin, Consumer<String> warn) {
        Map<String, Object> root = new LinkedHashMap<>();
        Deque<Frame> stack = new ArrayDeque<>();
        stack.push(new Frame(0, root));
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        int skipChildrenOf = -1;
        String[] lines = text.split("\n", -1);
        for (int ln = 0; ln < lines.length; ln++) {
            String raw = lines[ln];
            if (raw.trim().isEmpty() || raw.trim().startsWith("#")) {
                continue;
            }
            int indent = 0;
            while (indent < raw.length() && raw.charAt(indent) == ' ') {
                indent++;
            }
            if (skipChildrenOf >= 0 && indent > skipChildrenOf) {
                continue;
            }
            skipChildrenOf = -1;
            String where = origin + ": line " + (ln + 1);
            if (raw.indexOf('\t') >= 0) {
                warn.accept(where + " has tabs — skipped with children");
                skipChildrenOf = indent;
                continue;
            }
            while (stack.size() > 1 && stack.peek().indent > indent) {
                stack.pop();
            }
            Frame frame = stack.peek();
            if (indent != frame.indent) {
                warn.accept(where + " invalid indent (expected " + frame.indent + ") — skipped with children");
                skipChildrenOf = indent;
                continue;
            }
            String line = stripComment(raw.substring(indent));
            if (line.isEmpty()) {
                continue;
            }
            if (line.equals("---") || line.equals("...") || line.equals("-") || line.startsWith("- ")) {
                warn.accept(where + " unsupported construct — skipped with children");
                skipChildrenOf = indent;
                continue;
            }
            int colon = findColon(line);
            if (colon < 0) {
                warn.accept(where + " no ':' — skipped with children");
                skipChildrenOf = indent;
                continue;
            }
            String key = line.substring(0, colon).trim();
            String rest = line.substring(colon + 1).trim();
            if (key.isEmpty() || key.chars().anyMatch(Character::isWhitespace)
                    || key.indexOf('\'') >= 0 || key.indexOf('"') >= 0) {
                warn.accept(where + " bad/unquoted key required — skipped with children");
                skipChildrenOf = indent;
                continue;
            }
            Map<String, Object> parent = frame.map;
            Object value;
            if (rest.isEmpty()) {
                Map<String, Object> child = new LinkedHashMap<>();
                value = child;
                stack.push(new Frame(indent + 2, child));
            } else {
                if (rest.startsWith("- ") || rest.equals("-")
                        || rest.startsWith("|") || rest.startsWith(">")
                        || rest.startsWith("{") || rest.startsWith("[")
                        || rest.startsWith("&") || rest.startsWith("*") || rest.startsWith("!")) {
                    warn.accept(where + " unsupported construct — skipped with children (key '" + key + "')");
                    skipChildrenOf = indent;
                    continue;
                }
                try {
                    value = scalar(rest, where, warn);
                } catch (IllegalArgumentException e) {
                    warn.accept(where + " " + e.getMessage() + " — skipped with children");
                    skipChildrenOf = indent;
                    continue;
                }
            }
            if (parent.containsKey(key)) {
                warn.accept(where + " duplicate key '" + key + "' — last valid value wins");
            }
            parent.put(key, value);
        }
        return root;
    }

    private record Frame(int indent, Map<String, Object> map) { }

    /** Remove a trailing comment that begins with {@code  #} outside quotes. */
    private static String stripComment(String line) {
        boolean single = false;
        boolean dbl = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\\' && (single || dbl)) {
                i++;
                continue;
            }
            if (c == '\'' && !dbl) {
                single = !single;
            } else if (c == '"' && !single) {
                dbl = !dbl;
            } else if (c == '#' && !single && !dbl && i > 0 && line.charAt(i - 1) == ' ') {
                return line.substring(0, i).trim();
            }
        }
        return line.trim();
    }

    /** Return the first colon outside quotes (the key separator), or -1 if none. */
    private static int findColon(String line) {
        boolean single = false;
        boolean dbl = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\\' && (single || dbl)) {
                i++;
                continue;
            }
            if (c == '\'' && !dbl) {
                single = !single;
            } else if (c == '"' && !single) {
                dbl = !dbl;
            } else if (c == ':' && !single && !dbl) {
                return i;
            }
        }
        return -1;
    }

    /** Preserve decimal precision until schema validation without rounding through double. */
    private static Object scalar(String rest, String where, Consumer<String> warn) {
        if (rest.equals("true") || rest.equals("True") || rest.equals("TRUE")) {
            return Boolean.TRUE;
        }
        if (rest.equals("false") || rest.equals("False") || rest.equals("FALSE")) {
            return Boolean.FALSE;
        }
        if (rest.equals("null") || rest.equals("~") || rest.equalsIgnoreCase("Null")) {
            return null;
        }
        if (rest.startsWith("'") || rest.startsWith("\"")) {
            return quoted(rest);
        }
        try {
            return Long.parseLong(rest);
        } catch (NumberFormatException ignored) {
        }
        try {
            return new BigDecimal(rest);
        } catch (NumberFormatException ignored) {
        }
        if (rest.contains(": ") || rest.contains(" #")) {
            warn.accept(where + " ambiguous scalar — kept as string");
        }
        return rest;
    }

    private static String quoted(String rest) {
        char quote = rest.charAt(0);
        StringBuilder sb = new StringBuilder(rest.length());
        for (int i = 1; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (c == quote) {
                if (quote == '\'' && i + 1 < rest.length() && rest.charAt(i + 1) == '\'') {
                    sb.append('\'');
                    i++;
                    continue;
                }
                if (i == rest.length() - 1) {
                    return sb.toString();
                }
                throw new IllegalArgumentException("characters after quoted scalar");
            }
            if (c == '\\') {
                if (++i >= rest.length()) {
                    throw new IllegalArgumentException("unfinished escape");
                }
                char n = rest.charAt(i);
                switch (n) {
                    case 'n' -> sb.append('\n');
                    case 't' -> sb.append('\t');
                    case '\\' -> sb.append('\\');
                    case '\'' -> sb.append('\'');
                    case '"' -> sb.append('"');
                    default -> throw new IllegalArgumentException("unsupported escape \\" + n);
                }
            } else {
                sb.append(c);
            }
        }
        throw new IllegalArgumentException("unterminated quoted scalar");
    }
}
