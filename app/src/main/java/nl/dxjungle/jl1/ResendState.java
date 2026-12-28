package nl.dxjungle.jl1;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java resend state for one own message (v0.2.37):
 * a message the radio never accepted (Monkey Talkie not
 * connected, link dropped before the radio queued it, or
 * a refusal) is visibly NOT_SENT and carries a Resend
 * action on its own row. Resend is a user tap, never
 * automatic — auto-reconnect restores the link only, it
 * never re-transmits by itself. While a resend is in
 * flight the action is disabled, so double taps cannot
 * duplicate the message; once the radio accepts it the
 * state is SENT and Resend disappears. Split messages are
 * separate rows/parts, so only the failed parts resend.
 */
public final class ResendState {
    public enum State {
        /** Accepted by the radio / sent acoustically. */
        SENT,
        /** Never accepted: Resend offered. */
        NOT_SENT,
        /** Resend tapped, waiting for the radio. */
        RESENDING,
        /**
         * Split part not offered yet (v0.2.38): it sends
         * automatically once the part before it is accepted,
         * so it carries no Resend of its own and can never
         * overtake. Persisted as a "not sent — waiting…"
         * reason, which restores as NOT_SENT after an app
         * restart (the chain is gone then, so a manual
         * Resend per remaining part is the honest state).
         */
        WAITING,
        /** Directed message ACKed: never resend. */
        ACKED
    }

    private State state = State.SENT;

    public State state() { return state; }

    /** The radio never accepted this message. */
    public void markNotSent() {
        if (state != State.ACKED) state = State.NOT_SENT;
    }

    /** Split part queued behind the part before it. */
    public void markWaiting() {
        if (state != State.ACKED) state = State.WAITING;
    }

    /** Accepted/queued by the radio (or sent in audio). */
    public void markSent() {
        if (state != State.ACKED) state = State.SENT;
    }

    /** ACK received: resend is off the table for good. */
    public void markAcked() {
        state = State.ACKED;
    }

    /**
     * Restore from persisted history: a stored failure
     * reason starting with "not sent" (the texts the BT
     * path writes) means the radio never accepted it, so
     * Resend survives an app restart. Anything else is a
     * sent message.
     */
    public void restore(String failReason, boolean acked) {
        if (acked) {
            state = State.ACKED;
        } else if (failReason != null
                && failReason.trim().toLowerCase(
                        java.util.Locale.US)
                        .startsWith("not sent")) {
            state = State.NOT_SENT;
        } else {
            state = State.SENT;
        }
    }

    /** Resend button visible/enabled for this message. */
    public boolean canResend(boolean mine, boolean hasRawText) {
        return mine && hasRawText && state == State.NOT_SENT;
    }

    /**
     * Begin a resend. Returns false when not resendable
     * (already sent/acked, or a resend already in flight —
     * the double-tap guard).
     */
    public boolean beginResend(boolean mine,
                               boolean hasRawText) {
        if (!canResend(mine, hasRawText)) return false;
        state = State.RESENDING;
        return true;
    }

    /** Resend attempt failed again: offer Resend again. */
    public void resendFailed() {
        if (state == State.RESENDING) {
            state = State.NOT_SENT;
        }
    }

    /**
     * Indices of the parts that still need sending, for a
     * split message: only NOT_SENT parts, never parts the
     * radio already accepted.
     */
    public static List<Integer> failedParts(
            List<ResendState> parts) {
        List<Integer> out = new ArrayList<>();
        if (parts == null) return out;
        for (int i = 0; i < parts.size(); i++) {
            ResendState p = parts.get(i);
            if (p != null && p.state == State.NOT_SENT) {
                out.add(i);
            }
        }
        return out;
    }
}
