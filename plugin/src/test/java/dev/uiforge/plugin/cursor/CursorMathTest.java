package dev.uiforge.plugin.cursor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class CursorMathTest {

    @Test
    void wrapDegreesHandlesYawWraparound() {
        assertEquals(10, CursorMath.wrapDegrees(370), 1e-9);
        assertEquals(-10, CursorMath.wrapDegrees(350), 1e-9);
        assertEquals(-179, CursorMath.wrapDegrees(181), 1e-9);
        assertEquals(-180, CursorMath.wrapDegrees(180), 1e-9);
        assertEquals(2, CursorMath.wrapDegrees(-179 - 179), 1e-9, "crossing from -179 to 179 is a 2 degree move");
        assertEquals(0, CursorMath.wrapDegrees(720), 1e-9);
    }

    @Test
    void pixelsScaleWithSensitivityAndPrecision() {
        assertEquals(40, CursorMath.pixels(10, 4, false, 0.25), 1e-9);
        assertEquals(10, CursorMath.pixels(10, 4, true, 0.25), 1e-9);
        assertEquals(-8, CursorMath.pixels(-2, 4, false, 0.25), 1e-9);
    }

    @Test
    void clampWithMargin() {
        assertEquals(-64, CursorMath.clamp(-500, 320, 64));
        assertEquals(383, CursorMath.clamp(999, 320, 64));
        assertEquals(100, CursorMath.clamp(100, 320, 64));
        assertEquals(0, CursorMath.clamp(-1, 320, 0));
    }

    @Test
    void scrollDirectionWrapsAroundTheHotbar() {
        assertEquals(1, CursorMath.scrollDirection(4, 5));
        assertEquals(-1, CursorMath.scrollDirection(4, 3));
        assertEquals(1, CursorMath.scrollDirection(8, 0), "8 -> 0 is one notch forward");
        assertEquals(-1, CursorMath.scrollDirection(0, 8), "0 -> 8 is one notch back");
        assertEquals(0, CursorMath.scrollDirection(4, 4));
        assertEquals(3, CursorMath.scrollDirection(4, 7));
        assertEquals(-4, CursorMath.scrollDirection(4, 0));
    }

    @Test
    void worldUnitsPerPixelAtDefaultFov() {
        // 70 degree vertical FOV, 240 px tall viewport, 1 block away: the screen is 2*tan(35deg) = 1.4 blocks tall.
        assertEquals(1.4004, CursorMath.worldUnitsPerPixel(1.0, 70, 240) * 240, 1e-3);
    }
}
