// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Read-state sync between JL1 Chat and the Monkey Talkie
 * event log (v0.2.40, HELLO caps bit 64 / JL1 sub-op 7),
 * pure Java so every rule is unit-tested.
 *
 * The semantics the operator chose: BLE delivery alone never
 * makes a message read. A message is seen when the operator
 * really sees it in the app — app in the foreground, Chats
 * tab, and the chat it belongs to (All messages, its
 * directed chat, or Channel for overheard directed traffic)
 * open. Only then does the app tell the radio (READ_SYNC),
 * so the radio's red lamp goes out. The other way round, a
 * record read in the radio's event log comes back with the
 * LOG_UNREAD flag cleared and the app badge follows.
 *
 * Reconciliation rules (both restarts included):
 *   - Locally seen (pending sync or confirmed) always wins
 *     over a radio flag that still says unread: a seen
 *     message is never resurrected to unread.
 *   - Radio flag cleared wins over a local unread flag: the
 *     badge goes away.
 *   - Radio flag set + locally unknown/unseen = unread.
 *   - Pending-seen seqs, the per-message unread flags (in
 *     MessageHistory) and the log cursor all persist, so an
 *     app restart loses nothing and a reconnect reconciles.
 *   - If the radio log was cleared/reset (top seq went
 *     backwards) seqs may be reused for other messages.
 *     Dedupe therefore keys on seq + sender + normalised
 *     text, never seq alone: a reused seq carrying a
 *     different message is a new message, and the stale
 *     pending seqs are dropped so they can never mark the
 *     wrong record read.
 *
 * By DX Jungle — dxjungle.nl.
 */
public final class ReadSync {
    private ReadSync() { }

    /** Pending-seen bound; oldest drop first past this. */
    public static final int MAX_PENDING = 256;
    /** Catch-up bound per reconnect (records, all sources). */
    public static final int MAX_CATCHUP = 128;
    /** LOG_READ page size, the proven seed/poll window. */
    public static final int PAGE = 8;
    /**
     * Batch cap without link fragmentation (caps bit 32):
     * 7 seqs make a 30-byte payload, a 36-byte wire frame —
     * inside the 40-byte size the Bluetooth module carries
     * reliably. With fragmentation the full 16 go in one
     * request and FerriteClient splits it into ack-gated
     * link fragments like every other JL1 request.
     */
    public static final int BATCH_NO_FRAGMENT = 7;

    // ------------------------------------------------------ seen rule

    /**
     * The one visible definition, shared by arrival and by
     * opening a chat: foreground + Chats tab + this chat
     * (or All messages, or Channel for overheard directed
     * traffic that also shows there) open.
     */
    public static boolean isVisible(boolean activityResumed,
                                    boolean chatsTab,
                                    String chatKey,
                                    boolean alsoChannel,
                                    String currentChat) {
        if (!activityResumed || !chatsTab || chatKey == null
                || currentChat == null) {
            return false;
        }
        return chatKey.equals(currentChat)
                || UnreadChats.ALL.equals(currentChat)
                || (alsoChannel && "*".equals(currentChat));
    }

    /** What an arriving message means for read state. */
    public enum Arrival {
        /** Seen on arrival: no badge, tell the radio. */
        SEEN_SYNC,
        /** Not seen: badge, radio lamp stays on. */
        UNREAD,
        /** Already read on the radio: no badge, no sync owed. */
        READ_ON_RADIO,
        /** Own station / ACK: never unread, never synced. */
        IGNORE
    }

    /**
     * Arrival decision. {@code radioUnreadKnown} is false
     * when there is no radio flag to trust (audio mode, or a
     * record whose flags we did not get): then visibility
     * alone decides, exactly the pre-sync behaviour.
     */
    public static Arrival decideArrival(boolean visible,
                                        boolean ownOrAck,
                                        boolean radioUnreadKnown,
                                        boolean radioUnread) {
        if (ownOrAck) return Arrival.IGNORE;
        if (visible) return Arrival.SEEN_SYNC;
        if (radioUnreadKnown && !radioUnread) {
            return Arrival.READ_ON_RADIO;
        }
        return Arrival.UNREAD;
    }

