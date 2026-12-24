package nl.dxjungle.jl1;

/**
 * Which transport every send entry point in the app uses.
 *
 * Field lesson (2026-12-24): manual chat sending over Bluetooth
 * worked on real hardware, but Quick Send, the CQ button and the
 * HELLO/beacon button looked dead in Monkey Talkie mode — they
 * gave no visible feedback outside the Chats tab, so a queued or
 * refused send was indistinguishable from nothing happening.
 * Every entry point now goes through this one decision, so no
 * button can quietly take a different route than manual chat:
 *
 *   - Monkey Talkie (Bluetooth) mode: the binary JL1 request
 *     (type 0x65) — directed chat sub-op 1, broadcast/CQ/HELLO/
 *     beacon sub-op 2, Quick Send sub-op 3 (template index; the
 *     radio prepends its own callsign). Never audio, never a
 *     terminal command.
 *   - Audio mode: the acoustic session exactly as before —
 *     chat/CQ/HELLO frames, Quick Send as broadcast text.
 *
 * The same mode decision also drives the scope panel: in Monkey
 * Talkie mode there is no audio to look at, so the scope +
 * waterfall panel is hidden and no microphone capture runs for
 * it; in Audio mode it stays.
 *
 * Pure Java, unit-tested. By DX Jungle — dxjungle.nl.
 */
public final class SendRouter {
    private SendRouter() { }

    /** Every place in the UI that can transmit. */
    public enum Entry {
        /** Composer in a directed chat. */
        CHAT_DIRECTED,
        /** Composer in Channel / All messages. */
        CHAT_BROADCAST,
        /** "Send CQ" button (Stations tab). */
        CQ,
        /** "Send HELLO" button (Stations tab), one-shot. */
        HELLO,
        /** Periodic HELLO beacon (Stations tab toggle). */
        BEACON,
        /** Quick Send template tap, favourite included. */
        QUICK
    }

    /** The transport a send actually takes. */
    public enum Route {
        /** Binary JL1 sub-op 1: directed send via the radio. */
        BT_DIRECTED(FerriteLink.JL1_SEND),
        /** Binary JL1 sub-op 2: CQ broadcast via the radio. */
        BT_CQ(FerriteLink.JL1_CQ),
        /** Binary JL1 sub-op 3: Quick Send template index. */
        BT_QUICK(FerriteLink.JL1_QUICK),
        /** Acoustic session chat frame (directed or broadcast). */
        AUDIO_CHAT(-1),
        /** Acoustic session CQ frame. */
        AUDIO_CQ(-1),
        /** Acoustic session HELLO frame. */
        AUDIO_HELLO(-1),
        /** Acoustic broadcast chat text "CALL template". */
        AUDIO_QUICK(-1);

        /** Binary JL1 sub-op for Bluetooth routes, -1 for audio. */
        public final int jl1SubOp;

        Route(int jl1SubOp) { this.jl1SubOp = jl1SubOp; }

        public boolean isBluetooth() { return jl1SubOp >= 0; }
    }

    /**
     * The route for one entry point. {@code bluetoothMode} is the
     * Settings connection mode (Monkey Talkie), not whether the
     * link happens to be up right now: in Bluetooth mode a send
     * with the radio disconnected must say so, never fall back
     * to audio behind the user's back.
     */
    public static Route route(Entry entry, boolean bluetoothMode) {
        if (bluetoothMode) {
            switch (entry) {
                case CHAT_DIRECTED: return Route.BT_DIRECTED;
                case QUICK: return Route.BT_QUICK;
                case CHAT_BROADCAST:
                case CQ:
                case HELLO:
                case BEACON:
                default: return Route.BT_CQ;
            }
        }
        switch (entry) {
            case CQ: return Route.AUDIO_CQ;
            case HELLO:
            case BEACON: return Route.AUDIO_HELLO;
            case QUICK: return Route.AUDIO_QUICK;
            case CHAT_DIRECTED:
            case CHAT_BROADCAST:
            default: return Route.AUDIO_CHAT;
        }
    }

    /**
     * The exact text a Bluetooth send carries (v0.2.15, identity
     * in the radio): plain user text only. The app never appends
     * its callsign, grid or GPS in Monkey Talkie mode — the radio
     * composes the on-air text from its own identity (MENU
     * 0 8 6 1), grid/fixed position (MENU 0 6 9) and Send
     * location choice (MENU 0 4 7 7). CQ and HELLO/beacon are
     * just the word; directed and channel chat are the typed
     * text as written; Quick Send carries only the template
     * index, so this returns null for it. Audio mode composition
     * is unchanged and does not go through here.
     */
    public static String btPayloadText(Entry entry, String userText) {
        switch (entry) {
            case CQ: return "CQ";
            case HELLO:
            case BEACON: return "HELLO";
            case QUICK: return null;
            case CHAT_DIRECTED:
            case CHAT_BROADCAST:
            default: return userText == null ? "" : userText.trim();
        }
    }

    /**
     * Whose identity counts as "me": in Monkey Talkie mode the
     * radio's (from the extended STATUS answer) for routing,
     * is-for-me and own-echo decisions; the app callsign in
     * Audio mode, and as the graceful fallback while the radio
     * identity is still unknown (older firmware).
     */
    public static String effectiveIdentity(boolean bluetoothMode,
                                           String appCallsign,
                                           String radioIdentity) {
        if (bluetoothMode && radioIdentity != null
                && !radioIdentity.trim().isEmpty()) {
            return radioIdentity.trim();
        }
        return appCallsign == null ? "" : appCallsign;
    }

    /**
     * App callsign/grid/send-location settings exist only in
     * Audio mode. In Monkey Talkie mode they are hidden (the
     * stored audio-mode values are kept untouched for the way
     * back) and Settings shows the radio's identity read-only.
     */
    public static boolean appIdentitySettingsVisible(
            boolean bluetoothMode) {
        return !bluetoothMode;
    }

    /** Read-only radio identity panel: Monkey Talkie mode only. */
    public static boolean radioIdentityVisible(boolean bluetoothMode) {
        return bluetoothMode;
    }

    /** Scope + waterfall panel: audio only, hidden over Bluetooth. */
    public static boolean scopeVisible(boolean bluetoothMode) {
        return !bluetoothMode;
    }

    /**
     * Microphone capture may only run in Audio mode. In Monkey
     * Talkie mode nothing — decoder or scope — may hold the mic.
     */
    public static boolean audioCaptureAllowed(boolean bluetoothMode) {
        return !bluetoothMode;
    }
}
