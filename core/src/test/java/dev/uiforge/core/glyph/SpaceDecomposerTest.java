package dev.uiforge.core.glyph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SpaceDecomposerTest {

    @Test
    void exhaustiveRangeSumsAndIsMinimal() {
        // Every quarter-pixel offset from -8191 to 8191 (about +-2048 px) decomposes into power-of-two advances
        // whose sum is the offset, using exactly popcount(|offset|) glyphs (the minimum for a power-of-two set).
        for (int q = -SpaceDecomposer.MAX_SINGLE; q <= SpaceDecomposer.MAX_SINGLE; q++) {
            int[] parts = SpaceDecomposer.decompose(q);
            long sum = 0;
            for (int p : parts) {
                assertTrue(Integer.bitCount(Math.abs(p)) == 1, "advance must be a power of two: " + p);
                assertTrue(Math.abs(p) <= (1 << SpaceDecomposer.MAX_EXPONENT));
                assertTrue(Integer.signum(p) == Integer.signum(q), "all parts share the sign of the offset");
                sum += p;
            }
            assertEquals(q, sum, "offset " + q);
            assertEquals(Integer.bitCount(Math.abs(q)), parts.length, "minimal count for " + q);
        }
    }

    @Test
    void largeOffsetsRepeatTheBiggestAdvance() {
        int q = SpaceDecomposer.px(5000); // 20000 quarters > MAX_SINGLE
        int[] parts = SpaceDecomposer.decompose(q);
        long sum = 0;
        for (int p : parts) {
            sum += p;
        }
        assertEquals(q, sum);
        assertTrue(parts.length <= 2 + SpaceDecomposer.MAX_EXPONENT + 1 + 2);
    }

    @Test
    void zeroIsEmpty() {
        assertEquals(0, SpaceDecomposer.decompose(0).length);
    }

    @Test
    void lockKeysRoundTrip() {
        for (int q = -4100; q <= 4100; q++) {
            if (q == 0) {
                continue;
            }
            String key = SpaceDecomposer.key(q);
            assertTrue(key.matches("^-?[0-9]+(\\.(25|5|75))?$"), key);
            assertEquals(q, SpaceDecomposer.parseKey(key), key);
        }
        assertEquals("1", SpaceDecomposer.key(4));
        assertEquals("-0.25", SpaceDecomposer.key(-1));
        assertEquals("0.75", SpaceDecomposer.key(3));
        assertEquals("-1.5", SpaceDecomposer.key(-6));
        assertEquals("1024", SpaceDecomposer.key(4096));
        assertEquals(0.25, SpaceDecomposer.advancePixels(1));
    }
}
