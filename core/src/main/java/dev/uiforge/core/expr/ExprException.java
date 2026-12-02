package dev.uiforge.core.expr;

/** Syntax error in an expression; the message names the position. */
public final class ExprException extends RuntimeException {
    public ExprException(String message, int position) {
        super(message + " at position " + position);
    }
}
