package dev.uiforge.plugin.editor;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.uiforge.core.Brand;
import dev.uiforge.core.io.YamlIo;
import dev.uiforge.core.layout.HitTester;
import dev.uiforge.core.layout.Placed;
import dev.uiforge.core.model.Screen;
import dev.uiforge.core.schema.ProjectLayout;
import dev.uiforge.core.schema.ValidationError;
import dev.uiforge.plugin.config.PluginConfig;
import dev.uiforge.plugin.cursor.CursorEngine;
import dev.uiforge.plugin.cursor.CursorSession;
import dev.uiforge.plugin.dialog.Dialogs;
import dev.uiforge.plugin.hud.HudManager;
import dev.uiforge.plugin.player.PlayerViewports;
import dev.uiforge.plugin.project.Project;
import dev.uiforge.plugin.project.ProjectStore;
import dev.uiforge.plugin.scheduler.Scheduler;
import dev.uiforge.plugin.screen.ScreenManager;
import dev.uiforge.plugin.screen.ScreenSession;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;

/**
 * The in-game editor: opens a document as a virtual screen with the editor overlay, routes cursor clicks, scroll and
 * keys (pick-up/place, resize, shortcuts), shows Dialogs for properties and the toolbar, saves atomically with
 * backups, autosaves, and holds the document's edit lock so the web editor cannot write the same file.
 */
public final class EditorManager {

    public static final String PERM_EDIT = Brand.permission("edit");
    public static final String PERM_CREATE = Brand.permission("edit.create");
    public static final String PERM_DELETE = Brand.permission("edit.delete");
    public static final String PERM_ACTIONS = Brand.permission("edit.actions");

    private final Logger log;
    private final Supplier<Project> project;
    private final ProjectStore store;
    private final ScreenManager screens;
    private final HudManager huds;
    private final CursorEngine cursor;
    private final PlayerViewports viewports;
    private final Scheduler scheduler;
    private final EditLocks locks;
    private final Supplier<String> webLink;
    private final Map<UUID, EditorSession> sessions = new ConcurrentHashMap<>();
    private Scheduler.Task ticker;

    public EditorManager(Logger log, Supplier<Project> project, ProjectStore store, ScreenManager screens, HudManager huds,
                         CursorEngine cursor, PlayerViewports viewports, Scheduler scheduler, EditLocks locks, Dialogs dialogs,
                         Supplier<String> webLink) {
        this.log = log;
        this.project = project;
        this.store = store;
        this.screens = screens;
        this.huds = huds;
        this.cursor = cursor;
        this.viewports = viewports;
        this.scheduler = scheduler;
        this.locks = locks;
        this.webLink = webLink;
        dialogs.register(EditorDialogs.HANDLER, this::onDialog);
        screens.onClose(this::onScreenClosed);
    }

    public void start() {
        ticker = scheduler.repeat(this::tick, 20, 20);
    }

    public void stop() {
        if (ticker != null) {
            ticker.cancel();
        }
        for (EditorSession s : List.copyOf(sessions.values())) {
            autosave(s);
            close(s.player(), false);
        }
    }

    public Optional<EditorSession> session(UUID player) {
        return Optional.ofNullable(sessions.get(player));
    }

    private PluginConfig.Editor cfg() {
        return project.get().config().editor();
    }

    private long lockTtl() {
        return cfg().lockTimeoutMinutes() * 60_000L;
    }

    // --- open / close ------------------------------------------------------------------------------------------------

