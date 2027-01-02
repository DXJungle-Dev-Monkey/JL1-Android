// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Connectionless BBS terminal redraw (v0.2.55-test,
 * DX Jungle — dxjungle.nl): the BBS tab is a fixed
 * terminal screen, not a scrolling log. Every answer
 * rebuilds the whole middle screen — banner header,
 * title, aligned body, footer hint — in classic BBS
 * style, like the DX Jungle BBS itself. LIST is a
 * screen, HELP/USERS/INFO/READ/POSTED each their own,
 * error/timeout a screen with a retry hint, welcome
 * (local menu + cache) the start screen. Debug lines
 * live in a separate log the user can open; they never
 * pollute the screen.
 *
 * Pure logic, host-tested; MainActivity owns views,
 * LEDs, the fixed menu bar and the composer. The wire
 * contract is unchanged (BbsConnectionless).
 */
public final class BbsScreen {

    public enum Kind {
        WELCOME, WAITING, LIST, HELP, USERS, INFO,
        READ, POSTED, ERROR, TIMEOUT, MESSAGE
    }

    /** Inner text width; monospace on a phone. */
    static final int WIDTH = 28;

    public final Kind kind;
    public final String title;
    public final List<String> body;
    public final String footer;
    private final String gateway;

    private BbsScreen(Kind kind, String gateway,
                      String title, List<String> body,
                      String footer) {
        this.kind = kind;
        this.gateway = gateway == null ? "" : gateway;
        this.title = title;
        this.body = body;
        this.footer = footer == null ? "" : footer;
    }

    // ---- screen builders ------------------------------

    public static BbsScreen welcome(String gateway,
            List<BbsConnectionless.Post> cached) {
        List<String> b = new ArrayList<>();
        b.add("Public room via the ether.");
        b.add("No login, no session — one");
        b.add("JL1 message per command.");
        b.add("");
        b.add("[L] LIST    messages");
        b.add("[R] READ    <id>");
        b.add("[P] POST    <text>");
        b.add("[U] USERS   [I] INFO");
        b.add("[N] NEXT    [V] PREV page");
        b.add("[H] HELP");
        b.add("");
        b.add("Free text you type is posted.");
        b.add("ENC off, same frequency as");
        b.add("the gateway (usually 434.750).");
        if (cached != null && !cached.isEmpty()) {
            b.add("");
            b.add("- cached from earlier -");
            for (BbsConnectionless.Post p : cached) {
                b.add(postLine(p));
            }
        }
        return new BbsScreen(Kind.WELCOME, gateway,
                "MAIN MENU", b,
                "LIST for fresh messages");
    }

    public static BbsScreen waiting(String gateway,
                                    String wireCommand) {
        List<String> b = new ArrayList<>();
        b.add(">> " + wireCommand);
        b.add("");
        b.add("On air to " + show(gateway) + " …");
        b.add("Waiting for the gateway");
        b.add("answer (max 60 s).");
        return new BbsScreen(Kind.WAITING, gateway,
                "PLEASE WAIT", b,
                "WAIT = answer pending");
    }

    public static BbsScreen timeout(String gateway,
                                    String wireCommand) {
        List<String> b = new ArrayList<>();
        b.add("✗ No answer from " + show(gateway));
        b.add("  in 60 s.");
        b.add("");
        b.add("Gateway on? Same frequency?");
        b.add("ENC off? In range?");
        if (wireCommand != null
                && !wireCommand.isEmpty()) {
            b.add("");
            b.add("Last command: " + wireCommand);
        }
        return new BbsScreen(Kind.TIMEOUT, gateway,
                "TIMEOUT", b,
                "Refresh resends · LIST retries");
    }

    public static BbsScreen error(String gateway,
                                  String message) {
        List<String> b = new ArrayList<>();
        for (String line : wrap("✗ " + message)) {
            b.add(line);
        }
        return new BbsScreen(Kind.ERROR, gateway,
                "ERROR", b, "LIST · HELP · Refresh");
    }

