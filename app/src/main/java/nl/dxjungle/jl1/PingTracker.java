package nl.dxjungle.jl1;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java PING/PONG bookkeeping for the station popup
 * (v0.2.37). One ping at a time per station — repeated
 * tapping can never flood the channel — with a round-trip
 * measurement from the moment the PING actually left the
 * phone (TX playback finished) to the decoded PONG, and a
 * generous timeout: on the acoustic path the peer may need
 * a manual PTT turnaround before its PONG goes out, so a
 * short timeout would cry wolf. No Android dependencies;
 * timestamps are caller-supplied for deterministic tests.
 */
public final class PingTracker {
    /** Wait this long for a PONG before giving up. */
    public static final long TIMEOUT_MS = 60_000;

    private static final class Pending {
        long startedAtMs;
        long transmittedAtMs = -1;
    }

    private final Map<String, Pending> pending =
            new HashMap<>();

    private static String key(String identity) {
        return identity == null ? "" : identity.trim()
                .toUpperCase(java.util.Locale.US);
    }

    /**
     * Start a ping to {@code identity}. Returns false when
     * a ping to that station is already outstanding (the
     * caller keeps the button disabled / says so).
     */
    public synchronized boolean start(String identity,
                                      long nowMs) {
        String k = key(identity);
        if (k.isEmpty() || pending.containsKey(k)) {
            return false;
        }
        Pending p = new Pending();
        p.startedAtMs = nowMs;
        pending.put(k, p);
        return true;
    }

    /** True while a ping to {@code identity} is outstanding. */
    public synchronized boolean isPending(String identity) {
        return pending.containsKey(key(identity));
    }

    /**
     * The PING frame finished playing out of the speaker:
     * the round-trip clock starts here, not at the tap, so
     * the manual-PTT dialog and TX queue do not inflate it.
     */
    public synchronized void markTransmitted(String identity,
                                             long nowMs) {
        Pending p = pending.get(key(identity));
        if (p != null && p.transmittedAtMs < 0) {
            p.transmittedAtMs = nowMs;
        }
    }

    /**
     * A PONG from {@code identity} was decoded. Returns the
     * round-trip time in ms (from TX, or from the tap when
     * TX was never marked), or -1 when no ping to that
     * station was outstanding (unsolicited PONG: heard, but
     * not ours to celebrate).
     */
    public synchronized long onPong(String identity,
                                    long nowMs) {
        Pending p = pending.remove(key(identity));
        if (p == null) return -1;
        long from = p.transmittedAtMs >= 0
                ? p.transmittedAtMs : p.startedAtMs;
        return Math.max(0, nowMs - from);
    }

    /**
     * Drop pings older than {@link #TIMEOUT_MS}; returns
     * the identities that timed out (for the timeout
     * message), empty when none did.
     */
    public synchronized List<String> expire(long nowMs) {
        List<String> out = new ArrayList<>();
        java.util.Iterator<Map.Entry<String, Pending>> it =
                pending.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Pending> e = it.next();
            if (nowMs - e.getValue().startedAtMs
                    >= TIMEOUT_MS) {
                out.add(e.getKey());
                it.remove();
            }
        }
        return out;
    }

    /** Forget one pending ping (mode switch, cancel). */
    public synchronized void cancel(String identity) {
        pending.remove(key(identity));
    }

    /** Forget all pending pings (mode switch). */
    public synchronized void clear() {
        pending.clear();
    }
}
