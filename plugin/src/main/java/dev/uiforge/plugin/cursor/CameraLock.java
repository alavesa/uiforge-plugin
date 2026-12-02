package dev.uiforge.plugin.cursor;

/**
 * Strategy that keeps the camera visually still while rotation input keeps arriving (docs/adr/0006-cursor-input.md).
 * Engaged once per session on the main thread; {@link #tick} runs every server tick.
 */
public interface CameraLock {

    CursorSettings.Mode mode();

    /** Freezes the player. Throws when the strategy cannot be used for this player (caller falls back). */
    void engage(CursorSession session);

    void tick(CursorSession session);

    /** Undoes {@link #engage}. Must be safe to call twice and after a failed engage. */
    void disengage(CursorSession session);

    /** True when rotation packets must be swallowed (the server player stays at the centre orientation). */
    boolean swallowsRotation();
}
