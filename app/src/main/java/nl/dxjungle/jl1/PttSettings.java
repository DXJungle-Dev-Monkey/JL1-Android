// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

/**
 * How the radio gets keyed in Audio mode (v0.2.15 rebuild).
 *
 * Manual PTT is the original behaviour and stays the default:
 * the app prompts, the operator holds the radio PTT and taps
 * Transmit. VOX is opt-in only: the app plays the TX audio
 * immediately, assuming the radio's VOX keys the transmitter,
 * with a lead-in tone first so VOX has time to trigger before
 * the JL1 preamble arrives. The lead-in is a tone, not silence —
 * silence cannot trip VOX. VOX never applies in Monkey Talkie
 * (Bluetooth) mode; the radio keys itself there.
 *
 * Pure Java, unit-tested. By DX Jungle — dxjungle.nl.
 */
public final class PttSettings {

    /** PTT mode for Audio mode; ordinal is what prefs store. */
    public enum Mode {
        MANUAL("Manual PTT"),
        VOX("VOX (automatic)");

        public final String label;
        Mode(String label) { this.label = label; }

        /** Stored ordinal back to a mode; anything odd = Manual. */
        public static Mode fromOrdinal(int ordinal) {
            Mode[] values = values();
            return ordinal >= 0 && ordinal < values.length
                    ? values[ordinal] : MANUAL;
        }
    }

    /** VOX lead-in delay bounds and default (milliseconds). */
    public static final int MIN_DELAY_MS = 0;
    public static final int MAX_DELAY_MS = 1000;
    public static final int DEFAULT_DELAY_MS = 300;
    /** Settings stepper granularity. */
    public static final int DELAY_STEP_MS = 50;

    /** Lead-in tone: in the radio voice passband, below data level. */
    static final double TONE_HZ = 1000.0;
    static final double TONE_AMPLITUDE = 0.5;

    private PttSettings() {
    }

    /** Clamp a stored/entered delay into 0..1000 ms. */
    public static int clampDelayMs(int delayMs) {
        return Math.max(MIN_DELAY_MS, Math.min(MAX_DELAY_MS, delayMs));
    }

    /**
     * True when TX audio may play without a manual prompt:
     * VOX selected AND Audio mode (never Monkey Talkie BT).
     */
    public static boolean autoTransmit(Mode mode, boolean bluetoothMode) {
        return mode == Mode.VOX && !bluetoothMode;
    }

    /**
     * Lead-in tone samples at the modem rate for {@code delayMs},
     * with short raised-cosine edges so it does not click.
     * Zero delay returns an empty array (data starts at once;
     * only sensible with a very fast VOX).
     */
    public static float[] leadInSamples(int delayMs, int sampleRate) {
        int count = (int) Math.round(
                clampDelayMs(delayMs) * sampleRate / 1000.0);
        float[] out = new float[count];
        int taper = Math.min(60, count / 2);
        for (int i = 0; i < count; i++) {
            double gain = 1.0;
            if (taper > 0 && i < taper) {
                gain = 0.5 - 0.5 * Math.cos(Math.PI * i / taper);
            } else if (taper > 0 && i >= count - taper) {
                gain = 0.5 - 0.5 * Math.cos(
                        Math.PI * (count - 1 - i) / taper);
            }
            out[i] = (float) (TONE_AMPLITUDE * gain
                    * Math.sin(2 * Math.PI * TONE_HZ * i / sampleRate));
        }
        return out;
    }

    /** TX samples with the VOX lead-in tone in front. */
    public static float[] withLeadIn(float[] samples, int delayMs,
                                     int sampleRate) {
        float[] lead = leadInSamples(delayMs, sampleRate);
        if (lead.length == 0) return samples;
        float[] out = new float[lead.length + samples.length];
        System.arraycopy(lead, 0, out, 0, lead.length);
        System.arraycopy(samples, 0, out, lead.length, samples.length);
        return out;
    }
}
