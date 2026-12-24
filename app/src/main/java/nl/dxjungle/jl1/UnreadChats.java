package nl.dxjungle.jl1;

import java.util.HashMap;
import java.util.Map;

/**
 * Unread counts for the chat picker, the All-messages overview and
 * the Chats tab badge. Pure Java so the badge rules are unit-tested:
 * a received message only counts when its chat (and the overview)
 * is not on screen; opening a chat clears that chat, opening the
 * overview clears everything it showed. By DX Jungle — dxjungle.nl.
 */
public final class UnreadChats {
    /** Picker key for the chronological all-messages overview. */
    public static final String ALL = "__all__";

    private final Map<String, Integer> counts = new HashMap<>();

    /**
     * Note a received message for {@code chatKey}. {@code visible}
     * means the user is looking at that chat or at the overview, so
     * nothing becomes unread. Otherwise both the chat and the
     * overview gain one unread message.
     */
    public void incoming(String chatKey, boolean visible) {
        if (visible || chatKey == null || ALL.equals(chatKey)) return;
        counts.put(chatKey, count(chatKey) + 1);
        counts.put(ALL, count(ALL) + 1);
    }

    /** Opening one chat clears it and its share of the overview. */
    public void openChat(String chatKey) {
        if (chatKey == null) return;
        if (ALL.equals(chatKey)) {
            counts.clear();
            return;
        }
        int cleared = count(chatKey);
        if (cleared == 0) return;
        counts.remove(chatKey);
        int all = Math.max(0, count(ALL) - cleared);
        if (all == 0) counts.remove(ALL);
        else counts.put(ALL, all);
    }

    /**
     * Replace all counts with the ones derived from the
     * persistent history (v0.2.17), so badge, picker and
     * stored unread flags can never drift apart — across an
     * app restart, a delete or a clear included.
     */
    public void restore(Map<String, Integer> derived) {
        counts.clear();
        if (derived == null) return;
        for (Map.Entry<String, Integer> e : derived.entrySet()) {
            if (e.getKey() != null && e.getValue() != null
                    && e.getValue() > 0) {
                counts.put(e.getKey(), e.getValue());
            }
        }
    }

    public int count(String chatKey) {
        Integer n = counts.get(chatKey);
        return n == null ? 0 : n;
    }

    /** Total unread for the Chats tab badge. */
    public int total() {
        return count(ALL);
    }

    /** Red-dot badge text, capped so chips stay compact. */
    public static String badge(int count) {
        if (count <= 0) return "";
        return "🔴" + (count > 99 ? "99+" : count) + " ";
    }
}
