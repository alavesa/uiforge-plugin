package dev.uiforge.core.pack;

import dev.uiforge.core.glyph.ImageInfo;
import dev.uiforge.core.model.Frames;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;

/**
 * PNG decoding and encoding through {@code javax.imageio} (part of the JDK, works headless). Validation happens in
 * {@link PngInspector} first. Encoded output is deterministic for the same pixels on the same JDK.
 */
public final class ImageCodec {

    private ImageCodec() {
    }

    public static ImageInfo decode(String key, byte[] png, Frames frames) {
        PngInspector.Info header = PngInspector.inspect(png);
        BufferedImage image;
        try {
            image = ImageIO.read(new ByteArrayInputStream(png));
        } catch (IOException e) {
            throw new PngInspector.InvalidPngException("PNG could not be decoded: " + e.getMessage());
        }
        if (image == null) {
            throw new PngInspector.InvalidPngException("PNG could not be decoded (no reader)");
        }
        if (image.getWidth() != header.width() || image.getHeight() != header.height()) {
            throw new PngInspector.InvalidPngException("header and image size disagree");
        }
        int[] argb = image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
        return new ImageInfo(key, image.getWidth(), image.getHeight(), frames, argb);
    }

    public static byte[] encode(int width, int height, int[] argb) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, width, height, argb, 0, width);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(image, "png", out)) {
                throw new IllegalStateException("no PNG writer available");
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }

    /** Multiplies every pixel's alpha by {@code opacityPct / 100}. */
    public static int[] withOpacity(int[] argb, int opacityPct) {
        int[] out = new int[argb.length];
        for (int i = 0; i < argb.length; i++) {
            int a = (argb[i] >>> 24) & 0xFF;
            int na = (int) Math.round(a * opacityPct / 100.0);
            out[i] = (na << 24) | (argb[i] & 0xFFFFFF);
        }
        return out;
    }

    /**
     * Cuts rows {@code [srcY0, srcY0 + srcH)} out of every frame and restacks them vertically. The result is a
     * vertical strip with the same frame count.
     */
    public static ImageInfo tile(ImageInfo source, String derivedKey, int srcY0, int srcH) {
        int fw = source.frameWidth();
        int frames = source.frames().count();
        int[] out = new int[fw * srcH * frames];
        for (int f = 0; f < frames; f++) {
            int fx = source.frameX(f);
            int fy = source.frameY(f) + srcY0;
            for (int y = 0; y < srcH; y++) {
                for (int x = 0; x < fw; x++) {
                    out[(f * srcH + y) * fw + x] = source.argb(fx + x, fy + y);
                }
            }
        }
        return new ImageInfo(derivedKey, fw, srcH * frames, new Frames(frames, Frames.Direction.VERTICAL), out);
    }

    /** A 1x1 fully transparent PNG. */
    public static byte[] transparentPixel() {
        return encode(1, 1, new int[] {0});
    }
}