    /**
     * Build the screen for one gateway answer. LIST page
     * answers may arrive as several messages: the caller
     * accumulates posts + page line for the command
     * cycle and passes them in, so each redraw shows the
     * complete page so far.
     */
    public static BbsScreen fromAnswer(String gateway,
            String wireCommand, String answerText,
            List<BbsConnectionless.Post> cyclePosts,
            String cyclePageLine) {
        String body = stripPrefix(answerText);
        String lower = body.toLowerCase(Locale.ROOT);
        List<BbsConnectionless.Post> posts =
                cyclePosts != null && !cyclePosts.isEmpty()
                        ? cyclePosts
                        : BbsConnectionless.parsePosts(
                                answerText);
        boolean listCmd = wireCommand != null
                && (wireCommand.equals("BBS LIST")
                        || wireCommand.equals("BBS NEXT")
                        || wireCommand.equals("BBS PREV"));
        if (lower.startsWith("error")) {
            return error(gateway, body);
        }
        if (lower.startsWith("posted")) {
            List<String> b = new ArrayList<>();
            b.add("✓ " + body);
            b.add("");
            b.add("Your message is in the");
            b.add("public room.");
            return new BbsScreen(Kind.POSTED, gateway,
                    "MESSAGE POSTED", b,
                    "LIST shows the room");
        }
        if (lower.startsWith("empty")) {
            List<String> b = new ArrayList<>();
            b.add("(the room is empty)");
            b.add("");
            b.add("Be the first monkey:");
            b.add("POST <your message>");
            return new BbsScreen(Kind.LIST, gateway,
                    "MESSAGE LIST", b,
                    "POST <text> · HELP");
        }
        if (listCmd || (posts.size() > 1
                && cyclePageLine != null)) {
            return listScreen(gateway, posts,
                    cyclePageLine);
        }
        if (posts.size() == 1
                && (wireCommand != null
                        && wireCommand.startsWith(
                                "BBS READ"))) {
            BbsConnectionless.Post p = posts.get(0);
            List<String> b = new ArrayList<>();
            b.add("From: " + p.call);
            b.add("");
            for (String line : wrap(p.text)) b.add(line);
            return new BbsScreen(Kind.READ, gateway,
                    "MESSAGE #" + p.id, b,
                    "LIST · NEXT · POST <text>");
        }
        if (!posts.isEmpty()) {
            return listScreen(gateway, posts,
                    cyclePageLine);
        }
        if (lower.startsWith("users")) {
            List<String> b = new ArrayList<>();
            String rest = body.substring(
                    Math.min(body.length(), 6)).trim();
            if (rest.startsWith(":")) {
                rest = rest.substring(1).trim();
            }
            if (rest.isEmpty()) {
                b.add("(nobody seen recently)");
            } else {
                for (String call : rest.split("[, ]+")) {
                    if (!call.isEmpty()) {
                        b.add("🐒 " + call);
                    }
                }
            }
            return new BbsScreen(Kind.USERS, gateway,
                    "USERS ONLINE", b,
                    "LIST · POST <text>");
        }
        if (lower.contains("connectionless")
                || lower.contains("posts=")) {
            List<String> b = new ArrayList<>();
            for (String line : wrap(body)) b.add(line);
            b.add("");
            b.add("Gateway: " + show(gateway));
            b.add("Mode: connectionless");
            b.add("public room, offgrid.");
            return new BbsScreen(Kind.INFO, gateway,
                    "BBS INFO", b, "LIST · USERS · HELP");
        }
        if (lower.startsWith("help")
                || lower.contains("list read")) {
            List<String> b = new ArrayList<>();
            b.add("[L] LIST    messages");
            b.add("[R] READ    <id>");
            b.add("[P] POST    <text>");
            b.add("[U] USERS   [I] INFO");
            b.add("[N] NEXT    [V] PREV page");
            b.add("");
            for (String line : wrap(body)) b.add(line);
            return new BbsScreen(Kind.HELP, gateway,
                    "HELP", b, "LIST to start");
        }
        List<String> b = new ArrayList<>();
        for (String line : wrap(body)) b.add(line);
        return new BbsScreen(Kind.MESSAGE, gateway,
                "GATEWAY", b, "LIST · HELP");
    }

