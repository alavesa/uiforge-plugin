package dev.uiforge.core.layout;

import dev.uiforge.core.model.Anchor;
import dev.uiforge.core.model.Element;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Resolves elements to viewport pixels. Pure and allocation-light: one {@link Placed} per visible element.
 *
 * <p>Rules (docs/YAML_MODEL.md, "Coordinates"): the anchor point is {@code (parentX + parentW*hx, parentY + parentH*hy)};
 * the element's top-left is that point plus {@code (x, y)} minus {@code (w*hx, h*hy)}. Groups have no size of their
 * own: a child's anchor point is the group's anchor point, so children are positioned relative to it. Exactness
 * flags propagate from parent to child (a centred child of a corner-anchored group is still an estimate).</p>
 */
public final class LayoutEngine {

    private final ImageSizes images;
    private final TextMeasurer text;
    private final ScaleSteps scales;

    public LayoutEngine(ImageSizes images, TextMeasurer text, ScaleSteps scales) {
        this.images = images;
        this.text = text;
        this.scales = scales;
    }

    /**
     * Lays out {@code elements} in {@code viewport}. Hidden elements ({@code visible: false}) are skipped;
     * {@code visible-if} is evaluated by the caller, which passes the already filtered list or filters the result.
     * The result is sorted by z, then document order: the drawing order.
     */
    public List<Placed> layout(List<Element> elements, Viewport viewport, VerticalReference vertical) {
        List<Placed> out = new ArrayList<>();
        int[] order = {0};
        place(elements, 0, 0, viewport.width(), viewport.height(), 0, true, true, Optional.empty(), vertical, out, order);
        out.sort(Comparator.comparingInt(Placed::z).thenComparingInt(Placed::order));
        return out;
    }

    private void place(List<Element> elements, double px, double py, double pw, double ph, int baseZ,
                       boolean parentExactX, boolean parentExactY, Optional<String> group, VerticalReference vertical,
                       List<Placed> out, int[] order) {
        for (Element e : elements) {
            if (!e.common().visible()) {
                order[0]++;
                continue;
            }
            Anchor a = e.common().anchor();
            double ax = px + pw * a.hx() + e.common().x();
            double ay = py + ph * a.hy() + e.common().y();
            boolean exactX = parentExactX && (pw == 0 || a.horizontallyExact());
            boolean exactY = parentExactY && (ph == 0 || vertical.exactFor(a));
            int z = baseZ + e.common().z();

            if (e instanceof Element.Group g) {
                order[0]++;
                place(g.children(), ax, ay, 0, 0, z, exactX, exactY, Optional.of(g.id()), vertical, out, order);
                continue;
            }
            double scale = 1.0;
            Size size;
            switch (e) {
                case Element.Image img -> {
                    scale = scales.quantize(img.scale());
                    size = imageSize(img.image(), img.width(), img.height(), scale);
                }
                case Element.Button b -> {
                    scale = scales.quantize(b.scale());
                    size = new Size(b.width(), b.height());
                }
                case Element.Text t -> {
                    int w = text.width(t.style().text(), t.style().bold());
                    if (t.style().maxWidth().isPresent()) {
                        w = Math.min(w, t.style().maxWidth().getAsInt());
                    }
                    size = new Size(w, text.lineHeight());
                }
                case Element.Slot s -> size = new Size(18, 18);
                case Element.Group g -> throw new IllegalStateException("unreachable");
            }
            double ownHx = a.hx();
            if (e instanceof Element.Text t) {
                // Text aligns itself around the anchor point by its own `align`, not by the parent's anchor side.
                ownHx = switch (t.style().align()) {
                    case LEFT -> 0;
                    case CENTER -> 0.5;
                    case RIGHT -> 1;
                };
            }
            int left = (int) Math.round(ax - size.width() * ownHx);
            int top = (int) Math.round(ay - size.height() * a.hy());
            out.add(new Placed(e, left, top, size.width(), size.height(), z, exactX, exactY, scale, group, order[0]++));
        }
    }

    private Size imageSize(String key, java.util.OptionalInt width, java.util.OptionalInt height, double scale) {
        Optional<Size> natural = images.frameSize(key);
        if (width.isPresent() && height.isPresent()) {
            return new Size(width.getAsInt(), height.getAsInt());
        }
        if (natural.isEmpty()) {
            return new Size(width.orElse(0), height.orElse(0));
        }
        int nw = natural.get().width();
        int nh = natural.get().height();
        if (width.isPresent()) {
            return new Size(width.getAsInt(), Math.max(1, (int) Math.round(width.getAsInt() * (double) nh / nw)));
        }
        if (height.isPresent()) {
            return new Size(Math.max(1, (int) Math.round(height.getAsInt() * (double) nw / nh)), height.getAsInt());
        }
        return new Size(Math.max(1, (int) Math.round(nw * scale)), Math.max(1, (int) Math.round(nh * scale)));
    }
}