    /** Opens the editor on an existing document, or a new empty one when {@code create}. */
    public Optional<String> open(Player player, ProjectLayout kind, String id, boolean create) {
        if (sessions.containsKey(player.getUniqueId())) {
            close(player, true);
        }
        Optional<JsonObject> docOpt = store.document(kind, id);
        if (docOpt.isEmpty()) {
            if (!create) {
                return Optional.of("no such " + kind.name().toLowerCase(java.util.Locale.ROOT) + " '" + id + "'");
            }
            if (!id.matches("^[a-z][a-z0-9_]{0,63}$")) {
                return Optional.of("ids are lower-case letters, digits and underscores");
            }
            JsonObject doc = new JsonObject();
            doc.addProperty("schema", 1);
            doc.addProperty("type", kind == ProjectLayout.SCREEN ? "screen" : "hud");
            doc.addProperty("id", id);
            doc.add("elements", new JsonArray());
            docOpt = Optional.of(doc);
        }
        Optional<EditLocks.Lock> held = locks.tryAcquire(kind, id, player.getUniqueId().toString(), player.getName(), lockTtl());
        if (held.isPresent()) {
            return Optional.of(id + " is being edited by " + held.get().holderDisplay());
        }
        JsonObject doc = docOpt.get();
        Path autosave = autosavePath(kind, id);
        if (Files.exists(autosave)) {
            try {
                var restored = YamlIo.read(autosave);
                if (restored.isJsonObject()) {
                    doc = restored.getAsJsonObject();
                    player.sendMessage(Component.text("Recovered unsaved changes from the last session. Save or discard them.", NamedTextColor.YELLOW));
                }
            } catch (IOException | RuntimeException e) {
                log.warning("could not read autosave " + autosave + ": " + e.getMessage());
            }
        }
        EditorDocument document = new EditorDocument(kind, id, doc);
        if (Files.exists(autosave)) {
            document.mutate(d -> { }); // marks dirty so the recovered state is not silently lost
        }
        UUID uid = player.getUniqueId();
        EditorSession session = new EditorSession(player, document, () -> huds.lastLayout(uid, "screen:__edit_" + id), cfg().snap(), cfg().grid());
        sessions.put(uid, session);
        Optional<String> err = screens.openVirtual(player, session.renderable(viewports.of(uid), scheduler.currentTick()), Optional.empty());
        if (err.isPresent()) {
            sessions.remove(uid);
            locks.release(kind, id, uid.toString());
            return err;
        }
        armCursor(player, session);
        refresh(session);
        return Optional.empty();
    }

    private void armCursor(Player player, EditorSession session) {
        cursor.session(player.getUniqueId()).ifPresent(cs -> {
            cs.setClickOverride((c, click) -> onClick(session, c, click));
            cs.setScrollOverride(steps -> onScroll(session, steps));
            cs.setKeyOverride((c, key) -> onKey(session, key));
        });
    }

    private boolean closing;

    private void onScreenClosed(ScreenSession screen) {
        if (closing) {
            return;
        }
        EditorSession session = sessions.get(screen.player().getUniqueId());
        if (session != null && screen.screen().id().equals("__edit_" + session.document().id())) {
            // The screen went away under us (teleport, failsafe, quit): keep the work as an autosave and release.
            autosave(session);
            sessions.remove(screen.player().getUniqueId());
            locks.release(session.document().kind(), session.document().id(), screen.player().getUniqueId().toString());
        }
    }

    /** Leaves the editor. With {@code keepAutosave} false the autosave file is removed (clean save/discard). */
    public void close(Player player, boolean keepAutosave) {
        EditorSession session = sessions.remove(player.getUniqueId());
        if (session == null) {
            return;
        }
        if (keepAutosave && session.document().dirty()) {
            autosave(session);
        } else {
            try {
                Files.deleteIfExists(autosavePath(session.document().kind(), session.document().id()));
            } catch (IOException e) {
                log.warning("could not delete autosave: " + e.getMessage());
            }
        }
        locks.release(session.document().kind(), session.document().id(), player.getUniqueId().toString());
        closing = true;
        try {
            screens.close(player);
        } finally {
            closing = false;
        }
    }

    private Path autosavePath(ProjectLayout kind, String id) {
        return store.fileFor(kind, id).resolveSibling(".autosave").resolve(id + ".yml");
    }

    private void autosave(EditorSession session) {
        if (!session.document().dirty()) {
            return;
        }
        try {
            YamlIo.write(autosavePath(session.document().kind(), session.document().id()), session.document().json(),
                    "AUTOSAVE of unsaved editor changes. Recovered automatically when the editor opens this document again.");
            session.autosaved(scheduler.currentTick());
        } catch (IOException e) {
            log.warning("autosave failed: " + e.getMessage());
        }
    }

    private void tick() {
        long tick = scheduler.currentTick();
        long interval = cfg().autosaveSeconds() * 20L;
        for (EditorSession s : sessions.values()) {
            if (s.autosaveDue(tick, interval)) {
                autosave(s);
            }
            locks.refresh(s.document().kind(), s.document().id(), s.player().getUniqueId().toString(), lockTtl());
        }
    }

    /** Pushes the current document + overlay into the open screen session. */
    private void refresh(EditorSession session) {
        Player player = session.player();
        screens.session(player.getUniqueId()).ifPresent(screen -> {
            Screen renderable = session.renderable(viewports.of(player.getUniqueId()), scheduler.currentTick());
            screen.setScreen(renderable);
        });
    }

