package dev.uiforge.core.pack;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Validates PNG bytes without decoding pixels: signature, IHDR, chunk structure, no interlacing, no APNG chunks.
 * The pack builder runs this before ImageIO so that hostile files are rejected with a precise message.
 */
public final class PngInspector {

    /** PNG header facts. */
    public record Info(int width, int height, int bitDepth, int colorType, boolean interlaced, List<String> chunks) { }

    public static final class InvalidPngException extends RuntimeException {
        public InvalidPngException(String message) {
            super(message);
        }
    }

    private static final byte[] SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    public static final int MAX_DIMENSION = 4096;
    public static final long MAX_BYTES = 8L * 1024 * 1024;

    private PngInspector() {
    }

    public static Info inspect(byte[] data) {
        if (data.length > MAX_BYTES) {
            throw new InvalidPngException("file is " + data.length + " bytes, limit is " + MAX_BYTES);
        }
        if (data.length < 8 + 25) {
            throw new InvalidPngException("too short to be a PNG");
        }
        for (int i = 0; i < 8; i++) {
            if (data[i] != SIGNATURE[i]) {
                throw new InvalidPngException("not a PNG (bad signature)");
            }
        }
        ByteBuffer buf = ByteBuffer.wrap(data);
        buf.position(8);
        List<String> chunks = new ArrayList<>();
        Info info = null;
        boolean sawEnd = false;
        while (buf.remaining() >= 12 && !sawEnd) {
            long length = Integer.toUnsignedLong(buf.getInt());
            byte[] typeBytes = new byte[4];
            buf.get(typeBytes);
            String type = new String(typeBytes, StandardCharsets.US_ASCII);
            if (length > buf.remaining() - 4L) {
                throw new InvalidPngException("truncated chunk " + type);
            }
            chunks.add(type);
            switch (type) {
                case "IHDR" -> {
                    if (length != 13) {
                        throw new InvalidPngException("IHDR must be 13 bytes");
                    }
                    int width = buf.getInt();
                    int height = buf.getInt();
                    int bitDepth = buf.get() & 0xFF;
                    int colorType = buf.get() & 0xFF;
                    buf.get(); // compression
                    buf.get(); // filter
                    int interlace = buf.get() & 0xFF;
                    if (width < 1 || height < 1 || width > MAX_DIMENSION || height > MAX_DIMENSION) {
                        throw new InvalidPngException("dimensions " + width + "x" + height + " outside 1.." + MAX_DIMENSION);
                    }
                    if (bitDepth != 8 && bitDepth != 1 && bitDepth != 2 && bitDepth != 4) {
                        throw new InvalidPngException("bit depth " + bitDepth + " not supported; export 8-bit PNG");
                    }
                    info = new Info(width, height, bitDepth, colorType, interlace != 0, chunks);
                }
                case "acTL", "fcTL", "fdAT" -> throw new InvalidPngException("animated PNG (APNG) chunks are not allowed; use a frame strip");
                case "IEND" -> sawEnd = true;
                default -> buf.position(buf.position() + (int) length);
            }
            if (!type.equals("IHDR") && !type.equals("IEND")) {
                // position already advanced for default; IHDR consumed its 13 bytes
            }
            buf.getInt(); // CRC (not verified: ImageIO does, and a wrong CRC fails decoding there)
        }
        if (info == null) {
            throw new InvalidPngException("missing IHDR");
        }
        if (!chunks.get(0).equals("IHDR")) {
            throw new InvalidPngException("IHDR must be the first chunk");
        }
        if (!sawEnd) {
            throw new InvalidPngException("missing IEND");
        }
        if (info.interlaced()) {
            throw new InvalidPngException("interlaced PNGs are not supported; export without Adam7 interlacing");
        }
        return new Info(info.width(), info.height(), info.bitDepth(), info.colorType(), false, List.copyOf(chunks));
    }
}
