// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

/**
 * How often a directed, ACK-requested message is attempted
 * (v0.2.16, backlog point 6).
 *
 * "Attempts" counts every transmission including the first:
 * the default 3 means send, retry, retry, then give up — the
 * old behaviour was 1 + 8 retries with nothing on the bubble
 * but "waiting ACK", so the app looked like it kept sending
 * forever. The operator picks 1..5 in Settings (persisted).
 *
 * Who retries depends on the transport, and the app must never
 * double-retry against the radio:
 *
 *   - Audio: the app owns the modem session, so the app counts
 *     attempts, shows the countdown to the next attempt, marks
 *     the bubble gave-up after the last one, and offers a
 *     manual "Send again".
 *   - Monkey Talkie (Bluetooth): the app hands the message to
 *     the radio once; the radio queues it, transmits, waits
 *     for the ACK and reports it through the event log. The
 *     app does NOT resend on a timer (that would put a second
 *     copy on air next to the radio's own retry). It shows
 *     "waiting ACK via radio" with the elapsed time, and a
 *     manual "Send again" stays available in the bubble
 *     details for when the operator decides.
 *
 * Pure Java, unit-tested. By DX Jungle — dxjungle.nl.
 */
public final class AckRetry {

    public static final int MIN_ATTEMPTS = 1;
    public static final int MAX_ATTEMPTS = 5;
    public static final int DEFAULT_ATTEMPTS = 3;

    private AckRetry() {
    }

    /** Clamp a stored/entered attempt count into 1..5. */
    public static int clampAttempts(int attempts) {
        return Math.max(MIN_ATTEMPTS,
                Math.min(MAX_ATTEMPTS, attempts));
    }

    /** Retries after the first transmission for an attempt count. */
    public static int retriesFor(int attempts) {
        return clampAttempts(attempts) - 1;
    }

    /** True when the app itself resends (Audio), false over BT. */
    public static boolean appRetries(boolean bluetoothMode) {
        return !bluetoothMode;
    }

    /**
     * Bubble line while an Audio attempt waits for its ACK:
     * "attempt 2/3 · waiting ACK · next try in 7 s", or with
     * {@code nextAttemptAtMs <= 0} (still queued for PTT, or
     * the last attempt) "attempt 3/3 · waiting ACK".
     */
    public static String waitingLabel(int attempt, int maxAttempts,
                                      long nextAttemptAtMs, long nowMs) {
        int max = clampAttempts(maxAttempts);
        int at = Math.max(1, Math.min(max, attempt));
        StringBuilder sb = new StringBuilder();
        sb.append("attempt ").append(at).append('/').append(max)
                .append(" · waiting ACK");
        if (nextAttemptAtMs > nowMs && at < max) {
            long seconds = (nextAttemptAtMs - nowMs + 999) / 1000;
            sb.append(" · next try in ").append(seconds).append(" s");
        }
        return sb.toString();
    }

    /** Bubble line in Bluetooth mode: the radio owns the retry. */
    public static String radioWaitingLabel(long queuedAtMs, long nowMs) {
        long seconds = Math.max(0, (nowMs - queuedAtMs) / 1000);
        return "waiting ACK via radio · " + seconds
                + " s (radio retries, app does not resend)";
    }

    /** Distinct gave-up line after the last Audio attempt. */
    public static String gaveUpLabel(int maxAttempts) {
        int max = clampAttempts(maxAttempts);
        return "no ACK after " + max + (max == 1 ? " attempt" : " attempts")
                + " — gave up, tap for Send again";
    }

    /**
     * Bubble line after a restart cut the wait short (v0.2.17):
     * the ACK may or may not have arrived while the app was
     * gone, so the state is honestly unknown, not "waiting"
     * forever and not a claimed failure. A late ACK with the
     * exact message id still turns it into the green check.
     */
    public static String unknownLabel() {
        return "ACK unknown (app restarted) — tap for Send again";
    }

    /** Settings explanation, shown in both connection modes. */
    public static String settingsNote() {
        return "Directed messages ask for an ACK. In Audio mode "
                + "the app sends at most this many attempts "
                + "(first send included), shows attempt x/N and "
                + "the countdown on the bubble, then gives up — "
                + "tap the bubble to send again manually. "
                + "In Monkey Talkie mode the radio queues, "
                + "transmits and waits for the ACK itself, so "
                + "the app never resends on a timer there "
                + "(no double sending); the bubble shows the "
                + "waiting time and Send again stays manual.";
    }
}
