package dev.uiforge.core.glyph;

import dev.uiforge.core.model.Argb;
import dev.uiforge.core.model.Rgb;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;

/**
 * Builds a {@link GlyphText} while tracking the pen in quarter pixels relative to the carrier's text centre.
 * Every glyph is emitted as "move to x, glyph, move back by its advance", so the pen never drifts and the
 * finished string has zero total advance, which makes the client's centring put its start exactly at the centre.
 */
public final class GlyphTextBuilder {

    private final GlyphAllocator allocator;
    private final List<Span> spans = new ArrayList<>();
    private final TreeSet<Integer> spacesUsed = new TreeSet<>();
    private final StringBuilder pendingSpaces = new StringBuilder();
    private int pen;

    public GlyphTextBuilder(GlyphAllocator allocator) {
        this.allocator = allocator;
    }

    /** Current pen position in quarter pixels from the centre. */
    public int pen() {
        return pen;
    }

    /** Moves the pen to {@code quarters} from the centre, emitting the minimal space glyphs. */
    public GlyphTextBuilder moveTo(int quarters) {
        int delta = quarters - pen;
        for (int step : SpaceDecomposer.decompose(delta)) {
            spacesUsed.add(step);
            pendingSpaces.appendCodePoint(allocator.space(step));
        }
        pen = quarters;
        return this;
    }

    /** Emits a bitmap glyph whose client advance is {@code advanceQuarters}, tinted {@code tint}; pen stays put. */
    public GlyphTextBuilder glyph(int codePoint, int advanceQuarters, Rgb tint) {
        flushSpaces();
        append(Span.glyph(Fonts.UI, Codepoints.toString(codePoint), tint));
        pen += advanceQuarters;
        return this;
    }

    /** Emits a text run in a positioned-text font; pen advances by {@code advanceQuarters}. */
    public GlyphTextBuilder text(String font, String text, Rgb color, Optional<Argb> shadow, boolean bold, boolean italic,
                                 int advanceQuarters) {
        flushSpaces();
        append(new Span(font, text, color, shadow, bold, italic));
        pen += advanceQuarters;
        return this;
    }

    private void flushSpaces() {
        if (!pendingSpaces.isEmpty()) {
            append(Span.glyph(Fonts.SPACE, pendingSpaces.toString()));
            pendingSpaces.setLength(0);
        }
    }

    private void append(Span span) {
        if (!spans.isEmpty()) {
            Span last = spans.get(spans.size() - 1);
            if (last.sameStyle(span)) {
                spans.set(spans.size() - 1, last.withText(last.text() + span.text()));
                return;
            }
        }
        spans.add(span);
    }

    /** Returns the pen to the centre and produces the text. */
    public GlyphText build() {
        moveTo(0);
        flushSpaces();
        return new GlyphText(spans);
    }

    /** Space advances (quarters) used so far; the pack must contain them. */
    public TreeSet<Integer> spacesUsed() {
        return new TreeSet<>(spacesUsed);
    }
}
