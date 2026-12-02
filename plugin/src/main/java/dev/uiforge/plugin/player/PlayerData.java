package dev.uiforge.plugin.player;

import com.google.gson.JsonObject;
import dev.uiforge.core.layout.Viewport;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/** Contents of {@code players/<uuid>.yml}. */
public record PlayerData(Optional<Calibration> calibration, CursorOverrides cursor, Optional<JsonObject> session) {

    public static final PlayerData EMPTY = new PlayerData(Optional.empty(), CursorOverrides.NONE, Optional.empty());

    public record Calibration(int guiWidth, int guiHeight, OptionalInt guiScale, double confidence, String measuredAt) {
        public Viewport viewport() {
            return new Viewport(guiWidth, guiHeight, true);
        }
    }

    public record CursorOverrides(Optional<String> mode, Optional<String> renderer, OptionalDouble sensitivity) {
        public static final CursorOverrides NONE = new CursorOverrides(Optional.empty(), Optional.empty(), OptionalDouble.empty());
    }

    public PlayerData withCalibration(Calibration c) {
        return new PlayerData(Optional.of(c), cursor, session);
    }

    public PlayerData withSession(Optional<JsonObject> s) {
        return new PlayerData(calibration, cursor, s);
    }

    public PlayerData withCursor(CursorOverrides c) {
        return new PlayerData(calibration, c, session);
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("schema", 1);
        calibration.ifPresent(c -> {
            JsonObject cal = new JsonObject();
            cal.addProperty("gui-width", c.guiWidth());
            cal.addProperty("gui-height", c.guiHeight());
            c.guiScale().ifPresent(s -> cal.addProperty("gui-scale", s));
            cal.addProperty("confidence", c.confidence());
            cal.addProperty("measured-at", c.measuredAt());
            o.add("calibration", cal);
        });
        if (cursor.mode().isPresent() || cursor.renderer().isPresent() || cursor.sensitivity().isPresent()) {
            JsonObject cur = new JsonObject();
            cursor.mode().ifPresent(m -> cur.addProperty("mode", m));
            cursor.renderer().ifPresent(r -> cur.addProperty("renderer", r));
            cursor.sensitivity().ifPresent(s -> cur.addProperty("sensitivity", s));
            o.add("cursor", cur);
        }
        session.ifPresent(s -> o.add("session", s.deepCopy()));
        return o;
    }

    public static PlayerData fromJson(JsonObject o) {
        Optional<Calibration> calibration = Optional.empty();
        if (o.has("calibration")) {
            JsonObject c = o.getAsJsonObject("calibration");
            calibration = Optional.of(new Calibration(c.get("gui-width").getAsInt(), c.get("gui-height").getAsInt(),
                    c.has("gui-scale") ? OptionalInt.of(c.get("gui-scale").getAsInt()) : OptionalInt.empty(),
                    c.has("confidence") ? c.get("confidence").getAsDouble() : 1.0,
                    c.get("measured-at").getAsString()));
        }
        CursorOverrides cursor = CursorOverrides.NONE;
        if (o.has("cursor")) {
            JsonObject c = o.getAsJsonObject("cursor");
            cursor = new CursorOverrides(
                    c.has("mode") ? Optional.of(c.get("mode").getAsString()) : Optional.empty(),
                    c.has("renderer") ? Optional.of(c.get("renderer").getAsString()) : Optional.empty(),
                    c.has("sensitivity") ? OptionalDouble.of(c.get("sensitivity").getAsDouble()) : OptionalDouble.empty());
        }
        Optional<JsonObject> session = o.has("session") ? Optional.of(o.getAsJsonObject("session").deepCopy()) : Optional.empty();
        return new PlayerData(calibration, cursor, session);
    }
}
