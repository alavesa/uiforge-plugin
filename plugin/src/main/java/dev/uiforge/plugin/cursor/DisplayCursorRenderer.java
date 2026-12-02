package dev.uiforge.plugin.cursor;

import dev.uiforge.core.glyph.Codepoints;
import dev.uiforge.core.glyph.Fonts;
import dev.uiforge.core.glyph.GlyphKey;
import dev.uiforge.core.layout.Viewport;
import java.util.Optional;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.ShadowColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Vector;

/**
 * DISPLAY renderer: a text display entity carrying the cursor glyph, one block in front of the pinned camera,
 * teleported every tick with {@code teleportDuration 1} so the client interpolates between 20 Hz positions.
 * The pixel-to-world mapping assumes the vanilla default vertical FOV of 70 degrees (the server cannot know it), so
 * the DISPLAY cursor is approximate at other FOV settings; the GLYPH renderer has no such dependency.
 */
public final class DisplayCursorRenderer {

    public static final double DISTANCE = 1.0;
    public static final double ASSUMED_FOV = 70.0;

    private final Player player;
    private final Viewport viewport;
    private final float yaw;
    private final float pitch;
    private final int glyphCodepoint;
    private final int glyphHeight;
    private TextDisplay display;

    @SuppressWarnings("PatternValidation")
    public DisplayCursorRenderer(Player player, Viewport viewport, float yaw, float pitch, int glyphCodepoint, int glyphHeight) {
        this.player = player;
        this.viewport = viewport;
        this.yaw = yaw;
        this.pitch = pitch;
        this.glyphCodepoint = glyphCodepoint;
        this.glyphHeight = glyphHeight;
    }

    /** The glyph key the cursor image needs in the pack for this renderer (ascent 7 at its own height). */
    public static GlyphKey glyphKey(String image, int height) {
        return GlyphKey.of(image, height, 7, 0);
    }

    @SuppressWarnings("PatternValidation")
    public void spawn(org.bukkit.plugin.Plugin plugin) {
        Location eye = player.getEyeLocation();
        eye.setYaw(yaw);
        eye.setPitch(pitch);
        display = (TextDisplay) eye.getWorld().spawnEntity(positionFor(eye, viewport.width() / 2, viewport.height() / 2), EntityType.TEXT_DISPLAY);
        display.setBillboard(Display.Billboard.FIXED);
        display.setRotation(yaw, pitch);
        display.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
        display.setDefaultBackground(false);
        display.setShadowed(false);
        display.setSeeThrough(true);
        display.setTeleportDuration(1);
        display.setInterpolationDuration(0);
        display.setPersistent(false);
        display.setVisibleByDefault(false);
        display.setBrightness(new Display.Brightness(15, 15));
        double units = CursorMath.worldUnitsPerPixel(DISTANCE, ASSUMED_FOV, viewport.height());
        // Text displays render text at 1/40 block per text pixel at scale 1; scale so one glyph px = one GUI px.
        float scale = (float) (units * 40.0);
        display.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(), new org.joml.AxisAngle4f(),
                new org.joml.Vector3f(scale, scale, scale), new org.joml.AxisAngle4f()));
        display.text(Component.text(Codepoints.toString(glyphCodepoint)).font(Key.key(Fonts.UI)).shadowColor(ShadowColor.none()));
        player.showEntity(plugin, display);
    }

    private Location positionFor(Location eye, int px, int py) {
        Vector forward = eye.getDirection().normalize();
        Vector right = new Vector(-forward.getZ(), 0, forward.getX()).normalize();
        Vector up = right.clone().crossProduct(forward).normalize();
        double units = CursorMath.worldUnitsPerPixel(DISTANCE, ASSUMED_FOV, viewport.height());
        double dx = (px - viewport.width() / 2.0) * units;
        double dy = (viewport.height() / 2.0 - py) * units;
        Location target = eye.clone().add(forward.clone().multiply(DISTANCE)).add(right.multiply(dx)).add(up.multiply(dy));
        target.setYaw(yaw);
        target.setPitch(pitch);
        return target;
    }

    public void move(int px, int py) {
        if (display == null || !display.isValid()) {
            return;
        }
        Location eye = player.getEyeLocation();
        eye.setYaw(yaw);
        eye.setPitch(pitch);
        display.teleport(positionFor(eye, px, py));
    }

    public void remove() {
        if (display != null) {
            display.remove();
            display = null;
        }
    }

    public Optional<TextDisplay> entity() {
        return Optional.ofNullable(display);
    }

    public int glyphHeight() {
        return glyphHeight;
    }
}
