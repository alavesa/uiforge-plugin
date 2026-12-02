package dev.uiforge.plugin.editor;

import com.google.gson.JsonObject;
import dev.uiforge.core.layout.Placed;
import dev.uiforge.core.layout.Viewport;
import dev.uiforge.core.model.Canvas;
import dev.uiforge.core.model.Carrier;
import dev.uiforge.core.model.Element;
import dev.uiforge.core.model.ModelParser;
import dev.uiforge.core.model.Screen;
import dev.uiforge.core.schema.ProjectLayout;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;
import org.bukkit.entity.Player;

/** One player editing one document in game. */
public final class EditorSession {

    private final Player player;
    private final EditorDocument document;
    private final Supplier<List<Placed>> layout;
    private String selected;
    private boolean grabbed;
    private int grabOffsetX;
    private int grabOffsetY;
    private boolean snap;
    private boolean grid;
    private int gridSize;
    private long lastAutosaveRevision = -1;
    private long lastAutosaveTick;
    private String message = "";
    private long messageUntilTick;

    public EditorSession(Player player, EditorDocument document, Supplier<List<Placed>> layout, boolean snap, int gridSize) {
        this.player = player;
        this.document = document;
        this.layout = layout;
        this.snap = snap;
        this.gridSize = Math.max(1, gridSize);
    }

    public Player player() {
        return player;
    }

    public EditorDocument document() {
        return document;
    }

    public Optional<String> selected() {
        return Optional.ofNullable(selected);
    }

    public void select(String id) {
        this.selected = id;
        this.grabbed = false;
    }

    public void deselect() {
        this.selected = null;
        this.grabbed = false;
    }

    public boolean grabbed() {
        return grabbed;
    }

    public void grab(Placed p, int cursorX, int cursorY) {
        grabbed = true;
        grabOffsetX = cursorX - p.x();
        grabOffsetY = cursorY - p.y();
    }

    public void release() {
        grabbed = false;
    }

    public int grabOffsetX() {
        return grabOffsetX;
    }

    public int grabOffsetY() {
        return grabOffsetY;
    }

    public boolean snap() {
        return snap;
    }

    public void toggleSnap() {
        snap = !snap;
    }

    public boolean grid() {
        return grid;
    }

    public void toggleGrid() {
        grid = !grid;
    }

    public int gridSize() {
        return gridSize;
    }

    public int snapValue(int v) {
        return snap ? Math.round(v / (float) gridSize) * gridSize : v;
    }

    public Optional<Placed> selectedPlaced() {
        if (selected == null) {
            return Optional.empty();
        }
        for (Placed p : layout.get()) {
            if (p.element().id().equals(selected)) {
                return Optional.of(p);
            }
        }
        return Optional.empty();
    }

    public List<Placed> layout() {
        return layout.get();
    }

    public void flash(String text, long untilTick) {
        this.message = text;
        this.messageUntilTick = untilTick;
    }

    public boolean autosaveDue(long tick, long intervalTicks) {
        return document.dirty() && document.revision() != lastAutosaveRevision && tick - lastAutosaveTick >= intervalTicks;
    }

    public void autosaved(long tick) {
        lastAutosaveRevision = document.revision();
        lastAutosaveTick = tick;
    }

    /** Status line: selection, position, size, z and the editor flags. */
    public String status(long tick) {
        if (tick < messageUntilTick && !message.isEmpty()) {
            return message;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(document.kind() == ProjectLayout.SCREEN ? "screen " : "hud ").append(document.id());
        Optional<Placed> p = selectedPlaced();
        if (p.isPresent()) {
            Element e = p.get().element();
            sb.append(" | ").append(e.id()).append(grabbed ? " (moving)" : "")
                    .append(String.format(Locale.ROOT, " x%d y%d %dx%d z%d", p.get().x(), p.get().y(), p.get().width(), p.get().height(), p.get().z()));
        } else {
            sb.append(" | click: select, Q: menu, F: exit");
        }
        sb.append(snap ? " | snap " + gridSize : " | snap off");
        return sb.toString();
    }

    /** The screen to render: the document's elements plus the overlay. HUD documents are shown on the boss bar carrier. */
    public Screen renderable(Viewport viewport, long tick) {
        JsonObject doc = document.json();
        List<Element> elements;
        Optional<dev.uiforge.core.model.Background> background = Optional.empty();
        Canvas canvas = Canvas.DEFAULT;
        if (document.kind() == ProjectLayout.SCREEN) {
            Screen parsed = ModelParser.screen(doc);
            elements = parsed.elements();
            background = parsed.background();
            canvas = parsed.canvas();
        } else {
            elements = ModelParser.hud(doc).elements();
        }
        List<Element> all = new java.util.ArrayList<>(elements);
        all.addAll(EditorOverlay.build(viewport, selectedPlaced(), grabbed, grid, gridSize, status(tick), document.dirty()));
        return new Screen("__edit_" + document.id(), Optional.of("Editing " + document.id()), canvas, Carrier.BOSSBAR, background,
                Screen.CursorStart.CENTER, Optional.empty(), Screen.CloseKey.SWAP_HAND, Optional.empty(), Optional.empty(),
                Optional.empty(), all);
    }
}
