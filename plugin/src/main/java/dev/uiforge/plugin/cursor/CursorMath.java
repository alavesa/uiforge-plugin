package dev.uiforge.plugin.cursor;

/** Angle and mapping helpers shared by the engine, the lab and the tests. */
public final class CursorMath {

    private CursorMath() {
    }

    /** Wraps an angle difference into [-180, 180). */
    public static double wrapDegrees(double degrees) {
        double d = degrees % 360.0;
        if (d >= 180.0) {
            d -= 360.0;
        } else if (d < -180.0) {
            d += 360.0;
        }
        return d;
    }

    /** Pixels for a rotation delta at the given sensitivity (px per degree) and precision factor. */
    public static double pixels(double degrees, double sensitivity, boolean precision, double precisionMultiplier) {
        return degrees * sensitivity * (precision ? precisionMultiplier : 1.0);
    }

    /** Clamps a coordinate into [-margin, size + margin). */
    public static double clamp(double value, int size, int margin) {
        double lo = -margin;
        double hi = size + margin - 1;
        return value < lo ? lo : Math.min(value, hi);
    }

    /** Slot change direction with hotbar wrap-around: 8 -> 0 is +1, 0 -> 8 is -1. */
    public static int scrollDirection(int previousSlot, int newSlot) {
        int forward = (newSlot - previousSlot + 9) % 9;
        if (forward == 0) {
            return 0;
        }
        return forward <= 4 ? forward : forward - 9;
    }

    /**
     * World-space offset of a screen pixel for the DISPLAY renderer: at distance {@code d} in front of a camera with
     * vertical FOV {@code vfovDegrees} and a viewport {@code vpW x vpH}, one GUI pixel spans
     * {@code 2 d tan(vfov/2) / vpH} world units.
     */
    public static double worldUnitsPerPixel(double d, double vfovDegrees, int vpH) {
        return 2.0 * d * Math.tan(Math.toRadians(vfovDegrees) / 2.0) / vpH;
    }

    /** Degrees of yaw that correspond to one viewport pixel (used by calibration diagnostics). */
    public static double degreesPerPixel(double sensitivity) {
        return 1.0 / sensitivity;
    }
}