    private static BbsScreen listScreen(String gateway,
            List<BbsConnectionless.Post> posts,
            String pageLine) {
        List<String> b = new ArrayList<>();
        if (posts == null || posts.isEmpty()) {
            b.add("(no messages on this page)");
        } else {
            for (BbsConnectionless.Post p : posts) {
                b.add(postLine(p));
            }
        }
        String footer = "READ <id> · POST <text>";
        if (pageLine != null && !pageLine.isEmpty()) {
            b.add("");
            b.add("- " + pageLine + " -");
            footer = "NEXT/PREV · READ <id>";
        }
        return new BbsScreen(Kind.LIST, gateway,
                "MESSAGE LIST", b, footer);
    }

    /** Aligned "#id CALL: text", wrapped hanging. */
    static String postLine(BbsConnectionless.Post p) {
        String head = "#" + p.id + " " + p.call + ": ";
        List<String> lines = wrap(head + p.text);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) sb.append('\n');
            if (i > 0) sb.append("   ");
            sb.append(lines.get(i));
        }
        return sb.toString();
    }

    /** "BBS page 1/2 NEXT/PREV" inside an answer. */
    public static String pageLineOf(String answerText) {
        if (answerText == null) return null;
        for (String raw : answerText.split("\n")) {
            String line = stripPrefix(raw.trim());
            if (line.toLowerCase(Locale.ROOT)
                    .startsWith("page ")) {
                return line;
            }
        }
        return null;
    }

    static String stripPrefix(String text) {
        if (text == null) return "";
        String t = text.trim();
        if (t.startsWith("BBS ")) t = t.substring(4).trim();
        return t;
    }

    private static String show(String gateway) {
        return gateway == null || gateway.isEmpty()
                ? "(no gateway set)" : gateway;
    }

    /** Word wrap to WIDTH, hard-split long words. */
    static List<String> wrap(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String para : text.split("\n")) {
            String line = "";
            for (String word : para.trim().split("\\s+")) {
                if (word.isEmpty()) continue;
                while (word.length() > WIDTH) {
                    if (!line.isEmpty()) {
                        out.add(line);
                        line = "";
                    }
                    out.add(word.substring(0, WIDTH));
                    word = word.substring(WIDTH);
                }
                if (line.isEmpty()) {
                    line = word;
                } else if (line.length() + 1
                        + word.length() <= WIDTH) {
                    line += " " + word;
                } else {
                    out.add(line);
                    line = word;
                }
            }
            out.add(line);
        }
        while (!out.isEmpty()
                && out.get(out.size() - 1).isEmpty()
                && out.size() > 1) {
            out.remove(out.size() - 1);
        }
        return out;
    }

    // ---- rendering ------------------------------------

    /**
     * Full redraw text: fixed banner header, title bar,
     * body, footer hint. The caller replaces the whole
     * terminal text with this — never appends.
     */
    public String render() {
        StringBuilder sb = new StringBuilder();
        sb.append("╔══════════════════════════════╗\n");
        sb.append("║ 🐒 DX JUNGLE PUBLIC BBS      ║\n");
        sb.append("║ ").append(pad("via " + show(gateway)
                + " · no session")).append(" ║\n");
        sb.append("╠══════════════════════════════╣\n");
        sb.append("║ ").append(pad(title)).append(" ║\n");
        sb.append("╟──────────────────────────────╢\n");
        for (String entry : body) {
            for (String line : entry.split("\n")) {
                sb.append("│ ").append(pad(line))
                        .append(" │\n");
            }
        }
        sb.append("╟──────────────────────────────╢\n");
        sb.append("│ ").append(pad(footer))
                .append(" │\n");
        sb.append("╚══════════════════════════════╝");
        return sb.toString();
    }

    private static String pad(String s) {
        String t = s == null ? "" : s;
        // Emoji/wide glyphs: count code points, the box
        // is decorative; keep it close, never overflow.
        int len = t.codePointCount(0, t.length());
        if (len > WIDTH) {
            int end = t.offsetByCodePoints(0, WIDTH);
            return t.substring(0, end);
        }
        StringBuilder sb = new StringBuilder(t);
        for (int i = len; i < WIDTH; i++) sb.append(' ');
        return sb.toString();
    }
}
