// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

import java.util.Locale;

/**
 * S-meter + ping-result bookkeeping (v0.2.50-test).
 *
 * Honest signal data only. What the app really receives:
 * RX SNR from the decode of a direct frame (audio modem,
 * or the Monkey Talkie event-log x field / BBS-event
 * trailing byte on CAP_JL1_SNR firmware), TX SNR from the
 * SNR the peer reported for our signal in its ACK (audio
 * payload byte, or the ACK log record's y field). On
 * older Bluetooth firmware both stay unknown — the meter
 * then shows only the proven lower bound (one segment,
 * "≥ decode") when a frame/ACK demonstrably decoded, or
 * an empty grey meter with "—". Never an invented dB
 * value, never fake-full. A relayed copy's SNR is the
 * repeater path, never the originator's direct reading,
 * and our own station is never a heard station.
 *
 * Six segments as the operator asked: four yellow, then
 * two red at the top (max reception = red full).
 * Pure Java, no Android dependencies.
 *
 * By DX Jungle — dxjungle.nl.
 */
public final class SignalMeter {
    public static final int SEGMENTS = 6;
    /** Segments 0..3 yellow, 4..5 red. */
    public static final int YELLOW_SEGMENTS = 4;

    /** Status marker stored on ping-result bubbles. */
    public static final String PING_RESULT_STATUS =
            "Ping result — own measurement, not a station message";

    private SignalMeter() { }

    /** One meter reading: lit segments + how it is known. */
    public static final class Reading {
        /** Lit segments 0..6. */
        public final int lit;
        /** True when lit comes from a real SNR value. */
        public final boolean measured;
        /** True when lit is only the proven decode bound. */
        public final boolean lowerBound;
        /** SNR dB when measured, else null. */
        public final Double snrDb;

        Reading(int lit, boolean measured,
                boolean lowerBound, Double snrDb) {
            this.lit = lit;
            this.measured = measured;
            this.lowerBound = lowerBound;
            this.snrDb = snrDb;
        }

        /** Short value label: "4.5 dB", "12 dB",
         *  "≥ decode" or "—". */
        public String label() {
            if (measured && snrDb != null) {
                return formatDb(snrDb.doubleValue());
            }
            return lowerBound ? "≥ decode" : "—";
        }
    }

    /**
     * dB label: one decimal under 10 dB (where the
     * decode thresholds live and a whole dB is coarse),
     * whole dB from 10 up.
     */
    public static String formatDb(double snrDb) {
        return snrDb < 10.0
                ? String.format(Locale.US, "%.1f dB", snrDb)
                : String.format(Locale.US, "%.0f dB", snrDb);
    }

    /**
     * SNR dB → lit segments, -1 when unknown. Calibrated
     * on the EVM-SNR range the modem reports (v0.2.50):
     * Robust decodes from ~2-4 dB, Normal wants ~6, Fast
     * ~11, and a local station next door is expected at
     * 15-30+ dB. So a weak-but-decodable signal sits low
     * (1-2), yellow fills at Fast-decodable strength
     * (11 dB) and red-full means genuinely strong/local
     * (>15 dB) — not merely "decoded".
     */
    public static int litSegments(Double snrDb) {
        if (snrDb == null || snrDb.isNaN()
                || snrDb.isInfinite()) {
            return -1;
        }
        double s = snrDb.doubleValue();
        if (s <= 2) return 1;
        if (s <= 5) return 2;
        if (s <= 8) return 3;
        if (s <= 11) return 4;
        if (s <= 15) return 5;
        return 6;
    }

    /** Segment colour kind: "yellow" for 0..3, "red" 4..5. */
    public static String segmentKind(int index) {
        return index < YELLOW_SEGMENTS ? "yellow" : "red";
    }

    /**
     * Reading for one direction. Measured SNR wins; with
     * no SNR but a proven decode (frame heard direct, ACK
     * received) the honest lower bound is one segment;
     * otherwise empty/unknown.
     */
    public static Reading reading(Double snrDb,
                                  boolean provenDecode) {
        int lit = litSegments(snrDb);
        if (lit >= 0) {
            return new Reading(lit, true, false, snrDb);
        }
        if (provenDecode) {
            return new Reading(1, false, true, null);
        }
        return new Reading(0, false, false, null);
    }

    /** Ping-result bubble text for All messages. */
    public static String pingResultText(String identity,
                                        boolean ok,
                                        long rttMs,
                                        String answerKind) {
        String kind = answerKind == null
                || answerKind.isEmpty() ? "ACK" : answerKind;
        if (ok) {
            return "📡 PING → " + identity + " · " + kind
                    + " ✓ " + String.format(Locale.US, "%.1f",
                            Math.max(0, rttMs) / 1000.0) + " s";
        }
        return "📡 PING → " + identity
                + " · no answer (timeout)";
    }

    /** True for a stored ping-result bubble status. */
    public static boolean isPingResultStatus(String status) {
        return status != null
                && status.startsWith("Ping result");
    }

    /** Parsed stored ping result, or null. */
    public static final class ParsedPing {
        public final boolean ok;
        public final long rttMs;
        ParsedPing(boolean ok, long rttMs) {
            this.ok = ok;
            this.rttMs = rttMs;
        }
    }

    /**
     * Parse a ping-result bubble back (history restore of
     * the per-station ping history). Only our own marker
     * status counts, so a station message that merely
     * mentions PING is never mistaken for a result.
     */
    public static ParsedPing parsePingResult(String text,
                                             String status) {
        if (!isPingResultStatus(status) || text == null) {
            return null;
        }
        if (text.contains("no answer")) {
            return new ParsedPing(false, -1);
        }
        int check = text.indexOf('✓');
        if (check < 0) return null;
        String tail = text.substring(check + 1).trim();
        // "3.2 s"
        int space = tail.indexOf(' ');
        if (space <= 0) return null;
        try {
            double seconds = Double.parseDouble(
                    tail.substring(0, space));
            return new ParsedPing(true,
                    Math.round(seconds * 1000.0));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
