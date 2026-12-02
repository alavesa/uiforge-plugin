package dev.uiforge.plugin.screen;

import dev.uiforge.core.layout.HitTester;
import dev.uiforge.core.layout.Placed;
import dev.uiforge.core.layout.Viewport;
import dev.uiforge.core.model.ButtonState;
import dev.uiforge.core.model.Carrier;
import dev.uiforge.core.model.Element;
import dev.uiforge.core.model.Screen;
import dev.uiforge.plugin.hud.HudLayer;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.bukkit.entity.Player;

/**
 * One player looking at one screen. Holds the cursor position in viewport pixels (set by the cursor engine), the
 * hovered element and the timed pressed state, and acts as the exclusive HUD layer that draws the screen.
 */
public final class ScreenSession implements HudLayer {

    public enum Click { LEFT, RIGHT }

    private final Player player;
    private volatile Screen screen;
    private long revision;
    private final long openedTick;
    private final Supplier<List<Placed>> layout;
    private int cursorX;
    private int cursorY;
    private boolean cursorVisible;
    private String hovered;
    private String pressed;
    private long pressedUntil = Long.MIN_VALUE;
    private final Predicate<String> enabledTest;
    private Optional<CursorAppearance> cursorAppearance = Optional.empty();

    /** How the GLYPH cursor is drawn inside this screen. */
    public record CursorAppearance(String image, int hotspotX, int hotspotY) { }

    public void setCursorAppearance(Optional<CursorAppearance> appearance) {
        this.cursorAppearance = appearance;
    }

    public ScreenSession(Player player, Screen screen, long openedTick, Supplier<List<Placed>> layout,
                         Predicate<String> enabledTest) {
        this.player = player;
        this.screen = screen;
        this.openedTick = openedTick;
        this.layout = layout;
        this.enabledTest = enabledTest;
    }

    public Player player() {
        return player;
    }

    public Screen screen() {
        return screen;
    }

    /** Editor only: replaces the rendered screen definition (same id) and forces a re-render. */
    public void setScreen(Screen replacement) {
        this.screen = replacement;
        this.revision++;
    }

    public int cursorX() {
        return cursorX;
    }

    public int cursorY() {
        return cursorY;
    }

    public boolean cursorVisible() {
        return cursorVisible;
    }

    /** Updates the cursor and the hovered element. Returns the element newly hovered, if any. */
    public Optional<Placed> pointer(int x, int y, long tick) {
        cursorX = x;
        cursorY = y;
        cursorVisible = true;
        Optional<Placed> hit = HitTester.hitInteractive(layout.get(), x, y);
        String newHover = hit.map(p -> p.element().id()).orElse(null);
        boolean changed = !java.util.Objects.equals(newHover, hovered);
        hovered = newHover;
        if (pressed != null && tick >= pressedUntil) {
            pressed = null;
        }
        return changed ? hit : Optional.empty();
    }

    public void hideCursor() {
        cursorVisible = false;
        hovered = null;
    }

    /** The interactive element under the cursor. */
    public Optional<Placed> target() {
        return HitTester.hitInteractive(layout.get(), cursorX, cursorY);
    }

    /** Marks a button pressed for its configured ticks. */
    public void press(Element.Button button, long tick) {
        pressed = button.id();
        pressedUntil = tick + button.state(ButtonState.Kind.PRESSED).ticks();
    }

    public boolean isEnabled(Element.Button button) {
        if (button.permission().isPresent() && !player.hasPermission(button.permission().get())) {
            return false;
        }
        return button.enabledIf().map(enabledTest::test).orElse(true);
    }

    // --- HudLayer --------------------------------------------------------------------------------------------------

    @Override
    public String id() {
        return "screen:" + screen.id();
    }

    @Override
    public Carrier carrier() {
        return screen.carrier();
    }

    @Override
    public int priority() {
        return Integer.MAX_VALUE;
    }

    @Override
    public int refreshTicks() {
        return 10;
    }