    // --- cursor input ------------------------------------------------------------------------------------------------

    private void onClick(EditorSession session, CursorSession cursorSession, CursorSession.Click click) {
        Player player = session.player();
        int x = cursorSession.cursorX();
        int y = cursorSession.cursorY();
        if (session.grabbed()) {
            // place
            session.release();
            session.flash("placed", scheduler.currentTick() + 40);
            refresh(session);
            return;
        }
        List<Placed> layout = session.layout().stream().filter(p -> !p.element().id().startsWith(EditorOverlay.PREFIX)
                && !p.element().id().startsWith("__")).toList();
        Optional<Placed> hit = HitTester.hit(layout, x, y, true);
        if (click == CursorSession.Click.RIGHT) {
            hit.ifPresent(p -> session.select(p.element().id()));
            if (session.selected().isPresent()) {
                openProperties(player, session);
            } else {
                Dialogs.show(player, EditorDialogs.screenSettings(session.document().json(), project.get()));
            }
            return;
        }
        if (hit.isEmpty()) {
            session.deselect();
            refresh(session);
            return;
        }
        String id = hit.get().element().id();
        if (session.selected().filter(id::equals).isPresent()) {
            // second click on the selection picks it up
            session.grab(hit.get(), x, y);
            session.flash("moving " + id + ": click to place", scheduler.currentTick() + 60);
        } else {
            session.select(id);
        }
        refresh(session);
    }

    /** Called by the pointer path through the screen manager: when grabbing, follow the cursor. */
    public void pointer(Player player, int x, int y) {
        EditorSession session = sessions.get(player.getUniqueId());
        if (session == null || !session.grabbed() || session.selected().isEmpty()) {
            return;
        }
        Optional<Placed> placed = session.selectedPlaced();
        if (placed.isEmpty()) {
            return;
        }
        int targetLeft = session.snapValue(x - session.grabOffsetX());
        int targetTop = session.snapValue(y - session.grabOffsetY());
        int dx = targetLeft - placed.get().x();
        int dy = targetTop - placed.get().y();
        if (dx == 0 && dy == 0) {
            return;
        }
        String id = session.selected().get();
        List<ValidationError> errors = session.document().mutate(doc -> EditorDocument.findElement(doc, id).ifPresent(el -> {
            el.addProperty("x", (int) EditorDialogs.num(el, "x", 0) + dx);
            el.addProperty("y", (int) EditorDialogs.num(el, "y", 0) + dy);
        }));
        if (!errors.isEmpty()) {
            session.flash(errors.get(0).display(), scheduler.currentTick() + 60);
        }
        refresh(session);
    }

    private void onScroll(EditorSession session, int steps) {
        Optional<String> sel = session.selected();
        if (sel.isEmpty()) {
            return;
        }
        boolean fine = cursor.session(session.player().getUniqueId()).map(c -> c.sink().sneaking()).orElse(false);
        int step = (fine ? 1 : session.gridSize()) * steps;
        String id = sel.get();
        List<ValidationError> errors = session.document().mutate(doc -> EditorDocument.findElement(doc, id).ifPresent(el -> {
            String type = el.get("type").getAsString();
            switch (type) {
                case "button" -> {
                    el.addProperty("width", Math.max(4, (int) EditorDialogs.num(el, "width", 96) + step));
                    el.addProperty("height", Math.max(4, (int) EditorDialogs.num(el, "height", 20) + (fine ? steps : step / 2)));
                }
                case "image" -> {
                    List<Double> stepsList = project.get().config().pack().settings().scaleSteps();
                    double current = EditorDialogs.num(el, "scale", 1);
                    int idx = 0;
                    for (int i = 0; i < stepsList.size(); i++) {
                        if (Math.abs(stepsList.get(i) - current) < 1e-6) {
                            idx = i;
                        }
                    }
                    idx = Math.max(0, Math.min(stepsList.size() - 1, idx + Integer.signum(steps)));
                    el.addProperty("scale", stepsList.get(idx));
                }
                default -> el.addProperty("z", (int) EditorDialogs.num(el, "z", 0) + Integer.signum(steps));
            }
        }));
        if (!errors.isEmpty()) {
            session.flash(errors.get(0).display(), scheduler.currentTick() + 60);
        }
        refresh(session);
    }

    private void onKey(EditorSession session, CursorSession.KeyAction key) {
        Player player = session.player();
        if (key == CursorSession.KeyAction.SHORTCUT) {
            Dialogs.show(player, EditorDialogs.toolbar(session));
        } else if (session.document().dirty()) {
            Dialogs.show(player, EditorDialogs.unsavedPrompt(session.document().id()));
        } else {
            close(player, false);
        }
    }

