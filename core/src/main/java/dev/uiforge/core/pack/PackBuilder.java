package dev.uiforge.core.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.uiforge.core.Diagnostic;
import dev.uiforge.core.glyph.AsciiGrid;
import dev.uiforge.core.glyph.Codepoints;
import dev.uiforge.core.glyph.GlyphKey;
import dev.uiforge.core.glyph.ImageInfo;
import dev.uiforge.core.glyph.SpaceDecomposer;
import dev.uiforge.core.glyph.TextFontVariant;
import dev.uiforge.core.glyph.TileRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Generates the resource pack (docs/adr/0007-glyph-rendering.md):
 * <pre>
 * pack.mcmeta
 * assets/&lt;ns&gt;/font/ui.json                  bitmap providers, one per (texture, height, ascent)
 * assets/&lt;ns&gt;/font/space.json               space provider with every advance in use
 * assets/&lt;ns&gt;/font/text/a&lt;asc&gt;_h&lt;h&gt;.json     vanilla ascii glyphs at other ascents/heights
 * assets/&lt;ns&gt;/textures/font/&lt;image&gt;[_o&lt;pct&gt;].png
 * assets/&lt;ns&gt;/textures/font/&lt;image&gt;__t&lt;y&gt;_&lt;h&gt;[_o&lt;pct&gt;].png   tiles of tall renderings
 * assets/&lt;ns&gt;/items/cursor_hand.json         empty item model for the hidden held item
 * assets/minecraft/textures/gui/sprites/boss_bar/*.png   (optional) transparent bar frames
 * </pre>
 * Output is deterministic; limits from {@code PackSettings} are enforced with named diagnostics.
 */
public final class PackBuilder {

    public static final int PACK_FORMAT = 97;
    public static final int PACK_FORMAT_MINOR = 1;
    public static final String CURSOR_HAND_ITEM = "cursor_hand";

    private static final String[] BOSS_BAR_SPRITES = {
            "blue_background", "blue_progress", "green_background", "green_progress", "pink_background", "pink_progress",
            "purple_background", "purple_progress", "red_background", "red_progress", "white_background", "white_progress",
            "yellow_background", "yellow_progress", "notched_6_background", "notched_6_progress", "notched_10_background",
            "notched_10_progress", "notched_12_background", "notched_12_progress", "notched_20_background", "notched_20_progress"};

    private PackBuilder() {
    }

