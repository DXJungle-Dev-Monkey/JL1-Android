package nl.dxjungle.jl1;

/**
 * Pure-Java VU meter logic for the analogue audio status
 * strip (v0.2.37): two horizontal bars, RX and TX, green in
 * the normal range, yellow towards too loud, red at
 * clipping. Fed with the real peak levels from
 * {@link AudioLevels} (raw pre-trim RX, TX playback feed);
 * no Android dependencies, so the JVM tests cover the
 * mapping, zones and peak-hold/decay directly.
 *
 * <p>Scale: -60 dBFS (silence floor of the bar) to 0 dBFS
 * (full scale). The colour zones follow the existing
 * {@link AudioLevels} thresholds so the bar, the scope
 * alert and the debug panel all tell the same story:
 * green below the hot threshold, yellow (hot, near
 * clipping), red at/above the clipping threshold or when
 * clipped samples were counted.
 */
public final class VuMeter {
    private VuMeter() { }

    /** Bar floor: peaks at/below this show an empty bar. */
    public static final double FLOOR_DBFS = -60.0;
    /** Bar ceiling: full scale. */
    public static final double CEIL_DBFS = 0.0;
    /** Yellow starts here (hot, near clipping). */
    public static final double YELLOW_DBFS =
            AudioLevels.HOT_PEAK_DBFS; // -6 dBFS
    /** Red starts here even without counted clipped samples. */
    public static final double RED_DBFS =
            AudioLevels.CLIP_PEAK_DBFS; // -1 dBFS
    /** How long the peak tick holds before it decays. */
    public static final long PEAK_HOLD_MS = 1500;
    /** Peak-tick decay rate after the hold, dB per second. */
    public static final double PEAK_DECAY_DB_PER_S = 18.0;
    /** Bar fill decay rate when the signal drops, dB/s. */
    public static final double FILL_DECAY_DB_PER_S = 30.0;

    public enum Zone { GREEN, YELLOW, RED }

    /** Bar fill fraction 0..1 for a peak level in dBFS. */
    public static double fraction(double peakDbfs) {
        if (Double.isNaN(peakDbfs)) return 0.0;
        double f = (peakDbfs - FLOOR_DBFS)
                / (CEIL_DBFS - FLOOR_DBFS);
        if (f < 0.0) return 0.0;
        if (f > 1.0) return 1.0;
        return f;
    }

    /**
     * Colour zone for one chunk: red when clipped samples
     * were counted or the peak is in clipping territory,
     * yellow when hot, green otherwise.
     */
    public static Zone zone(double peakDbfs, int clipCount) {
        if (clipCount > 0 || peakDbfs >= RED_DBFS) {
            return Zone.RED;
        }
        if (peakDbfs >= YELLOW_DBFS) return Zone.YELLOW;
        return Zone.GREEN;
    }

    /**
     * One meter's display state: instant-attack fill with
     * smooth decay, plus a peak tick that holds ~1.5 s and
     * then falls. Timestamps are caller-supplied so tests
     * drive it deterministically. Not thread-safe; the view
     * feeds it from level callbacks and reads it in onDraw,
     * both effectively serialised by the view's invalidate.
     */
    public static final class State {
        private double fillDb = FLOOR_DBFS;
        private double peakDb = FLOOR_DBFS;
        private long peakAtMs = Long.MIN_VALUE;
        private long lastUpdateMs = Long.MIN_VALUE;
        private Zone zone = Zone.GREEN;
        private boolean clipping;

        /** Feed one analysed chunk. */
        public void update(AudioLevels.Stats stats, long nowMs) {
            if (stats == null) return;
            decayTo(nowMs);
            if (stats.peakDbfs > fillDb) {
                fillDb = stats.peakDbfs;
            }
            if (stats.peakDbfs >= peakDb) {
                peakDb = stats.peakDbfs;
                peakAtMs = nowMs;
            }
            zone = VuMeter.zone(stats.peakDbfs,
                    stats.clipCount);
            clipping = zone == Zone.RED;
            lastUpdateMs = nowMs;
        }

        /** Advance decay to {@code nowMs} (draw-time). */
        public void decayTo(long nowMs) {
            if (lastUpdateMs == Long.MIN_VALUE) {
                lastUpdateMs = nowMs;
                return;
            }
            long dt = nowMs - lastUpdateMs;
            if (dt <= 0) return;
            fillDb = Math.max(FLOOR_DBFS, fillDb
                    - FILL_DECAY_DB_PER_S * dt / 1000.0);
            if (peakAtMs != Long.MIN_VALUE
                    && nowMs - peakAtMs > PEAK_HOLD_MS) {
                long fallMs = Math.min(dt,
                        nowMs - peakAtMs - PEAK_HOLD_MS);
                peakDb = Math.max(fillDb, peakDb
                        - PEAK_DECAY_DB_PER_S * fallMs / 1000.0);
            }
            if (fillDb <= FLOOR_DBFS) {
                clipping = false;
                zone = Zone.GREEN;
            }
            lastUpdateMs = nowMs;
        }

        public double fillDb() { return fillDb; }
        public double peakDb() { return peakDb; }
        public double fillFraction() { return fraction(fillDb); }
        public double peakFraction() { return fraction(peakDb); }
        public Zone zone() { return zone; }
        /** True while the last chunk clipped (red/too loud). */
        public boolean clipping() { return clipping; }
        /** True while anything is visibly on the bar. */
        public boolean active() { return fillDb > FLOOR_DBFS + 1; }
    }
}
