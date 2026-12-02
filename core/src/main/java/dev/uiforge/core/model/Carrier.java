package dev.uiforge.core.model;

/** The vanilla text slot that carries a layer. See docs/YAML_MODEL.md, "HUD carriers". */
public enum Carrier {
    AUTO, BOSSBAR, ACTION_BAR, TITLE, SUBTITLE;

    /** Scale the client applies to text in this carrier (title 4x, subtitle 2x, others 1x). */
    public int clientScale() {
        return switch (this) {
            case TITLE -> 4;
            case SUBTITLE -> 2;
            default -> 1;
        };
    }
}