    public static BuiltPack build(PackSpec spec) {
        List<Diagnostic> diags = new ArrayList<>();
        String ns = spec.namespace();
        DeterministicZip zip = new DeterministicZip();

        // Derived images: tiles and opacity variants.
        Map<String, ImageInfo> textures = new TreeMap<>(spec.images());
        for (TileRef tile : spec.requirements().tiles()) {
            ImageInfo source = spec.images().get(tile.image());
            if (source == null) {
                diags.add(Diagnostic.error("images.yml", "tile of unknown image '" + tile.image() + "'"));
                continue;
            }
            if (tile.srcY0() + tile.srcH() > source.frameHeight()) {
                diags.add(Diagnostic.error("images.yml", "tile " + tile.derivedKey() + " exceeds the frame height"));
                continue;
            }
            textures.put(tile.derivedKey(), ImageCodec.tile(source, tile.derivedKey(), tile.srcY0(), tile.srcH()));
        }
        Map<String, ImageInfo> variants = new TreeMap<>();
        for (GlyphKey key : spec.requirements().glyphs()) {
            if (!textures.containsKey(key.image())) {
                diags.add(Diagnostic.error("images.yml", "glyph " + key + " refers to an image that is not loaded"));
                continue;
            }
            if (key.opacityPct() != 100 && !variants.containsKey(key.textureName())) {
                ImageInfo base = textures.get(key.image());
                variants.put(key.textureName(), new ImageInfo(key.textureName(), base.width(), base.height(), base.frames(),
                        ImageCodec.withOpacity(base.pixels(), key.opacityPct())));
            }
        }
        textures.putAll(variants);

        // Providers: group glyphs by (texture, height, ascent); each provider is one chars grid over the whole strip.
        Map<GlyphKey.Provider, Map<Integer, Integer>> providers = new TreeMap<>();
        Map<GlyphKey, Integer> allocated = spec.allocator().glyphs();
        for (GlyphKey key : spec.requirements().glyphs()) {
            ImageInfo info = textures.get(key.image());
            if (info == null) {
                continue;
            }
            if (key.frame() >= info.frames().count()) {
                diags.add(Diagnostic.error("images.yml", "glyph " + key + " names frame " + key.frame() + " but the image has "
                        + info.frames().count()));
                continue;
            }
            if (key.ascent() > key.height()) {
                diags.add(Diagnostic.error("layout", "glyph " + key + " has ascent above its height; the client would reject the font"));
                continue;
            }
            if (key.height() > spec.settings().maxGlyphHeight()) {
                diags.add(Diagnostic.error("layout", "glyph " + key + " is taller than max-glyph-height "
                        + spec.settings().maxGlyphHeight()));
                continue;
            }
            Integer cp = allocated.get(key);
            if (cp == null) {
                diags.add(Diagnostic.error("glyphs.lock.yml", "glyph " + key + " has no code point allocated"));
                continue;
            }
            providers.computeIfAbsent(key.provider(), k -> new TreeMap<>()).put(key.frame(), cp);
        }
        if (providers.size() > spec.settings().maxProviders()) {
            diags.add(Diagnostic.error("config.yml", providers.size() + " font providers exceed pack.max-providers "
                    + spec.settings().maxProviders() + "; reduce distinct scales/positions or raise the limit"));
        }
        if (diags.stream().anyMatch(Diagnostic::isError)) {
            throw new PackBuildException(diags);
        }

        // Textures actually referenced by a provider.
        java.util.Set<String> usedTextures = new java.util.TreeSet<>();
        for (GlyphKey.Provider p : providers.keySet()) {
            usedTextures.add(p.texture());
        }
        for (String tex : usedTextures) {
            ImageInfo info = textures.get(tex);
            zip.add("assets/" + ns + "/textures/font/" + tex + ".png", ImageCodec.encode(info.width(), info.height(), info.pixels()));
        }

        // ui.json
        JsonObject ui = new JsonObject();
        JsonArray uiProviders = new JsonArray();
        for (Map.Entry<GlyphKey.Provider, Map<Integer, Integer>> e : providers.entrySet()) {
            GlyphKey.Provider p = e.getKey();
            ImageInfo info = textures.get(p.texture());
            JsonObject provider = new JsonObject();
            provider.addProperty("type", "bitmap");
            provider.addProperty("file", ns + ":font/" + p.texture() + ".png");
            provider.addProperty("height", p.height());
            provider.addProperty("ascent", p.ascent());
            provider.add("chars", charsGrid(info, e.getValue()));
            uiProviders.add(provider);
        }
        ui.add("providers", uiProviders);
        zip.add("assets/" + ns + "/font/ui.json", asciiJson(ui));

        // space.json
        JsonObject space = new JsonObject();
        JsonArray spaceProviders = new JsonArray();
        JsonObject spaceProvider = new JsonObject();
        spaceProvider.addProperty("type", "space");
        JsonObject advances = new JsonObject();
        Map<Integer, Integer> spaces = spec.allocator().spaces();
        for (int quarters : spec.requirements().spaces()) {
            Integer cp = spaces.get(quarters);
            if (cp == null) {
                diags.add(Diagnostic.error("glyphs.lock.yml", "space advance " + SpaceDecomposer.key(quarters) + " has no code point"));
                continue;
            }
            advances.addProperty(Codepoints.toString(cp), SpaceDecomposer.advancePixels(quarters));
        }
        spaceProvider.add("advances", advances);
        spaceProviders.add(spaceProvider);
        space.add("providers", spaceProviders);
        zip.add("assets/" + ns + "/font/space.json", asciiJson(space));

        // Positioned text fonts.
        for (TextFontVariant v : spec.requirements().textFonts()) {
            JsonObject font = new JsonObject();
            JsonArray ps = new JsonArray();
            JsonObject p = new JsonObject();
            p.addProperty("type", "bitmap");
            p.addProperty("file", AsciiGrid.TEXTURE);
            p.addProperty("height", v.height());
            p.addProperty("ascent", v.ascent());
            JsonArray chars = new JsonArray();
            for (String row : AsciiGrid.get().rows()) {
                chars.add(row);
            }
            p.add("chars", chars);
            ps.add(p);
            font.add("providers", ps);
            zip.add("assets/" + ns + "/font/" + v.fontPath() + ".json", asciiJson(font));
        }

        // Hidden cursor item.
        JsonObject item = new JsonObject();
        JsonObject model = new JsonObject();
        model.addProperty("type", "minecraft:empty");
        item.add("model", model);
        zip.add("assets/" + ns + "/items/" + CURSOR_HAND_ITEM + ".json", asciiJson(item));

        if (spec.hideBossBarFrame()) {
            byte[] transparent = ImageCodec.transparentPixel();
            for (String sprite : BOSS_BAR_SPRITES) {
                zip.add("assets/minecraft/textures/gui/sprites/boss_bar/" + sprite + ".png", transparent);
            }
        }

        // Contributions from other plugins (merge API). Our namespace and pack.mcmeta are off limits.
        for (Map.Entry<String, byte[]> e : spec.extraEntries().entrySet()) {
            String path = e.getKey();
            if (path.startsWith("assets/" + ns + "/") || path.equals("pack.mcmeta") || zip.entries().containsKey(path)) {
                diags.add(Diagnostic.error("pack-merge", "contributed entry '" + path + "' collides with the "
                        + ns + " pack and was rejected"));
                continue;
            }
            zip.add(path, e.getValue());
        }

        // pack.mcmeta
        JsonObject mcmeta = new JsonObject();
        JsonObject pack = new JsonObject();
        pack.addProperty("description", spec.description());
        pack.addProperty("pack_format", PACK_FORMAT);
        JsonArray min = new JsonArray();
        min.add(PACK_FORMAT);
        min.add(PACK_FORMAT_MINOR);
        pack.add("min_format", min);
        pack.add("max_format", min.deepCopy());
        mcmeta.add("pack", pack);
        zip.add("pack.mcmeta", asciiJson(mcmeta));

        if (diags.stream().anyMatch(Diagnostic::isError)) {
            throw new PackBuildException(diags);
        }
        byte[] bytes = zip.toBytes();
        long limit = spec.settings().maxSizeMb() * 1024L * 1024L;
        if (bytes.length > limit) {
            diags.add(Diagnostic.error("config.yml", "pack is " + bytes.length + " bytes, above pack.max-size-mb "
                    + spec.settings().maxSizeMb()));
            throw new PackBuildException(diags);
        }
        if (providers.size() > spec.settings().maxProviders() * 0.8) {
            diags.add(Diagnostic.warning("config.yml", providers.size() + " providers: approaching pack.max-providers"));
        }
        Map<String, Integer> sizes = new TreeMap<>();
        zip.entries().forEach((k, v) -> sizes.put(k, v.length));
        BuiltPack.Stats stats = new BuiltPack.Stats(providers.size(), usedTextures.size(),
                spec.requirements().glyphs().size(), spec.requirements().spaces().size(),
                spec.requirements().textFonts().size(), bytes.length);
        return new BuiltPack(bytes, DeterministicZip.sha1Hex(bytes), stats, diags, sizes);
    }

