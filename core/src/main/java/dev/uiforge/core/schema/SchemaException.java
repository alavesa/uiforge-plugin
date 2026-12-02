package dev.uiforge.core.schema;

/** Thrown when the schema document itself is unusable (bad $ref, unsupported keyword, wrong type). */
public final class SchemaException extends RuntimeException {
    public SchemaException(String message) {
        super(message);
    }
}
