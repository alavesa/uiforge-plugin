package dev.uiforge.core.pack;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.uiforge.core.glyph.ImageInfo;
import dev.uiforge.core.model.Frames;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class PngAndCodecTest {

    private static final Path IMAGES = Path.of(System.getProperty("uiforge.examples"), "images");

    @Test
    void inspectsTheExampleImages() throws IOException {
        PngInspector.Info spinner = PngInspector.inspect(Files.readAllBytes(IMAGES.resolve("spinner.png")));
        assertEquals(16, spinner.width());
        assertEquals(128, spinner.height());
        assertEquals(8, spinner.bitDepth());
        assertEquals(6, spinner.colorType(), "RGBA");
        assertTrue(spinner.chunks().contains("IDAT"));
    }

    @Test
    void rejectsBadFiles() throws IOException {
        byte[] good = Files.readAllBytes(IMAGES.resolve("dot.png"));
        assertThrows(PngInspector.InvalidPngException.class, () -> PngInspector.inspect("not a png at all, really".getBytes()));
        byte[] badSig = good.clone();
        badSig[1] = 'X';
        assertThrows(PngInspector.InvalidPngException.class, () -> PngInspector.inspect(badSig));
        byte[] truncated = java.util.Arrays.copyOf(good, good.length - 12);
        assertThrows(PngInspector.InvalidPngException.class, () -> PngInspector.inspect(truncated));
        byte[] huge = good.clone();
        huge[16] = 0x10; // width high byte -> 0x10000000
        assertThrows(PngInspector.InvalidPngException.class, () -> PngInspector.inspect(huge));
        // APNG marker: splice an acTL chunk after IHDR
        byte[] apng = new byte[good.length + 20];
        System.arraycopy(good, 0, apng, 0, 33);
        apng[33 + 3] = 8;
        apng[37] = 'a'; apng[38] = 'c'; apng[39] = 'T'; apng[40] = 'L';
        System.arraycopy(good, 33, apng, 53, good.length - 33);
        assertThrows(PngInspector.InvalidPngException.class, () -> PngInspector.inspect(apng));
    }

    @Test
    void decodesEveryImageIoColourTypeAndRoundTrips() throws IOException {
        int[] types = {BufferedImage.TYPE_INT_ARGB, BufferedImage.TYPE_INT_RGB, BufferedImage.TYPE_BYTE_GRAY,
                BufferedImage.TYPE_4BYTE_ABGR, BufferedImage.TYPE_BYTE_INDEXED};
        for (int type : types) {
            BufferedImage img = new BufferedImage(5, 3, type);
            for (int y = 0; y < 3; y++) {
                for (int x = 0; x < 5; x++) {
                    img.setRGB(x, y, (x < 3 ? 0xFF000000 : 0) | (x * 40 << 16) | (y * 60 << 8) | 0x20);
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "png", out);
            ImageInfo info = ImageCodec.decode("t", out.toByteArray(), Frames.SINGLE);
            assertEquals(5, info.width());
            assertEquals(3, info.height());
            boolean hasAlpha = img.getColorModel().hasAlpha();
            assertEquals(hasAlpha ? 3 : 5, info.visibleWidth(0), "type " + type);
            byte[] reencoded = ImageCodec.encode(info.width(), info.height(), info.pixels());
            ImageInfo again = ImageCodec.decode("t2", reencoded, Frames.SINGLE);
            assertArrayEquals(info.pixels(), again.pixels());
        }
    }

    @Test
    void visibleWidthPerFrameAndTile() {
        int[] px = new int[4 * 4];
        px[0 * 4 + 1] = 0x01000000; // frame 0 row 0: alpha 1 at x=1
        px[3 * 4 + 3] = 0xFF000000; // frame 1 row 1: x=3
        ImageInfo info = new ImageInfo("s", 4, 4, new Frames(2, Frames.Direction.VERTICAL), px);
        assertEquals(2, info.frameHeight());
        assertEquals(2, info.visibleWidth(0), "alpha 1 counts");
        assertEquals(4, info.visibleWidth(1));
        assertEquals(0, info.visibleWidth(1, 0, 1), "first row of frame 1 is empty");
        ImageInfo tile = ImageCodec.tile(info, "s__t1_1", 1, 1);
        assertEquals(2, tile.height());
        assertEquals(0xFF000000, tile.argb(3, 1));
        int[] half = ImageCodec.withOpacity(new int[] {0xFF112233, 0x80000000}, 50);
        assertEquals(0x80112233, half[0]);
        assertEquals(0x40000000, half[1]);
    }

    @Test
    void zipIsDeterministicAndSorted() {
        DeterministicZip a = new DeterministicZip().add("b.txt", "B").add("a/x.json", "{}");
        DeterministicZip b = new DeterministicZip().add("a/x.json", "{}").add("b.txt", "B");
        assertArrayEquals(a.toBytes(), b.toBytes());
        assertEquals(DeterministicZip.sha1Hex(a.toBytes()), DeterministicZip.sha1Hex(b.toBytes()));
        assertEquals(40, DeterministicZip.sha1Hex(new byte[0]).length());
        assertEquals("da39a3ee5e6b4b0d3255bfef95601890afd80709", DeterministicZip.sha1Hex(new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> new DeterministicZip().add("../evil", "x"));
        assertEquals(java.util.List.of("a/x.json", "b.txt"), new java.util.ArrayList<>(a.entries().keySet()));
    }
}
