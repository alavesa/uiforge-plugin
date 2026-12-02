package dev.uiforge.plugin.vars;

import dev.uiforge.core.expr.Env;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** Expression environment for one player. Allocation-free after construction. */
public final class PlayerEnv implements Env {

    private final Player player;
    private final VariableRegistry vars;

    public PlayerEnv(Player player, VariableRegistry vars) {
        this.player = player;
        this.vars = vars;
    }

    @Override
    public boolean hasPermission(String node) {
        return player.hasPermission(node);
    }

    @Override
    public String var(String name) {
        return vars.resolve(player, name);
    }

    @Override
    public String world() {
        return player.getWorld().getName();
    }

    @Override
    public String playerName() {
        return player.getName();
    }

    @Override
    public String gamemode() {
        return player.getGameMode().name();
    }

    @Override
    public long timeOfDay() {
        return player.getWorld().getTime();
    }

    @Override
    public int onlinePlayers() {
        return Bukkit.getOnlinePlayers().size();
    }
}
