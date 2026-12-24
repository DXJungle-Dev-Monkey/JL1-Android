package nl.dxjungle.jl1;

import java.util.ArrayList;
import java.util.List;

/**
 * Which sent directed message an ACK belongs to (v0.2.15).
 *
 * An ACK is never a chat bubble of its own: the sent directed
 * bubble shows a subtle pending state, a green check once the
 * ACK lands, or the failure reason when sending was refused or
 * no ACK came. This tracker owns that state machine and the
 * matching, for both transports:
 *
 *   - Bluetooth: the radio queues the send and answers with a
 *     message id; the peer's ACK comes back through the event
 *     log as "ACK SRC &gt; DST msg N" (FerriteLink.Jl1Log).
 *   - Audio: the acoustic session reports ACK/delivery by the
 *     message id it assigned at send time.
 *
 * Matching an incoming ACK: destination station (the ACK's
 * sender is the station we sent to) plus message id when both
 * sides carry one; otherwise the oldest still-pending message
 * to that station inside the recency window (ACKs answer in
 * send order). An ACK that matches nothing recent — an old
 * message from a previous app session, a third station's ACK —
 * matches nothing here and the caller only notes it in the
 * console: no stray bubble, no unread, no sound. A repeated
 * ACK for an already-checked message is a duplicate, not a
 * second event.
 *
 * Pure Java, unit-tested. By DX Jungle — dxjungle.nl.
 */
public final class AckTracker {

    /** Bubble state of one sent directed message. */
    public enum State { PENDING, ACKED, FAILED }

    /** How far back an ACK may still claim a pending message. */
    public static final long MATCH_WINDOW_MS = 30 * 60 * 1000L;

    /** One sent directed message awaiting (or past) its ACK. */
    public static final class Entry {
        public final String dst;
        public final String text;
        public final long at;
        /** Caller's bubble object, handed back on a match. */
        public final Object ref;
        /** Wire/queue message id; -1 until known. */
        public int msgId = -1;
        public State state = State.PENDING;
        public long ackAt = -1;
        public String failReason = "";

        Entry(String dst, String text, long at, Object ref) {
            this.dst = dst;
            this.text = text;
            this.at = at;
            this.ref = ref;
        }
    }

    /** Outcome of feeding one ACK to the tracker. */
    public static final class Result {
        /** The matched entry, or null (unknown/old/third-party). */
        public Entry entry;
        /** True when this ACK was already applied before. */
        public boolean duplicate;

        public boolean matched() { return entry != null; }
    }

    private final List<Entry> entries = new ArrayList<>();

    /**
     * Register a directed send. Broadcast ("*"/empty dst) expects
     * no ACK and returns null — its bubble never shows a check.
     */
    public Entry register(String dst, String text, int msgId,
                          long at, Object ref) {
        if (dst == null || dst.trim().isEmpty()
                || "*".equals(dst.trim())) {
            return null;
        }
        Entry e = new Entry(dst.trim(), text == null ? "" : text,
                at, ref);
        e.msgId = msgId;
        entries.add(e);
        if (entries.size() > 256) entries.remove(0);
        return e;
    }

    /** The radio's queue answer carries the id after the fact. */
    public void setMsgId(Entry entry, int msgId) {
        if (entry != null && msgId >= 0) entry.msgId = msgId;
    }

    /** Sending was refused / delivery failed: reason on bubble. */
    public void fail(Entry entry, String reason) {
        if (entry == null || entry.state == State.ACKED) return;
        entry.state = State.FAILED;
        entry.failReason = reason == null ? "" : reason;
    }

    /**
     * An ACK arrived from {@code fromStation} (the station the
     * message was sent to), confirming {@code ackMsgId} (-1 when
     * the ACK carries no id). Applies the check on a match.
     */
    public Result onAck(String fromStation, int ackMsgId, long now) {
        Result r = new Result();
        Entry exact = null;
        Entry oldestPending = null;
        Entry alreadyAcked = null;
        for (Entry e : entries) {
            if (!ChatRouting.sameStation(e.dst, fromStation)) continue;
            if (e.state == State.ACKED) {
                if (ackMsgId >= 0 && e.msgId == ackMsgId) {
                    alreadyAcked = e;
                }
                continue;
            }
            // An exact-id ACK also revives a FAILED entry: manual
            // PTT delays can burn the retry budget before the peer
            // answers, and a late ACK is still the truth. The
            // oldest-pending fallback stays PENDING-only.
            if (ackMsgId >= 0 && e.msgId == ackMsgId) exact = e;
            if (e.state != State.PENDING) continue;
            if (oldestPending == null
                    && now - e.at <= MATCH_WINDOW_MS) {
                oldestPending = e;
            }
        }
        Entry match = exact != null ? exact : oldestPending;
        if (match != null) {
            match.state = State.ACKED;
            match.ackAt = now;
            match.failReason = "";
            r.entry = match;
            return r;
        }
        if (alreadyAcked != null) {
            r.entry = alreadyAcked;
            r.duplicate = true;
        }
        return r;
    }

    /** Audio session ACK/delivery by message id alone. */
    public Result onAckById(int msgId, long now) {
        Result r = new Result();
        if (msgId < 0) return r;
        for (Entry e : entries) {
            if (e.msgId != msgId) continue;
            if (e.state == State.ACKED) {
                r.entry = e;
                r.duplicate = true;
                return r;
            }
            if (e.state == State.PENDING || e.state == State.FAILED) {
                // Late ACK after the no-ACK verdict: it was ACKed.
                e.state = State.ACKED;
                e.ackAt = now;
                e.failReason = "";
                r.entry = e;
                return r;
            }
        }
        return r;
    }

    /** Audio session gave up on this id (no ACK after retries). */
    public Entry failById(int msgId, String reason) {
        if (msgId < 0) return null;
        for (Entry e : entries) {
            if (e.msgId == msgId && e.state == State.PENDING) {
                fail(e, reason);
                return e;
            }
        }
        return null;
    }

    /**
     * Message id out of the Bluetooth queue answer text
     * ("queued · msg id 4660"); -1 when not carried. The format
     * is ours (FerriteClient), parsed here so it stays tested.
     */
    public static int parseQueuedMsgId(String output) {
        if (output == null) return -1;
        int at = output.indexOf("msg id ");
        if (at < 0) return -1;
        int i = at + "msg id ".length();
        int id = 0;
        boolean any = false;
        while (i < output.length()
                && Character.isDigit(output.charAt(i))) {
            id = id * 10 + (output.charAt(i) - '0');
            i++;
            any = true;
        }
        return any ? id : -1;
    }
}
