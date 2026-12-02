package dev.uiforge.core.model;

/** Something a button does when clicked. */
public sealed interface Action {
    /** Run as the player, without a leading slash. */
    record Command(String command) implements Action { }

    /** Run as console; gated by config and the {@code <id>.admin} permission at execution time. */
    record RunAsConsole(String command) implements Action { }

    record OpenScreen(String screen) implements Action { }

    record Close() implements Action { }

    record Sound(SoundRef sound) implements Action { }

    record Message(String text) implements Action { }
}
