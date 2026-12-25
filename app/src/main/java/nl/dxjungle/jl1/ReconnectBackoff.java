package nl.dxjungle.jl1;

/**
 * Auto-reconnect policy for the Monkey Talkie Bluetooth link
 * (pure Java, unit-tested). When a connection that was once ready
 * drops unexpectedly (radio off, out of range), JL1 Chat retries
 * with a growing delay instead of hammering the slow BLE module:
 * 2 s, 5 s, 10 s, 20 s, 30 s, then every 60 s until the user
 * disconnects.
 *
 * <p>The ladder resets only after a <em>stable</em> session
 * ({@link #STABLE_SESSION_MS} ready). Field bug 2026-12-25: the
 * radio reset while setting an encryption key, reconnected,
 * answered HELLO, dropped again — and because every brief
 * "ready" reset the ladder, the app reconnected every 2 s in a
 * storm. A session that dies within seconds now keeps climbing
 * the ladder instead.
 * By DX Jungle — dxjungle.nl.
 */
public class ReconnectBackoff {
    static final long[] DELAYS_MS = {2000, 5000, 10000, 20000, 30000, 60000};
    /** The ladder never exceeds this, however long the outage. */
    public static final long MAX_DELAY_MS = 60000;
    /** Ready this long = stable session; only then reset. */
    public static final long STABLE_SESSION_MS = 30000;

    private int attempt;
    private long readySinceMs = -1;

    /** Delay for a 0-based attempt number, without advancing. */
    public static long delayForAttempt(int attempt) {
        if (attempt < 0) attempt = 0;
        return DELAYS_MS[Math.min(attempt, DELAYS_MS.length - 1)];
    }

    /**
     * Ladder delay with ±15% jitter (fraction 0..1 supplied by
     * the caller, so this stays pure/testable): reconnects that
     * always land on the same second as the radio's own timers
     * can collide repeatedly; jitter breaks the pattern while
     * keeping the backoff shape and cap.
     */
    public static long jitteredDelayMs(long baseMs, double fraction) {
        double f = Math.max(0.0, Math.min(1.0, fraction));
        long jittered = Math.round(baseMs * (0.85 + 0.30 * f));
        return Math.max(500, Math.min(MAX_DELAY_MS, jittered));
    }

    /** Delay before the next reconnect attempt; advances the ladder. */
    public long nextDelayMs() {
        long delay = delayForAttempt(attempt);
        attempt++;
        return delay;
    }

    /** How many reconnect attempts have been scheduled since reset. */
    public int attempt() { return attempt; }

    /** Manual (re)connect by the user: start the ladder fresh. */
    public void reset() {
        attempt = 0;
        readySinceMs = -1;
    }

    /** Session became ready at {@code nowMs} (first ready wins). */
    public void noteReady(long nowMs) {
        if (readySinceMs < 0) readySinceMs = nowMs;
    }

    /**
     * Link dropped at {@code nowMs}. Resets the ladder only when
     * the session had been ready for at least
     * {@link #STABLE_SESSION_MS}; a quick ready-then-drop (radio
     * resetting) keeps the ladder climbing. Returns true when
     * the ladder was reset.
     */
    public boolean noteDisconnected(long nowMs) {
        boolean stable = readySinceMs >= 0
                && nowMs - readySinceMs >= STABLE_SESSION_MS;
        readySinceMs = -1;
        if (stable) attempt = 0;
        return stable;
    }

    /**
     * Only reconnect a link the user actually had: never after a
     * manual disconnect, never in Audio mode, and never when the
     * first connection never became ready (wrong device tapped —
     * retrying that forever would just drain the battery).
     */
    public static boolean shouldAutoReconnect(boolean manualDisconnect,
                                              boolean everReady,
                                              boolean monkeyMode,
                                              String address) {
        return !manualDisconnect && everReady && monkeyMode
                && address != null && !address.isEmpty();
    }

    /** "2 s" / "60 s" for the status line and notification. */
    public static String label(long ms) {
        return (ms / 1000) + " s";
    }
}
