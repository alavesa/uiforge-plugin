package dev.uiforge.plugin.render;

import dev.uiforge.core.glyph.GlyphLayout;
import dev.uiforge.core.layout.Placed;
import dev.uiforge.core.model.Animation;
import dev.uiforge.core.model.ButtonState;
import dev.uiforge.core.model.Element;
import dev.uiforge.core.model.LangTable;
import dev.uiforge.core.model.TextStyle;
import dev.uiforge.core.text.TextTemplate;
import dev.uiforge.plugin.project.Project;
import dev.uiforge.plugin.vars.VariableRegistry;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.bukkit.entity.Player;

/**
 * Per-player render state: animation frames from the tick counter, button states from the interaction layer, text
 * from templates + lang + variables. Templates are parsed once per distinct string.
 */
public final class PlayerRenderState implements GlyphLayout.RenderState {

    private static final Map<String, TextTemplate> TEMPLATES = new ConcurrentHashMap<>();

    private final Player player;
    private final Project project;
    private final VariableRegistry vars;
    private final long tick;
    private final long startTick;
    private final Function<String, ButtonState.Kind> buttonStates;
    private final LangTable lang;

    public PlayerRenderState(Player player, Project project, VariableRegistry vars, long tick, long startTick,
                             Function<String, ButtonState.Kind> buttonStates) {
        this.player = player;
        this.project = project;
        this.vars = vars;
        this.tick = tick;
        this.startTick = startTick;
        this.buttonStates = buttonStates;
        this.lang = project.lang(player.locale().toString());
    }

    @Override
    public int frame(Placed placed) {
        if (placed.element() instanceof Element.Image img && img.animation().isPresent()) {
            int count = project.image(img.image()).map(i -> i.frames().count()).orElse(1);
            Animation a = img.animation().get();
            return a.frameAt(tick - startTick, count);
        }
        return 0;
    }

    @Override
    public ButtonState.Kind buttonState(Placed placed) {
        return buttonStates.apply(placed.element().id());
    }

    @Override
    public String text(Placed placed, TextStyle style) {
        return render(style.text());
    }

    /** Expands {@code <lang:...>} and {@code {var:...}} for this player. */
    public String render(String template) {
        TextTemplate t = TEMPLATES.computeIfAbsent(template, TextTemplate::parse);
        return t.render(key -> lang.get(key).orElse(null), name -> vars.resolve(player, name));
    }

    /** A key describing everything that can change the rendered text this tick, for caching. */
    public static String frameSignature(java.util.List<Element> elements, Project project, long tick, long startTick,
                                        Function<String, ButtonState.Kind> buttonStates) {
        StringBuilder sb = new StringBuilder();
        for (Element e : dev.uiforge.core.model.ModelParser.flatten(elements)) {
            if (e instanceof Element.Image img && img.animation().isPresent()) {
                int count = project.image(img.image()).map(i -> i.frames().count()).orElse(1);
                sb.append(img.id()).append('=').append(img.animation().get().frameAt(tick - startTick, count)).append(';');
            } else if (e instanceof Element.Button) {
                sb.append(e.id()).append('=').append(buttonStates.apply(e.id()).ordinal()).append(';');
            }
        }
        return sb.toString();
    }
}
