// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Persistent message history (v0.2.17): every sent and received
 * bubble survives an app restart, per chat and in All messages,
 * with its timestamp, sender/destination, ACK state, repeat
 * (dedupe) count and unread flag.
 *
 * Storage is deliberately boring: one app-private text file,
 * one record per line, tab-separated with backslash escaping,
 * no new dependency. The caller owns the file; this class owns
 * the model, the bounds and the (de)serialisation, pure Java
 * so it is unit-tested.
 *
 * Rules that matter in the field:
 *   - Bounded: at most {@link #MAX_TOTAL} messages overall and
 *     {@link #MAX_PER_CHAT} per chat; the oldest go first.
 *   - Corruption-tolerant: a bad line is skipped and counted,
 *     never a crash on startup (the v0.2.16 prefs lesson). A
 *     missing/foreign header does not lose the records below
 *     it; duplicate ids are renumbered instead of dropped.
 *   - A message that was still PENDING when the app stopped
 *     comes back as UNKNOWN, never stuck "waiting": the ACK
 *     may or may not have arrived while the app was gone.
 *     A late ACK with the exact message id still revives it
 *     to the green check (AckTracker), and Send again stays
 *     available in the bubble details.
 *   - Unread is a flag on the record, so the badge counts are
 *     derived from the history and cannot drift from it.
 *   - One record is one message everywhere: deleting it (or
 *     clearing a chat) removes it from that chat, Channel
 *     (when it was also shown there) and All messages alike.
 *   - Deleting also forgets the dedupe entry (caller side):
 *     hearing the same message again after deleting it shows
 *     it as new — the operator deleted the copy, a fresh copy
 *     on air is a fresh message, not a silent vanish.
 *
 * Nothing extra is stored: no PIN, no position beyond what the
 * message text itself already carries on air.
 *
 * By DX Jungle — dxjungle.nl.
 */
public final class MessageHistory {

    /** Hard cap over all chats; oldest messages prune first. */
    public static final int MAX_TOTAL = 1000;
    /** Cap per chat, so one busy chat cannot eat the rest. */
    public static final int MAX_PER_CHAT = 300;

    static final String HEADER = "JL1HIST1";
    /** Corrupt-file guard: never process unbounded input. */
    static final int MAX_LINES = 5000;
    /** Corrupt-file guard: fields are truncated to this. */
    static final int MAX_FIELD = 4000;

    /** ACK state of a sent directed message, as stored. */
    public enum AckState {
        NONE, PENDING, ACKED, FAILED, GAVE_UP, UNKNOWN
    }

    /** One stored message (one bubble, everywhere it shows). */
    public static final class Record {
        public long id;
        public String chatKey = "*";
        /** Also shown in Channel (directed, not for us). */
        public boolean alsoChannel;
        public String from = "";
        public String dst = "*";
        public String text = "";
        /** Plain text as typed, for manual Send again. */
        public String rawText = "";
        public String status = "";
        public String failReason = "";
        public boolean mine;
        public boolean ack;
        public boolean viaBt;
        public boolean unread;
        public long at;
        public int msgId = -1;
        public int repeatCount = 1;
        public boolean hasSnr;
        public double snr;
        public AckState ackState = AckState.NONE;
        public long ackAt = -1;
        public int ackMaxAttempts;
        public String ackFailReason = "";
        /** Relay/RP repeats heard for this bubble (v0.2.25). */
        public int relayCount;
        /** Who repeated it, comma-separated identities. */
        public String relayVia = "";
        /** Relay hop/path detail for the tap view. */
        public String relayDetail = "";
        /**
         * Radio event-log seqs of this message (v0.2.40
         * read-sync): head record first, then continuation
         * part records, comma-separated; "" when unknown
         * (audio mode, or history from before read-sync).
         * This is what READ_SYNC marks read on the radio and
         * what seq-dedupe keys on after a reconnect.
         */
        public String logSeqs = "";

        /** The log seqs as numbers (empty when unknown). */
        public List<Long> logSeqList() {
            List<Long> out = new ArrayList<>();
            if (logSeqs == null || logSeqs.isEmpty()) return out;
            for (String token : logSeqs.split(",", -1)) {
                try {
                    long seq = Long.parseLong(token.trim());
                    if (seq >= 0 && !out.contains(seq)) out.add(seq);
                } catch (NumberFormatException ignored) {
                    // Corrupt token: skip, keep the rest.
                }
            }
            return out;
        }

        public void setLogSeqs(List<Long> seqs) {
            StringBuilder sb = new StringBuilder();
            if (seqs != null) {
                for (Long seq : seqs) {
                    if (seq == null || seq < 0) continue;
                    if (sb.length() > 0) sb.append(',');
                    sb.append(seq.longValue());
                }
            }
            logSeqs = sb.toString();
        }

        public Record copy() {
            Record r = new Record();
            r.id = id;
            r.chatKey = chatKey;
            r.alsoChannel = alsoChannel;
            r.from = from;
            r.dst = dst;
            r.text = text;
            r.rawText = rawText;
            r.status = status;
            r.failReason = failReason;
            r.mine = mine;
            r.ack = ack;
            r.viaBt = viaBt;
            r.unread = unread;
            r.at = at;
            r.msgId = msgId;
            r.repeatCount = repeatCount;
            r.hasSnr = hasSnr;
            r.snr = snr;
            r.ackState = ackState;
            r.ackAt = ackAt;
            r.ackMaxAttempts = ackMaxAttempts;
            r.ackFailReason = ackFailReason;
            r.relayCount = relayCount;
            r.relayVia = relayVia;
            r.relayDetail = relayDetail;
            r.logSeqs = logSeqs;
            return r;
        }
    }

    /** Outcome of parsing stored text. */
    public static final class Loaded {
        public final MessageHistory history = new MessageHistory();
        /** Lines that were skipped as corrupt. */
        public int skipped;
    }

    private final List<Record> records = new ArrayList<>();
    private long nextId = 1;

    public int size() { return records.size(); }

    /** All records, oldest first (insertion order). */
    public List<Record> records() {
        return new ArrayList<>(records);
    }

    public Record byId(long id) {
        for (Record r : records) {
            if (r.id == id) return r;
        }
        return null;
    }

    /**
     * Add one message (assigns its id when unset), prune to the
     * caps and return the records that were pruned away, so the
     * caller can drop their bubbles too.
     */
    public List<Record> add(Record record) {
        if (record.id <= 0) record.id = nextId;
        nextId = Math.max(nextId, record.id + 1);
        records.add(record);
        return prune();
    }

    /** Re-insert a deleted record at its old place (undo). */
    public void restoreAt(int index, Record record) {
        int at = Math.max(0, Math.min(index, records.size()));
        records.add(at, record);
        nextId = Math.max(nextId, record.id + 1);
    }

    public int indexOf(long id) {
        for (int i = 0; i < records.size(); i++) {
            if (records.get(i).id == id) return i;
        }
        return -1;
    }

    /** Delete one message; returns it, or null when unknown. */
    public Record delete(long id) {
        int i = indexOf(id);
        return i < 0 ? null : records.remove(i);
    }

    /**
     * Clear one chat: every message shown in it goes, including
     * directed messages that were also shown in Channel when
     * clearing Channel (one record, gone everywhere). The
     * All-messages key clears everything. Returns the removed
     * records.
     */
    public List<Record> clearChat(String chatKey) {
        List<Record> removed = new ArrayList<>();
        if (chatKey == null) return removed;
        boolean all = UnreadChats.ALL.equals(chatKey);
        for (int i = records.size() - 1; i >= 0; i--) {
            Record r = records.get(i);
            if (all || chatKey.equals(r.chatKey)
                    || ("*".equals(chatKey) && r.alsoChannel)) {
                removed.add(0, records.remove(i));
            }
        }
        return removed;
    }

    /** Clear the whole history; returns the removed records. */
    public List<Record> clearAll() {
        List<Record> removed = new ArrayList<>(records);
        records.clear();
        return removed;
    }

    /** Messages shown in one chat (All = everything). */
    public int countInChat(String chatKey) {
        if (chatKey == null) return 0;
        if (UnreadChats.ALL.equals(chatKey)) return records.size();
        int n = 0;
        for (Record r : records) {
            if (chatKey.equals(r.chatKey)
                    || ("*".equals(chatKey) && r.alsoChannel)) {
                n++;
            }
        }
        return n;
    }

    /**
     * Unread counts derived from the record flags: per chat
     * plus the All total under {@link UnreadChats#ALL}. Feed
     * straight into UnreadChats.restore so badge, picker and
     * history always agree, across restarts included.
     */
    public Map<String, Integer> unreadCounts() {
        Map<String, Integer> counts = new HashMap<>();
        int total = 0;
        for (Record r : records) {
            if (!r.unread) continue;
            total++;
            Integer n = counts.get(r.chatKey);
            counts.put(r.chatKey, n == null ? 1 : n + 1);
            // Overheard directed also sits in Channel: its
            // unread counts there too (v0.2.37 audit).
            if (r.alsoChannel
                    && !"*".equals(r.chatKey)) {
                Integer c = counts.get("*");
                counts.put("*", c == null ? 1 : c + 1);
            }
        }
        if (total > 0) counts.put(UnreadChats.ALL, total);
        return counts;
    }

    /**
     * Mark a chat read (All marks everything). Returns how
     * many flags changed, so the caller only rewrites the
     * file when something actually changed.
     */
    public int markRead(String chatKey) {
        return markReadCollect(chatKey).size();
    }

    /**
     * Like {@link #markRead} but returns the records that
     * changed, so the caller can queue their log seqs for
     * read-sync to the radio (v0.2.40) and mirror the
     * bubbles exactly.
     */
    public List<Record> markReadCollect(String chatKey) {
        List<Record> changed = new ArrayList<>();
        if (chatKey == null) return changed;
        boolean all = UnreadChats.ALL.equals(chatKey);
        for (Record r : records) {
            if (r.unread && (all || chatKey.equals(r.chatKey)
                    || ("*".equals(chatKey) && r.alsoChannel))) {
                r.unread = false;
                changed.add(r);
            }
        }
        return changed;
    }

    /**
     * Enforce the caps: per chat first (a busy chat prunes its
     * own oldest), then the overall cap. Returns pruned
     * records, oldest first.
     */
    public List<Record> prune() {
        List<Record> pruned = new ArrayList<>();
        Map<String, Integer> perChat = new HashMap<>();
        for (Record r : records) {
            Integer n = perChat.get(r.chatKey);
            perChat.put(r.chatKey, n == null ? 1 : n + 1);
        }
        for (int i = 0; i < records.size();) {
            Record r = records.get(i);
            int n = perChat.get(r.chatKey);
            if (n > MAX_PER_CHAT) {
                perChat.put(r.chatKey, n - 1);
                pruned.add(records.remove(i));
            } else {
                i++;
            }
        }
        while (records.size() > MAX_TOTAL) {
            pruned.add(records.remove(0));
        }
        return pruned;
    }

    // -------------------------------------------------- serialise

    /** The whole history as storable text (header + lines). */
    public String serialize() {
        StringBuilder sb = new StringBuilder();
        sb.append(HEADER).append('\n');
        for (Record r : records) {
            sb.append(r.id).append('\t')
                    .append(r.at).append('\t')
                    .append(escape(r.chatKey)).append('\t')
                    .append(r.alsoChannel ? '1' : '0').append('\t')
                    .append(escape(r.from)).append('\t')
                    .append(escape(r.dst)).append('\t')
                    .append(escape(r.text)).append('\t')
                    .append(escape(r.rawText)).append('\t')
                    .append(escape(r.status)).append('\t')
                    .append(escape(r.failReason)).append('\t')
                    .append(r.mine ? '1' : '0').append('\t')
                    .append(r.ack ? '1' : '0').append('\t')
                    .append(r.viaBt ? '1' : '0').append('\t')
                    .append(r.unread ? '1' : '0').append('\t')
                    .append(r.msgId).append('\t')
                    .append(r.repeatCount).append('\t')
                    .append(r.hasSnr ? '1' : '0').append('\t')
                    .append(r.hasSnr ? Double.toString(r.snr) : "")
                    .append('\t')
                    .append(r.ackState.name()).append('\t')
                    .append(r.ackAt).append('\t')
                    .append(r.ackMaxAttempts).append('\t')
                    .append(escape(r.ackFailReason)).append('\t')
                    .append(r.relayCount).append('\t')
                    .append(escape(r.relayVia)).append('\t')
                    .append(escape(r.relayDetail)).append('\t')
                    .append(escape(r.logSeqs))
                    .append('\n');
        }
        return sb.toString();
    }

    /**
     * Parse stored text for use after a restart. Never throws:
     * corrupt lines are skipped and counted, caps are enforced,
     * and PENDING becomes UNKNOWN (see class doc).
     */
    public static Loaded parse(String stored) {
        Loaded loaded = new Loaded();
        if (stored == null || stored.isEmpty()) return loaded;
        String[] lines = stored.split("\n", -1);
        Set<Long> ids = new HashSet<>();
        int processed = 0;
        for (String line : lines) {
            if (line == null) continue;
            String trimmed = line.trim();
            if (trimmed.isEmpty() || HEADER.equals(trimmed)) {
                continue;
            }
            if (++processed > MAX_LINES) {
                loaded.skipped++;
                continue;
            }
            Record r;
            try {
                r = parseLine(line);
            } catch (RuntimeException e) {
                r = null;
            }
            if (r == null) {
                loaded.skipped++;
                continue;
            }
            if (r.ackState == AckState.PENDING) {
                // The app stopped while waiting: the ACK may or
                // may not have come. Honest UNKNOWN, never a
                // bubble stuck on "waiting" forever.
                r.ackState = AckState.UNKNOWN;
                if (r.failReason.isEmpty()) {
                    r.failReason = AckRetry.unknownLabel();
                }
                if (r.ackFailReason.isEmpty()) {
                    r.ackFailReason = AckRetry.unknownLabel();
                }
            }
            if (!ids.add(r.id)) {
                // Duplicate id (hand-edited/corrupt file):
                // renumber instead of dropping the message.
                r.id = 0;
            }
            loaded.history.add(r);
            ids.add(r.id);
        }
        return loaded;
    }

    private static Record parseLine(String line) {
        String[] f = line.split("\t", -1);
        // 22 fields = pre-v0.2.25; 25 adds relay count/via/
        // detail; 26 adds the radio log seqs (read-sync).
        // Older files load unchanged, newer fields default
        // to none/unknown.
        if (f.length != 22 && f.length != 25 && f.length != 26) {
            return null;
        }
        Record r = new Record();
        r.id = Long.parseLong(f[0].trim());
        r.at = Long.parseLong(f[1].trim());
        if (r.id <= 0 || r.at < 0) return null;
        r.chatKey = field(f[2]);
        if (r.chatKey.isEmpty()) return null;
        r.alsoChannel = flag(f[3]);
        r.from = field(f[4]);
        r.dst = field(f[5]);
        if (r.dst.isEmpty()) r.dst = "*";
        r.text = field(f[6]);
        r.rawText = field(f[7]);
        r.status = field(f[8]);
        r.failReason = field(f[9]);
        r.mine = flag(f[10]);
        r.ack = flag(f[11]);
        r.viaBt = flag(f[12]);
        r.unread = flag(f[13]) && !r.mine;
        r.msgId = Integer.parseInt(f[14].trim());
        r.repeatCount = Math.max(1, Math.min(999,
                Integer.parseInt(f[15].trim())));
        r.hasSnr = flag(f[16]);
        r.snr = r.hasSnr && !f[17].trim().isEmpty()
                ? Double.parseDouble(f[17].trim()) : 0;
        if (Double.isNaN(r.snr) || Double.isInfinite(r.snr)) {
            r.hasSnr = false;
            r.snr = 0;
        }
        try {
            r.ackState = AckState.valueOf(f[18].trim());
        } catch (IllegalArgumentException e) {
            // Unknown state word: keep the message, drop the
            // state rather than the whole record.
            r.ackState = AckState.NONE;
        }
        r.ackAt = Long.parseLong(f[19].trim());
        r.ackMaxAttempts = Math.max(0, Math.min(99,
                Integer.parseInt(f[20].trim())));
        r.ackFailReason = field(f[21]);
        if (f.length >= 25) {
            r.relayCount = Math.max(0, Math.min(999,
                    Integer.parseInt(f[22].trim())));
            r.relayVia = field(f[23]);
            r.relayDetail = field(f[24]);
        }
        if (f.length == 26) {
            // Keep only well-formed seqs; a corrupt field
            // degrades to "unknown", never a lost message.
            r.setLogSeqs(parseSeqCsv(field(f[25])));
        }
        return r;
    }

    private static List<Long> parseSeqCsv(String csv) {
        List<Long> out = new ArrayList<>();
        if (csv == null || csv.isEmpty()) return out;
        for (String token : csv.split(",", -1)) {
            try {
                long seq = Long.parseLong(token.trim());
                if (seq >= 0 && !out.contains(seq)
                        && out.size() < 16) {
                    out.add(seq);
                }
            } catch (NumberFormatException ignored) {
                // Skip corrupt token.
            }
        }
        return out;
    }

    private static boolean flag(String s) {
        return "1".equals(s == null ? "" : s.trim());
    }

    private static String field(String s) {
        String v = unescape(s == null ? "" : s);
        // Surrogate-safe: an emoji straddling the cap is dropped
        // whole, never stored as a lone surrogate half.
        return Jl1Protocol.truncateToChars(v, MAX_FIELD);
    }

    static String escape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '\t': sb.append("\\t"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    static String unescape(String s) {
        if (s == null || s.indexOf('\\') < 0) {
            return s == null ? "" : s;
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                switch (n) {
                    case 't': sb.append('\t'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case '\\': sb.append('\\'); break;
                    default: sb.append(n); break;
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