    private void openProperties(Player player, EditorSession session) {
        session.selected().flatMap(id -> EditorDocument.findElement(session.document().json(), id)).ifPresent(el ->
                Dialogs.show(player, EditorDialogs.properties(el, project.get(), player.hasPermission(PERM_ACTIONS))));
    }

    // --- dialogs -----------------------------------------------------------------------------------------------------

    private void onDialog(Player player, String arg, PlayerCustomClickEvent event) {
        EditorSession session = sessions.get(player.getUniqueId());
        if (session == null) {
            return;
        }
        long tick = scheduler.currentTick();
        DialogResponseView view = event.getDialogResponseView();
        try {
            if (arg.startsWith("add/")) {
                String type = arg.substring(4);
                if (!player.hasPermission(PERM_CREATE)) {
                    deny(player, PERM_CREATE);
                    return;
                }
                Dialogs.show(player, EditorDialogs.addElement(type, project.get(), EditorDocument.freeId(session.document().json(), type)));
                return;
            }
            if (arg.startsWith("added/")) {
                addElement(session, arg.substring(6), view, tick);
            } else if (arg.startsWith("apply/")) {
                applyProperties(session, arg.substring(6), view, tick);
            } else if (arg.equals("screen_apply")) {
                applyScreenSettings(session, view, tick);
            } else {
                switch (arg) {
                    case "duplicate" -> duplicate(session, tick);
                    case "delete" -> delete(session, tick);
                    case "undo" -> {
                        session.flash(session.document().undo() ? "undone" : "nothing to undo", tick + 40);
                    }
                    case "redo" -> {
                        session.flash(session.document().redo() ? "redone" : "nothing to redo", tick + 40);
                    }
                    case "layer/up", "layer/down" -> session.selected().ifPresent(id -> {
                        int dir = arg.endsWith("up") ? 1 : -1;
                        report(session, session.document().mutate(doc -> EditorDocument.reorder(doc, id, dir)), tick);
                    });
                    case "snap" -> session.toggleSnap();
                    case "grid" -> session.toggleGrid();
                    case "props" -> openProperties(player, session);
                    case "screen" -> Dialogs.show(player, EditorDialogs.screenSettings(session.document().json(), project.get()));
                    case "save" -> save(session, tick);
                    case "discard" -> {
                        close(player, false);
                        player.sendMessage(Component.text("Changes discarded.", NamedTextColor.YELLOW));
                        return;
                    }
                    case "web" -> player.sendMessage(Component.text(webLink.get(), NamedTextColor.AQUA));
                    case "exit/save" -> {
                        if (save(session, tick)) {
                            close(player, false);
                            return;
                        }
                    }
                    case "exit/discard" -> {
                        close(player, false);
                        return;
                    }
                    case "back" -> { }
                    default -> { }
                }
            }
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "editor dialog action failed: " + arg, e);
            session.flash("error: " + e.getMessage(), tick + 80);
        }
        refresh(session);
    }

    private void deny(Player player, String permission) {
        player.sendMessage(Component.text("You lack " + permission + ".", NamedTextColor.RED));
    }

    private void report(EditorSession session, List<ValidationError> errors, long tick) {
        if (!errors.isEmpty()) {
            session.flash(errors.get(0).display(), tick + 100);
            session.player().sendMessage(Component.text("Rejected: " + errors.get(0).display(), NamedTextColor.RED));
        }
    }

    private void addElement(EditorSession session, String type, DialogResponseView view, long tick) {
        String id = Optional.ofNullable(view.getText("id")).orElse(type).trim();
        Optional<CursorSession> cs = cursor.session(session.player().getUniqueId());
        int cx = cs.map(CursorSession::cursorX).orElse(160);
        int cy = cs.map(CursorSession::cursorY).orElse(90);
        var vp = viewports.of(session.player().getUniqueId());
        List<ValidationError> errors = session.document().mutate(doc -> {
            JsonObject el = new JsonObject();
            el.addProperty("id", id);
            el.addProperty("type", type);
            el.addProperty("anchor", "TOP_LEFT");
            el.addProperty("x", session.snapValue(cx));
            el.addProperty("y", session.snapValue(cy));
            switch (type) {
                case "image" -> el.addProperty("image", Optional.ofNullable(view.getText("image")).orElse(""));
                case "text" -> {
                    el.addProperty("text", Optional.ofNullable(view.getText("text")).orElse("Text"));
                    el.addProperty("shadow", false);
                }
                case "button" -> {
                    String image = view.getText("image");
                    if (image != null && !image.isEmpty()) {
                        el.addProperty("image", image);
                    }
                    el.addProperty("width", Math.round(Optional.ofNullable(view.getFloat("width")).orElse(96f)));
                    el.addProperty("height", Math.round(Optional.ofNullable(view.getFloat("height")).orElse(20f)));
                    JsonObject label = new JsonObject();
                    label.addProperty("text", Optional.ofNullable(view.getText("text")).orElse("Button"));
                    label.addProperty("color", "#101418");
                    el.add("label", label);
                }
                default -> throw new IllegalArgumentException("unknown type " + type);
            }
            if (EditorDocument.allIds(doc).contains(id)) {
                throw new IllegalArgumentException("id '" + id + "' already exists");
            }
            if (cx > vp.width() || cy > vp.height()) {
                el.addProperty("x", 8);
                el.addProperty("y", 8);
            }
            doc.getAsJsonArray("elements").add(el);
        });
        report(session, errors, tick);
        if (errors.isEmpty()) {
            session.select(id);
        }
    }

    private void applyProperties(EditorSession session, String elementId, DialogResponseView view, long tick) {
        boolean actionsAllowed = session.player().hasPermission(PERM_ACTIONS);
        List<ValidationError> errors = session.document().mutate(doc -> {
            JsonObject el = EditorDocument.findElement(doc, elementId).orElseThrow(() -> new IllegalArgumentException("element vanished"));
            String type = el.get("type").getAsString();
            String newId = text(view, "id", elementId);
            if (!newId.equals(elementId) && EditorDocument.allIds(doc).contains(newId)) {
                throw new IllegalArgumentException("id '" + newId + "' already exists");
            }
            el.addProperty("id", newId);
            setText(el, "anchor", view.getText("anchor"));
            setInt(el, "x", view.getFloat("x"));
            setInt(el, "y", view.getFloat("y"));
            setInt(el, "z", view.getFloat("z"));
            switch (type) {
                case "image" -> {
                    setText(el, "image", view.getText("image"));
                    Float scale = view.getFloat("scale");
                    if (scale != null) {
                        el.addProperty("scale", Math.round(scale * 100) / 100.0);
                    }
                    Float opacity = view.getFloat("opacity");
                    if (opacity != null) {
                        el.addProperty("opacity", Math.round(opacity * 100) / 100.0);
                    }
                    setOptional(el, "tint", view.getText("tint"));
                }
                case "text" -> {
                    setText(el, "text", view.getText("text"));
                    setText(el, "color", view.getText("color"));
                    Boolean shadow = view.getBoolean("shadow");
                    if (shadow != null) {
                        el.addProperty("shadow", shadow);
                    }
                    setText(el, "align", view.getText("align"));
                }
                case "button" -> {
                    String image = view.getText("image");
                    if (image != null) {
                        if (image.equals("(none)")) {
                            el.remove("image");
                        } else {
                            el.addProperty("image", image);
                        }
                    }
                    setInt(el, "width", view.getFloat("width"));
                    setInt(el, "height", view.getFloat("height"));
                    String label = view.getText("label");
                    if (label != null) {
                        if (label.isEmpty()) {
                            el.remove("label");
                        } else {
                            JsonObject l = el.has("label") ? el.getAsJsonObject("label") : new JsonObject();
                            l.addProperty("text", label);
                            setText(l, "color", view.getText("label_color"));
                            el.add("label", l);
                        }
                    }
                    JsonObject states = el.has("states") ? el.getAsJsonObject("states") : new JsonObject();
                    stateImage(states, "hover", view.getText("hover"));
                    stateImage(states, "pressed", view.getText("pressed"));
                    if (states.size() == 0) {
                        el.remove("states");
                    } else {
                        el.add("states", states);
                    }
                    setOptional(el, "permission", view.getText("permission"));
                    String click = view.getText("click");
                    if (click != null && actionsAllowed) {
                        JsonObject actions = el.has("actions") ? el.getAsJsonObject("actions") : new JsonObject();
                        JsonArray parsed = ActionSyntax.parse(click);
                        if (parsed.isEmpty()) {
                            actions.remove("click");
                        } else {
                            actions.add("click", parsed);
                        }
                        if (actions.size() == 0) {
                            el.remove("actions");
                        } else {
                            el.add("actions", actions);
                        }
                    }
                }
                default -> { }
            }
            setOptional(el, "visible-if", view.getText("visible_if"));
            Boolean locked = view.getBoolean("locked");
            if (locked != null) {
                if (locked) {
                    el.addProperty("locked", true);
                } else {
                    el.remove("locked");
                }
            }
        });
        report(session, errors, tick);
        if (errors.isEmpty()) {
            session.select(text(view, "id", elementId));
        }
    }

    private void applyScreenSettings(EditorSession session, DialogResponseView view, long tick) {
        List<ValidationError> errors = session.document().mutate(doc -> {
            setOptional(doc, "title", view.getText("title"));
            setOptional(doc, "permission", view.getText("permission"));
            JsonObject bg = doc.has("background") ? doc.getAsJsonObject("background") : new JsonObject();
            String image = view.getText("bg_image");
            if (image != null) {
                if (image.equals("(none)")) {
                    bg.remove("image");
                } else {
                    bg.addProperty("image", image);
                }
            }
            setOptional(bg, "color", view.getText("bg_color"));
            Boolean opaque = view.getBoolean("opaque");
            if (opaque != null) {
                bg.addProperty("opaque", opaque);
            }
            if (bg.has("image") || bg.has("color")) {
                doc.add("background", bg);
            } else {
                doc.remove("background");
            }
        });
        report(session, errors, tick);
    }

    private void duplicate(EditorSession session, long tick) {
        if (!session.player().hasPermission(PERM_CREATE)) {
            deny(session.player(), PERM_CREATE);
            return;
        }
        session.selected().ifPresent(id -> {
            String[] newId = new String[1];
            List<ValidationError> errors = session.document().mutate(doc -> {
                JsonObject source = EditorDocument.findElement(doc, id).orElseThrow();
                JsonObject copy = source.deepCopy();
                newId[0] = EditorDocument.freeId(doc, id);
                copy.addProperty("id", newId[0]);
                copy.addProperty("x", (int) EditorDialogs.num(copy, "x", 0) + session.gridSize());
                copy.addProperty("y", (int) EditorDialogs.num(copy, "y", 0) + session.gridSize());
                EditorDocument.containerOf(doc, id).orElseThrow().add(copy);
            });
            report(session, errors, tick);
            if (errors.isEmpty()) {
                session.select(newId[0]);
            }
        });
    }

    private void delete(EditorSession session, long tick) {
        if (!session.player().hasPermission(PERM_DELETE)) {
            deny(session.player(), PERM_DELETE);
            return;
        }
        session.selected().ifPresent(id -> {
            report(session, session.document().mutate(doc -> EditorDocument.removeElement(doc, id)), tick);
            session.deselect();
        });
    }

    /** Validates and writes the document; returns true when written. */
    public boolean save(EditorSession session, long tick) {
        try {
            List<ValidationError> errors = store.save(session.document().kind(), session.document().id(), session.document().json(),
                    cfg().backups());
            if (!errors.isEmpty()) {
                report(session, errors, tick);
                return false;
            }
            session.document().markSaved();
            Files.deleteIfExists(autosavePath(session.document().kind(), session.document().id()));
            session.flash("saved", tick + 40);
            return true;
        } catch (IOException e) {
            session.flash("save failed: " + e.getMessage(), tick + 100);
            log.log(Level.WARNING, "editor save failed", e);
            return false;
        }
    }

    private static String text(DialogResponseView view, String key, String def) {
        String v = view.getText(key);
        return v == null || v.isBlank() ? def : v.trim();
    }

    private static void setText(JsonObject o, String key, String value) {
        if (value != null) {
            o.addProperty(key, value.trim());
        }
    }

    private static void setOptional(JsonObject o, String key, String value) {
        if (value == null) {
            return;
        }
        if (value.isBlank()) {
            o.remove(key);
        } else {
            o.addProperty(key, value.trim());
        }
    }

    private static void setInt(JsonObject o, String key, Float value) {
        if (value != null) {
            o.addProperty(key, Math.round(value));
        }
    }

    private static void stateImage(JsonObject states, String state, String image) {
        if (image == null) {
            return;
        }
        if (image.isBlank()) {
            states.remove(state);
            return;
        }
        JsonObject s = states.has(state) ? states.getAsJsonObject(state) : new JsonObject();
        s.addProperty("image", image.trim());
        states.add(state, s);
    }

    public EditLocks locks() {
        return locks;
    }
}
