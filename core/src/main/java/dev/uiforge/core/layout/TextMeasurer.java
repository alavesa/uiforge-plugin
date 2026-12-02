package dev.uiforge.core.layout;

/** Measures text in GUI pixels at scale 1. */
public interface TextMeasurer {
    /** Advance width of {@code text}, bold adds one pixel per glyph. */
    int width(String text, boolean bold);

    /** Height of one text line including the 1 px gap: 9 for the vanilla font. */
    int lineHeight();
}
