package nl.dxjungle.jl1;

/**
 * Pure-Java audio level analysis for the acoustic RX/TX paths.
 *
 * Levels are computed on the raw PCM before decimation and before the
 * digital RX trim: analogue clipping at the microphone cannot be undone
 * digitally, so the clipping detector must see the untouched samples.
 * No Android dependencies, so the JVM test suite covers this directly.
 */
public final class AudioLevels {
    private AudioLevels() { }

    /** dBFS floor reported for digital silence (instead of -infinity). */
    public static final double SILENCE_DBFS = -120.0;
    /** Samples at/above this magnitude count as clipping (near full scale). */
    public static final int CLIP_THRESHOLD = (int) Math.round(32767 * 0.999);
    /** Peak at/above this is clipping territory even without flat samples. */
    public static final double CLIP_PEAK_DBFS = -1.0;
    /** Peak at/above this (without clipping) is "hot": warn in amber. */
    public static final double HOT_PEAK_DBFS = -6.0;

    public enum Alert { NONE, HOT, CLIPPING }

    /**
     * Plain-language signal quality for the operator (v0.2.16,
     * backlog point 5: "does Robust need a better audio
     * signal?"). Measured in the JVM loopback tests: Robust
     * (BPSK) decodes reliably from ~2 dB in-band SNR, Normal
     * (QPSK) needs ~6-8 dB, Fast (16-QAM) ~12 dB — Robust
     * needs the *least* signal quality, not the most. The
     * absolute level barely matters digitally (a clean signal
     * 60 dB down still decodes in simulation); what matters
     * acoustically is level versus room/microphone noise and
     * distortion. Too soft loses SNR to noise/AGC, too loud
     * clips and the FM limiter mangles the carriers (Fast
     * first). So all speeds share one target window and
     * Robust is the forgiving choice inside it.
     */
    public enum Quality {
        SILENT("no signal", "geen signaal"),
        TOO_SOFT("too soft — turn the radio up / move closer",
                "te zacht — radio harder / dichterbij"),
        GOOD("good level", "goed niveau"),
        HOT("hot — near clipping, a little softer",
                "heet — bijna clipping, iets zachter"),
        CLIPPING("clipping — too loud, turn it down",
                "clipping — te hard, zachter zetten");

        public final String en;
        public final String nl;

        Quality(String en, String nl) {
            this.en = en;
            this.nl = nl;
        }

        /** "good level / goed niveau" for debug + guidance. */
        public String label() {
            return en + " / " + nl;
        }
    }

    /** Peak below this (during a signal) is too soft acoustically. */
    public static final double TOO_SOFT_PEAK_DBFS = -30.0;
    /** Peak below this is effectively silence, not a soft signal. */
    public static final double SILENT_PEAK_DBFS = -55.0;
    /** Target peak window while a JL1 signal is audible. */
    public static final double TARGET_PEAK_MIN_DBFS = -24.0;
    public static final double TARGET_PEAK_MAX_DBFS = HOT_PEAK_DBFS;

    /**
     * Classify one chunk's raw levels. Between transmissions
     * this reads SILENT/TOO_SOFT on room noise — judge it
     * while a signal is audible, as the guidance says.
     */
    public static Quality quality(double peakDbfs, int clipCount) {
        if (clipCount > 0 || peakDbfs >= CLIP_PEAK_DBFS) {
            return Quality.CLIPPING;
        }
        if (peakDbfs >= HOT_PEAK_DBFS) return Quality.HOT;
        if (peakDbfs < SILENT_PEAK_DBFS) return Quality.SILENT;
        if (peakDbfs < TOO_SOFT_PEAK_DBFS) return Quality.TOO_SOFT;
        return Quality.GOOD;
    }

    /**
     * Approximate in-band SNR each speed needs to decode
     * reliably (JVM loopback measurement, v0.2.16): Robust
     * ~2 dB, Normal ~7 dB, Fast ~12 dB. -1 for unknown speed.
     */
    public static int snrNeededDb(int speed) {
        switch (speed) {
            case 0: return 2;   // Robust BPSK
            case 1: return 7;   // Normal QPSK
            case 2: return 12;  // Fast 16-QAM
            default: return -1;
        }
    }

    /** Guidance shown with the speed choice + audio debug. */
    public static String levelGuidance() {
        return "Robust does NOT need a better/louder signal — "
                + "it needs the least: roughly 2 dB SNR decodes "
                + "Robust, Normal needs ~7 dB and Fast ~12 dB "
                + "(measured). Aim for peaks around "
                + "-24..-6 dBFS while a signal is audible "
                + "(scope/debug readout). Too soft loses the "
                + "signal in room/microphone noise; too loud "
                + "clips and the FM limiter distorts it (Fast "
                + "breaks first). / Robust heeft juist het "
                + "minste signaal nodig (~2 dB SNR, Normal ~7, "
                + "Fast ~12). Mik op pieken van -24..-6 dBFS "
                + "terwijl je een signaal hoort; te zacht "
                + "verdwijnt in de ruis, te hard clipt en "
                + "vervormt in de FM-limiter.";
    }

    /** Level statistics for one chunk of audio. */
    public static final class Stats {
        public final int sampleCount;
        public final int peakAbs;        // 0..32768 for PCM16, scaled for float
        public final double peakDbfs;
        public final double rmsDbfs;
        public final int clipCount;
        public final double clipPercent; // 0..100
        public final double headroomDb;  // -peakDbfs, capped at -SILENCE_DBFS

