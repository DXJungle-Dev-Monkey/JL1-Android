// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Connectionless Public BBS (v0.2.54-test, DX Jungle —
 * dxjungle.nl): the public room over normal addressed JL1
 * text messages. No CONNECT/WELCOME handshake, no session,
 * no per-fragment BBS ACKs: the app sends one directed
 * text "BBS LIST" (etc.) to the gateway call and the
 * gateway answers with normal directed texts prefixed
 * "BBS " (LIST page lines are "#<id> <call>: <text>").
 * Presentation (welcome, menu, paging hints, cache) is
 * local to the app; the wire stays plain JL1 chat, so the
 * Monkey Talkie firmware and the JL1 protocol are
 * untouched. The Connected public1 mode stays available
 * as an option for reliable transfer.
 *
 * Pure logic, host-tested; MainActivity owns the radio
 * send route, terminal rendering and LED painting.
 */
public final class BbsConnectionless {

    /** WAIT LED / answer deadline after a command. */
    public static final long WAIT_MS = 60_000L;
    /** ONLINE while a valid answer is this fresh. */
    public static final long ONLINE_MS = 5 * 60_000L;
    /** TX/RX LED activity window. */
    public static final long ACTIVITY_MS = 4_000L;
    /** Identical answers inside this window render once. */
    public static final long DEDUPE_MS = 10 * 60_000L;
    public static final int CACHE_MAX = 50;

    public static final String MODE_CONNECTIONLESS =
            "connectionless";
    public static final String MODE_CONNECTED = "connected";

    private BbsConnectionless() { }

    /** Default mode is connectionless; only an explicit
     *  stored "connected" opts into the session flow. */
    public static boolean isConnectionless(String stored) {
        return !MODE_CONNECTED.equals(stored);
    }

    /**
     * Gateway call from the existing gateway input:
     * "login@19XX01-1" -> "19XX01-1", a bare call stays
     * itself. SSID is part of the identity, never stripped.
     * "" when nothing usable was typed.
     */
    public static String gatewayFromInput(String typed) {
        if (typed == null) return "";
        String t = typed.trim();
        int at = t.lastIndexOf('@');
        if (at >= 0) t = t.substring(at + 1).trim();
        if (t.isEmpty() || t.contains(" ")
                || t.contains("@")) {
            return "";
        }
        return t.toUpperCase(Locale.ROOT);
    }

    /**
     * Translate terminal input into the wire command, or
     * "" when it must not go on air (empty, READ without
     * id, POST without text, local-only BYE/CONNECT).
     * Rules, also shown in the local welcome:
     *   HELP/LIST/USERS/INFO/NEXT/PREV  -> "BBS <verb>"
     *   READ 3 / POST hello             -> "BBS READ 3" …
     *   BBS / BBS LIST / bbs list       -> normalised
     *   WHO -> USERS, MORE -> NEXT, LS -> LIST
     *   any other free text             -> "BBS POST <text>"
     * POST text keeps its case.
     */
    public static String buildCommand(String raw) {
        if (raw == null) return "";
        String t = raw.trim();
        if (t.isEmpty()) return "";
        String[] parts = t.split("\\s+", 2);
        String word = parts[0].toUpperCase(Locale.ROOT);
        String rest = parts.length > 1 ? parts[1].trim() : "";
        if (word.equals("BBS")) {
            if (rest.isEmpty()) return "BBS HELP";
            return buildCommand(rest);
        }
        switch (word) {
            case "HELP": case "LIST": case "USERS":
            case "INFO": case "NEXT": case "PREV":
                return "BBS " + word;
            case "WHO": return "BBS USERS";
            case "MORE": return "BBS NEXT";
            case "LS": return "BBS LIST";
            case "READ":
                return rest.matches("[0-9]+")
                        ? "BBS READ " + rest : "";
            case "POST":
                return rest.isEmpty() ? ""
                        : "BBS POST " + rest;
            case "BYE": case "QUIT": case "EXIT":
            case "CONNECT": case "LOGIN": case "CANCEL":
                return ""; // local-only, caller explains
            default:
                return "BBS POST " + t;
        }
    }

    /** True for input that is meaningful locally only. */
    public static boolean isLocalOnly(String raw) {
        if (raw == null) return false;
        String t = raw.trim().toUpperCase(Locale.ROOT);
        return t.equals("BYE") || t.equals("QUIT")
                || t.equals("EXIT") || t.equals("CONNECT")
                || t.equals("LOGIN") || t.equals("CANCEL");
    }

    public static boolean isPost(String wireCommand) {
        return wireCommand != null
                && wireCommand.startsWith("BBS POST ");
    }

