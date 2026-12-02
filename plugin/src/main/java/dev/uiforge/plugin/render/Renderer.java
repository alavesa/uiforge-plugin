package dev.uiforge.plugin.render;

import dev.uiforge.core.Diagnostic;
import dev.uiforge.core.glyph.GlyphLayout;
import dev.uiforge.core.glyph.GlyphText;
import dev.uiforge.core.layout.CarrierGeometry;
import dev.uiforge.core.layout.ImageSizes;
import dev.uiforge.core.layout.LayoutEngine;
import dev.uiforge.core.layout.Placed;
import dev.uiforge.core.layout.ScaleSteps;
import dev.uiforge.core.layout.Size;
import dev.uiforge.core.layout.VanillaFontMetrics;
import dev.uiforge.core.layout.VerticalReference;
import dev.uiforge.core.layout.Viewport;
import dev.uiforge.core.model.Element;
import dev.uiforge.plugin.pack.PackService;
import dev.uiforge.plugin.project.Project;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Layout + glyph layout for one payload, registering what the pack must contain. Pure function of its inputs apart
 * from the requirement registration; callers cache results per player and state.
 */
public final class Renderer {

    public record Output(List<Placed> placed, GlyphText text, List<Diagnostic> diagnostics) { }

    private final Supplier<Project> project;
    private final PackService packs;

    public Renderer(Supplier<Project> project, PackService packs) {
        this.project = project;
        this.packs = packs;
    }

    public Output render(List<Element> elements, Viewport viewport, CarrierGeometry carrier, GlyphLayout.RenderState state,
                         String source) {
        Project p = project.get();
        ImageSizes sizes = key -> p.image(key).map(i -> new Size(i.frameWidth(), i.frameHeight()));
        LayoutEngine engine = new LayoutEngine(sizes, VanillaFontMetrics.INSTANCE, new ScaleSteps(p.config().pack().settings().scaleSteps()));
        List<Placed> placed = engine.layout(elements, viewport, VerticalReference.of(carrier.carrier()));
        GlyphLayout layout = new GlyphLayout(packs.allocator(), p::image, p.config().pack().settings().maxGlyphHeight());
        GlyphLayout.Result result = layout.render(placed, carrier, state, source);
        packs.require(result.requirements());
        return new Output(placed, result.text(), result.diagnostics());
    }

    /** Layout only (hit testing for the editor and cursor without re-rendering glyphs). */
    public List<Placed> layout(List<Element> elements, Viewport viewport, VerticalReference vertical) {
        Project p = project.get();
        ImageSizes sizes = key -> p.image(key).map(i -> new Size(i.frameWidth(), i.frameHeight()));
        LayoutEngine engine = new LayoutEngine(sizes, VanillaFontMetrics.INSTANCE, new ScaleSteps(p.config().pack().settings().scaleSteps()));
        return engine.layout(elements, viewport, vertical);
    }

    public static Optional<Placed> find(List<Placed> placed, String id) {
        for (Placed pl : placed) {
            if (pl.element().id().equals(id)) {
                return Optional.of(pl);
            }
        }
        return Optional.empty();
    }
}