    /**
     * Reverse sync: a log record for a known message came
     * back (seed, catch-up, poll, duplicate push). True when
     * the local unread badge must clear because the operator
     * read it on the radio. A locally seen message (pending
     * or confirmed) is never resurrected by a flag that
     * still says unread — that flag is exactly what the
     * pending READ_SYNC is about to clear.
     */
    public static boolean clearUnreadFromRadioFlag(
            boolean localUnread, boolean locallySeen,
            boolean radioUnread) {
        return localUnread && !locallySeen && !radioUnread;
    }

    // ---------------------------------------------------- pending set

    /**
     * Seqs seen in the app but not yet confirmed by the
     * radio. Insertion-ordered, bounded, persisted by the
     * caller as CSV; survives app restart and disconnect,
     * and is only emptied by an OK answer (or a log reset,
     * where the seqs no longer name the same records).
     */
    public static final class PendingSeen {
        private final LinkedHashSet<Long> seqs =
                new LinkedHashSet<>();

        /** Add one seq; false when already pending/invalid. */
        public boolean add(long seq) {
            if (seq < 0 || seqs.contains(seq)) return false;
            seqs.add(seq);
            while (seqs.size() > MAX_PENDING) {
                java.util.Iterator<Long> it = seqs.iterator();
                it.next();
                it.remove();
            }
            return true;
        }

        public int addAll(Collection<Long> toAdd) {
            int added = 0;
            if (toAdd != null) {
                for (Long seq : toAdd) {
                    if (seq != null && add(seq)) added++;
                }
            }
            return added;
        }

        public boolean contains(long seq) {
            return seqs.contains(seq);
        }

        public boolean remove(long seq) {
            return seqs.remove(seq);
        }

        public void removeAll(Collection<Long> done) {
            if (done != null) seqs.removeAll(done);
        }

        public void clear() { seqs.clear(); }

        public int size() { return seqs.size(); }

        public boolean isEmpty() { return seqs.isEmpty(); }

        /** Snapshot, oldest first. */
        public List<Long> list() {
            return new ArrayList<>(seqs);
        }

        /** Persistable CSV ("" when empty). */
        public String encode() {
            StringBuilder sb = new StringBuilder();
            for (Long seq : seqs) {
                if (sb.length() > 0) sb.append(',');
                sb.append(seq.longValue());
            }
            return sb.toString();
        }

        /**
         * Restore from CSV. Corrupt tokens are skipped, the
         * bound is enforced, never a crash on startup.
         */
        public static PendingSeen decode(String stored) {
            PendingSeen pending = new PendingSeen();
            if (stored == null || stored.isEmpty()) return pending;
            for (String token : stored.split(",", -1)) {
                try {
                    pending.add(Long.parseLong(token.trim()));
                } catch (NumberFormatException ignored) {
                    // Skip the corrupt token, keep the rest.
                }
            }
            return pending;
        }
    }

    /**
     * Seqs per READ_SYNC request for these HELLO caps:
     * 0 = never send (old firmware, no caps bit 64 — local
     * read state only, no error, no unknown sub-op).
     */
    public static int batchSize(int caps) {
        if ((caps & FerriteLink.CAP_JL1_READ_SYNC) == 0) return 0;
        return (caps & FerriteLink.CAP_JL1_FRAGMENT) != 0
                ? FerriteLink.READ_SYNC_MAX : BATCH_NO_FRAGMENT;
    }

    /** Next batch to send (oldest first), empty = send none. */
    public static long[] nextBatch(PendingSeen pending, int caps) {
        int size = batchSize(caps);
        if (size == 0 || pending == null || pending.isEmpty()) {
            return new long[0];
        }
        List<Long> all = pending.list();
        int n = Math.min(size, all.size());
        long[] batch = new long[n];
        for (int i = 0; i < n; i++) batch[i] = all.get(i);
        return batch;
    }

    // ------------------------------------------------- catch-up paging

