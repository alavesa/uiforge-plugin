package dev.uiforge.core.glyph;

import dev.uiforge.core.Diagnostic;
import dev.uiforge.core.layout.CarrierGeometry;
import dev.uiforge.core.layout.Placed;
import dev.uiforge.core.model.Argb;
import dev.uiforge.core.model.ButtonState;
import dev.uiforge.core.model.Element;
import dev.uiforge.core.model.Rgb;
import dev.uiforge.core.model.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Turns laid-out elements into one carrier payload. This is where pixels become font glyphs:
 *
 * <ul>
 *   <li>X: the pen moves with space glyphs measured in quarter glyph units. The client multiplies every advance by
 *       the carrier scale, so on the 4x title carrier a 0.25 advance is one screen pixel: all carriers place to
 *       the pixel.</li>
 *   <li>Width: a glyph's width follows its height (the client keeps the texture aspect). Images one source pixel
 *       wide are repeated to fill a wider box (lines, fills); other widths that break the aspect ratio warn.</li>
 *   <li>Y: a glyph with ascent {@code a} has its top at {@code originY + scale * (ASCENT_BASE - a)}; the required
 *       ascent is solved from the element's top. Vertical resolution equals the carrier scale.</li>
 *   <li>Size: provider {@code height} = rendered height in glyph units; renderings taller than the atlas are tiled.</li>
 * </ul>
 *
 * The result lists every glyph, space, text font and tile the pack must contain for this payload.
 */
public final class GlyphLayout {

    /**
     * Distance from a glyph's top to the line position when its ascent equals this value: vanilla ascii glyphs use
     * ascent 7 and start at the line's y. VERIFY(26.3) V9 for ascents far from 7.
     */
    public static final int ASCENT_BASE = 7;

    /** Per-element runtime state the layout needs: animation frame and button state. */
    public interface RenderState {
        int frame(Placed placed);

        ButtonState.Kind buttonState(Placed placed);

        /** Rendered text for a text element (placeholders already expanded). */
        String text(Placed placed, TextStyle style);

        RenderState STATIC = new RenderState() {
            @Override
            public int frame(Placed placed) {
                return 0;
            }

            @Override
            public ButtonState.Kind buttonState(Placed placed) {
                return ButtonState.Kind.NORMAL;
            }

            @Override
            public String text(Placed placed, TextStyle style) {
                return style.text();
            }
        };
    }

    /** Everything the pack must contain to show a payload. */
    public record Requirements(Set<GlyphKey> glyphs, Set<Integer> spaces, Set<TextFontVariant> textFonts, Set<TileRef> tiles) {
        public static Requirements empty() {
            return new Requirements(new TreeSet<>(), new TreeSet<>(), new TreeSet<>(), new TreeSet<>());
        }

        public Requirements merge(Requirements o) {
            Requirements out = empty();
            out.glyphs.addAll(glyphs);
            out.glyphs.addAll(o.glyphs);
            out.spaces.addAll(spaces);
            out.spaces.addAll(o.spaces);
            out.textFonts.addAll(textFonts);
            out.textFonts.addAll(o.textFonts);
            out.tiles.addAll(tiles);
            out.tiles.addAll(o.tiles);
            return out;
        }
    }

    public record Result(GlyphText text, Requirements requirements, List<Diagnostic> diagnostics) {
        public boolean hasErrors() {
            return diagnostics.stream().anyMatch(Diagnostic::isError);
        }
    }

    private final GlyphAllocator allocator;
    private final Function<String, Optional<ImageInfo>> images;
    private final int maxGlyphHeight;

    public GlyphLayout(GlyphAllocator allocator, Function<String, Optional<ImageInfo>> images, int maxGlyphHeight) {
        this.allocator = allocator;
        this.images = images;
        this.maxGlyphHeight = maxGlyphHeight;
    }

