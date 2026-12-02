package dev.uiforge.plugin.vars;

import java.util.Optional;
import org.bukkit.entity.Player;

/**
 * Supplies {@code {var:name}} values and {@code var('name')} expression values. Public API: other plugins register
 * providers through {@code UIForgeApi}. Must be fast and must not block; called on the main thread.
 */
public interface VariableProvider {
    /** Value for {@code name}, or empty when this provider does not know it. */
    Optional<String> resolve(Player player, String name);
}
