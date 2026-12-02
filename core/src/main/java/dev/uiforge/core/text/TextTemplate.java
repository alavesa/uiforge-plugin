package dev.uiforge.core.text;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Text with {@code <lang:key>} and {@code {var:name}} placeholders, parsed once and rendered per refresh.
 * Lang lookups happen at parse-render time too (a key may itself contain {@code {var:...}}), but a lang value never
 * expands further {@code <lang:...>} references (no recursion, no loops).
 */
public final class TextTemplate {

    private sealed interface Part {
        record Literal(String text) implements Part { }
        record Lang(String key) implements Part { }
        record Var(String name) implements Part { }
    }

    private final List<Part> parts;
    private final boolean dynamic;

    private TextTemplate(List<Part> parts) {
        this.parts = List.copyOf(parts);
        this.dynamic = parts.stream().anyMatch(p -> p instanceof Part.Var);
    }

    public static TextTemplate parse(String source) {
        List<Part> parts = new ArrayList<>();
        StringBuilder literal = new StringBuilder();
        int i = 0;
        while (i < source.length()) {
            if (source.startsWith("<lang:", i)) {
                int end = source.indexOf('>', i);
                if (end > i) {
                    flush(parts, literal);
                    parts.add(new Part.Lang(source.substring(i + 6, end)));
                    i = end + 1;
                    continue;
                }
            }
            if (source.startsWith("{var:", i)) {
                int end = source.indexOf('}', i);
                if (end > i) {
                    flush(parts, literal);
                    parts.add(new Part.Var(source.substring(i + 5, end)));
                    i = end + 1;
                    continue;
                }
            }
            literal.append(source.charAt(i++));
        }
        flush(parts, literal);
        return new TextTemplate(parts);
    }

    private static void flush(List<Part> parts, StringBuilder literal) {
        if (!literal.isEmpty()) {
            parts.add(new Part.Literal(literal.toString()));
            literal.setLength(0);
        }
    }

    /** True when the text depends on variables and must be re-rendered on refresh. */
    public boolean isDynamic() {
        return dynamic;
    }

    /** Variable names used, in order of first appearance. */
    public List<String> variables() {
        List<String> out = new ArrayList<>();
        for (Part p : parts) {
            if (p instanceof Part.Var v && !out.contains(v.name())) {
                out.add(v.name());
            }
        }
        return out;
    }

    /**
     * Renders the template. Missing lang keys render as the key itself; missing variables as the empty string.
     * Lang values may contain {@code {var:...}} which are expanded once.
     */
    public String render(Function<String, String> lang, Function<String, String> vars) {
        StringBuilder out = new StringBuilder();
        for (Part p : parts) {
            switch (p) {
                case Part.Literal l -> out.append(l.text());
                case Part.Var v -> out.append(valueOr(vars.apply(v.name()), ""));
                case Part.Lang l -> {
                    String value = valueOr(lang.apply(l.key()), l.key());
                    out.append(expandVarsOnly(value, vars));
                }
            }
        }
        return out.toString();
    }

    private static String expandVarsOnly(String value, Function<String, String> vars) {
        if (!value.contains("{var:")) {
            return value;
        }
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < value.length()) {
            if (value.startsWith("{var:", i)) {
                int end = value.indexOf('}', i);
                if (end > i) {
                    out.append(valueOr(vars.apply(value.substring(i + 5, end)), ""));
                    i = end + 1;
                    continue;
                }
            }
            out.append(value.charAt(i++));
        }
        return out.toString();
    }

    private static String valueOr(String value, String fallback) {
        return value == null ? fallback : value;
    }

    /**
     * Makes a rendered variable safe for use inside a command: strips quotes, backslashes and control characters and
     * collapses whitespace so a value can never add arguments or break quoting.
     */
    public static String sanitizeForCommand(String value) {
        StringBuilder out = new StringBuilder(value.length());
        boolean lastSpace = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\'' || c == '\\' || c < 0x20 || c == 0x7F) {
                continue;
            }
            if (Character.isWhitespace(c)) {
                if (!lastSpace) {
                    out.append(' ');
                }
                lastSpace = true;
            } else {
                out.append(c);
                lastSpace = false;
            }
        }
        return out.toString().trim();
    }
}
