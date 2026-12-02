package dev.uiforge.plugin.render;

import dev.uiforge.core.glyph.GlyphText;
import dev.uiforge.core.glyph.Span;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

/** Converts core {@link GlyphText} to Adventure components. The only place Adventure meets the glyph model. */
public final class AdventureSpans {

    private AdventureSpans() {
    }

    @SuppressWarnings("PatternValidation")
    public static Component toComponent(GlyphText text) {
        TextComponent.Builder root = Component.text();
        for (Span span : text.spans()) {
            TextComponent.Builder b = Component.text()
                    .content(span.text())
                    .font(Key.key(span.font()))
                    .color(TextColor.color(span.color().rgb()))
                    .decoration(TextDecoration.BOLD, span.bold())
                    .decoration(TextDecoration.ITALIC, span.italic());
            span.shadow().ifPresent(s -> b.shadowColor(ShadowColor.shadowColor(s.argb())));
            root.append(b.build());
        }
        return root.build();
    }
}
