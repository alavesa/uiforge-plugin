package dev.uiforge.plugin.web;

import com.google.gson.JsonObject;
import dev.uiforge.core.model.Hud;
import dev.uiforge.core.model.ModelParser;
import dev.uiforge.core.model.Screen;
import dev.uiforge.core.schema.ProjectLayout;
import dev.uiforge.core.schema.UiForgeSchema;
import dev.uiforge.core.schema.ValidationError;
import dev.uiforge.plugin.hud.FileHudLayer;
import dev.uiforge.plugin.hud.HudManager;
import dev.uiforge.plugin.pack.PackDelivery;
import dev.uiforge.plugin.pack.PackService;
import dev.uiforge.plugin.scheduler.Scheduler;
import dev.uiforge.plugin.screen.ScreenManager;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.entity.Player;

/**
 * In-game preview of an unsaved document: screens open as a virtual screen (cursor included), HUDs as an extra HUD
 * layer. New glyph combinations trigger the usual debounced pack rebuild and re-push; {@link #status} tells the
 * web editor whether the player is still downloading.
 */
public final class PreviewService {

    public enum State { NONE, PACK_BUILDING, PACK_DOWNLOADING, READY, FAILED }

    public record Status(State state, String message) { }

    private final ScreenManager screens;
    private final HudManager huds;
    private final PackService packs;
    private final PackDelivery delivery;
    private final Scheduler scheduler;
    private final Map<UUID, String> previewHuds = new ConcurrentHashMap<>();

    public PreviewService(ScreenManager screens, HudManager huds, PackService packs, PackDelivery delivery, Scheduler scheduler) {
        this.screens = screens;
        this.huds = huds;
        this.packs = packs;
        this.delivery = delivery;
        this.scheduler = scheduler;
    }

    /** Main thread. Validates and shows. Returns the validation errors or the open error. */
    public Optional<String> push(Player player, ProjectLayout kind, JsonObject document) {
        List<ValidationError> errors = UiForgeSchema.validator().validate(document, kind.ref());
        if (!errors.isEmpty()) {
            return Optional.of("invalid document: " + errors.get(0).display());
        }
        try {
            if (kind == ProjectLayout.SCREEN) {
                Screen parsed = ModelParser.screen(document);
                Screen preview = new Screen("__preview_" + parsed.id(), parsed.title(), parsed.canvas(), parsed.carrier(), parsed.background(),
                        parsed.cursorStart(), parsed.cursorImage(), parsed.closeKey(), parsed.openSound(), parsed.closeSound(),
                        Optional.empty(), parsed.elements());
                return screens.openVirtual(player, preview, Optional.empty());
            }
            Hud parsed = ModelParser.hud(document);
            String layerId = "preview:" + parsed.id();
            huds.setExtraLayer(player.getUniqueId(), layerId, new FileHudLayer(parsed, scheduler.currentTick()));
            previewHuds.put(player.getUniqueId(), layerId);
            return Optional.empty();
        } catch (RuntimeException e) {
            return Optional.of(e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    public void stop(Player player) {
        screens.session(player.getUniqueId()).filter(s -> s.screen().id().startsWith("__preview_")).ifPresent(s -> screens.close(player));
        String layer = previewHuds.remove(player.getUniqueId());
        if (layer != null) {
            huds.removeExtraLayer(player.getUniqueId(), layer);
        }
    }

    public Status status(Player player) {
        if (packs.isBuilding()) {
            return new Status(State.PACK_BUILDING, "building the resource pack");
        }
        PackDelivery.PlayerPack p = delivery.state(player.getUniqueId());
        return switch (p.state()) {
            case PENDING -> new Status(State.PACK_DOWNLOADING, "player is downloading the pack");
            case LOADED -> delivery.isCurrent(player) ? new Status(State.READY, "shown") : new Status(State.PACK_DOWNLOADING, "re-sending the pack");
            case DECLINED -> new Status(State.FAILED, "player declined the resource pack");
            case FAILED -> new Status(State.FAILED, "pack download failed for the player");
            case NONE -> new Status(State.NONE, "no pack sent yet");
        };
    }
}
