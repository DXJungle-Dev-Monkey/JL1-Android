// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

import java.util.ArrayList;
import java.util.List;

/**
 * Persisted-state sanity on startup (v0.2.16, backlog point 4).
 *
 * "Works after install, then stops, also after app restart"
 * is exactly what a bad persisted value does: before this,
 * a stored speed outside 0..2 crashed on
 * {@code SPEED_NAMES[speed]}, a stored favourite outside the
 * template list crashed Quick Send, a stored callsign the
 * session rejects ("*", "@group", junk) threw in
 * {@code onCreate} on every launch, and a wild TX level /
 * connection mode / log sequence had no bounds at all. One
 * bad write (interrupted update, restored backup, older
 * version's value) bricked the app until data was cleared.
 *
 * Every stored value is now clamped/validated on startup,
 * corrected values are written back, and the fixes are named
 * in the audio debug report instead of applied silently.
 *
 * Pure Java, unit-tested. By DX Jungle — dxjungle.nl.
 */
public final class PrefsSanity {

    /** Corrected settings plus a human-readable list of fixes. */
    public static final class Result {
        public String callsign;
        public String grid;
        public int speed;
        public int txLevel;
        public int favourite;
        public int connectionMode;
        public int ackAttempts;
        public long btLastLogSeq;
        public final List<String> fixes = new ArrayList<>();

        public boolean hadFixes() {
            return !fixes.isEmpty();
        }

        public String fixesLabel() {
            StringBuilder sb = new StringBuilder();
            for (String fix : fixes) {
                if (sb.length() > 0) sb.append("; ");
                sb.append(fix);
            }
            return sb.toString();
        }
    }

    private PrefsSanity() {
    }

    /**
     * Validate everything startup trusts. {@code templateCount}
     * bounds the favourite Quick Send index. Values already in
     * range pass through untouched (and unreported).
     */
    public static Result check(String callsign, String grid,
                               int speed, int txLevel, int favourite,
                               int templateCount, int connectionMode,
                               int ackAttempts, long btLastLogSeq) {
        Result r = new Result();

        String normalized = Jl1Protocol.normalizeIdentity(callsign);
        if (normalized.isEmpty()
                || Jl1Protocol.isBroadcastIdentity(normalized)) {
            r.callsign = SendLocation.DEFAULT_CALLSIGN;
            r.fixes.add("callsign reset to "
                    + SendLocation.DEFAULT_CALLSIGN
                    + " (stored value was not a usable identity)");
        } else {
            r.callsign = normalized;
            if (!normalized.equals(callsign)) {
                r.fixes.add("callsign normalized to " + normalized);
            }
        }

        String normalizedGrid = PskReporter.normalizeGrid(
                grid == null ? "" : grid);
        // A valid grid keeps its stored spelling; only an
        // invalid one is cleared.
        r.grid = normalizedGrid.isEmpty() ? "" : grid.trim();
        if (grid != null && !grid.trim().isEmpty()
                && normalizedGrid.isEmpty()) {
            r.fixes.add("grid cleared (stored value was not a "
                    + "Maidenhead locator)");
        }

        r.speed = clamp(speed, 0, 2, "speed", r.fixes,
                "Robust/Normal/Fast");
        r.txLevel = clamp(txLevel, 0, 100, "TX level", r.fixes,
                "0..100%");
        int maxFavourite = Math.max(0, templateCount - 1);
        r.favourite = clamp(favourite, 0, maxFavourite,
                "favourite template", r.fixes, "template list");
        r.connectionMode = clamp(connectionMode, 0, 1,
                "connection mode", r.fixes, "Audio/Monkey Talkie");
        r.ackAttempts = AckRetry.clampAttempts(ackAttempts);
        if (r.ackAttempts != ackAttempts) {
            r.fixes.add("ACK attempts " + ackAttempts + " -> "
                    + r.ackAttempts + " (allowed "
                    + AckRetry.MIN_ATTEMPTS + ".."
                    + AckRetry.MAX_ATTEMPTS + ")");
        }
        r.btLastLogSeq = btLastLogSeq < -1 ? -1 : btLastLogSeq;
        if (r.btLastLogSeq != btLastLogSeq) {
            r.fixes.add("Bluetooth log position reset");
        }
        return r;
    }

    private static int clamp(int value, int min, int max,
                             String name, List<String> fixes,
                             String allowed) {
        int clamped = Math.max(min, Math.min(max, value));
        if (clamped != value) {
            fixes.add(name + " " + value + " -> " + clamped
                    + " (allowed " + allowed + ")");
        }
        return clamped;
    }
}
