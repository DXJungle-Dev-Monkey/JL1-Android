package nl.dxjungle.jl1;

/**
 * Chat auto-scroll rules (field finding 2026-12-30: reading
 * back in the chat kept jumping to the last message whenever
 * anything arrived or a status tick re-rendered the list).
 *
 * The chat only follows new messages when the operator is
 * already (nearly) at the bottom, or just sent a message
 * themselves, or (re)opened the chat. Scrolled back, the
 * position stays put and a subtle "new messages" pill counts
 * what landed below; tapping it jumps to the bottom. That
 * also covers reconnect catch-up: a burst of missed messages
 * must never yank a reader away from what they are reading.
 *
 * Pure functions, unit-tested. By DX Jungle — dxjungle.nl.
 */
public final class ChatScrollPolicy {
    private ChatScrollPolicy() { }

    /** How close to the bottom still counts as "at the bottom". */
    public static final int NEAR_BOTTOM_DP = 96;

    public enum Action {
        /** Follow the newest message. */
        SCROLL_TO_BOTTOM,
        /** Stay exactly where the operator is reading. */
        KEEP_POSITION,
        /** Stay, and show the "new messages below" pill. */
        KEEP_POSITION_NEW_BELOW
    }

    /**
     * True when the visible window reaches (nearly) the end of
     * the content. Content that fits the viewport entirely is
     * always "at the bottom" — there is nothing to scroll.
     */
    public static boolean isNearBottom(int scrollY,
                                       int viewportHeightPx,
                                       int contentHeightPx,
                                       int thresholdPx) {
        if (contentHeightPx <= viewportHeightPx) return true;
        int distanceToBottom = contentHeightPx
                - (Math.max(0, scrollY) + viewportHeightPx);
        return distanceToBottom <= Math.max(0, thresholdPx);
    }

    /**
     * Decide what a re-render may do to the scroll position.
     *
     * @param nearBottomBefore position before the re-render
     * @param forceBottom      own message just sent, or the
     *                         chat was (re)opened / switched
     * @param newMessageCount  messages added to this chat
     *                         since the previous render
     *                         (incoming, catch-up, own)
     */
    public static Action decide(boolean nearBottomBefore,
                                boolean forceBottom,
                                int newMessageCount) {
        if (forceBottom || nearBottomBefore) {
            return Action.SCROLL_TO_BOTTOM;
        }
        return newMessageCount > 0
                ? Action.KEEP_POSITION_NEW_BELOW
                : Action.KEEP_POSITION;
    }

    /** Pill label for messages waiting below the fold. */
    public static String indicatorLabel(int count) {
        if (count <= 1) return "↓ 1 new message";
        if (count > 99) return "↓ 99+ new messages";
        return "↓ " + count + " new messages";
    }
}
