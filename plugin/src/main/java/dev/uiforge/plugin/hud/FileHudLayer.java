package dev.uiforge.plugin.hud;

import dev.uiforge.core.layout.Viewport;
import dev.uiforge.core.model.Carrier;
import dev.uiforge.core.model.Element;
import dev.uiforge.core.model.Hud;
import java.util.List;
import java.util.function.Predicate;
import org.bukkit.entity.Player;

/** A {@code huds/*.yml} layer. */
public final class FileHudLayer implements HudLayer {

    private final Hud hud;
    private final long startTick;

    public FileHudLayer(Hud hud, long startTick) {
        this.hud = hud;
        this.startTick = startTick;
    }

    public Hud hud() {
        return hud;
    }

    @Override
    public String id() {
        return hud.id();
    }

    @Override
    public Carrier carrier() {
        return hud.carrier();
    }

    @Override
    public int priority() {
        return hud.priority();
    }

    @Override
    public int refreshTicks() {
        return hud.refreshTicks();
    }

    @Override
    public List<Element> elements(Viewport viewport) {
        return hud.elements();
    }

    @Override
    public String source() {
        return "huds/" + hud.id() + ".yml";
    }

    @Override
    public boolean visibleTo(Player player, Predicate<String> expressionTest) {
        if (hud.permission().isPresent() && !player.hasPermission(hud.permission().get())) {
            return false;
        }
        return hud.visibleIf().map(expressionTest::test).orElse(true);
    }

    @Override
    public long startTick(Player player) {
        return startTick;
    }
}
