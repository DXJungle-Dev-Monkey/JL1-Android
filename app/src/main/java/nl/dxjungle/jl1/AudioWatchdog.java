// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

/**
 * Self-healing decisions for the acoustic capture + scope
 * pipeline (v0.2.16, backlog point 4).
 *
 * Field report: on an old Android phone the waterfall stopped
 * and the app stopped working, also after an app restart.
 * The old pipeline had several silent-death paths, all on the
 * one RX thread: any exception from the scope FFT or the
 * decoder killed the thread while {@code running} stayed true
 * (no restart, no error shown), an AudioRecord read error
 * broke the loop the same way, negative read results spun
 * {@code continue} at full CPU, and a slow decoder scan
 * blocked capture and scope together. A persisted bad value
 * (speed/favourite/callsign out of range) could then crash
 * every restart too — see {@link PrefsSanity}.
 *
 * This class owns the pure decisions so they are unit-tested:
 * when capture counts as dead and may restart (with backoff,
 * never a tight restart loop, never silently giving up), and
 * how the scope paces its FFT/waterfall work down on a slow
 * device instead of eating the capture thread.
 *
 * Pure Java, unit-tested. By DX Jungle — dxjungle.nl.
 */
public final class AudioWatchdog {

    /** No capture heartbeat for this long = capture is dead. */
    public static final long STALE_MS = 4000;

    public enum Action {
        /** Capture is alive (or not wanted): do nothing. */
        NONE,
        /** Capture is dead and backoff allows a restart now. */
        RESTART,
        /** Capture is dead but backoff says wait; show the error. */
        WAIT
    }

    private AudioWatchdog() {
    }

    /** Restart backoff: 0, 5, 10, 20, then 30 s between tries. */
    public static long backoffMs(int consecutiveFailures) {
        if (consecutiveFailures <= 0) return 0;
        if (consecutiveFailures == 1) return 5000;
        if (consecutiveFailures == 2) return 10000;
        if (consecutiveFailures == 3) return 20000;
        return 30000;
    }

    /**
     * Decide from the capture heartbeat. {@code intended} is
     * what the operator asked for (Audio mode + RX on);
     * {@code lastCaptureAtMs} is the last successful microphone
     * read (0 = never, e.g. start failed); {@code startedAtMs}
     * is when the current capture attempt began, so a fresh
     * start gets {@link #STALE_MS} grace before it counts as
     * dead; {@code lastRestartAtMs} + {@code failures} pace
     * repeated restarts. TX does not count as death: capture
     * keeps reading (and heartbeating) while TX plays.
     */
    public static Action decide(boolean intended, long nowMs,
                                long lastCaptureAtMs, long startedAtMs,
                                long lastRestartAtMs, int failures) {
        if (!intended) return Action.NONE;
        long heartbeat = Math.max(lastCaptureAtMs, startedAtMs);
        if (heartbeat > 0 && nowMs - heartbeat <= STALE_MS) {
            return Action.NONE;
        }
        if (lastRestartAtMs > 0
                && nowMs - lastRestartAtMs < backoffMs(failures)) {
            return Action.WAIT;
        }
        return Action.RESTART;
    }

    // ------------------------------------------------ scope pacing
    /**
     * Adaptive scope FFT pacing. The scope is a display, never
     * worth starving capture/decoder on a low-end phone: when
     * one FFT+waterfall step measurably takes long, the minimum
     * interval between steps grows (100 → 200 → 400 → 800 ms);
     * when steps are cheap again it shrinks back, one step at
     * a time so it cannot oscillate every frame.
     */
    public static final class ScopePacer {
        public static final long MIN_INTERVAL_MS = 100;
        public static final long MAX_INTERVAL_MS = 800;
        /** A step slower than this counts as "device struggling". */
        static final long SLOW_STEP_MS = 40;
        /** A step faster than this counts as "plenty of headroom". */
        static final long FAST_STEP_MS = 8;

        private long intervalMs;
        private int fastStreak;

        public ScopePacer(boolean lowEnd) {
            intervalMs = lowEnd ? 300 : MIN_INTERVAL_MS;
        }

        public long intervalMs() {
            return intervalMs;
        }

        /** Waterfall rows pace with the FFT, about 2x slower. */
        public long waterfallIntervalMs() {
            return Math.min(1600, intervalMs * 2);
        }

        /** True when a scope step may run at {@code nowMs}. */
        public boolean due(long nowMs, long lastStepAtMs) {
            return lastStepAtMs <= 0
                    || nowMs - lastStepAtMs >= intervalMs;
        }

        /** Feed back how long one scope step actually took. */
        public void noteStepMs(long stepMs) {
            if (stepMs >= SLOW_STEP_MS) {
                fastStreak = 0;
                intervalMs = Math.min(MAX_INTERVAL_MS, intervalMs * 2);
            } else if (stepMs <= FAST_STEP_MS) {
                // Only speed up after a sustained cheap streak.
                if (++fastStreak >= 20) {
                    fastStreak = 0;
                    intervalMs = Math.max(MIN_INTERVAL_MS,
                            intervalMs / 2);
                }
            } else {
                fastStreak = 0;
            }
        }

        /** Human-readable profile for the audio debug panel. */
        public String label() {
            return "scope FFT every " + intervalMs + " ms"
                    + (intervalMs > MIN_INTERVAL_MS
                            ? " (paced down for this device)" : "");
        }
    }

    /**
     * Low-end guess from device facts the host can read:
     * Android's own low-RAM flag, a small heap, an old Android
     * version, or very few cores. Any one is enough to start
     * the scope paced down; the pacer speeds it back up when
     * the device proves it can.
     */
    public static boolean looksLowEnd(boolean lowRamDevice,
                                      long maxHeapBytes, int sdkInt,
                                      int cores) {
        return lowRamDevice
                || (maxHeapBytes > 0
                        && maxHeapBytes < 256L * 1024 * 1024)
                || sdkInt < 28
                || (cores > 0 && cores <= 2);
    }
}
