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
     * radio's (from the extended STATUS answer, full
     * CALL-SSID station identity, e.g. PD1XYZ-7 for the
     * handheld) for routing, is-for-me and own-echo decisions;
     * the app callsign (bare or CALL-SSID, as set in Settings)
     * in Audio mode, and as the graceful fallback while the
     * radio identity is still unknown (older firmware).
     * Canonicalised (-0 dropped) when it parses as an
     * identity.
     */
    public static String effectiveIdentity(boolean bluetoothMode,
                                           String appCallsign,
                                           String radioIdentity) {
        String chosen = bluetoothMode && radioIdentity != null
                && !radioIdentity.trim().isEmpty()
                ? radioIdentity.trim()
                : appCallsign == null ? "" : appCallsign;
        String canonical = Jl1Protocol.normalizeIdentity(chosen);
        return canonical.isEmpty() ? chosen : canonical;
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

    // ------------------------------------- BT send queue / retry policy
    //
    // Field evidence 2026-12-25: short BT messages fine, longer
    // (~28-33 chars, i.e. a multi-chunk GATT frame) failed with
    // "radio refused: Radio could not parse the frame (bad-frame)".
    // A bad-frame answer (type 0x80, seq 0) means the radio never
    // parsed the request, so it cannot have queued anything on
    // air: resending the whole frame is safe and cannot duplicate
    // the message. A plain timeout is the opposite — the radio
    // may have queued it and only the answer got lost — so a
    // timeout is never auto-retried. STATUS_BUSY likewise means
    // "not queued", so a bounded delayed retry is safe there too.
    // There is no app-side message id in the JL1 request payload
    // (the radio assigns the msg id in its answer), so the retry
    // is byte-identical apart from the link seq.

    /** JL1 sends (directed/CQ/quick) allowed to wait in queue. */
    public static final int MAX_QUEUED_SENDS = 8;
    /**
     * Further JL1 sends parked behind a full queue (v0.2.39):
     * queue-full is transient — the radio is simply still
     * working through earlier sends — so a split part that
     * finds the queue full waits here and is promoted in
     * order instead of landing on a manual Resend.
     */
    public static final int MAX_DEFERRED_SENDS = 16;
    /** Identical send tapped again within this window coalesces. */
    public static final long COALESCE_MS = 2500;
    /** Quiet gap between two JL1 sends to the radio. */
    public static final long SEND_PACE_MS = 350;
    /** Automatic whole-frame retries after a bad-frame answer. */
    // Field 2026-12-26: multi-chunk chat frames garbled through
    // all 3 attempts while the radio was busy pushing events;
    // a bad-frame answer proves nothing was queued, so more
    // bounded retries at escalating delays are safe.
    public static final int BAD_FRAME_MAX_RETRIES = 4;
    /**
     * Bad-frame retries for a JL1 chat send (v0.2.39). Field
     * 2026-12-28 (v0.2.38): part 2 of a split message still
     * landed on a manual Resend while the radio was busy
     * with part 1. One path there: while the radio transmits
     * and pushes relay/ACK events over the same Bluetooth
     * module, the next part's frame garbles and answers
     * bad-frame — and 4 retries over ~8 s is far shorter
     * than a TX + ACK-retry + relay cycle. A bad-frame
     * answer proves nothing was queued, so a minutes-long
     * bounded retry cannot duplicate the message.
     */
    public static final int CHAT_BAD_FRAME_MAX_RETRIES = 24;
    /**
     * Automatic retries after the radio answers STATUS_BUSY.
     * Field 2026-12-28: part 2 of a split message was offered
     * while the radio was still transmitting part 1 / waiting
     * out its ACK-retry cycle, and the old budget (2 retries,
     * 1.5 s + 3 s) ran out long before the radio was free —
     * part 2 landed on a manual Resend. BUSY means "not
     * queued", so a long bounded retry cannot duplicate the
     * message; the request parks in the send queue between
     * attempts (FerriteClient), so the SUBSCRIBE renew is
     * never starved while waiting.
     */
    public static final int BUSY_MAX_RETRIES = 36;
    /** Busy budget for non-chat sends (BBS frames keep the
     *  shorter v0.2.38 budget; their ARQ has own timeouts). */
    public static final int BUSY_MAX_RETRIES_OTHER = 10;

    /** True for JL1 sub-ops that put a message on air. */
    public static boolean isJl1SendSubOp(int subOp) {
        return subOp == FerriteLink.JL1_SEND
                || subOp == FerriteLink.JL1_CQ
                || subOp == FerriteLink.JL1_QUICK
                || subOp == FerriteLink.JL1_BBS;
    }

    /**
     * May this request be resent after a bad-frame answer?
     * HELLO keeps its own bounded retry in FerriteClient; AUTH is
     * never auto-retried (PIN lockout caution, even though a
     * bad-frame means the PIN was not parsed); the encryption
     * config (sub-op 4) is never auto-retried either — resending
     * a passphrase could re-trigger the radio's long key
     * derivation (field bug 2026-12-25: radio reset while
     * setting a key), so a garbled key-set is reported and the
     * user retries manually, once. Everything else — JL1 sends
     * above all — retries a bounded number of times.
     */
    /** Bad-frame retry budget for this request kind. */
    public static int badFrameMaxRetries(int type, int jl1SubOp) {
        return type == FerriteLink.JL1
                && isJl1ChatSendSubOp(jl1SubOp)
                ? CHAT_BAD_FRAME_MAX_RETRIES
                : BAD_FRAME_MAX_RETRIES;
    }

    public static boolean shouldRetryBadFrame(int type, int jl1SubOp,
                                              int retriesUsed) {
        if (retriesUsed >= badFrameMaxRetries(type, jl1SubOp)) {
            return false;
        }
        if (type == FerriteLink.AUTH) return false;
        if (type == FerriteLink.HELLO) return false; // own policy
        if (type == FerriteLink.JL1
                && jl1SubOp == FerriteLink.JL1_ENC) return false;
        if (type == FerriteLink.JL1) return true;
        return type == FerriteLink.SUBSCRIBE
                || type == FerriteLink.CMD
                || type == FerriteLink.MORE;
    }

    /**
     * Delay before bad-frame retry {@code retryIndex} (0-based).
     * The grace period doubles as a guard against a stray
     * bad-frame that belonged to an earlier garbled frame: if the
     * real answer arrives during the grace period, the retry is
     * cancelled and nothing is resent.
     */
    public static long badFrameRetryDelayMs(int retryIndex) {
        if (retryIndex <= 0) return 700;
        if (retryIndex == 1) return 1400;
        if (retryIndex == 2) return 2800;
        if (retryIndex == 3) return 4000;
        if (retryIndex == 4) return 6000;
        if (retryIndex == 5) return 8000;
        return 10000;
    }

    /** May this JL1 send be resent after a STATUS_BUSY answer? */
    public static boolean shouldRetryBusy(int type, int jl1SubOp,
                                          int retriesUsed) {
        if (type != FerriteLink.JL1
                || !isJl1SendSubOp(jl1SubOp)) {
            return false;
        }
        int budget = isJl1ChatSendSubOp(jl1SubOp)
                ? BUSY_MAX_RETRIES : BUSY_MAX_RETRIES_OTHER;
        return retriesUsed < budget;
    }

    /**
     * Delay before busy retry {@code retryIndex} (0-based):
     * escalating to a 10 s cap. With BUSY_MAX_RETRIES the
     * automatic waiting totals ~5.5 minutes (v0.2.39;
     * v0.2.38's ~42 s still ran out in the field while the
     * radio worked through TX + ACK retries + a repeater
     * relay of the previous split part) — bounded so a
     * genuinely stuck radio still surfaces a Resend
     * instead of retrying forever, and spaced so the
     * Bluetooth link is never flooded.
     */
    public static long busyRetryDelayMs(int retryIndex) {
        if (retryIndex <= 0) return 1500;
        if (retryIndex == 1) return 2500;
        if (retryIndex == 2) return 3500;
        if (retryIndex == 3) return 5000;
        if (retryIndex == 4) return 7500;
        return 10000;
    }

    /** Total automatic busy waiting, ms (for tests/docs). */
    public static long busyBudgetMs() {
        long total = 0;
        for (int i = 0; i < BUSY_MAX_RETRIES; i++) {
            total += busyRetryDelayMs(i);
        }
        return total;
    }

    /** Chat sends (directed/CQ/quick), not BBS/ENC/status. */
    public static boolean isJl1ChatSendSubOp(int subOp) {
        return subOp == FerriteLink.JL1_SEND
                || subOp == FerriteLink.JL1_CQ
                || subOp == FerriteLink.JL1_QUICK;
    }

    /**
     * Is this radio refusal transient — the radio is busy
     * (transmitting, TX queue full, ACK cycle running) and
     * the message was not queued, so re-offering later is
     * safe and cannot duplicate? STATUS_BUSY always is.
     * Other statuses only when the reason says busy/queue/
     * transmitting/try-again; definitive reasons (too
     * long, ASCII gate, ENC/key, PIN, decoder off, no
     * callsign, invalid destination) never are, whatever
     * else the text contains (v0.2.39: v0.2.38 only
     * auto-retried the literal STATUS_BUSY, so any other
     * busy-flavoured refusal fell straight to Resend).
     */
    public static boolean isTransientRefusal(int status,
                                             String reason) {
        if (status == FerriteLink.STATUS_BUSY) return true;
        if (status == FerriteLink.STATUS_NOT_AUTHORISED
                || status == FerriteLink.STATUS_BAD_ARG
                || status == FerriteLink.STATUS_UNKNOWN_TYPE) {
            return false;
        }
        String low = reason == null ? ""
                : reason.toLowerCase(java.util.Locale.US);
        if (low.isEmpty()) return false;
        String[] definitive = {
                "too long", "too large", "exceeds",
                "over the limit", "ascii", "encrypt",
                "passphrase", "encryption key", "key not",
                "pin", "authoris",
                "authoriz", "decoder off", "decoder is off",
                "not enabled", "disabled", "no callsign",
                "callsign not set", "invalid", "unknown",
                "not found", "unsupported", "update",
                "no key", "wrong"
        };
        for (String d : definitive) {
            if (low.contains(d)) return false;
        }
        String[] transientWords = {
                "busy", "queue full", "queue is full",
                "tx queue", "transmitting", "transmitter",
                "channel busy", "try again", "in progress",
                "occupied", "temporarily", "moment",
                "sending", "wait"
        };
        for (String t : transientWords) {
            if (low.contains(t)) return true;
        }
        return false;
    }

    /**
     * May this JL1 chat send be re-offered automatically
     * after a transient refusal? Same busy budget/counter
     * as STATUS_BUSY parking.
     */
    public static boolean shouldRetryTransient(int type,
            int jl1SubOp, int status, String reason,
            int retriesUsed) {
        return type == FerriteLink.JL1
                && isJl1ChatSendSubOp(jl1SubOp)
                && retriesUsed < BUSY_MAX_RETRIES
                && isTransientRefusal(status, reason);
    }

    /**
     * Pacing before offering the next split part after the
     * radio accepted the previous one (v0.2.39). Acceptance
     * means queued, not transmitted: the radio then still
     * spends seconds on air (plus ACK wait/retries and a
     * possible repeater relay), and offering the next part
     * 350 ms later runs straight into that busy window.
     * Estimate from the previous part's size — a full
     * 64-byte part gets ~7.5 s — bounded 3–12 s. Busy
     * parking remains the safety net when the estimate is
     * short; the STATUS tx byte only reports the last TX
     * state, not queue depth, so it is not a reliable
     * idle signal to gate on.
     */
    public static long splitPartPaceMs(int prevPartUtf8Bytes) {
        long pace = 2500L + 80L * Math.max(0, prevPartUtf8Bytes);
        return Math.max(3000L, Math.min(12000L, pace));
    }

    /**
     * Duplicate-tap coalescing: an identical send still waiting
     * in the queue always merges (beacon repeats under load must
     * not pile up); one already in flight merges only when it
     * was tapped again almost immediately (double tap), so an
     * intentional repeat a few seconds later still sends.
     */
    public static boolean shouldCoalesce(boolean identicalQueued,
                                         boolean identicalInFlight,
                                         long inFlightAgeMs) {
        if (identicalQueued) return true;
        return identicalInFlight && inFlightAgeMs >= 0
                && inFlightAgeMs <= COALESCE_MS;
    }

    /** "queued (2 waiting)" status for the bubble/console. */
    public static String queuedMessage(int waiting) {
        return waiting <= 1 ? "queued (1 waiting)"
                : "queued (" + waiting + " waiting)";
    }

    /** Friendly queue-full refusal (never a raw error). */
    public static String queueFullMessage(int waiting) {
        return "Not sent — send queue full (" + waiting
                + " waiting); wait a moment and resend";
    }

    /**
     * User-friendly text for a failed BT send. Raw protocol
     * strings ("bad-frame", "status 7", hex types) never reach
     * the bubble; the console keeps the technical detail.
     */
    public static String friendlyBtError(int status, String raw) {
        String text = raw == null ? "" : raw.trim();
        String low = text.toLowerCase(java.util.Locale.US);
        if (low.contains("printable ascii")
                || low.contains("must be ascii")
                || low.contains("non-ascii")
                || low.contains("not ascii")) {
            // Old radio firmware gate (pre UTF-8 JL1): the radio
            // refused emoji/accented text. Never show the raw
            // protocol wording; say what to do instead.
            return "Not sent — radio firmware is too old for "
                    + "emoji/accents; update Monkey Talkie "
                    + "firmware, or send plain text";
        }
        if (low.contains("too long")
                || low.contains("too large")
                || low.contains("exceeds")
                || low.contains("over the limit")) {
            // Composed on-air budget: 64 bytes including the
            // radio's identity/location; emoji cost 4 bytes.
            return "Not sent — message too long for the radio: "
                    + "max 64 bytes on air including "
                    + "callsign/location (an emoji counts as 4, "
                    + "an accented letter as 2); shorten it and "
                    + "resend";
        }
        if (status == FerriteLink.STATUS_BUSY
                || low.contains("busy")) {
            return "Not sent — radio is busy transmitting; "
                    + "wait a moment and resend";
        }
        if (status == FerriteLink.STATUS_BAD_FRAME
                || low.contains("bad-frame")
                || low.contains("bad frame")
                || low.contains("could not parse")) {
            return "Not sent — Bluetooth garbled the message; "
                    + "move closer to the radio or reconnect, "
                    + "then resend";
        }
        if (low.contains("disconnect") || low.contains("not connected")) {
            return "Not sent — Monkey Talkie disconnected; "
                    + "reconnect and resend";
        }
        if (low.contains("timeout") || low.contains("no answer")) {
            // Honest: the radio may have queued it already.
            return "No answer from the radio — the message may "
                    + "still be queued on the radio; check before "
                    + "resending";
        }
        if (low.contains("queue full")) return text;
        if (status == FerriteLink.STATUS_NOT_AUTHORISED) {
            return "Not sent — radio asks for its PIN "
                    + "(Settings → Monkey Talkie)";
        }
        if (!text.isEmpty()
                && !low.startsWith("status ")
                && !low.contains("0x")) {
            // A real reason from the radio ("decoder off", ...).
            return text;
        }
        return "Not sent — radio refused ("
                + FerriteLink.statusName(status) + ")";
    }
}
