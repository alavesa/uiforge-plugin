package dev.uiforge.core.pack;

import dev.uiforge.core.glyph.GlyphAllocator;
import dev.uiforge.core.glyph.GlyphLayout;
import dev.uiforge.core.glyph.ImageInfo;
import dev.uiforge.core.model.PackSettings;
import java.util.Map;
import java.util.TreeMap;

/**
 * Everything the builder needs for one pack.
 *
 * @param namespace        resource namespace (Brand.NAMESPACE)
 * @param description      pack.mcmeta description
 * @param images           decoded images by key (all images referenced by {@code requirements})
 * @param requirements     union of the layout requirements of every payload the server may show
 * @param allocator        code point source (the lock); the builder only reads, the layout allocated already
 * @param settings         limits
 * @param hideBossBarFrame also ship transparent boss bar sprites (VERIFY V2)
 * @param extraEntries     files contributed by other plugins through the merge API (zip path -> bytes); they may not
 *                         touch our namespace and may not collide with each other
 */
public record PackSpec(String namespace, String description, Map<String, ImageInfo> images,
                       GlyphLayout.Requirements requirements, GlyphAllocator allocator, PackSettings settings,
                       boolean hideBossBarFrame, Map<String, byte[]> extraEntries) {
    public PackSpec {
        images = java.util.Collections.unmodifiableMap(new TreeMap<>(images));
        extraEntries = java.util.Collections.unmodifiableMap(new TreeMap<>(extraEntries));
    }

    public PackSpec(String namespace, String description, Map<String, ImageInfo> images,
                    GlyphLayout.Requirements requirements, GlyphAllocator allocator, PackSettings settings,
                    boolean hideBossBarFrame) {
        this(namespace, description, images, requirements, allocator, settings, hideBossBarFrame, Map.of());
    }
}
