package nl.dxjungle.jl1;

/**
 * Waterfall colours: the Ferrite / Monkey Talkie CW-decoder heat palette,
 * so the phone scope and the handheld tell the same story. Weak noise
 * stays deep blue; strong JL1 tones light up green, then amber.
 *
 * Pure Java (no Android types) so the JVM tests can pin the stops,
 * interpolation and clamping.
 */
public final class WaterfallPalette {
    private WaterfallPalette() { }

    // Heat stops from the CW decoder, low to high.
    static final int[] STOP_COLORS = {
            0xFF0F2A45, // deep blue: noise floor
            0xFF1A5580, // blue
            0xFF2A9DA8, // teal
            0xFF5CD09A, // green: a solid tone
            0xFFE8BC60, // amber: very strong (Monkey Talkie amber)
    };
    // Where each stop sits on the normalised 0..1 level scale. The low
    // stops are spread out so background noise stays dark blue instead
    // of washing the whole waterfall teal.
    static final float[] STOP_POSITIONS = {0f, 0.35f, 0.55f, 0.75f, 1f};

    /** ARGB colour for a normalised level; clamped to 0..1. */
    public static int colorForFraction(float fraction) {
        float f = Math.max(0f, Math.min(1f, fraction));
        for (int i = 1; i < STOP_POSITIONS.length; i++) {
            if (f <= STOP_POSITIONS[i]) {
                float span = STOP_POSITIONS[i] - STOP_POSITIONS[i - 1];
                float t = span <= 0f ? 0f : (f - STOP_POSITIONS[i - 1]) / span;
                return lerpColor(STOP_COLORS[i - 1], STOP_COLORS[i], t);
            }
        }
        return STOP_COLORS[STOP_COLORS.length - 1];
    }

    /** ARGB colour for a spectrum bin level in dB on the scope scale. */
    public static int colorForDb(float db, float dbFloor, float dbCeil) {
        if (dbCeil <= dbFloor) return STOP_COLORS[0];
        return colorForFraction((db - dbFloor) / (dbCeil - dbFloor));
    }

    static int lerpColor(int from, int to, float t) {
        float k = Math.max(0f, Math.min(1f, t));
        int a = channel(from, 24) + Math.round((channel(to, 24) - channel(from, 24)) * k);
        int r = channel(from, 16) + Math.round((channel(to, 16) - channel(from, 16)) * k);
        int g = channel(from, 8) + Math.round((channel(to, 8) - channel(from, 8)) * k);
        int b = channel(from, 0) + Math.round((channel(to, 0) - channel(from, 0)) * k);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int channel(int argb, int shift) {
        return (argb >>> shift) & 0xFF;
    }
}