    public Result render(List<Placed> placed, CarrierGeometry carrier, RenderState state, String source) {
        GlyphTextBuilder b = new GlyphTextBuilder(allocator);
        Requirements req = Requirements.empty();
        List<Diagnostic> diags = new ArrayList<>();
        for (Placed p : placed) {
            switch (p.element()) {
                case Element.Image img -> {
                    int frame = state.frame(p);
                    drawImage(b, req, diags, carrier, source, p, img.image(), frame, img.opacity(), img.tint());
                }
                case Element.Button btn -> {
                    ButtonState.Kind kind = state.buttonState(p);
                    ButtonState st = btn.state(kind);
                    Optional<String> image = st.image().isPresent() ? st.image() : btn.image();
                    Optional<Rgb> tint = st.tint().isPresent() ? st.tint() : btn.tint();
                    image.ifPresent(key -> drawImage(b, req, diags, carrier, source, p, key, 0, btn.opacity(), tint));
                    btn.label().ifPresent(label -> {
                        TextStyle styled = st.labelColor().map(c -> new TextStyle(label.text(), label.font(), c,
                                label.shadow(), label.shadowColor(), label.bold(), label.italic(), label.align(),
                                label.maxWidth())).orElse(label);
                        String rendered = state.text(p, styled);
                        drawLabelCentered(b, req, diags, carrier, source, p, styled, rendered);
                    });
                }
                case Element.Text t -> {
                    String rendered = state.text(p, t.style());
                    drawText(b, req, diags, carrier, source, p, t.style(), rendered, p.x());
                }
                case Element.Slot s -> { /* slots are drawn by the inventory in SLOT_GRID mode; nothing here */ }
                case Element.Group g -> { /* groups are flattened by the layout engine */ }
            }
        }
        GlyphText text = b.build();
        req.spaces.addAll(b.spacesUsed());
        return new Result(text, req, diags);
    }

    private void drawImage(GlyphTextBuilder b, Requirements req, List<Diagnostic> diags, CarrierGeometry carrier,
                           String source, Placed p, String imageKey, int frame, double opacity, Optional<Rgb> tint) {
        Optional<ImageInfo> infoOpt = images.apply(imageKey);
        if (infoOpt.isEmpty()) {
            diags.add(Diagnostic.error(source + "#" + p.element().id(), "image '" + imageKey + "' is not loaded"));
            return;
        }
        ImageInfo info = infoOpt.get();
        if (frame >= info.frames().count()) {
            frame = info.frames().count() - 1;
        }
        int scale = carrier.scale();
        int renderedH = Math.max(1, (int) Math.round(p.height() / (double) scale));
        int opacityPct = GlyphKey.opacityPercent(opacity);
        Rgb color = tint.orElse(Rgb.WHITE);
        int topRelative = p.y() - carrier.originY();
        if (topRelative % scale != 0) {
            diags.add(Diagnostic.warning(source + "#" + p.element().id(),
                    "vertical position " + p.y() + " is not a multiple of the carrier scale " + scale + "; rounded"));
        }
        int topUnits = Math.round(topRelative / (float) scale);
        List<Tiling.Tile> tiles = Tiling.plan(info.frameHeight(), renderedH, maxGlyphHeight);
        if (Tiling.totalRendered(tiles) < renderedH) {
            diags.add(Diagnostic.warning(source + "#" + p.element().id(), "image '" + imageKey + "' is only "
                    + info.frameHeight() + " px tall and cannot render taller than " + Tiling.totalRendered(tiles)
                    + " glyph px; clamped"));
        }
        int naturalW = Math.max(1, (int) Math.round(info.frameWidth() * renderedH / (double) info.frameHeight()));
        int boxW = Math.max(1, (int) Math.round(p.width() / (double) scale));
        int copies = 1;
        if (boxW != naturalW) {
            if (info.frameWidth() == 1) {
                copies = Math.max(1, (int) Math.ceil(boxW / (double) naturalW));
            } else {
                diags.add(Diagnostic.warning(source + "#" + p.element().id(), "glyphs keep their texture aspect; width "
                        + p.width() + " of '" + imageKey + "' is drawn as " + naturalW * scale + " px"));
            }
        }
        int yUnits = topUnits;
        for (Tiling.Tile tile : tiles) {
            int ascent = ASCENT_BASE - yUnits;
            if (ascent > tile.renderedH()) {
                diags.add(Diagnostic.error(source + "#" + p.element().id(),
                        "element top is " + (ascent - tile.renderedH()) + " glyph px above what the "
                                + carrier.carrier() + " carrier can reach; move it down or use the BOSSBAR carrier"));
                return;
            }
            String glyphImage;
            int visible;
            if (tiles.size() == 1) {
                glyphImage = imageKey;
                visible = info.visibleWidth(frame);
            } else {
                TileRef ref = new TileRef(imageKey, tile.srcY0(), tile.srcH());
                req.tiles.add(ref);
                glyphImage = ref.derivedKey();
                visible = info.visibleWidth(frame, tile.srcY0(), tile.srcH());
            }
            GlyphKey key = new GlyphKey(glyphImage, tile.renderedH(), ascent, frame, opacityPct);
            req.glyphs.add(key);
            int advanceUnits = advance(visible, tile.renderedH(), tile.srcH());
            int cp = allocator.glyph(key);
            int startQuarters = toQuarters(p.x() - carrier.originX(), scale);
            for (int i = 0; i < copies; i++) {
                b.moveTo(startQuarters + i * naturalW * SpaceDecomposer.QUARTERS_PER_PIXEL);
                b.glyph(cp, advanceUnits * SpaceDecomposer.QUARTERS_PER_PIXEL, color);
            }
            yUnits += tile.renderedH();
        }
    }

