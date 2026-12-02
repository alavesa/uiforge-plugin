package dev.uiforge.core.schema;

/**
 * One schema violation.
 *
 * @param instancePath JSON pointer into the validated document ("" for the root, "/elements/2/x" for nested)
 * @param schemaPath   JSON pointer into the schema that failed
 * @param message      human readable description
 */
public record ValidationError(String instancePath, String schemaPath, String message) {

    /** Formats the error for a user, e.g. {@code /elements/2/x: must be <= 4096}. */
    public String display() {
        return (instancePath.isEmpty() ? "(root)" : instancePath) + ": " + message;
    }
}