    @Override
    public List<Element> elements(Viewport viewport) {
        List<Element> base = withBackground(screen, viewport);
        if (!cursorVisible || cursorAppearance.isEmpty()) {
            return base;
        }
        CursorAppearance a = cursorAppearance.get();
        List<Element> out = new java.util.ArrayList<>(base.size() + 1);
        out.addAll(base);
        out.add(new Element.Image(new dev.uiforge.core.model.Common("__cursor", dev.uiforge.core.model.Anchor.TOP_LEFT,
                cursorX - a.hotspotX(), cursorY - a.hotspotY(), 1000, true, java.util.Optional.empty(), true),
                a.image(), java.util.OptionalInt.empty(), java.util.OptionalInt.empty(), 1, 1, java.util.Optional.empty(),
                java.util.Optional.empty()));
        return out;
    }

    @Override
    public String stateKey() {
        return (cursorVisible ? "c" + cursorX + "," + cursorY : "") + "|" + hovered + "|" + pressed + "|r" + revision;
    }

    /**
     * The screen's elements with its background prepended: an optional viewport-covering fill (the built-in 1x1
     * white image, tinted, with the colour's alpha as opacity) and an optional background image, both below z -999.
     * `opaque: true` without a colour fills black so the world is hidden behind the screen.
     */
    public static List<Element> withBackground(Screen screen, Viewport viewport) {
        if (screen.background().isEmpty()) {
            return screen.elements();
        }
        var bg = screen.background().get();
        List<Element> out = new java.util.ArrayList<>(screen.elements().size() + 2);
        java.util.Optional<dev.uiforge.core.model.Argb> fill = bg.color();
        if (fill.isEmpty() && bg.opaque()) {
            fill = java.util.Optional.of(new dev.uiforge.core.model.Argb(0xFF000000));
        }
        fill.ifPresent(color -> out.add(new Element.Image(
                new dev.uiforge.core.model.Common("__fill", dev.uiforge.core.model.Anchor.CENTER, 0, 0, -1000, true,
                        java.util.Optional.empty(), true),
                FILL_IMAGE, java.util.OptionalInt.of(viewport.width() + 2), java.util.OptionalInt.of(viewport.height() + 2), 1,
                color.alpha() / 255.0, java.util.Optional.of(new dev.uiforge.core.model.Rgb(color.argb() & 0xFFFFFF)),
                java.util.Optional.empty())));
        bg.image().ifPresent(image -> out.add(new Element.Image(
                new dev.uiforge.core.model.Common("__background", dev.uiforge.core.model.Anchor.CENTER, 0, 0, -999, true,
                        java.util.Optional.empty(), true),
                image, java.util.OptionalInt.empty(), java.util.OptionalInt.empty(), 1, 1, java.util.Optional.empty(),
                java.util.Optional.empty())));
        out.addAll(screen.elements());
        return out;
    }

    /** Key of the built-in 1x1 white image every project has (added by the loader). */
    public static final String FILL_IMAGE = "uiforge_fill";

    @Override
    public String source() {
        return "screens/" + screen.id() + ".yml";
    }

    @Override
    public boolean visibleTo(Player p, Predicate<String> expressionTest) {
        return true;
    }

    @Override
    public boolean exclusive() {
        return true;
    }

    @Override
    public Optional<ButtonState.Kind> buttonState(String elementId) {
        Element.Button button = null;
        for (Element e : dev.uiforge.core.model.ModelParser.flatten(screen.elements())) {
            if (e instanceof Element.Button b && b.id().equals(elementId)) {
                button = b;
                break;
            }
        }
        if (button == null) {
            return Optional.empty();
        }
        if (!isEnabled(button)) {
            return Optional.of(ButtonState.Kind.DISABLED);
        }
        if (elementId.equals(pressed)) {
            return Optional.of(ButtonState.Kind.PRESSED);
        }
        if (elementId.equals(hovered)) {
            return Optional.of(ButtonState.Kind.HOVER);
        }
        return Optional.of(ButtonState.Kind.NORMAL);
    }

    @Override
    public long startTick(Player p) {
        return openedTick;
    }
}
