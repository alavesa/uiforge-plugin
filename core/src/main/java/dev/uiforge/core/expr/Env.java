package dev.uiforge.core.expr;

/** Values the expression language can read. Implemented by the plugin per player; all methods must be cheap. */
public interface Env {
    boolean hasPermission(String node);

    /** Variable value, or null when unknown (renders as the empty string). */
    String var(String name);

    String world();

    String playerName();

    String gamemode();

    /** 0..23999 */
    long timeOfDay();

    int onlinePlayers();
}
