package dev.uiforge.plugin.cursor;

import dev.uiforge.core.model.Anchor;
import dev.uiforge.core.model.Canvas;
import dev.uiforge.core.model.Carrier;
import dev.uiforge.core.model.Common;
import dev.uiforge.core.model.Element;
import dev.uiforge.core.model.Rgb;
import dev.uiforge.core.model.Screen;
import dev.uiforge.core.model.TextStyle;
import dev.uiforge.plugin.player.PlayerData;
import dev.uiforge.plugin.player.PlayerDataStore;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;

/**
 * Per-player screen calibration (docs/adr/0005-canvas-anchors-calibration.md). The cursor is drawn in GUI pixels
 * from the screen centre, so the player simply moves it to the left edge, the right edge and the bottom edge of
 * their screen and clicks: the raw positions are the viewport width and height, no FOV mathematics involved.
 */
public final class Calibration {

    public static final String SCREEN_ID = "__calibrate";

    private enum Step { LEFT, RIGHT, BOTTOM }

    private static final class State {
        Step step = Step.LEFT;
        double left;
        double right;
    }

    private final Logger log;
    private final PlayerDataStore playerData;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();
    private final Consumer<UUID> onCalibrated;

    public Calibration(Logger log, PlayerDataStore playerData, Consumer<UUID> onCalibrated) {
        this.log = log;
        this.playerData = playerData;
        this.onCalibrated = onCalibrated;
    }

    /** Instruction text for the {@code calib_step} variable. */
    public String stepText(Player player) {
        State s = states.get(player.getUniqueId());
        if (s == null) {
            return "";
        }
        return switch (s.step) {
            case LEFT -> "Move the cursor to the LEFT edge of your screen and click";
            case RIGHT -> "Now the RIGHT edge, and click";
            case BOTTOM -> "Now the BOTTOM edge, and click";
        };
    }

    /** The synthetic screen shown during calibration. */
    public static Screen screen() {
        TextStyle title = new TextStyle("Screen calibration", TextStyle.DEFAULT_FONT, Rgb.parse("#FFD166"), false,
                Optional.empty(), false, false, TextStyle.Align.CENTER, OptionalInt.empty());
        TextStyle step = new TextStyle("{var:calib_step}", TextStyle.DEFAULT_FONT, Rgb.WHITE, false, Optional.empty(),
                false, false, TextStyle.Align.CENTER, OptionalInt.empty());
        TextStyle hint = new TextStyle("Press F to cancel", TextStyle.DEFAULT_FONT, Rgb.parse("#8891A0"), false,
                Optional.empty(), false, false, TextStyle.Align.CENTER, OptionalInt.empty());
        return new Screen(SCREEN_ID, Optional.of("Calibration"), Canvas.DEFAULT, Carrier.BOSSBAR, Optional.empty(),
                Screen.CursorStart.CENTER, Optional.empty(), Screen.CloseKey.SWAP_HAND, Optional.empty(), Optional.empty(),
                Optional.empty(), List.of(
                        new Element.Text(Common.at("title", Anchor.TOP_CENTER, 0, 30), title),
                        new Element.Text(Common.at("step", Anchor.TOP_CENTER, 0, 46), step),
                        new Element.Text(Common.at("hint", Anchor.TOP_CENTER, 0, 62), hint)));
    }

    /** Starts measuring for a session that already shows {@link #screen()}. */
    public void begin(CursorSession session) {
        states.put(session.player().getUniqueId(), new State());
        session.setClampToViewport(false);
        session.setClickOverride(this::onClick);
        session.setExitHook(() -> states.remove(session.player().getUniqueId()));
    }

    private void onClick(CursorSession session, CursorSession.Click click) {
        Player player = session.player();
        State s = states.get(player.getUniqueId());
        if (s == null) {
            return;
        }
        double centerX = session.viewport().width() / 2.0;
        switch (s.step) {
            case LEFT -> {
                s.left = centerX - session.rawX();
                s.step = Step.RIGHT;
            }
            case RIGHT -> {
                s.right = session.rawX() - centerX;
                s.step = Step.BOTTOM;
            }
            case BOTTOM -> {
                double height = session.rawY();
                finish(player, s, height);
            }
        }
    }

    private void finish(Player player, State s, double height) {
        int width = (int) Math.round(s.left + s.right);
        int h = (int) Math.round(height);
        if (width < 320 || h < 180 || width > 8192 || h > 8192) {
            player.sendMessage(Component.text("Calibration failed: measured " + width + "x" + h + " GUI px, which is not a "
                    + "plausible screen. Try again with /uiforge calibrate.", NamedTextColor.RED));
            states.remove(player.getUniqueId());
            onCalibrated.accept(player.getUniqueId());
            return;
        }
        double asymmetry = Math.abs(s.left - s.right) / Math.max(1, width);
        double confidence = Math.max(0, 1 - asymmetry * 4);
        PlayerData data = playerData.get(player.getUniqueId());
        PlayerData.Calibration cal = new PlayerData.Calibration(width, h, OptionalInt.empty(), confidence,
                Instant.now().toString().replaceAll("\\.\\d+Z$", "Z"));
        try {
            playerData.saveNow(player.getUniqueId(), data.withCalibration(cal));
        } catch (IOException e) {
            log.warning("could not save calibration for " + player.getName() + ": " + e.getMessage());
        }
        player.sendMessage(Component.text(String.format(Locale.ROOT, "Calibrated: %d x %d GUI px (confidence %.0f%%). Edge anchors are now exact for you.",
                width, h, confidence * 100), NamedTextColor.GREEN));
        states.remove(player.getUniqueId());
        onCalibrated.accept(player.getUniqueId());
    }

    public boolean isCalibrating(UUID player) {
        return states.containsKey(player);
    }
}
