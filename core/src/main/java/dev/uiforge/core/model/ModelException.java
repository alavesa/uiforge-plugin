package dev.uiforge.core.model;

/** A semantic problem in an otherwise schema-valid document (unknown image, duplicate id, ...). */
public final class ModelException extends RuntimeException {
    private final String path;

    public ModelException(String path, String message) {
        super(path + ": " + message);
        this.path = path;
    }

    /** JSON pointer into the document. */
    public String path() {
        return path;
    }
}
