// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

/**
 * Strictly sequential offering of split-message parts
 * (v0.2.38). Field bug 2026-12-28: a too-long composer
 * message in Monkey Talkie mode offered every part to the
 * Bluetooth send queue at once; the radio accepted part 1,
 * then answered part 2 BUSY while it was still transmitting
 * / waiting out its ACK cycle, the short busy-retry budget
 * ran out and part 2 landed on a manual Resend button —
 * the user saw "it wants to send the last part first, that
 * one gets a Resend, then part 1 goes".
 *
 * This sequencer is the gate in front of the transport:
 * part N+1 is only offered after part N was accepted by
 * the radio (or definitively failed). A transient refusal
 * (busy / queue full / link momentarily occupied) retries
 * the same part automatically — in the Bluetooth path that
 * retry lives in FerriteClient's busy parking, so the
 * outcome reported here is normally only ACCEPTED or
 * DEFINITIVE — and a definitive failure stops the chain
 * with the failed part as the only Resend candidate; the
 * parts behind it stay waiting (no Resend of their own, so
 * they can never overtake) and continue automatically
 * once the user Resends the failed part and the radio
 * accepts it. A duplicate outcome for an already-accepted
 * part is ignored, so an accepted part is never offered
 * twice.
 *
 * Pure Java 8, no Android imports, unit-tested.
 * By DX Jungle — dxjungle.nl.
 */
public final class SplitSendSequencer {

    /** How one offered part ended. */
    public enum Outcome {
        /** Radio accepted/queued the part. */
        ACCEPTED,
        /** Busy/queue-full/link-busy: retry same part. */
        TRANSIENT,
        /** Not connected / refusal / retries exhausted. */
        DEFINITIVE
    }

    /** What the caller should do next. */
    public enum Action {
        /** Offer {@link #current()} now. */
        OFFER,
        /** Offer the same part again (transient retry). */
        RETRY_SAME,
        /** Chain stopped: current part gets the Resend. */
        STOP,
        /** Every part accepted. */
        DONE,
        /** Stale/duplicate outcome: do nothing. */
        IGNORE
    }

    private final int size;
    private int current;
    private boolean awaiting;
    private boolean stopped;
    private int transientRetries;

    public SplitSendSequencer(int size) {
        this.size = Math.max(0, size);
    }

    public int size() { return size; }

    /** Index of the part that is next / in flight / failed. */
    public int current() { return current; }

    public boolean isDone() { return current >= size; }

    public boolean isStopped() { return stopped; }

    public boolean isAwaiting() { return awaiting; }

    public int transientRetries() { return transientRetries; }

    /**
     * Offer the current part. Returns its index, or -1 when
     * a part is already in flight, the chain is stopped on
     * a definitive failure, or every part is accepted.
     */
    public int offerNext() {
        if (awaiting || stopped || isDone()) return -1;
        awaiting = true;
        return current;
    }

    /**
     * Manual Resend of the stopped current part: the caller
     * is about to offer it again itself. False when this is
     * not the stopped part (a waiting part behind it must
     * never jump the queue).
     */
    public boolean beginManualRetry(int part) {
        if (!stopped || awaiting || part != current
                || isDone()) {
            return false;
        }
        stopped = false;
        awaiting = true;
        return true;
    }

    /** Report how the offered part ended. */
    public Action onOutcome(int part, Outcome outcome) {
        if (!awaiting || part != current || outcome == null) {
            // Duplicate/late outcome (e.g. acceptance reported
            // twice): never re-offer an accepted part.
            return Action.IGNORE;
        }
        awaiting = false;
        switch (outcome) {
            case ACCEPTED:
                current++;
                transientRetries = 0;
                return isDone() ? Action.DONE : Action.OFFER;
            case TRANSIENT:
                transientRetries++;
                return Action.RETRY_SAME;
            case DEFINITIVE:
            default:
                stopped = true;
                return Action.STOP;
        }
    }
}
