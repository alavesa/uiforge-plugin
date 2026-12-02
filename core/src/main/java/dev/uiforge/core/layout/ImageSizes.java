package dev.uiforge.core.layout;

import java.util.Optional;

/** Supplies the natural size of one frame of an image (the PNG size divided by its frame count). */
public interface ImageSizes {
    Optional<Size> frameSize(String imageKey);

    /** Image sizes for an empty project: nothing is known, every image lays out as 0x0 and is flagged. */
    ImageSizes NONE = key -> Optional.empty();
}
