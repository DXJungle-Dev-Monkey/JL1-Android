package nl.dxjungle.jl1;

/**
 * Periodic HELLO beacon: the explicit on/off toggle behind the
 * Stations tab. A beacon is a HELLO broadcast (JL1 has no
 * separate beacon type; JungleLink Studio beacons the same way,
 * 5 minutes by default), sent through whatever transport
 * {@link SendRouter} picks for {@link SendRouter.Entry#BEACON} —
 * binary JL1 sub-op 2 in Monkey Talkie mode, the acoustic HELLO
 * frame in Audio mode.
 *
 * Rules, all unit-tested with a fake scheduler:
 *   - starting sends one beacon immediately, then one per
 *     interval — the user sees it work instead of waiting;
 *   - starting while already on is a no-op, never a second
 *     timer (no double-send);
 *   - stopping (toggle off, Bluetooth disconnect, connection
 *     mode switch) cancels the pending beacon; a timer callback
 *     that was already queued cannot fire a send after stop;
 *   - a send that reports failure (radio disconnected/refused)
 *     stops the beacon instead of retrying into the void.
 *
 * Pure Java. By DX Jungle — dxjungle.nl.
 */
public final class BeaconController {
    /** Same default interval as JungleLink Studio: 5 minutes. */
    public static final long INTERVAL_MS = 5 * 60 * 1000L;

    /** Schedules one delayed run; returns a cancel handle. */
    public interface Scheduler {
        Object postDelayed(long ms, Runnable r);
        void cancel(Object handle);
    }

    /** Sends one beacon; false = could not send, stop beaconing. */
    public interface Sender {
        boolean sendBeacon();
    }

    private final Scheduler scheduler;
    private final Sender sender;
    private final long intervalMs;
    private boolean on;
    private int generation; // invalidates queued callbacks on stop
    private Object pending;

    public BeaconController(Scheduler scheduler, Sender sender) {
        this(scheduler, sender, INTERVAL_MS);
    }

    public BeaconController(Scheduler scheduler, Sender sender,
                            long intervalMs) {
        this.scheduler = scheduler;
        this.sender = sender;
        this.intervalMs = intervalMs;
    }

    public boolean isOn() { return on; }

    public long intervalMs() { return intervalMs; }

    /**
     * Start beaconing: one beacon now, then every interval.
     * Returns false when the first beacon could not be sent
     * (the beacon then stays off), true when it is running.
     * Starting while already on changes nothing and returns true.
     */
    public boolean start() {
        if (on) return true;
        on = true;
        generation++;
        if (!sender.sendBeacon()) {
            on = false;
            generation++;
            return false;
        }
        scheduleNext(generation);
        return true;
    }

    /** Stop beaconing; a queued timer can no longer send. */
    public void stop() {
        if (!on && pending == null) return;
        on = false;
        generation++;
        if (pending != null) {
            scheduler.cancel(pending);
            pending = null;
        }
    }

    private void scheduleNext(final int gen) {
        pending = scheduler.postDelayed(intervalMs, () -> {
            if (!on || gen != generation) return; // stopped meanwhile
            pending = null;
            if (!sender.sendBeacon()) {
                stop();
                return;
            }
            scheduleNext(gen);
        });
    }
}