    /** Screen pixels relative to the carrier centre, as quarter glyph units for the carrier scale (1, 2 or 4). */
    static int toQuarters(int screenPx, int scale) {
        return screenPx * SpaceDecomposer.QUARTERS_PER_PIXEL / scale;
    }

    /** The client's bitmap glyph advance: {@code (int)(0.5 + visibleWidth * height / cellHeight) + 1}. */
    public static int advance(int visibleWidth, int height, int cellHeight) {
        return (int) (0.5 + visibleWidth * height / (double) cellHeight) + 1;
    }

    private void drawLabelCentered(GlyphTextBuilder b, Requirements req, List<Diagnostic> diags, CarrierGeometry carrier,
                                   String source, Placed p, TextStyle style, String rendered) {
        TextFontVariant font = textFont(carrier, p.y() + (p.height() - 8 * carrier.scale()) / 2, carrier.scale(), diags, source, p);
        if (font == null) {
            return;
        }
        String safe = sanitize(rendered, diags, source, p);
        int widthUnits = font.width(safe, style.bold());
        int left = p.x() + (p.width() - widthUnits * carrier.scale()) / 2;
        emitText(b, req, carrier, font, style, safe, widthUnits, left);
    }

    private void drawText(GlyphTextBuilder b, Requirements req, List<Diagnostic> diags, CarrierGeometry carrier,
                          String source, Placed p, TextStyle style, String rendered, int left) {
        TextFontVariant font = textFont(carrier, p.y(), carrier.scale(), diags, source, p);
        if (font == null) {
            return;
        }
        String safe = sanitize(rendered, diags, source, p);
        if (style.maxWidth().isPresent()) {
            int max = style.maxWidth().getAsInt();
            while (!safe.isEmpty() && font.width(safe, style.bold()) * carrier.scale() > max) {
                safe = safe.substring(0, safe.length() - 1);
            }
        }
        int widthUnits = font.width(safe, style.bold());
        emitText(b, req, carrier, font, style, safe, widthUnits, left);
    }

    private TextFontVariant textFont(CarrierGeometry carrier, int top, int scale, List<Diagnostic> diags, String source,
                                     Placed p) {
        int topUnits = Math.round((top - carrier.originY()) / (float) scale);
        int ascent = ASCENT_BASE - topUnits;
        if (ascent > TextFontVariant.BASE_HEIGHT) {
            diags.add(Diagnostic.error(source + "#" + p.element().id(),
                    "text is " + (ascent - TextFontVariant.BASE_HEIGHT) + " glyph px above what the " + carrier.carrier()
                            + " carrier can reach; move it down or use the BOSSBAR carrier"));
            return null;
        }
        return new TextFontVariant(ascent, TextFontVariant.BASE_HEIGHT);
    }

    private static String sanitize(String text, List<Diagnostic> diags, String source, Placed p) {
        String safe = AsciiGrid.get().sanitize(text);
        if (!safe.equals(text)) {
            diags.add(Diagnostic.warning(source + "#" + p.element().id(),
                    "text contains characters outside the ascii font; replaced with '?'"));
        }
        return safe;
    }

    private void emitText(GlyphTextBuilder b, Requirements req, CarrierGeometry carrier, TextFontVariant font,
                          TextStyle style, String text, int widthUnits, int left) {
        if (text.isEmpty()) {
            return;
        }
        req.textFonts.add(font);
        b.moveTo(toQuarters(left - carrier.originX(), carrier.scale()));
        Optional<Argb> shadow = style.effectiveShadowColor();
        b.text(Fonts.text(font), text, style.color(), shadow, style.bold(), style.italic(),
                widthUnits * SpaceDecomposer.QUARTERS_PER_PIXEL);
    }
}