    /**
     * A gateway answer: directed (not broadcast), from the
     * exact gateway identity (SSID included), text either
     * "BBS …" or a LIST page line "#<id> <call>: …".
     * Kept for compatibility; {@link #recognize} is the
     * robust field rule used for hiding from chat.
     */
    public static boolean isAnswer(String from, String gateway,
                                   boolean broadcast,
                                   String text) {
        if (broadcast || from == null || gateway == null
                || gateway.isEmpty() || text == null) {
            return false;
        }
        if (!from.trim().equalsIgnoreCase(gateway.trim())) {
            return false;
        }
        String t = text.trim();
        return t.equals("BBS") || t.startsWith("BBS ")
                || parsePostLine(t) != null;
    }

    /** Why a message is BBS traffic, not chat. */
    public enum Traffic { ANSWER, OWN_COMMAND }

    /** Recognition result with a debug-log reason. */
    public static final class Recognized {
        public final Traffic kind;
        public final String reason;
        /** Effective sender (RP origin unwrapped). */
        public final String from;
        /** Text with relay annotations stripped. */
        public final String text;
        Recognized(Traffic kind, String reason,
                   String from, String text) {
            this.kind = kind; this.reason = reason;
            this.from = from; this.text = text;
        }
    }

    /**
     * Robust BBS-traffic recognition (v0.2.56-test): BBS
     * answers/commands must never land in All messages,
     * chats or unread badges — they belong in the BBS
     * terminal + debug log only.
     *
     * Answer rule: directed (not broadcast), addressed to
     * me or an SSID variant of me, AND (sender is the
     * gateway operator in any SSID/alias form — bare call
     * included — with any "BBS …"/post-line text, OR the
     * text matches the strict answer pattern regardless
     * of sender, so a gateway answering from another
     * identity still lands in the terminal).
     * Own-command rule: from me (any SSID variant),
     * directed, text is a "BBS <verb>…" command.
     * Relay copies are unwrapped first ("[via X h1]"
     * suffix, legacy "RP -- ORIGIN: …"), so a repeated
     * answer/command is recognised too.
     *
     * False-positive boundary: broadcast chat that merely
     * starts with "BBS", directed chat to someone else,
     * and directed chat to me without the strict pattern
     * (e.g. "BBS is leuk") all stay normal chat. The one
     * accepted trade-off: a directed message to me that
     * exactly mimics an answer ("BBS posted #4") is hidden
     * from chat — it stays fully visible in the BBS debug
     * log with sender + reason.
     *
     * @return recognition, or null for normal chat
     */
    public static Recognized recognize(String from,
            String dst, boolean broadcast, String text,
            String gateway, String myIdentity) {
        if (broadcast || text == null
                || myIdentity == null
                || myIdentity.trim().isEmpty()) {
            return null;
        }
        String sender = from == null ? "" : from.trim();
        String dest = dst == null ? "" : dst.trim();
        if (dest.isEmpty() || "*".equals(dest)) return null;
        String body = text.trim();
        boolean relayed = false;
        // Firmware "[via CALL-1 h1]" suffix.
        int viaAt = body.lastIndexOf(" [via ");
        if (viaAt > 0 && body.endsWith("]")) {
            body = body.substring(0, viaAt).trim();
            relayed = true;
        }
        // Legacy RP repeat: origin replaces the repeater.
        RpRepeat.Parsed rp = RpRepeat.parse(body, sender);
        if (rp != null) {
            sender = rp.origin;
            if (!rp.dst.isEmpty()) dest = rp.dst;
            body = rp.text.trim();
            relayed = true;
        }
        String suffix = relayed ? ", relay copy" : "";
        // Own command echo (radio log / own echo / repeat).
        if (ChatRouting.sameOperator(sender, myIdentity)
                && isCommandText(body)) {
            return new Recognized(Traffic.OWN_COMMAND,
                    "own BBS command" + suffix, sender, body);
        }
        if (!ChatRouting.sameOperator(dest, myIdentity)) {
            return null; // not for me: overheard stays chat
        }
        boolean gatewaySender = gateway != null
                && !gateway.trim().isEmpty()
                && ChatRouting.sameOperator(sender, gateway);
        if (gatewaySender && (body.equals("BBS")
                || body.startsWith("BBS ")
                || parsePostLine(body) != null)) {
            return new Recognized(Traffic.ANSWER,
                    "gateway sender (any SSID/alias)"
                            + suffix, sender, body);
        }
        if (isStrictAnswerText(body)) {
            return new Recognized(Traffic.ANSWER,
                    "strict answer pattern" + suffix,
                    sender, body);
        }
        return null;
    }

