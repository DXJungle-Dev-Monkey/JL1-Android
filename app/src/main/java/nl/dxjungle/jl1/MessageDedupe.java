package nl.dxjungle.jl1;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Retransmission dedupe for received JL1 messages.
 *
 * Field lesson (2026-12-24): a PC station retransmitted a
 * directed message because the radio's ACK never reached it,
 * and every retransmission landed in Chats as a new message —
 * the same text over and over. JL1 directed chat is
 * selective-repeat ARQ, so hearing the identical message again
 * within a short window is a retransmission, not a new message.
 *
 * Rule: same sender operator + destination operator + text
 * (or same operators + message id when the path carries one,
 * e.g. the acoustic decoder) within {@link #WINDOW_MS} of the
 * first copy. Operator, not station (v0.2.25 SSID): the same
 * text heard from PD1XYZ and repeated as PD1XYZ-7 (or
 * addressed to the bare call and to CALL-7) is one
 * transmission echoing, not two messages — while the station
 * list and chats keep PD1XYZ and PD1XYZ-7 separate.
 * is shown once, with a repeat count; the caller updates the
 * existing bubble's time and "xN" instead of adding a bubble,
 * an unread count or a sound. ACKs dedupe the same way (their
 * text carries the message number). A genuinely repeated
 * identical message after the window shows again as new.
 *
 * The window is fixed from the first copy, not sliding: a
 * station that really sends "73" every few minutes still gets
 * a fresh bubble once the window has passed, while a
 * retransmission burst inside it collapses to one.
 *
 * Applies to both receive paths (Bluetooth event log and
 * acoustic decoder) through the one addIncoming() funnel, so
 * All messages, the unread badge and the received sound all
 * count a deduped message once. Catch-up after reconnect goes
 * through the same funnel, so retransmissions logged while
 * disconnected collapse too.
 *
 * Pure Java, unit-tested. By DX Jungle — dxjungle.nl.
 */
public final class MessageDedupe {
    /** Retransmissions inside this window collapse to one bubble. */
    public static final long WINDOW_MS = 10 * 60 * 1000L;

    /** Bound the memory: oldest entries go first past this size. */
    static final int MAX_ENTRIES = 512;

    /** What the caller should do with a received message. */
    public static final class Result {
        /** True when this copy is a retransmission of a shown one. */
        public final boolean duplicate;
        /** Copies seen so far including this one (1 = first). */
        public final int count;
        /** When the first copy was shown. */
        public final long firstAtMs;

        Result(boolean duplicate, int count, long firstAtMs) {
            this.duplicate = duplicate;
            this.count = count;
            this.firstAtMs = firstAtMs;
        }
    }

    private static final class Seen {
        long firstAtMs;
        int count;
    }

    private final Map<String, Seen> seen = new HashMap<>();
    private final long windowMs;

    public MessageDedupe() { this(WINDOW_MS); }

    public MessageDedupe(long windowMs) { this.windowMs = windowMs; }

    /**
     * Note one received message. {@code msgId} is the JL1
     * message id when the receive path has one (acoustic
     * decoder), else -1; with an id, a repeat of the same id is
     * a retransmission even if the text differs slightly, and
     * the same text under a new id is a genuine new message.
     * Without an id (Bluetooth event log), sender + destination
     * + text decides. {@code ack} keeps ACKs apart from chat
     * text that happens to look the same.
     */
    public Result note(String from, String dst, String text,
                       boolean ack, int msgId, long nowMs) {
        prune(nowMs);
        String key = key(from, dst, text, ack, msgId);
        Seen s = seen.get(key);
        if (s != null && nowMs - s.firstAtMs < windowMs) {
            s.count++;
            return new Result(true, s.count, s.firstAtMs);
        }
        Seen fresh = new Seen();
        fresh.firstAtMs = nowMs;
        fresh.count = 1;
        seen.put(key, fresh);
        return new Result(false, 1, nowMs);
    }

    static String key(String from, String dst, String text,
                      boolean ack, int msgId) {
        StringBuilder k = new StringBuilder();
        k.append(ChatRouting.baseCallsignOf(from)).append('|')
                .append(ChatRouting.baseCallsignOf(
                        dst == null || dst.trim().isEmpty() ? "*" : dst))
                .append('|').append(ack ? "ack" : "msg").append('|');
        if (msgId > 0) {
            k.append("id:").append(msgId);
        } else {
            k.append("text:").append(normalize(text));
        }
        return k.toString();
    }

    /** Trim and collapse whitespace; case stays (text is text). */
    static String normalize(String text) {
        if (text == null) return "";
        return text.trim().replaceAll("\\s+", " ");
    }

    /**
     * Seed one entry from restored history (v0.2.17), so a
     * retransmission heard right after an app restart still
     * collapses into the restored bubble with its xN count
     * instead of landing as a new message. The caller only
     * seeds copies still inside the window; an existing newer
     * entry is kept.
     */
    public void restore(String from, String dst, String text,
                        boolean ack, int msgId, long firstAtMs,
                        int count) {
        String key = key(from, dst, text, ack, msgId);
        Seen existing = seen.get(key);
        if (existing != null && existing.firstAtMs >= firstAtMs) {
            return;
        }
        Seen s = new Seen();
        s.firstAtMs = firstAtMs;
        s.count = Math.max(1, count);
        seen.put(key, s);
    }

    /**
     * Forget one message (its bubble was deleted, v0.2.17):
     * hearing it again afterwards shows it as a new message.
     * The operator deleted the copy; a fresh copy on air is a
     * fresh message, never a silent vanish.
     */
    public void forget(String from, String dst, String text,
                       boolean ack, int msgId) {
        seen.remove(key(from, dst, text, ack, msgId));
    }

    /** Drop entries whose window has passed; cap the size. */
    private void prune(long nowMs) {
        Iterator<Map.Entry<String, Seen>> it =
                seen.entrySet().iterator();
        while (it.hasNext()) {
            if (nowMs - it.next().getValue().firstAtMs >= windowMs) {
                it.remove();
            }
        }
        while (seen.size() > MAX_ENTRIES) {
            // Evict the oldest first-seen entry.
            String oldestKey = null;
            long oldestAt = Long.MAX_VALUE;
            for (Map.Entry<String, Seen> e : seen.entrySet()) {
                if (e.getValue().firstAtMs < oldestAt) {
                    oldestAt = e.getValue().firstAtMs;
                    oldestKey = e.getKey();
                }
            }
            if (oldestKey == null) break;
            seen.remove(oldestKey);
        }
    }

    /** Entries currently remembered (tests/diagnostics). */
    int size() { return seen.size(); }

    /** "x3" label for a bubble shown count times, "" for once. */
    public static String countLabel(int count) {
        return count > 1
                ? " · ×" + count + " (retransmitted)"
                : "";
    }
}