        Stats(int sampleCount, int peakAbs, double peakDbfs, double rmsDbfs,
              int clipCount) {
            this.sampleCount = sampleCount;
            this.peakAbs = peakAbs;
            this.peakDbfs = peakDbfs;
            this.rmsDbfs = rmsDbfs;
            this.clipCount = clipCount;
            this.clipPercent = sampleCount > 0
                    ? 100.0 * clipCount / sampleCount : 0.0;
            this.headroomDb = Math.min(-SILENCE_DBFS, -peakDbfs);
        }

        public Alert alert() { return AudioLevels.alert(peakDbfs, clipCount); }
        public Quality quality() {
            return AudioLevels.quality(peakDbfs, clipCount);
        }
    }

    public static Alert alert(double peakDbfs, int clipCount) {
        if (clipCount > 0 || peakDbfs >= CLIP_PEAK_DBFS) return Alert.CLIPPING;
        if (peakDbfs >= HOT_PEAK_DBFS) return Alert.HOT;
        return Alert.NONE;
    }

    /** Analyse raw PCM16 samples (the first {@code count} of {@code buf}). */
    public static Stats analyze(short[] buf, int count) {
        int n = buf == null ? 0 : Math.max(0, Math.min(count, buf.length));
        int peak = 0;
        int clips = 0;
        double sumSquares = 0.0;
        for (int i = 0; i < n; i++) {
            int s = buf[i];
            int abs = s == -32768 ? 32768 : Math.abs(s);
            if (abs > peak) peak = abs;
            if (abs >= CLIP_THRESHOLD) clips++;
            double v = s / 32768.0;
            sumSquares += v * v;
        }
        return stats(n, peak, sumSquares, clips);
    }

    /** Analyse float samples in -1..1 (TX scope feed). */
    public static Stats analyze(float[] buf, int count) {
        int n = buf == null ? 0 : Math.max(0, Math.min(count, buf.length));
        double peak = 0.0;
        int clips = 0;
        double sumSquares = 0.0;
        double clipLevel = CLIP_THRESHOLD / 32768.0;
        for (int i = 0; i < n; i++) {
            double v = buf[i];
            double abs = Math.abs(v);
            if (abs > peak) peak = abs;
            if (abs >= clipLevel) clips++;
            sumSquares += v * v;
        }
        int peakAbs = (int) Math.round(Math.min(1.0, peak) * 32768.0);
        double peakDb = peak > 0 ? 20.0 * Math.log10(peak) : SILENCE_DBFS;
        double rmsDb = n > 0 && sumSquares > 0
                ? 10.0 * Math.log10(sumSquares / n) : SILENCE_DBFS;
        return new Stats(n, peakAbs, Math.max(SILENCE_DBFS, peakDb),
                Math.max(SILENCE_DBFS, rmsDb), clips);
    }

    private static Stats stats(int n, int peak, double sumSquares, int clips) {
        double peakDb = peak > 0
                ? 20.0 * Math.log10(peak / 32768.0) : SILENCE_DBFS;
        double rmsDb = n > 0 && sumSquares > 0
                ? 10.0 * Math.log10(sumSquares / n) : SILENCE_DBFS;
        return new Stats(n, peak, Math.max(SILENCE_DBFS, peakDb),
                Math.max(SILENCE_DBFS, rmsDb), clips);
    }

    /** Linear gain for a trim in dB (e.g. -12 dB -> ~0.251). */
    public static double gainForDb(double db) {
        return Math.pow(10.0, db / 20.0);
    }

    /**
     * Rolling clipping counter over the last 10 seconds, in 100 ms
     * buckets. Pure Java with caller-supplied timestamps so tests can
     * drive it deterministically.
     */
    public static final class ClipWindow {
        public static final long WINDOW_MS = 10_000;
        private static final int BUCKETS = 100;
        private static final long BUCKET_MS = WINDOW_MS / BUCKETS;
        private final long[] bucketStart = new long[BUCKETS];
        private final int[] bucketClips = new int[BUCKETS];
        private final long[] bucketSamples = new long[BUCKETS];

        public ClipWindow() { reset(); }

        public synchronized void reset() {
            for (int i = 0; i < BUCKETS; i++) {
                bucketStart[i] = Long.MIN_VALUE;
                bucketClips[i] = 0;
                bucketSamples[i] = 0;
            }
        }

        public synchronized void add(long nowMs, int clipCount, int sampleCount) {
            long start = nowMs - Math.floorMod(nowMs, BUCKET_MS);
            int idx = (int) Math.floorMod(start / BUCKET_MS, BUCKETS);
            if (bucketStart[idx] != start) {
                bucketStart[idx] = start;
                bucketClips[idx] = 0;
                bucketSamples[idx] = 0;
            }
            bucketClips[idx] += clipCount;
            bucketSamples[idx] += sampleCount;
        }

        public synchronized int clipCountLast10s(long nowMs) {
            long total = 0;
            for (int i = 0; i < BUCKETS; i++) {
                if (bucketStart[i] != Long.MIN_VALUE
                        && nowMs - bucketStart[i] < WINDOW_MS) {
                    total += bucketClips[i];
                }
            }
            return (int) total;
        }

        public synchronized long sampleCountLast10s(long nowMs) {
            long total = 0;
            for (int i = 0; i < BUCKETS; i++) {
                if (bucketStart[i] != Long.MIN_VALUE
                        && nowMs - bucketStart[i] < WINDOW_MS) {
                    total += bucketSamples[i];
                }
            }
            return total;
        }

        public synchronized double clipPercentLast10s(long nowMs) {
            long samples = sampleCountLast10s(nowMs);
            return samples > 0
                    ? 100.0 * clipCountLast10s(nowMs) / samples : 0.0;
        }
    }
}