    /** "BBS HELP|LIST|READ n|POST …|USERS|INFO|NEXT|PREV". */
    public static boolean isCommandText(String text) {
        if (text == null) return false;
        String t = text.trim();
        if (t.equals("BBS")) return true;
        if (!t.startsWith("BBS ")) return false;
        String rest = t.substring(4).trim();
        String verb = rest.split("\\s+", 2)[0]
                .toUpperCase(Locale.ROOT);
        switch (verb) {
            case "HELP": case "LIST": case "USERS":
            case "INFO": case "NEXT": case "PREV":
            case "READ": case "POST":
                return true;
            default:
                return false;
        }
    }

    /**
     * Strict gateway-answer shapes (contract formats):
     * post lines, page/posted/users/error/empty lines,
     * the HELP line and the INFO line. Every non-empty
     * line of a multi-line answer must match.
     */
    public static boolean isStrictAnswerText(String text) {
        if (text == null) return false;
        boolean any = false;
        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            any = true;
            if (parsePostLine(line) != null) continue;
            if (!line.startsWith("BBS ")) return false;
            String body = line.substring(4).trim();
            String lower = body.toLowerCase(Locale.ROOT);
            if (lower.startsWith("page ")
                    || lower.startsWith("posted")
                    || lower.startsWith("users")
                    || lower.startsWith("error")
                    || lower.startsWith("empty")
                    || lower.startsWith("help ")
                    || lower.equals("help")
                    || parsePostLine(body) != null
                    || (lower.contains("posts=")
                            && lower.contains("users="))) {
                continue;
            }
            return false;
        }
        return any;
    }

    /** One cached room post. */
    public static final class Post {
        public final long id;
        public final String call;
        public final String text;
        Post(long id, String call, String text) {
            this.id = id; this.call = call; this.text = text;
        }
        public String render() {
            return "#" + id + " " + call + ": " + text;
        }
        String key() { return id + "|" + call + "|" + text; }
    }

    /** "#12 PD1ABC-7: hello" (optional "BBS " prefix). */
    public static Post parsePostLine(String text) {
        if (text == null) return null;
        String t = text.trim();
        if (t.startsWith("BBS ")) t = t.substring(4).trim();
        if (!t.startsWith("#")) return null;
        int sp = t.indexOf(' ');
        if (sp < 2) return null;
        String idPart = t.substring(1, sp);
        if (!idPart.matches("[0-9]+")) return null;
        String rest = t.substring(sp + 1).trim();
        int colon = rest.indexOf(':');
        if (colon <= 0) return null;
        String call = rest.substring(0, colon).trim();
        String body = rest.substring(colon + 1).trim();
        if (call.isEmpty() || call.contains(" ")
                || body.isEmpty()) {
            return null;
        }
        try {
            return new Post(Long.parseLong(idPart),
                    call.toUpperCase(Locale.ROOT), body);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** All post lines inside one answer message. */
    public static List<Post> parsePosts(String text) {
        List<Post> out = new ArrayList<>();
        if (text == null) return out;
        for (String line : text.split("\n")) {
            Post p = parsePostLine(line);
            if (p != null) out.add(p);
        }
        return out;
    }

    /**
     * Terminal rendering of one gateway answer: strip the
     * wire prefix, mark outcomes, keep LIST lines and the
     * page hint readable. Multi-line answers render
     * line by line.
     */
    public static String formatAnswer(String text) {
        if (text == null) return "";
        StringBuilder sb = new StringBuilder();
        for (String rawLine : text.split("\n")) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            Post p = parsePostLine(line);
            if (p != null) {
                sb.append(p.render());
                continue;
            }
            String body = line.startsWith("BBS ")
                    ? line.substring(4).trim() : line;
            String lower = body.toLowerCase(Locale.ROOT);
            if (lower.startsWith("posted")) {
                sb.append("✓ ").append(body);
            } else if (lower.startsWith("error")) {
                sb.append("✗ ").append(body);
            } else if (lower.startsWith("page ")) {
                sb.append("— ").append(body).append(" —");
            } else if (lower.startsWith("empty")) {
                sb.append("(room is empty — POST "
                        + "the first message)");
            } else {
                sb.append(body);
            }
        }
        return sb.toString();
    }

    /** Local welcome + menu: zero RF, classic BBS feel. */
    public static String welcomeText(String gateway,
                                     String cachedRender) {
        String gw = gateway == null || gateway.isEmpty()
                ? "(set gateway via +)" : gateway;
        StringBuilder sb = new StringBuilder();
        sb.append("╔══ DX JUNGLE PUBLIC BBS ══╗\n");
        sb.append("Connectionless public room via ")
                .append(gw).append(" — no login,\n");
        sb.append("no session: one JL1 message per "
                + "command.\n");
        sb.append("LIST · READ <id> · POST <text> · "
                + "USERS · INFO\n");
        sb.append("NEXT / PREV page · HELP · tap + "
                + "for buttons\n");
        sb.append("Free text you type is posted. "
                + "ENC off, same\n");
        sb.append("frequency as the gateway "
                + "(usually 434.750).");
        if (cachedRender != null
                && !cachedRender.isEmpty()) {
            sb.append("\n— cached from earlier —\n")
                    .append(cachedRender);
        }
        return sb.toString();
    }

    /** LED truth table for connectionless mode. */
    public static final class Leds {
        public final boolean tx, rx, wait, online, timeout;
        Leds(boolean tx, boolean rx, boolean wait,
             boolean online, boolean timeout) {
            this.tx = tx; this.rx = rx; this.wait = wait;
            this.online = online; this.timeout = timeout;
        }
    }

    /**
     * @param lastTxAtMs     last command handed to radio
     * @param lastAnswerAtMs last valid gateway answer
     * @param waitSinceMs    command awaiting answer, 0=none
     * @param timedOut       deadline passed with no answer
     */
    public static Leds leds(long lastTxAtMs,
                            long lastAnswerAtMs,
                            long waitSinceMs,
                            boolean timedOut, long nowMs) {
        boolean waiting = waitSinceMs > 0
                && nowMs - waitSinceMs <= WAIT_MS
                && lastAnswerAtMs < waitSinceMs;
        boolean timeout = timedOut
                || (waitSinceMs > 0 && !waiting
                        && lastAnswerAtMs < waitSinceMs);
        return new Leds(
                recent(lastTxAtMs, nowMs, ACTIVITY_MS),
                recent(lastAnswerAtMs, nowMs, ACTIVITY_MS),
                waiting,
                lastAnswerAtMs > 0
                        && nowMs - lastAnswerAtMs <= ONLINE_MS,
                timeout && !waiting);
    }

    private static boolean recent(long at, long now,
                                  long window) {
        return at > 0 && now >= at && now - at <= window;
    }

    /** Refresh never re-posts: after POST it lists. */
    public static String refreshCommand(String lastWire) {
        if (lastWire == null || lastWire.isEmpty()
                || isPost(lastWire)) {
            return "BBS LIST";
        }
        return lastWire;
    }

    /**
     * Local post cache (LIST/READ results), newest last,
     * deduped by id+call+text, bounded, serialisable to a
     * single prefs string (tab/newline separated, tabs and
     * newlines inside fields flattened on store).
     */
    public static final class Cache {
        private final LinkedHashMap<String, Post> posts =
                new LinkedHashMap<>();

        public void addAll(List<Post> incoming) {
            if (incoming == null) return;
            for (Post p : incoming) {
                posts.remove(p.key());
                posts.put(p.key(), p);
            }
            while (posts.size() > CACHE_MAX) {
                String first = posts.keySet().iterator()
                        .next();
                posts.remove(first);
            }
        }

        public int size() { return posts.size(); }

        public List<Post> posts() {
            return new ArrayList<>(posts.values());
        }

        public String render() {
            StringBuilder sb = new StringBuilder();
            for (Post p : posts.values()) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(p.render());
            }
            return sb.toString();
        }

        public String serialize() {
            StringBuilder sb = new StringBuilder();
            for (Post p : posts.values()) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(p.id).append('\t')
                        .append(flat(p.call)).append('\t')
                        .append(flat(p.text));
            }
            return sb.toString();
        }

        public static Cache deserialize(String stored) {
            Cache c = new Cache();
            if (stored == null || stored.isEmpty()) return c;
            List<Post> list = new ArrayList<>();
            for (String line : stored.split("\n")) {
                String[] f = line.split("\t", 3);
                if (f.length < 3) continue;
                try {
                    list.add(new Post(
                            Long.parseLong(f[0].trim()),
                            f[1], f[2]));
                } catch (NumberFormatException ignored) {
                    // corrupt cache line: skip, never crash
                }
            }
            c.addAll(list);
            return c;
        }

        private static String flat(String s) {
            return s.replace('\t', ' ')
                    .replace('\n', ' ').replace('\r', ' ');
        }
    }

    /** Identical answer rendered once per window. */
    public static final class AnswerDedupe {
        private final Map<String, Long> seen =
                new LinkedHashMap<>();

        /** True when this exact answer is a repeat. */
        public boolean isRepeat(String from, String text,
                                long nowMs) {
            String key = (from == null ? "" : from)
                    + "|" + (text == null ? "" : text.trim());
            Long at = seen.get(key);
            seen.put(key, nowMs);
            while (seen.size() > 64) {
                seen.remove(seen.keySet().iterator().next());
            }
            return at != null && nowMs - at <= DEDUPE_MS;
        }
    }
}
