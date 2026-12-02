package dev.uiforge.core;

/**
 * The product's working name, in ONE place. Renaming the plugin means changing {@link #NAME} here and
 * {@code uiforge.name} in {@code gradle.properties}; every user-visible string, folder, namespace, command and
 * permission root derives from these constants.
 *
 * <p>{@link #NAMESPACE} must be a valid resource location namespace: {@code [a-z0-9_.-]+}. It is used for the
 * resource pack fonts ({@code <namespace>:ui}, {@code <namespace>:space}), the custom click action keys of the
 * Dialog editor and the hidden cursor item model.</p>
 */
public final class Brand {

    /** Display name, also the plugin name and the data folder name ({@code plugins/UIForge}). */
    public static final String NAME = "UIForge";

    /** Lower-case id used for commands, permission roots and config keys ({@code /uiforge}, {@code uiforge.edit}). */
    public static final String ID = NAME.toLowerCase(java.util.Locale.ROOT);

    /** Resource location namespace for the generated pack, fonts and dialog action keys. */
    public static final String NAMESPACE = ID;

    /** Current YAML schema version. Files declaring a lower version are migrated; higher versions are rejected. */
    public static final int SCHEMA_VERSION = 1;

    private Brand() {
    }

    /** {@code <namespace>:<path>} for a resource location in our namespace. */
    public static String key(String path) {
        if (path == null || path.isEmpty()) {
            throw new IllegalArgumentException("path must not be empty");
        }
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.' || c == '/';
            if (!ok) {
                throw new IllegalArgumentException("invalid resource path character '" + c + "' in " + path);
            }
        }
        return NAMESPACE + ":" + path;
    }

    /** Permission node under the product root, e.g. {@code uiforge.edit}. */
    public static String permission(String node) {
        return ID + "." + node;
    }
}