    /** chars grid of a provider: rows x columns matching the frame layout; unused cells are U+0000 (skipped). */
    private static JsonArray charsGrid(ImageInfo info, Map<Integer, Integer> frameToCodepoint) {
        JsonArray rows = new JsonArray();
        int count = info.frames().count();
        boolean vertical = info.frames().direction() == dev.uiforge.core.model.Frames.Direction.VERTICAL;
        if (vertical) {
            for (int f = 0; f < count; f++) {
                Integer cp = frameToCodepoint.get(f);
                rows.add(cp == null ? "\u0000" : Codepoints.toString(cp));
            }
        } else {
            StringBuilder row = new StringBuilder();
            for (int f = 0; f < count; f++) {
                Integer cp = frameToCodepoint.get(f);
                row.append(cp == null ? "\u0000" : Codepoints.toString(cp));
            }
            rows.add(row.toString());
        }
        return rows;
    }

    /** Gson output with every non-ASCII character escaped: font files stay readable and byte-stable. */
    static String asciiJson(JsonObject o) {
        String json = new com.google.gson.GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create().toJson(o);
        StringBuilder sb = new StringBuilder(json.length());
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if ((c < 0x20 && c != '\n' && c != '\r' && c != '\t') || c > 0x7E) {
                sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.append('\n').toString();
    }
}
