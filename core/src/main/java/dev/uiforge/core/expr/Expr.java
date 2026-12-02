package dev.uiforge.core.expr;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The UIForge visibility expression language (docs/YAML_MODEL.md, "Expressions"). Parsed once, evaluated per refresh
 * without allocation beyond the values the environment returns.
 *
 * <pre>
 * expr       := or
 * or         := and ( '||' and )*
 * and        := unary ( '&amp;&amp;' unary )*
 * unary      := '!' unary | primary
 * primary    := '(' expr ')' | comparison | value
 * comparison := value ( '==' | '!=' | '&lt;' | '&lt;=' | '&gt;' | '&gt;=' ) value
 * value      := call | 'string' | number | true | false
 * call       := has_permission(str) | var(str) | world() | player_name() | gamemode() | time_of_day() | online_players()
 * </pre>
 *
 * Comparisons compare numerically when both sides parse as numbers, otherwise as strings. A non-boolean used as a
 * condition is true when it is a non-empty string other than "false"/"0", or a non-zero number.
 */
public sealed interface Expr {

    Object eval(Env env);

    default boolean test(Env env) {
        return truthy(eval(env));
    }

    static boolean truthy(Object value) {
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof Double d) {
            return d != 0 && !d.isNaN();
        }
        if (value instanceof String s) {
            return !s.isEmpty() && !s.equalsIgnoreCase("false") && !s.equals("0");
        }
        return value != null;
    }

    static Expr parse(String source) {
        Parser p = new Parser(source);
        Expr e = p.parseOr();
        p.expectEnd();
        return e;
    }

    // --- nodes -----------------------------------------------------------------------------------------------------

    record Literal(Object value) implements Expr {
        @Override
        public Object eval(Env env) {
            return value;
        }
    }

    record Not(Expr inner) implements Expr {
        @Override
        public Object eval(Env env) {
            return !inner.test(env);
        }
    }

    record And(Expr left, Expr right) implements Expr {
        @Override
        public Object eval(Env env) {
            return left.test(env) && right.test(env);
        }
    }

    record Or(Expr left, Expr right) implements Expr {
        @Override
        public Object eval(Env env) {
            return left.test(env) || right.test(env);
        }
    }

    record Compare(Expr left, String op, Expr right) implements Expr {
        @Override
        public Object eval(Env env) {
            Object a = left.eval(env);
            Object b = right.eval(env);
            Double na = asNumber(a);
            Double nb = asNumber(b);
            int cmp;
            boolean equal;
            if (na != null && nb != null) {
                cmp = Double.compare(na, nb);
                equal = na.doubleValue() == nb.doubleValue();
            } else {
                String sa = String.valueOf(a == null ? "" : a);
                String sb = String.valueOf(b == null ? "" : b);
                cmp = sa.compareTo(sb);
                equal = sa.equals(sb);
            }
            return switch (op) {
                case "==" -> equal;
                case "!=" -> !equal;
                case "<" -> cmp < 0;
                case "<=" -> cmp <= 0;
                case ">" -> cmp > 0;
                case ">=" -> cmp >= 0;
                default -> throw new IllegalStateException(op);
            };
        }

        private static Double asNumber(Object o) {
            if (o instanceof Double d) {
                return d;
            }
            if (o instanceof Boolean) {
                return null;
            }
            if (o instanceof String s && !s.isEmpty()) {
                try {
                    return Double.parseDouble(s);
                } catch (NumberFormatException e) {
                    return null;
                }
            }
            return null;
        }
    }

    record Call(String name, List<Expr> args) implements Expr {
        @Override
        public Object eval(Env env) {
            return switch (name) {
                case "has_permission" -> env.hasPermission(str(args.get(0).eval(env)));
                case "var" -> {
                    String v = env.var(str(args.get(0).eval(env)));
                    yield v == null ? "" : v;
                }
                case "world" -> env.world();
                case "player_name" -> env.playerName();
                case "gamemode" -> env.gamemode();
                case "time_of_day" -> (double) env.timeOfDay();
                case "online_players" -> (double) env.onlinePlayers();
                default -> throw new IllegalStateException("unknown function " + name);
            };
        }

        private static String str(Object o) {
            return o == null ? "" : String.valueOf(o);
        }
    }

    // --- parser ----------------------------------------------------------------------------------------------------

    final class Parser {
        private static final List<String> FUNCTIONS = List.of("has_permission", "var", "world", "player_name",
                "gamemode", "time_of_day", "online_players");
        private static final List<String> ONE_ARG = List.of("has_permission", "var");

        private final String src;
        private int pos;

        Parser(String src) {
            this.src = src;
        }

        Expr parseOr() {
            Expr left = parseAnd();
            while (peekOp("||")) {
                pos += 2;
                left = new Or(left, parseAnd());
            }
            return left;
        }

        private Expr parseAnd() {
            Expr left = parseUnary();
            while (peekOp("&&")) {
                pos += 2;
                left = new And(left, parseUnary());
            }
            return left;
        }

        private Expr parseUnary() {
            skipWs();
            if (pos < src.length() && src.charAt(pos) == '!' && !peekOp("!=")) {
                pos++;
                return new Not(parseUnary());
            }
            return parsePrimary();
        }

        private Expr parsePrimary() {
            skipWs();
            if (pos < src.length() && src.charAt(pos) == '(') {
                pos++;
                Expr inner = parseOr();
                skipWs();
                expect(')');
                return inner;
            }
            Expr left = parseValue();
            skipWs();
            for (String op : new String[] {"==", "!=", "<=", ">=", "<", ">"}) {
                if (peekOp(op)) {
                    pos += op.length();
                    Expr right = parseValue();
                    return new Compare(left, op, right);
                }
            }
            return left;
        }

        private Expr parseValue() {
            skipWs();
            if (pos >= src.length()) {
                throw new ExprException("unexpected end of expression", pos);
            }
            char c = src.charAt(pos);
            if (c == '\'' || c == '"') {
                return new Literal(parseString(c));
            }
            if (Character.isDigit(c) || (c == '-' && pos + 1 < src.length() && Character.isDigit(src.charAt(pos + 1)))) {
                int start = pos++;
                while (pos < src.length() && (Character.isDigit(src.charAt(pos)) || src.charAt(pos) == '.')) {
                    pos++;
                }
                try {
                    return new Literal(Double.parseDouble(src.substring(start, pos)));
                } catch (NumberFormatException e) {
                    throw new ExprException("bad number '" + src.substring(start, pos) + "'", start);
                }
            }
            if (Character.isLetter(c) || c == '_') {
                int start = pos;
                while (pos < src.length() && (Character.isLetterOrDigit(src.charAt(pos)) || src.charAt(pos) == '_')) {
                    pos++;
                }
                String word = src.substring(start, pos).toLowerCase(Locale.ROOT);
                if (word.equals("true")) {
                    return new Literal(Boolean.TRUE);
                }
                if (word.equals("false")) {
                    return new Literal(Boolean.FALSE);
                }
                if (!FUNCTIONS.contains(word)) {
                    throw new ExprException("unknown identifier '" + word + "'", start);
                }
                skipWs();
                expect('(');
                List<Expr> args = new ArrayList<>();
                skipWs();
                if (pos < src.length() && src.charAt(pos) != ')') {
                    args.add(parseOr());
                    skipWs();
                }
                expect(')');
                int wanted = ONE_ARG.contains(word) ? 1 : 0;
                if (args.size() != wanted) {
                    throw new ExprException(word + "() takes " + wanted + " argument(s)", start);
                }
                return new Call(word, List.copyOf(args));
            }
            throw new ExprException("unexpected character '" + c + "'", pos);
        }

        private String parseString(char quote) {
            int start = pos++;
            StringBuilder sb = new StringBuilder();
            while (pos < src.length()) {
                char c = src.charAt(pos++);
                if (c == '\\' && pos < src.length()) {
                    sb.append(src.charAt(pos++));
                } else if (c == quote) {
                    return sb.toString();
                } else {
                    sb.append(c);
                }
            }
            throw new ExprException("unterminated string", start);
        }

        private boolean peekOp(String op) {
            skipWs();
            return src.startsWith(op, pos);
        }

        private void expect(char c) {
            skipWs();
            if (pos >= src.length() || src.charAt(pos) != c) {
                throw new ExprException("expected '" + c + "'", pos);
            }
            pos++;
        }

        private void skipWs() {
            while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) {
                pos++;
            }
        }

        void expectEnd() {
            skipWs();
            if (pos < src.length()) {
                throw new ExprException("unexpected trailing input '" + src.substring(pos) + "'", pos);
            }
        }
    }
}
