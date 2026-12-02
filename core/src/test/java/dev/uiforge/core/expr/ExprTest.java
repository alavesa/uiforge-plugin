package dev.uiforge.core.expr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ExprTest {

    private static final Env ENV = new Env() {
        final Set<String> perms = Set.of("shop.open", "uiforge.use");
        final Map<String, String> vars = Map.of("maintenance", "false", "coins", "42", "shop_public", "true", "name", "O'Brien");

        public boolean hasPermission(String node) { return perms.contains(node); }
        public String var(String name) { return vars.get(name); }
        public String world() { return "lobby"; }
        public String playerName() { return "Steve"; }
        public String gamemode() { return "SURVIVAL"; }
        public long timeOfDay() { return 13000; }
        public int onlinePlayers() { return 7; }
    };

    private static boolean eval(String src) {
        return Expr.parse(src).test(ENV);
    }

    @Test
    void examplesFromTheDocs() {
        assertTrue(eval("has_permission('shop.open') || var('shop_public') == 'true'"));
        assertTrue(eval("!var('maintenance')"), "'false' string is falsy");
        assertFalse(eval("world() != 'lobby'"));
        assertTrue(eval("var('coins') >= 40 && var('coins') < 100"));
        assertTrue(eval("time_of_day() > 12000"));
        assertTrue(eval("online_players() == 7.0"));
        assertTrue(eval("gamemode() == \"SURVIVAL\""));
        assertTrue(eval("player_name() == 'Steve' && (true || false)"));
    }

    @Test
    void unknownVariablesAreEmptyAndFalsy() {
        assertFalse(eval("var('nope')"));
        assertTrue(eval("var('nope') == ''"));
        assertFalse(eval("var('nope') == 0"), "empty string is not a number, so compared as text");
    }

    @Test
    void stringsVersusNumbers() {
        assertTrue(eval("'10' > '9'"), "both numeric: numeric compare");
        assertFalse(eval("'abc' > 'abd'"));
        assertTrue(eval("var('name') == \"O'Brien\""));
        assertTrue(eval("'a\\'b' == \"a'b\""));
    }

    @Test
    void precedenceAndNegation() {
        assertTrue(eval("false || true && true"));
        assertFalse(eval("!(true || false)"));
        assertTrue(eval("!false && !false"));
        assertTrue(eval("1 != 2"));
    }

    @Test
    void syntaxErrorsNamePositions() {
        assertThrows(ExprException.class, () -> Expr.parse("var('x'"));
        assertThrows(ExprException.class, () -> Expr.parse("foo()"));
        assertThrows(ExprException.class, () -> Expr.parse("var()"));
        assertThrows(ExprException.class, () -> Expr.parse("world('x')"));
        assertThrows(ExprException.class, () -> Expr.parse("true true"));
        assertThrows(ExprException.class, () -> Expr.parse("'unterminated"));
        assertThrows(ExprException.class, () -> Expr.parse("1 + 1"));
        assertThrows(ExprException.class, () -> Expr.parse("java.lang.Runtime"));
    }

    @Test
    void parsedTreeIsReusable() {
        Expr e = Expr.parse("var('coins') > 10");
        assertTrue(e.test(ENV));
        assertTrue(e.test(ENV));
        assertEquals(Boolean.TRUE, e.eval(ENV));
    }
}