    /** What the seed LOG_READ answer means for catch-up. */
    public enum Seed {
        /** No cursor yet: seed past history, replay nothing. */
        FIRST,
        /** Log cleared/reset (or another radio): top went
         *  backwards. Deliver the newest window through the
         *  normal dedupe (a reused seq with a different
         *  message is new), cursor resets to the new top. */
        RESET,
        /** Nothing missed. */
        UP_TO_DATE,
        /** Missed records are all in this window. */
        DELIVER_WINDOW,
        /** More missed than one window: page older records
         *  (before = oldest seq seen) up to MAX_CATCHUP. */
        PAGE_OLDER
    }

    /**
     * Seed decision from the persisted cursor (highest log
     * seq already processed, -1 = none), the radio's top
     * seq (next seq), how many records the radio log holds
     * ({@code kept}, so the oldest seq it can still give is
     * topSeq-kept), and the seed window shape. A short
     * window does not mean the log is exhausted: LOG_READ
     * answers are payload-bounded (240 B), so a page of
     * long records holds fewer than {@link #PAGE}.
     */
    public static Seed decideSeed(long cursor, long topSeq,
                                  int kept,
                                  long oldestInWindow) {
        if (cursor < 0) return Seed.FIRST;
        if (topSeq <= cursor) return Seed.RESET;
        if (topSeq == cursor + 1) return Seed.UP_TO_DATE;
        // Missed seqs are cursor+1 .. topSeq-1. All of them
        // are in hand when the window reaches the cursor or
        // the oldest record the log still holds.
        if (oldestInWindow <= cursor + 1
                || oldestInWindow <= topSeq - kept) {
            return Seed.DELIVER_WINDOW;
        }
        return Seed.PAGE_OLDER;
    }

    /**
     * While paging older records: fetch another page?
     * Stops at the cursor, at the catch-up bound, or when
     * the log is exhausted (empty page, or the oldest
     * collected record is the oldest the log holds).
     * Records older than the bound or than the radio's own
     * log retention are gone — the radio log is the source.
     */
    public static boolean fetchOlderPage(long cursor,
                                         long oldestCollected,
                                         int collected,
                                         int lastPageRecords,
                                         long oldestInLog) {
        if (lastPageRecords <= 0) return false;
        if (collected >= MAX_CATCHUP) return false;
        if (oldestCollected <= cursor + 1) return false;
        return oldestCollected > oldestInLog;
    }

    // ------------------------------------------- message identity key

    /**
     * Identity of one log message for seq-dedupe: sender
     * operator + normalised text (RpRepeat normalisation:
     * callsign/grid/CQ wrapper/via annotation stripped, case
     * folded). Seq alone is not an identity — after a radio
     * log reset the same seq names a different message.
     */
    public static String messageKey(String from, String text) {
        return RpRepeat.dedupKey(from == null ? "" : from,
                text == null ? "" : text);
    }

    /**
     * True when two keys name the same message. A long
     * message's head record carries only the first chunk
     * while the bubble holds the completed text, so a key
     * whose text is a prefix of the other's (same sender)
     * also matches; an empty text never matches.
     */
    public static boolean keysMatch(String keyA, String keyB) {
        if (keyA == null || keyB == null) return false;
        if (keyA.equals(keyB)) return true;
        int barA = keyA.indexOf('|');
        int barB = keyB.indexOf('|');
        if (barA < 0 || barB < 0) return false;
        if (!keyA.substring(0, barA)
                .equals(keyB.substring(0, barB))) {
            return false;
        }
        String textA = keyA.substring(barA + 1);
        String textB = keyB.substring(barB + 1);
        if (textA.isEmpty() || textB.isEmpty()) return false;
        return textA.startsWith(textB) || textB.startsWith(textA);
    }

    /**
     * True when a record reuses a known seq for a different
     * message (radio log reset): the new message must show,
     * and the stale seq must leave the pending set and the
     * old bubble so it can never mark the new record read.
     */
    public static boolean isSeqReuse(String knownKey, String newKey) {
        return knownKey != null && !keysMatch(knownKey, newKey);
    }
}
