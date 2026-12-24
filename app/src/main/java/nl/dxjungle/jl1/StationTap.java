package nl.dxjungle.jl1;

/**
 * Where tapping a station takes you.
 *
 * Tapping a station — in the Stations list or on a station chip
 * in the chat picker — goes straight to that station's directed
 * chat, ready to send: the composer is targeted at the station
 * and focused (keyboard up). It is not a view-only detour;
 * station details stay available via long-press.
 *
 * Pure functions, unit-tested. By DX Jungle — dxjungle.nl.
 */
public final class StationTap {
    /** Chat keys that are not a station. */
    public static final String BROADCAST = "*";
    /** Same key as {@link UnreadChats#ALL}. */
    public static final String ALL = "__all__";

    public static final class Target {
        /** Chat to open: "*" for Channel, else the station. */
        public String chatKey = BROADCAST;
        /** Where the composer sends: "*" or the station. */
        public String composerDst = BROADCAST;
        /** True for a directed station chat. */
        public boolean directed;
        /** Focus the composer and raise the keyboard. */
        public boolean focusComposer;
        /** Composer hint for this target. */
        public String hint = "Message to all stations…";
    }

    private StationTap() { }

    /**
     * Target for tapping {@code identity} in the Stations list
     * (or Reply in a message's details). Our own callsign heard
     * back (e.g. the radio in the log) has no directed chat with
     * itself, so it lands in Channel, ready to send to all.
     */
    public static Target forStation(String identity, String myCallsign) {
        Target t = new Target();
        String id = identity == null ? "" : identity.trim();
        if (id.isEmpty() || BROADCAST.equals(id)
                || ALL.equalsIgnoreCase(id) || "?".equals(id)) {
            return t; // Channel, no forced keyboard
        }
        if (ChatRouting.sameStation(id, myCallsign)) {
            t.focusComposer = true;
            return t;
        }
        t.chatKey = id;
        t.composerDst = id;
        t.directed = true;
        t.focusComposer = true;
        t.hint = "Message to " + id + "…";
        return t;
    }

    /**
     * Target for tapping a chat-picker chip. Station chips behave
     * exactly like a Stations-list tap (directed chat, composer
     * focused); All messages and Channel just open, without
     * forcing the keyboard over the overview.
     */
    public static Target forChatChip(String chatKey, String myCallsign) {
        if (chatKey == null || BROADCAST.equals(chatKey)
                || ALL.equalsIgnoreCase(chatKey.trim())) {
            Target t = new Target();
            t.chatKey = chatKey == null ? BROADCAST : chatKey;
            t.composerDst = BROADCAST;
            return t;
        }
        return forStation(chatKey, myCallsign);
    }
}
