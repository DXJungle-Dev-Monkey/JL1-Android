package nl.dxjungle.jl1;

/**
 * Auto-reconnect policy for the Monkey Talkie Bluetooth link
 * (pure Java, unit-tested). When a connection that was once ready
 * drops unexpectedly (radio off, out of range), JL1 Chat retries
 * with a growing delay instead of hammering the slow BLE module:
 * 2 s, 5 s, 10 s, 20 s, 30 s, then every 60 s until the user
 * disconnects. A successful session resets the ladder.
 * By DX Jungle — dxjungle.nl.
 */
public class ReconnectBackoff {
    static final long[] DELAYS_MS = {2000, 5000, 10000, 20000, 30000, 60000};

    private int attempt;

    /** Delay before the next reconnect attempt; advances the ladder. */
    public long nextDelayMs() {
        long delay = DELAYS_MS[Math.min(attempt, DELAYS_MS.length - 1)];
        attempt++;
        return delay;
    }

    /** How many reconnect attempts have been scheduled since reset. */
    public int attempt() { return attempt; }

    /** A session became ready again: start the ladder from scratch. */
    public void reset() { attempt = 0; }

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
