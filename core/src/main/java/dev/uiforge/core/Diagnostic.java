package dev.uiforge.core;

/** A warning or error produced by layout, rendering or pack building, with the source it refers to. */
public record Diagnostic(Severity severity, String source, String message) {
    public enum Severity { WARNING, ERROR }

    public static Diagnostic warning(String source, String message) {
        return new Diagnostic(Severity.WARNING, source, message);
    }

    public static Diagnostic error(String source, String message) {
        return new Diagnostic(Severity.ERROR, source, message);
    }

    public boolean isError() {
        return severity == Severity.ERROR;
    }

    public String display() {
        return severity + " " + source + ": " + message;
    }
}
