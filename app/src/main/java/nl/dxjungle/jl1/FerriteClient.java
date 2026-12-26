package nl.dxjungle.jl1;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Session client for the Ferrite link protocol over Bluetooth
 * (experimental): HELLO, PIN AUTH when the radio asks, SUBSCRIBE to
 * event-log pushes (JL1 messages the radio decoded), LOG_READ seeding
 * + polling as a fallback, and CMD terminal commands with MORE paging.
 * By DX Jungle — dxjungle.nl.
 *
 * One request is outstanding at a time (the Bluetooth module is slow,
 * ~280 B/s at its resting rate); EVENT pushes arrive between answers.
 * Sending JL1 uses the binary JL1 request (type 0x65, HELLO caps
 * bit 8, docs/BT-COMPANION.md): production firmware has no terminal
 * commands (LINE_CMDS is bench-only), so chat/CQ/Quick Send never go
 * through CMD. Firmware without the JL1 cap still receives; sending
 * then asks for a firmware update instead of faking success.
 *
 * Robustness (field evidence 2026-12-25: longer BT messages failed
 * with bad-frame, link unstable backgrounded / under load):
 *
 * - Thread-safe: feed() arrives on the GATT callback thread while
 *   sends and timers run on the UI thread. All state is guarded by
 *   one lock (listener callbacks may re-enter; the lock is
 *   reentrant). Before this, two pumps could race, overwrite
 *   {@code outstanding} and corrupt seq matching.
 * - Bad-frame auto-retry: a bad-frame answer (0x80 seq 0) to a JL1
 *   send/CQ/quick (or SUBSCRIBE/CMD) resends the whole frame up to
 *   {@link SendRouter#BAD_FRAME_MAX_RETRIES} times on the slow
 *   GATT profile, after a grace delay during which a real answer
 *   cancels the retry. Bad-frame means the radio never parsed the
 *   request, so nothing was queued on air and the retry cannot
 *   duplicate the message. Previously only HELLO retried; a JL1
 *   send sat out the full 8 s timeout (starving the SUBSCRIBE
 *   renew past its 10 s expiry) and then surfaced as
 *   "radio refused: ... bad-frame". STATUS_BUSY retries the same
 *   bounded way; a plain timeout never retries (the radio may
 *   have queued the message and only the answer was lost).
 * - Send queue: JL1 sends are bounded
 *   ({@link SendRouter#MAX_QUEUED_SENDS} waiting), one in flight,
 *   paced {@link SendRouter#SEND_PACE_MS} apart, duplicate taps
 *   coalesce onto the queued/in-flight send, and the queue state
 *   is reported via console + {@link Listener#onSendQueue}.
 *   Overflow and every other failure surface as friendly text,
 *   never raw protocol strings.
 * - Keepalive cannot be starved or interleave: requests are
 *   frame-atomic (one outstanding, GattWriteQueue below), the
 *   SUBSCRIBE renew jumps ahead of queued sends, LOG_READ polls
 *   yield to sends and coalesce, and a failed renew re-arms a
 *   bounded early retry instead of waiting for the next cycle.
 * - No silent drops: disconnect fails the outstanding *and* every
 *   queued send callback with a friendly reason (queued bubbles
 *   used to wait forever), and a send while still connecting
 *   says so instead of claiming the firmware is too old.
 * - Encryption key-set is a long, fragile operation (field bug
 *   2026-12-25: entering a passphrase reset the radio — its
 *   50000-round PBKDF2 derivation tripped the MCU watchdog —
 *   and the app cascaded 0x50/0x65 timeouts, GATT status 8,
 *   reconnect + HELLO retry spam). Fixed firmware (4cb66b9d)
 *   derives 8192 rounds in chunks and answers sub-op 4
 *   immediately with [enc_on][has_key][deriving][progress %];
 *   STATUS appends the same 4 bytes. The app polls STATUS
 *   ({@link #KEY_SET_POLL_MS} apart, one outstanding, capped
 *   by {@link #KEY_SET_TIMEOUT_MS}) showing "setting key… %"
 *   until deriving clears, holds renew/log-poll/JL1-send
 *   traffic meanwhile, and is never auto-retried or resent
 *   (bad-frame/busy/timeout/disconnect — resending could
 *   restart the derivation/reset cycle). After an
 *   interruption the next ready session checks the radio ENC
 *   state and reports the verdict instead of resending the
 *   passphrase. Older firmware that answers a bare [0] after
 *   deriving still completes as before.
 */
public class FerriteClient {
    public interface Transport {
        void send(byte[] bytes);

        /**
         * Send one frame on the slow GATT profile (smaller
         * chunks, longer pacing): the bad-frame retry path.
         * Default is a plain send, so existing wiring keeps
         * working; wire this to BtManager.writeSlow for the
         * full effect.
         */
        default void sendSlow(byte[] bytes) { send(bytes); }
    }

    public interface Timer {
        void after(long ms, Runnable r);
    }

    /** Wall clock for queue/coalesce/pacing decisions. */
    public interface Clock {
        long nowMs();
    }

    public interface Listener {
        void onConsole(String line);
        void onStatus(String status);
        /** Session is authorised (or needed no PIN) and subscribed. */
        void onReady(FerriteLink.Hello hello);
        void onAuthNeeded();
        /**
         * A JL1 log entry. {@code live} is false for the seed
         * catch-up batch after (re)connect, true for EVENT pushes
         * and poll finds — the UI sounds at most once for a batch.
         */
        void onJl1Log(FerriteLink.LogRecord record,
                      FerriteLink.Jl1Log jl1, boolean live);
        void onOtherLog(FerriteLink.LogRecord record);
        /**
         * A JL1 STATUS answer (auto-requested once per session,
         * and on the Settings status button): decoder state,
         * frequency and — new firmware — the radio identity,
         * grid and send-location mode, read-only in the UI.
         */
        default void onJl1Status(FerriteLink.Jl1Status status) { }
        /**
         * JL1 send queue changed: {@code waiting} sends queued
         * behind {@code inFlight} (0 or 1) on its way to the
         * radio. UI hook for a "queued (n)" bubble/header state;
         * the console already logs it.
         */
        default void onSendQueue(int waiting, int inFlight) { }
        /**
         * HELLO went unanswered for every bounded attempt: the
         * session is dead even though GATT may still be up.
         * The owner should drop the transport and reconnect
         * once via the backoff ladder (or stop, when the link
         * never became ready) instead of sitting half-open.
         */
        default void onHelloFailed() { }
        /**
         * One raw JL1 BBS frame (0xC response / 0xD ACK)
         * the radio decoded, pushed as EVENT kind 9
         * (CAP_JL1_BBS firmware). Never a chat bubble.
         */
        default void onBbsFrame(byte[] frame) { }
    }

    public interface CommandCallback {
        /** status is a FerriteLink STATUS_*; text is the full output. */
        void onDone(int status, String text);
    }

    /** Normal request timeout (HELLO and key-set differ, below). */
    public static final long REQUEST_TIMEOUT_MS = 8000;
    /**
     * HELLO timeout per attempt. HELLO is a tiny frame; 5 s is
     * generous even on the slow module, and bounding the total
     * (3 attempts + backoff ≈ 19 s worst case, then one clean
     * reconnect via {@link Listener#onHelloFailed}) stops the
     * HELLO retry spam seen after the 2026-12-25 radio reset
     * (was 4 × 8 s per connect, ladder reset on every brief
     * ready, forever).
     */
    public static final long HELLO_TIMEOUT_MS = 5000;
    /**
     * Key-set (JL1 sub-op 4 with a passphrase) overall cap,
     * from sending sub-op 4 until STATUS reports deriving=0.
     * Fixed firmware answers sub-op 4 immediately and derives
     * 8192 PBKDF2 rounds in chunks; the app polls STATUS for
     * progress. 60 s is a generous cap for that poll loop
     * (and for older firmware that only answers after
     * deriving); past it the key-set is interrupted, traffic
     * goes quiet, ENC is checked once — the passphrase is
     * never resent automatically.
     */
    public static final long KEY_SET_TIMEOUT_MS = 60000;
    /** STATUS poll cadence while the radio derives a key. */
    public static final long KEY_SET_POLL_MS = 1000;
    /**
     * Consecutive failed STATUS polls (timeout/refusal) before
     * giving up early instead of riding out the full cap.
     * Polling STATUS is always safe; resending the passphrase
     * is not, and never happens here.
     */
    private static final int KEY_SET_MAX_POLL_FAILURES = 3;
    /** Spacing of post-interruption ENC verdict re-checks. */
    private static final long KEY_CHECK_RETRY_MS = 15000;
    /** Bounded verdict re-checks while still deriving. */
    private static final int KEY_CHECK_MAX_ATTEMPTS = 4;
    /**
     * After a key-set timeout the radio may still be deriving:
     * hold renew/poll/sends this long, then check ENC once.
     */
    private static final long KEY_SET_QUIET_MS = 30000;
    /**
     * Callback status for a key-set that was interrupted
     * (timeout or link drop) before the radio confirmed: the
     * key may or may not be stored; check ENC after reconnect.
     */
    public static final int STATUS_KEY_SET_INTERRUPTED = -2;
    // A bad-frame answer (type 0x80, seq 0) means the radio received
    // bytes it could not parse — the BLE write garbled the frame
    // (field bug 2026-12-24). HELLO is retried a bounded number of
    // times on that answer instead of sitting out the full timeout;
    // the write queue pacing (GattWriteQueue) is the real fix, this
    // is the safety net while the module settles after connect.
    // JL1 sends retry the same way (2026-12-25, SendRouter policy).
    public static final int MAX_HELLO_ATTEMPTS = 3;
    /**
     * Shown when the radio firmware predates binary JL1 (no caps
     * bit 8): receiving/subscribe keep working, sending does not.
     */
    public static final String UPDATE_FIRMWARE_MSG =
            "Update Monkey Talkie firmware to send via Bluetooth "
                    + "(this firmware has no binary JL1 support; "
                    + "receiving still works)";
    /** Backoff before HELLO attempt 2, then 3 (timeout/bad-frame). */
    static long helloRetryDelayMs(int attemptsSoFar) {
        return attemptsSoFar <= 1 ? 1000 : 2500;
    }
    private static final long SUBSCRIBE_RENEW_MS = 8000; // events stop after 10 s quiet
    private static final long SUBSCRIBE_RETRY_MS = 2000;
    private static final int MAX_SUBSCRIBE_RETRIES = 3;
    private static final long LOG_POLL_MS = 15000;

    // Queue priorities: lower goes first, FIFO within a class.
    // The renew must never starve behind user sends (subscription
    // lapses after 10 s quiet); polls yield to everything.
    private static final int PRIO_SESSION = 0; // HELLO/AUTH/seed
    private static final int PRIO_RENEW = 1; // SUBSCRIBE
    private static final int PRIO_SEND = 2; // JL1 send/CQ/quick
    private static final int PRIO_NORMAL = 3; // CMD, JL1 status
    private static final int PRIO_POLL = 4; // LOG_READ poll

    private final Object lock = new Object();
    private final Transport transport;
    private final Timer timer;
    private final Clock clock;
    private final Listener listener;
    private final FerriteLink.Parser parser = new FerriteLink.Parser();
    private final List<Request> queue = new ArrayList<>();
    private final Set<Long> seenLogSeq = new HashSet<>();

    private int nextSeq = 1;
    private Request outstanding;
    private boolean connected;
    private boolean ready;
    private boolean authNeeded;
    private FerriteLink.Hello hello;
    private String pin = "";
    // A refused PIN is never retried automatically (auto-reconnect
    // must not walk into the radio's lockout); only the user saving
    // a PIN in Settings re-arms one manual attempt.
    private boolean autoAuthBlocked;
    private long logTopSeq = -1; // next seq on the radio; -1 unknown
    private long seedTopSeq = -1; // log position at connect; older = history
    // Newest log seq already shown in Chats (-1 = never). Survives
    // reconnects (and, via prefs in MainActivity, app restarts) so
    // the seed on reconnect can catch up on entries logged while
    // disconnected instead of seeding past them (v0.2.10 fix: those
    // messages were visible on the radio but never in the app).
    private long lastDeliveredSeq = -1;
    private int generation; // invalidates timers after disconnect
    private boolean jl1StatusShown; // one auto status line per session
    private FerriteLink.Jl1Status lastJl1Status; // identity etc.
    private long nextSendAt; // pacing gate for the next JL1 send
    private long paceTimerFor = -1; // gate value a timer is armed for
    private int subscribeFailures; // consecutive, caps early retries
    // Key-set interrupted (timeout/disconnect) before the radio
    // confirmed: owe the user one ENC-state verdict after the
    // next ready session. Never resend the passphrase for this.
    private boolean pendingKeySetCheck;
    private boolean keyCheckInFlight; // verdict STATUS issued
    private int keyCheckAttempts; // bounded verdict re-checks
    private long keySetQuietUntilMs; // hold traffic after timeout
    // Key derivation in progress on the radio (sub-op 4 acked
    // with deriving=1): the user callback is parked here while
    // STATUS polls run, so isSettingKey()/the one-config guard
    // and the send/renew holds span the whole derivation, not
    // just the sub-op 4 round trip.
    private boolean keySetPolling;
    private final List<CommandCallback> keySetPollCallbacks =
            new ArrayList<>();
    private boolean keySetPollIsKeySet; // passphrase vs toggle
    private boolean keySetPollDesiredOn;
    private int keySetPollFailures;
    private int keySetProgress = -1; // last reported %, -1 none
    private int nextKeySetId;
    private int activeKeySetId; // enc config sent/polling, 0 none

    private static final class Request {
        int type;
        byte[] payload;
        final List<CommandCallback> callbacks = new ArrayList<>();
        final StringBuilder cmdText = new StringBuilder();
        int priority = PRIO_NORMAL;
        long enqueuedAt;
        int seq;
        int moreRounds;
        int attempts; // sends so far (HELLO bad-frame/timeout retries)
        int attemptToken; // invalidates the timeout of a past attempt
        int badFrames; // bad-frame answers seen while waiting
        int badFrameRetries;
        int busyRetries;
        boolean retryScheduled; // grace period before a resend
        boolean finished;
        int jl1SubOp = -1; // JL1 request sub-op, when type is JL1
        long timeoutMs = REQUEST_TIMEOUT_MS;
        boolean keySet; // JL1_ENC with a passphrase (long KDF)
        boolean encDesiredOn; // JL1_ENC target state
        int keySetId; // JL1_ENC identity for the deadline timer
        // Sub-op 4 acked deriving=1: callbacks parked in the
        // poll state; finish() must not renew or complete yet.
        boolean encPollingStarted;

        Request(int type, byte[] payload, CommandCallback callback) {
            this.type = type;
            this.payload = payload;
            if (callback != null) callbacks.add(callback);
        }

        boolean isJl1Send() {
            return type == FerriteLink.JL1
                    && SendRouter.isJl1SendSubOp(jl1SubOp);
        }
    }

    public FerriteClient(Transport transport, Timer timer, Listener listener) {
        this(transport, timer, System::currentTimeMillis, listener);
    }

    public FerriteClient(Transport transport, Timer timer, Clock clock,
                         Listener listener) {
        this.transport = transport;
        this.timer = timer;
        this.clock = clock;
        this.listener = listener;
    }

    public void setPin(String pin) {
        synchronized (lock) {
            this.pin = pin == null ? "" : pin.trim();
            autoAuthBlocked = false;
        }
    }

    public boolean isAutoAuthBlocked() {
        synchronized (lock) { return autoAuthBlocked; }
    }

    /** Re-try AUTH after the user saved a PIN while connected. */
    public void retryAuth() {
        synchronized (lock) {
            if (!connected || !authNeeded || pin.isEmpty()) return;
            autoAuthBlocked = false; // explicit user action: one attempt
            listener.onConsole("Sending AUTH with the saved PIN…");
            enqueue(new Request(FerriteLink.AUTH,
                    FerriteLink.authPayload(pin), null));
        }
    }

    /** Resume position from a previous session (prefs); -1 = none. */
    public void setResumeLogSeq(long seq) {
        synchronized (lock) { lastDeliveredSeq = seq; }
    }

    /** Newest shown log seq, for MainActivity to persist. */
    public long lastDeliveredSeq() {
        synchronized (lock) { return lastDeliveredSeq; }
    }

    public boolean isReady() {
        synchronized (lock) { return ready; }
    }

    /** Newest JL1 STATUS answer this session, or null. */
    public FerriteLink.Jl1Status lastJl1Status() {
        synchronized (lock) { return lastJl1Status; }
    }

    public boolean isAuthNeeded() {
        synchronized (lock) { return authNeeded; }
    }

    public FerriteLink.Hello hello() {
        synchronized (lock) { return hello; }
    }

    /** JL1 sends waiting in queue (not counting the in-flight one). */
    public int queuedSendCount() {
        synchronized (lock) { return queuedSendsLocked(); }
    }

    /** 1 while a JL1 send is on its way to the radio, else 0. */
    public int inFlightSendCount() {
        synchronized (lock) {
            return outstanding != null && outstanding.isJl1Send()
                    ? 1 : 0;
        }
    }

    private int queuedSendsLocked() {
        int n = 0;
        for (Request r : queue) if (r.isJl1Send()) n++;
        return n;
    }

    private void notifySendQueueLocked() {
        listener.onSendQueue(queuedSendsLocked(),
                outstanding != null && outstanding.isJl1Send()
                        ? 1 : 0);
    }

    /** GATT is up and a writable characteristic was found: say HELLO. */
    public void onTransportReady() {
        synchronized (lock) {
            failAllLocked("Not sent — Monkey Talkie disconnected; "
                    + "reconnect and resend");
            connected = true;
            ready = false;
            authNeeded = false;
            hello = null;
            logTopSeq = -1;
            seedTopSeq = -1;
            seenLogSeq.clear();
            parser.reset();
            jl1StatusShown = false;
            lastJl1Status = null;
            nextSendAt = 0;
            paceTimerFor = -1;
            subscribeFailures = 0;
            keyCheckInFlight = false;
            keySetQuietUntilMs = 0;
            generation++;
            listener.onConsole("Monkey Talkie: sending HELLO…");
            enqueue(new Request(FerriteLink.HELLO,
                    FerriteLink.helloPayload("JL1 Chat"), null));
        }
    }

    public void onTransportDown() {
        synchronized (lock) {
            connected = false;
            ready = false;
            lastJl1Status = null;
            authNeeded = false;
            keyCheckInFlight = false;
            keySetQuietUntilMs = 0;
            generation++;
            parser.reset();
            // Outstanding AND queued: every bubble gets its
            // friendly refusal instead of waiting forever.
            failAllLocked(SendRouter.friendlyBtError(-1,
                    "Bluetooth disconnected"));
        }
    }

    /**
     * Fail outstanding + queued callbacks; caller holds the lock.
     * A key-set caught in the drop is NOT a plain failure: the
     * radio may have stored the key before resetting, so mark
     * the one-time ENC check for the next ready session and
     * tell the caller distinctly — and never resend the
     * passphrase automatically (that is what reset the radio).
     */
    /** Owe one ENC verdict; caller holds the lock. */
    private void markPendingKeySetCheckLocked() {
        if (!pendingKeySetCheck) keyCheckAttempts = 0;
        pendingKeySetCheck = true;
    }

    /** Drop the parked poll state; caller holds the lock. */
    private void clearKeySetPollLocked() {
        keySetPolling = false;
        keySetPollCallbacks.clear();
        keySetPollFailures = 0;
        keySetProgress = -1;
        activeKeySetId = 0;
    }

    private void failAllLocked(String text) {
        List<Request> doomed = new ArrayList<>();
        if (outstanding != null) doomed.add(outstanding);
        doomed.addAll(queue);
        outstanding = null;
        queue.clear();
        if (keySetPolling) {
            // Derivation was running on the radio and its
            // callback is parked outside the queue: same
            // interrupted treatment, never a silent drop and
            // never a resend.
            List<CommandCallback> parked =
                    new ArrayList<>(keySetPollCallbacks);
            boolean wasKeySet = keySetPollIsKeySet;
            clearKeySetPollLocked();
            if (wasKeySet) {
                markPendingKeySetCheckLocked();
                listener.onConsole("Key-set interrupted (link "
                        + "dropped while the radio was deriving) "
                        + "— the key will NOT be resent; ENC "
                        + "state is checked once after reconnect");
                for (CommandCallback cb : parked) {
                    cb.onDone(STATUS_KEY_SET_INTERRUPTED,
                            "Link dropped while setting key "
                                    + "(radio may have restarted) — "
                                    + "reconnecting; will check the "
                                    + "radio ENC state once, key not "
                                    + "resent automatically");
                }
            } else {
                for (CommandCallback cb : parked) {
                    cb.onDone(-1, text);
                }
            }
        }
        for (Request r : doomed) {
            r.finished = true;
            if (r.keySet) {
                markPendingKeySetCheckLocked();
                listener.onConsole("Key-set interrupted (link "
                        + "dropped before the radio confirmed) — "
                        + "the key will NOT be resent; ENC state "
                        + "is checked once after reconnect");
                for (CommandCallback cb : r.callbacks) {
                    cb.onDone(STATUS_KEY_SET_INTERRUPTED,
                            "Link dropped while setting key "
                                    + "(radio may have restarted) — "
                                    + "reconnecting; will check the "
                                    + "radio ENC state once, key not "
                                    + "resent automatically");
                }
            } else {
                for (CommandCallback cb : r.callbacks) {
                    cb.onDone(-1, text);
                }
            }
            r.callbacks.clear();
        }
        activeKeySetId = 0; // no enc config survives the drop
        if (!doomed.isEmpty()) notifySendQueueLocked();
    }

    /**
     * True while a key-set is queued, awaiting sub-op 4, or
     * deriving on the radio with STATUS polls running.
     */
    public boolean isSettingKey() {
        synchronized (lock) { return keySetInFlightLocked(); }
    }

    private boolean keySetInFlightLocked() {
        if (keySetPolling) return true;
        if (outstanding != null && outstanding.keySet) return true;
        for (Request r : queue) if (r.keySet) return true;
        return false;
    }

    private boolean encConfigInFlightLocked() {
        if (keySetPolling) return true;
        if (outstanding != null
                && outstanding.jl1SubOp == FerriteLink.JL1_ENC) {
            return true;
        }
        for (Request r : queue) {
            if (r.jl1SubOp == FerriteLink.JL1_ENC) return true;
        }
        return false;
    }

    /** Raw bytes from the Bluetooth module (GATT callback thread). */
    public void feed(byte[] data) {
        synchronized (lock) {
            List<FerriteLink.Frame> frames = parser.feed(data);
            for (FerriteLink.Frame frame : frames) handle(frame);
        }
    }

    /**
     * Run one terminal command line (CMD + MORE paging). The callback
     * gets the final status and the complete output text.
     */
    public void command(String line, CommandCallback callback) {
        synchronized (lock) {
            if (!connected) {
                if (callback != null) callback.onDone(-1, "Not connected");
                return;
            }
            String trimmed = line == null ? "" : line.trim();
            boolean jl1Line = trimmed.equalsIgnoreCase("jl1")
                    || trimmed.toLowerCase(java.util.Locale.US)
                            .startsWith("jl1 ");
            if (jl1Line && hello != null && hello.hasJl1()) {
                // Binary path: "jl1 status" runs the status sub-op;
                // send/cq/quick live in Chats / Quick Send now.
                if (trimmed.equalsIgnoreCase("jl1 status")) {
                    jl1Request(FerriteLink.JL1_STATUS,
                            FerriteLink::jl1StatusPayload, callback);
                } else if (callback != null) {
                    callback.onDone(FerriteLink.STATUS_REFUSED,
                            "JL1 sending is binary now (no terminal "
                                    + "command): use Chats for a message/CQ "
                                    + "and Quick Send for templates, or type "
                                    + "\"jl1 status\" here");
                }
                return;
            }
            if (hello != null && !hello.hasLineCmds()) {
                if (callback != null) {
                    callback.onDone(FerriteLink.STATUS_REFUSED, jl1Line
                            ? UPDATE_FIRMWARE_MSG
                                    + " — JL1 sending is a binary request, "
                                    + "not a terminal command"
                            : "This firmware build has no terminal commands "
                                    + "(LINE_CMDS is bench-only; JL1 sending "
                                    + "uses the binary JL1 request from "
                                    + "Chats / Quick Send)");
                }
                return;
            }
            // Bench build with LINE_CMDS: terminal stays fully working,
            // including a bench jl1 command when the binary cap is absent.
            enqueue(new Request(FerriteLink.CMD,
                    FerriteLink.cmdPayload(line), callback));
        }
    }

    /** True when the connected radio supports binary JL1 sending. */
    public boolean hasJl1() {
        synchronized (lock) {
            return hello != null && hello.hasJl1();
        }
    }

    /** Directed JL1 message via the radio (binary sub-op 1). */
    public void jl1Send(String dst, String text,
                        CommandCallback callback) {
        synchronized (lock) {
            jl1Request(FerriteLink.JL1_SEND,
                    () -> FerriteLink.jl1SendPayload(dst, text), callback);
        }
    }

    /** JL1 CQ broadcast via the radio (binary sub-op 2). */
    public void jl1Cq(String text, CommandCallback callback) {
        synchronized (lock) {
            jl1Request(FerriteLink.JL1_CQ,
                    () -> FerriteLink.jl1CqPayload(text), callback);
        }
    }

    /** JL1 Quick Send template 1-16 via the radio (sub-op 3). */
    public void jl1Quick(int index, CommandCallback callback) {
        synchronized (lock) {
            jl1Request(FerriteLink.JL1_QUICK,
                    () -> FerriteLink.jl1QuickPayload(index), callback);
        }
    }

    /**
     * Set radio payload encryption (binary sub-op 4, v0.2.21):
     * on/off plus an optional new passphrase (null/empty keeps
     * the key in the radio). Identity/key logic lives in the
     * radio in Bluetooth mode; the app never encrypts app-side
     * there. The passphrase is used for this request only and
     * is not stored by the client.
     *
     * <p>With a passphrase this is the long key-set operation.
     * Fixed firmware answers sub-op 4 immediately with
     * deriving/progress and derives in chunks; the callback
     * only completes once a STATUS poll reports deriving=0
     * (progress shown as "setting key… %"), capped by
     * {@link #KEY_SET_TIMEOUT_MS}. A plain on/off toggle keeps
     * the normal timeout unless the radio reports a derivation
     * running, in which case it is polled out the same way.
     * Renew/log-poll/JL1-send traffic is held meanwhile, and
     * the passphrase is never auto-retried or resent after a
     * disconnect. One encryption config at a time: a second
     * tap while one is in flight or deriving is refused, so
     * the radio can never get two derivations queued back to
     * back.
     */
    public void jl1SetEncryption(boolean on, String passphrase,
                                 CommandCallback callback) {
        synchronized (lock) {
            boolean keySet = passphrase != null
                    && !passphrase.isEmpty();
            if (encConfigInFlightLocked()) {
                listener.onConsole("Encryption config already in "
                        + "flight — second request refused "
                        + "(one key-set at a time)");
                if (callback != null) {
                    callback.onDone(-1, "Already setting key in "
                            + "radio… wait for it to finish");
                }
                return;
            }
            jl1Request(FerriteLink.JL1_ENC,
                    () -> FerriteLink.jl1EncPayload(on, passphrase),
                    callback, keySet, on, -1);
        }
    }

    /** True when the radio supports JL1 BBS frames (sub-op 5). */
    public boolean hasJl1Bbs() {
        synchronized (lock) {
            return hello != null && hello.hasJl1Bbs();
        }
    }

    /**
     * One raw JL1 BBS frame via the radio (sub-op 5):
     * kind 0xB request fragment or 0xD ACK, payload at most
     * 64 bytes. The radio sends it as its own callsign;
     * fragmentation/ARQ lives in BbsRadio.Transport.
     * Refused here (never sent) when the firmware has no
     * CAP_JL1_BBS, so old firmware sees no unknown sub-op.
     */
    public void jl1BbsFrame(int kind, String dst, int msgId,
                            int fragIndex, int fragCount,
                            int flags, byte[] payload,
                            CommandCallback callback) {
        synchronized (lock) {
            if (hello != null && !hello.hasJl1Bbs()) {
                // Caps bit 16 absent: old firmware must never
                // see sub-op 5, whatever else it supports.
                if (callback != null) {
                    callback.onDone(
                            FerriteLink.STATUS_REFUSED,
                            "This Monkey Talkie firmware "
                                    + "is too old for BBS via "
                                    + "radio: update it to a "
                                    + "JL1 Chat Edition with JL1 "
                                    + "BBS frames (caps bit 16)");
                }
                return;
            }
            jl1Request(FerriteLink.JL1_BBS,
                    () -> FerriteLink.jl1BbsPayload(kind, dst,
                            msgId, fragIndex, fragCount,
                            flags, payload),
                    callback);
        }
    }

    /** JL1 decoder status via the radio (binary sub-op 0). */
    public void jl1Status(CommandCallback callback) {
        synchronized (lock) {
            jl1Request(FerriteLink.JL1_STATUS,
                    FerriteLink::jl1StatusPayload, callback);
        }
    }

    private interface PayloadFactory { byte[] build(); }

    /** Caller holds the lock. */
    private void jl1Request(int subOp, PayloadFactory factory,
                            CommandCallback callback) {
        jl1Request(subOp, factory, callback, false, false, -1);
    }

    /**
     * Caller holds the lock. {@code keySet} = long KDF wait;
     * {@code priorityOverride} -1 = default for the sub-op
     * (STATUS key-set polls jump queued sends, which are held
     * while the radio derives).
     */
    private void jl1Request(int subOp, PayloadFactory factory,
                            CommandCallback callback,
                            boolean keySet, boolean encDesiredOn,
                            int priorityOverride) {
        if (!connected) {
            if (callback != null) {
                callback.onDone(-1, SendRouter.friendlyBtError(-1,
                        "Not connected"));
            }
            return;
        }
        if (hello == null) {
            // Connected at GATT level, HELLO not answered yet:
            // saying "update firmware" here (the old text) sent
            // users chasing a firmware update for a link that
            // was simply still starting.
            if (callback != null) {
                callback.onDone(-1, "Not sent — still connecting "
                        + "to Monkey Talkie; try again in a moment");
            }
            return;
        }
        if (!hello.hasJl1()) {
            // Old firmware: no binary JL1 cap. Receiving/subscribe
            // are unaffected; only sending needs the update.
            if (callback != null) {
                callback.onDone(FerriteLink.STATUS_REFUSED,
                        UPDATE_FIRMWARE_MSG);
            }
            return;
        }
        byte[] payload;
        try {
            payload = factory.build();
        } catch (IllegalArgumentException e) {
            if (callback != null) {
                // Never raw ("text too long"): the friendly text
                // explains the 64-byte on-air budget / emoji cost.
                callback.onDone(FerriteLink.STATUS_BAD_ARG,
                        SendRouter.friendlyBtError(
                                FerriteLink.STATUS_BAD_ARG,
                                e.getMessage()));
            }
            return;
        }
        Request request = new Request(FerriteLink.JL1, payload, callback);
        request.jl1SubOp = subOp;
        request.keySet = keySet;
        request.encDesiredOn = encDesiredOn;
        if (subOp == FerriteLink.JL1_ENC) {
            request.keySetId = ++nextKeySetId;
        }
        if (keySet) request.timeoutMs = KEY_SET_TIMEOUT_MS;
        request.priority = priorityOverride >= 0 ? priorityOverride
                : SendRouter.isJl1SendSubOp(subOp)
                        ? PRIO_SEND : PRIO_NORMAL;
        if (request.isJl1Send()) {
            // Duplicate taps / beacon repeats coalesce onto the
            // identical queued or just-sent request: both bubbles
            // get the same result, the radio gets it once.
            Request twin = findTwinLocked(request);
            if (twin != null) {
                twin.callbacks.addAll(request.callbacks);
                listener.onConsole("JL1 send already "
                        + (twin == outstanding ? "in flight"
                                : "queued")
                        + "; duplicate tap merged ("
                        + SendRouter.queuedMessage(
                                Math.max(1, queuedSendsLocked()))
                        + ")");
                notifySendQueueLocked();
                return;
            }
            int waiting = queuedSendsLocked();
            if (waiting >= SendRouter.MAX_QUEUED_SENDS) {
                listener.onConsole("JL1 send refused: queue full ("
                        + waiting + " waiting)");
                if (callback != null) {
                    callback.onDone(-1,
                            SendRouter.queueFullMessage(waiting));
                }
                return;
            }
            int ahead = waiting + inFlightSendCount();
            enqueue(request);
            if (ahead > 0) {
                listener.onConsole("JL1 send "
                        + SendRouter.queuedMessage(ahead)
                        + " — one at a time to the radio");
            }
        } else {
            enqueue(request);
        }
        notifySendQueueLocked();
    }

    /** Identical send already queued/in flight, per coalesce policy. */
    private Request findTwinLocked(Request candidate) {
        long now = clock.nowMs();
        for (Request r : queue) {
            if (r.isJl1Send() && r.jl1SubOp == candidate.jl1SubOp
                    && Arrays.equals(r.payload, candidate.payload)
                    && SendRouter.shouldCoalesce(true, false, 0)) {
                return r;
            }
        }
        Request r = outstanding;
        if (r != null && r.isJl1Send()
                && r.jl1SubOp == candidate.jl1SubOp
                && Arrays.equals(r.payload, candidate.payload)
                && SendRouter.shouldCoalesce(false, true,
                        now - r.enqueuedAt)) {
            return r;
        }
        return null;
    }

    // ------------------------------------------------------------ plumbing

    /**
     * Caller holds the lock. Event-log pushes always; raw
     * JL1 BBS frames too when the firmware offers them.
     */
    private int subscribeMaskLocked() {
        int mask = FerriteLink.SUB_LOG;
        if (hello != null && hello.hasJl1Bbs()) {
            mask |= FerriteLink.SUB_BBS;
        }
        return mask;
    }

    /** Caller holds the lock. Priority insertion, stable FIFO. */
    private void enqueue(Request request) {
        // Periodic keepalive/poll requests must not pile up behind a
        // slow Bluetooth link: one copy (queued or outstanding) is
        // enough, extra copies only produce stale answers.
        if (request.type == FerriteLink.SUBSCRIBE
                || request.type == FerriteLink.LOG_READ) {
            if (outstanding != null
                    && outstanding.type == request.type) return;
            for (Request queued : queue) {
                if (queued.type == request.type) return;
            }
        }
        if (request.type == FerriteLink.HELLO
                || request.type == FerriteLink.AUTH) {
            request.priority = PRIO_SESSION;
        } else if (request.type == FerriteLink.SUBSCRIBE) {
            request.priority = PRIO_RENEW;
        }
        request.enqueuedAt = clock.nowMs();
        int at = queue.size();
        for (int i = 0; i < queue.size(); i++) {
            if (queue.get(i).priority > request.priority) {
                at = i;
                break;
            }
        }
        queue.add(at, request);
        pump();
    }

    /** Caller holds the lock. */
    private void pump() {
        if (!connected || outstanding != null || queue.isEmpty()) return;
        Request head = queue.get(0);
        if (head.isJl1Send() && keySetPolling) {
            // Radio is deriving a key: hold JL1 sends (they
            // would go out under the old/no key or be refused)
            // until deriving clears. STATUS polls jump ahead
            // (PRIO_SESSION) and completion pumps the queue.
            return;
        }
        if (head.isJl1Send()) {
            long now = clock.nowMs();
            if (now < nextSendAt) {
                // Pacing between sends: arm one timer for this
                // gate; a higher-priority renew enqueued meanwhile
                // still goes first (it becomes the head).
                if (paceTimerFor != nextSendAt) {
                    paceTimerFor = nextSendAt;
                    final int gen = generation;
                    timer.after(nextSendAt - now, () -> {
                        synchronized (lock) {
                            if (gen != generation) return;
                            paceTimerFor = -1;
                            pump();
                        }
                    });
                }
                return;
            }
        }
        queue.remove(0);
        outstanding = head;
        send(head, false);
        notifySendQueueLocked();
    }

    /** Caller holds the lock. */
    private void send(Request request, boolean slow) {
        request.attempts++;
        final int token = ++request.attemptToken;
        request.seq = nextSeq;
        nextSeq = (nextSeq + 1) & 0xFF;
        if (nextSeq == 0) nextSeq = 1;
        byte[] frame = FerriteLink.buildFrame(
                request.type, request.seq, request.payload);
        final int gen = generation;
        final Request sent = request;
        // Arm the key-set cap and say "setting key…" BEFORE
        // handing bytes to the transport: a fast answer must
        // never be processed (deriving/completed) before the
        // state and status that describe it exist.
        if (request.jl1SubOp == FerriteLink.JL1_ENC
                && request.attempts == 1) {
            // Overall key-set cap from here: covers both the
            // sub-op 4 answer wait (older firmware derives
            // before answering) and the STATUS poll loop
            // (fixed firmware answers immediately, deriving=1).
            activeKeySetId = request.keySetId;
            final int id = request.keySetId;
            timer.after(KEY_SET_TIMEOUT_MS, () -> {
                synchronized (lock) {
                    if (gen != generation) return;
                    onKeySetDeadlineLocked(id);
                }
            });
        }
        if (request.keySet) {
            listener.onConsole("Setting key in radio… the radio "
                    + "derives the key in chunks and reports "
                    + "progress — keep the phone close");
            listener.onStatus("🔒 Setting key in radio…");
        }
        if (slow) transport.sendSlow(frame);
        else transport.send(frame);
        long timeoutMs = request.type == FerriteLink.HELLO
                ? HELLO_TIMEOUT_MS : request.timeoutMs;
        timer.after(timeoutMs, () -> {
            synchronized (lock) {
                if (gen != generation || outstanding != sent
                        || sent.attemptToken != token
                        || sent.finished) return;
                onTimeoutLocked(sent);
            }
        });
    }

    // ------------------------------------------------- key-set polling
    // Fixed firmware answers sub-op 4 immediately with
    // deriving/progress; the derivation then runs in chunks on
    // the radio and STATUS (same 4 bytes appended) is polled
    // until deriving clears. All caller-holds-the-lock.

    /** "setting key… %" status (+ console on change). */
    private void showKeySetProgressLocked() {
        int pct = Math.max(0, keySetProgress);
        listener.onStatus("🔒 Setting key in radio… " + pct + "%");
    }

    /**
     * Sub-op 4 acked with deriving=1: park the user callback
     * and start polling STATUS. The request itself is finished
     * by the caller (encPollingStarted suppresses the renew
     * and the active-id clear in finish()).
     */
    private void startKeySetPollLocked(Request request,
                                       FerriteLink.Jl1Answer answer) {
        keySetPolling = true;
        keySetPollCallbacks.clear();
        keySetPollCallbacks.addAll(request.callbacks);
        request.callbacks.clear();
        request.encPollingStarted = true;
        keySetPollIsKeySet = request.keySet;
        keySetPollDesiredOn = request.encDesiredOn;
        keySetPollFailures = 0;
        keySetProgress = answer.encProgress;
        listener.onConsole("Radio is deriving the key… "
                + Math.max(0, keySetProgress)
                + "% (polling STATUS, key not resent)");
        showKeySetProgressLocked();
        scheduleKeySetPollLocked(request.keySetId);
    }

    /** One STATUS poll, then re-arm from its callback. */
    private void scheduleKeySetPollLocked(int id) {
        final int gen = generation;
        timer.after(KEY_SET_POLL_MS, () -> {
            synchronized (lock) {
                if (gen != generation || !keySetPolling
                        || activeKeySetId != id || !connected) {
                    return;
                }
                jl1Request(FerriteLink.JL1_STATUS,
                        FerriteLink::jl1StatusPayload,
                        (status, text) -> {
                            synchronized (lock) {
                                if (!keySetPolling
                                        || activeKeySetId != id) {
                                    return; // completed/interrupted
                                }
                                if (status
                                        != FerriteLink.STATUS_OK) {
                                    keySetPollFailures++;
                                    if (keySetPollFailures
                                            >= KEY_SET_MAX_POLL_FAILURES) {
                                        interruptKeySetPollLocked(
                                                "Radio stopped "
                                                + "answering STATUS "
                                                + "while setting key",
                                                "No answer from the "
                                                + "radio while setting "
                                                + "key — it may still "
                                                + "be deriving or may "
                                                + "have restarted. Key "
                                                + "was not resent; "
                                                + "check the ENC state "
                                                + "in Settings before "
                                                + "trying again");
                                        return;
                                    }
                                } else {
                                    keySetPollFailures = 0;
                                }
                                scheduleKeySetPollLocked(id);
                            }
                        }, false, false, PRIO_SESSION);
            }
        });
    }

    /**
     * A STATUS answer reported deriving=0: validate the final
     * ENC state and complete the parked callback. Renew the
     * subscription once (it was held during the derivation);
     * the STATUS request's finish() pumps it.
     */
    private void completeKeySetPollLocked(boolean encOn,
                                          boolean hasKey) {
        List<CommandCallback> callbacks =
                new ArrayList<>(keySetPollCallbacks);
        boolean wasKeySet = keySetPollIsKeySet;
        boolean desiredOn = keySetPollDesiredOn;
        clearKeySetPollLocked();
        pendingKeySetCheck = false;
        if (connected && ready) {
            enqueue(new Request(FerriteLink.SUBSCRIBE,
                    FerriteLink.subscribePayload(
                            subscribeMaskLocked(), true), null));
        }
        int status;
        String text;
        if (wasKeySet && !hasKey) {
            status = FerriteLink.STATUS_REFUSED;
            text = "Key not set — radio finished deriving but "
                    + "reports no key; set the key again in "
                    + "Settings";
            listener.onConsole("Key-set done deriving but radio "
                    + "reports no key — not stored");
        } else if (encOn != desiredOn) {
            status = FerriteLink.STATUS_REFUSED;
            text = "Radio encryption is " + (encOn ? "on" : "off")
                    + ", not " + (desiredOn ? "on" : "off")
                    + " as requested — check Settings";
            listener.onConsole("Key-set done deriving; radio ENC "
                    + (encOn ? "on" : "off") + " (wanted "
                    + (desiredOn ? "on" : "off") + ")");
        } else {
            status = FerriteLink.STATUS_OK;
            text = "encryption setting saved in radio";
            listener.onConsole("Key set in radio ✓ deriving done "
                    + "(100%), radio ENC " + (encOn ? "on" : "off")
                    + (hasKey ? " · key set in radio" : ""));
        }
        for (CommandCallback cb : callbacks) cb.onDone(status, text);
    }

    /** Quiet period, then renew + one ENC verdict check. */
    private void scheduleKeySetQuietCheckLocked() {
        final int gen = generation;
        timer.after(KEY_SET_QUIET_MS, () -> {
            synchronized (lock) {
                if (gen != generation || !connected || !ready) {
                    return;
                }
                enqueue(new Request(FerriteLink.SUBSCRIBE,
                        FerriteLink.subscribePayload(
                                subscribeMaskLocked(), true), null));
                maybeKeyCheckLocked();
                pump();
            }
        });
    }

    /**
     * Interrupt a polling key-set (cap reached / polls failing):
     * never resend the passphrase, hold traffic for the quiet
     * period, then check ENC once. Caller holds the lock.
     */
    private void interruptKeySetPollLocked(String consoleText,
                                           String callbackText) {
        List<CommandCallback> callbacks =
                new ArrayList<>(keySetPollCallbacks);
        boolean wasKeySet = keySetPollIsKeySet;
        clearKeySetPollLocked();
        if (wasKeySet) markPendingKeySetCheckLocked();
        keySetQuietUntilMs = clock.nowMs() + KEY_SET_QUIET_MS;
        nextSendAt = Math.max(nextSendAt, keySetQuietUntilMs);
        listener.onConsole(consoleText + " — key NOT resent, "
                + "ENC state checked once shortly / after "
                + "reconnect");
        for (CommandCallback cb : callbacks) {
            cb.onDone(wasKeySet ? STATUS_KEY_SET_INTERRUPTED : -1,
                    callbackText);
        }
        scheduleKeySetQuietCheckLocked();
        pump();
    }

    /**
     * Overall key-set cap reached. Polling phase: interrupt the
     * poll loop. Sub-op 4 still unanswered (older firmware
     * deriving before answering, or a reset): same interrupted
     * treatment as the request timeout. A toggle that already
     * completed, or a stale id, is a no-op.
     */
    private void onKeySetDeadlineLocked(int id) {
        if (id == 0 || id != activeKeySetId) return;
        if (keySetPolling) {
            interruptKeySetPollLocked(
                    "Setting key timed out after "
                            + (KEY_SET_TIMEOUT_MS / 1000)
                            + " s (radio still deriving at "
                            + Math.max(0, keySetProgress) + "%)",
                    "Setting key timed out — the radio may still "
                            + "be deriving it. Key was not resent; "
                            + "check the ENC state in Settings "
                            + "before trying again");
            return;
        }
        Request sent = outstanding;
        if (sent != null && sent.keySet && sent.keySetId == id
                && !sent.finished) {
            interruptKeySetRequestLocked(sent);
        }
    }

    /**
     * Sub-op 4 with a passphrase went unanswered for the whole
     * cap: radio may still be deriving, may have stored the
     * key, or may have reset. Never resend; quiet period, then
     * one ENC check. Caller holds the lock.
     */
    private void interruptKeySetRequestLocked(Request sent) {
        markPendingKeySetCheckLocked();
        keySetQuietUntilMs = clock.nowMs() + KEY_SET_QUIET_MS;
        nextSendAt = Math.max(nextSendAt, keySetQuietUntilMs);
        listener.onConsole("No answer while setting key "
                + "(timeout after "
                + (KEY_SET_TIMEOUT_MS / 1000) + " s) — radio "
                + "may still be deriving or may have "
                + "restarted; key NOT resent, ENC state "
                + "checked once shortly / after reconnect");
        finish(sent, STATUS_KEY_SET_INTERRUPTED,
                "No answer while setting key — the radio may "
                        + "still be deriving it or may have "
                        + "restarted. Key was not resent; "
                        + "check the ENC state in Settings "
                        + "before trying again");
        scheduleKeySetQuietCheckLocked();
    }

    /** Caller holds the lock. */
    private void onTimeoutLocked(Request sent) {
        if (sent.keySet) {
            interruptKeySetRequestLocked(sent);
            return;
        }
        if (sent.type == FerriteLink.HELLO
                && sent.attempts < MAX_HELLO_ATTEMPTS) {
            // Field bug 2026-12-24: a second connect's HELLO got
            // no answer at all (module still settling). Retry
            // the same request, bounded, with backoff — the
            // queue and any session state stay untouched, so a
            // late answer to this attempt (old seq) is ignored
            // as a duplicate and no second session/subscription
            // can start. Bounded at 3 attempts (2026-12-25:
            // 4 x 8 s per connect fed the reconnect storm).
            scheduleRetryLocked(sent,
                    helloRetryDelayMs(sent.attempts),
                    sent.attempts > 1,
                    "Monkey Talkie link: no answer to HELLO "
                            + "(timeout)");
            return;
        }
        listener.onConsole("Monkey Talkie link: no answer to type 0x"
                + Integer.toHexString(sent.type) + " (timeout)"
                + (sent.type == FerriteLink.HELLO
                        ? " after " + MAX_HELLO_ATTEMPTS
                                + " HELLO attempts — reconnecting "
                                + "once via backoff, keep the phone "
                                + "close to the radio"
                        : "")
                + (sent.badFrames > 0
                        ? " — radio answered bad-frame "
                                + sent.badFrames
                                + "x, BLE writes are garbling frames"
                        : ""));
        // A JL1 send timeout is never auto-retried: the radio may
        // have queued it and only the answer was lost.
        boolean helloDead = sent.type == FerriteLink.HELLO;
        finish(sent, -1, sent.badFrames > 0
                ? SendRouter.friendlyBtError(
                        FerriteLink.STATUS_BAD_FRAME, "bad-frame")
                : helloDead
                        ? "No answer to HELLO after "
                                + MAX_HELLO_ATTEMPTS + " attempts "
                                + "(timeout) — try reconnecting"
                        : SendRouter.friendlyBtError(-1, "timeout"));
        if (helloDead) {
            // Session dead though GATT may be up: owner drops
            // the transport and reconnects once via backoff
            // instead of sitting half-open / retrying forever.
            ready = false;
            listener.onHelloFailed();
        }
    }

    /**
     * Resend the outstanding request after a grace delay (bad-frame
     * or busy). The running timeout is invalidated; if the real
     * answer arrives during the grace period the retry is
     * cancelled by the finished/outstanding check, so a stray
     * bad-frame from an earlier garbled frame cannot duplicate a
     * message the radio actually queued. Caller holds the lock.
     */
    private void scheduleRetryLocked(Request request, long delayMs,
                                     boolean slow, String why) {
        request.retryScheduled = true;
        request.attemptToken++; // invalidate the running timeout
        final int gen = generation;
        listener.onConsole(why + " — retrying "
                + (slow ? "slower " : "")
                + "(attempt " + (request.attempts + 1) + ")…");
        timer.after(delayMs, () -> {
            synchronized (lock) {
                if (gen != generation || outstanding != request
                        || request.finished) return;
                request.retryScheduled = false;
                send(request, slow);
            }
        });
    }

    /** Caller holds the lock. */
    private void finish(Request request, int status, String text) {
        if (request.finished) return;
        request.finished = true;
        if (outstanding == request) outstanding = null;
        if (request.isJl1Send()) {
            nextSendAt = clock.nowMs() + SendRouter.SEND_PACE_MS;
        }
        if (request.jl1SubOp == FerriteLink.JL1_ENC
                && !request.encPollingStarted
                && activeKeySetId == request.keySetId) {
            // Enc config fully done (or refused/interrupted):
            // the deadline timer for it becomes a no-op. While
            // polling, the id stays active until deriving
            // clears or the cap interrupts.
            activeKeySetId = 0;
            keySetProgress = -1;
        }
        if (request.keySet && connected && ready
                && !request.encPollingStarted
                && status != STATUS_KEY_SET_INTERRUPTED) {
            // The subscription lapsed while the radio derived
            // the key (renew was held, not queued): renew it
            // now, once, ahead of queued sends. While polling,
            // completeKeySetPollLocked renews instead; on an
            // interrupted key-set the quiet-period timer does
            // this — the radio may still be busy.
            enqueue(new Request(FerriteLink.SUBSCRIBE,
                    FerriteLink.subscribePayload(
                            subscribeMaskLocked(), true), null));
        }
        if (request.type == FerriteLink.SUBSCRIBE) {
            if (status == FerriteLink.STATUS_OK) {
                subscribeFailures = 0;
            } else if (connected && ready
                    && subscribeFailures < MAX_SUBSCRIBE_RETRIES) {
                // Renew failed: do not wait for the next 8 s cycle
                // while the subscription lapses — re-arm early,
                // bounded, coalesced by enqueue().
                subscribeFailures++;
                final int gen = generation;
                timer.after(SUBSCRIBE_RETRY_MS, () -> {
                    synchronized (lock) {
                        if (gen != generation || !connected) return;
                        enqueue(new Request(FerriteLink.SUBSCRIBE,
                                FerriteLink.subscribePayload(
                                        subscribeMaskLocked(), true),
                                null));
                    }
                });
            }
        }
        List<CommandCallback> callbacks =
                new ArrayList<>(request.callbacks);
        request.callbacks.clear();
        for (CommandCallback cb : callbacks) cb.onDone(status, text);
        notifySendQueueLocked();
        pump();
    }

    /** Caller holds the lock. */
    private void handle(FerriteLink.Frame frame) {
        if (frame.type == FerriteLink.EVENT) {
            byte[] bbsFrame =
                    FerriteLink.parseEventBbs(frame.payload);
            if (bbsFrame != null) {
                listener.onBbsFrame(bbsFrame);
                return;
            }
            FerriteLink.LogRecord record =
                    FerriteLink.parseEventLog(frame.payload);
            if (record != null) {
                deliverLog(record, true);
            } else if (frame.payload.length > 0
                    && FerriteLink.isKnownEventKind(frame.payload[0] & 0xFF)) {
                // Known push we did not subscribe to (STATE, HEARD,
                // UI, ...): normal radio traffic, ignore quietly.
            } else {
                listener.onConsole("debug: radio EVENT "
                        + (frame.payload.length > 0
                                ? FerriteLink.eventKindName(
                                        frame.payload[0] & 0xFF)
                                : "(empty)")
                        + " ignored");
            }
            return;
        }
        if (FerriteLink.isPushFrameType(frame.type)) {
            // AUDIO_DATA / AUDIO_RAW / STREAM answers are unsolicited
            // pushes (cable audio, streamed reads). We never ask for
            // them over Bluetooth; ignore without console noise.
            return;
        }
        if (FerriteLink.isBadFrameAnswer(frame)) {
            // Bad-frame answer: the radio got bytes it could not
            // parse (COBS/CRC), i.e. our BLE write arrived garbled.
            onBadFrame();
            return;
        }
        Request request = outstanding;
        if (request == null) {
            if (FerriteLink.isKnownFrameType(frame.type)) {
                // Late or duplicate answer (e.g. a SUBSCRIBE renew or
                // LOG_READ poll answered after its timeout on the slow
                // Bluetooth link): expected, ignore quietly.
                return;
            }
            listener.onConsole("debug: radio frame type 0x"
                    + Integer.toHexString(frame.type) + " ignored");
            return;
        }
        if (frame.type != (request.type | FerriteLink.ANSWER)
                || frame.seq != request.seq) {
            if (!FerriteLink.isKnownFrameType(frame.type)) {
                listener.onConsole("debug: radio frame type 0x"
                        + Integer.toHexString(frame.type) + " seq "
                        + frame.seq + " ignored (waiting for 0x"
                        + Integer.toHexString(
                                request.type | FerriteLink.ANSWER)
                        + " seq " + request.seq + ")");
            }
            // Known but not the answer we wait for (late/duplicate):
            // keep waiting for ours.
            return;
        }
        switch (request.type) {
            case FerriteLink.HELLO: onHelloAnswer(request, frame); break;
            case FerriteLink.AUTH: onAuthAnswer(request, frame); break;
            case FerriteLink.CMD:
            case FerriteLink.MORE: onCmdAnswer(request, frame); break;
            case FerriteLink.SUBSCRIBE: onSubscribeAnswer(request, frame); break;
            case FerriteLink.LOG_READ: onLogReadAnswer(request, frame); break;
            case FerriteLink.JL1: onJl1Answer(request, frame); break;
            default: finish(request, frame.status(), ""); break;
        }
    }

    /** Caller holds the lock. */
    private void onBadFrame() {
        Request request = outstanding;
        if (request == null) {
            listener.onConsole("Radio answered bad-frame (0x80): a "
                    + "Bluetooth write arrived garbled; no request "
                    + "was waiting");
            return;
        }
        request.badFrames++;
        if (request.retryScheduled) {
            // Extra bad-frame while a retry is already armed
            // (e.g. the resync delimiter flushing a dropped
            // frame): counted, not acted on twice.
            listener.onConsole("Radio answered bad-frame (0x80) "
                    + "again; retry already scheduled");
            return;
        }
        if (request.type == FerriteLink.HELLO
                && request.attempts < MAX_HELLO_ATTEMPTS) {
            final int gen = generation;
            final Request retry = request;
            // Invalidate the running timeout; send() arms a fresh one.
            retry.attemptToken++;
            retry.retryScheduled = true;
            listener.onConsole("Radio answered bad-frame (0x80): "
                    + "HELLO arrived garbled over Bluetooth — "
                    + "retrying HELLO (attempt "
                    + (request.attempts + 1) + "/" + MAX_HELLO_ATTEMPTS
                    + ")…");
            timer.after(helloRetryDelayMs(retry.attempts), () -> {
                synchronized (lock) {
                    if (gen != generation || outstanding != retry
                            || retry.finished) return;
                    retry.retryScheduled = false;
                    send(retry, retry.attempts > 1);
                }
            });
            return;
        }
        if (request.type == FerriteLink.HELLO) {
            listener.onConsole("Radio keeps answering bad-frame "
                    + "(0x80) after " + MAX_HELLO_ATTEMPTS
                    + " HELLO attempts — Bluetooth writes are not "
                    + "arriving intact. Reconnecting once via "
                    + "backoff, keep the phone close to the radio.");
            finish(request, -1, "Radio could not parse HELLO "
                    + "(bad-frame) — Bluetooth write problem");
            ready = false;
            listener.onHelloFailed();
            return;
        }
        if (request.jl1SubOp == FerriteLink.JL1_ENC) {
            // Never auto-resend a passphrase (SendRouter policy):
            // the radio did not parse it, so no key was derived
            // or stored; the user retries manually, once.
            pendingKeySetCheck = false;
            listener.onConsole("Radio answered bad-frame (0x80) "
                    + "to the encryption config; key not set, "
                    + "not resent automatically");
            finish(request, FerriteLink.STATUS_BAD_FRAME,
                    "Key not set — Bluetooth garbled the "
                            + "request; move closer to the radio "
                            + "and set the key again");
            return;
        }
        if (SendRouter.shouldRetryBadFrame(request.type,
                request.jl1SubOp, request.badFrameRetries)) {
            // The frame was never parsed, so nothing reached the
            // radio's TX queue: resending whole, slower, is safe.
            long delay = SendRouter.badFrameRetryDelayMs(
                    request.badFrameRetries);
            request.badFrameRetries++;
            scheduleRetryLocked(request, delay, true,
                    "Radio answered bad-frame (0x80): "
                            + (request.isJl1Send()
                                    ? "JL1 message"
                                    : "frame type 0x"
                                            + Integer.toHexString(
                                                    request.type))
                            + " arrived garbled over Bluetooth; "
                            + "not queued on the radio");
            return;
        }
        if (request.type == FerriteLink.AUTH) {
            // Never auto-retry AUTH (lockout caution).
            authNeeded = true;
            listener.onConsole("Radio answered bad-frame (0x80) to "
                    + "AUTH; PIN frame garbled, not retried "
                    + "automatically — reconnect to try again");
            finish(request, -1, SendRouter.friendlyBtError(
                    FerriteLink.STATUS_BAD_FRAME, "bad-frame"));
            listener.onAuthNeeded();
            return;
        }
        listener.onConsole("Radio keeps answering bad-frame (0x80) "
                + "after " + (request.badFrameRetries + 1)
                + " attempts — Bluetooth writes are not arriving "
                + "intact. Move closer or reconnect.");
        // STATUS_BAD_FRAME (not -1): callers must be able to
        // say "garbled over Bluetooth, nothing queued/sent"
        // instead of a generic refusal (field 2026-12-26).
        finish(request, FerriteLink.STATUS_BAD_FRAME,
                SendRouter.friendlyBtError(
                        FerriteLink.STATUS_BAD_FRAME,
                        "bad-frame"));
    }

    private void onHelloAnswer(Request request, FerriteLink.Frame frame) {
        hello = FerriteLink.parseHello(frame.payload);
        if (hello == null) {
            listener.onConsole("Monkey Talkie link: HELLO refused ("
                    + FerriteLink.statusName(frame.status()) + ")");
            finish(request, frame.status(), "");
            return;
        }
        listener.onConsole("Radio: Monkey Talkie firmware " + hello.firmwareVersion
                + " · protocol " + hello.protocol
                + " · caps 0x" + Integer.toHexString(hello.caps)
                + " (" + (hello.hasLineCmds()
                        ? "terminal commands" : "no terminal commands")
                + ", " + (hello.hasJl1()
                        ? "JL1 binary send"
                        : "no JL1 binary send — update Monkey Talkie "
                                + "firmware to send via Bluetooth; "
                                + "receiving works") + ")");
        if (hello.protocol != FerriteLink.PROTOCOL) {
            listener.onConsole("Monkey Talkie link: protocol " + hello.protocol
                    + " is not v" + FerriteLink.PROTOCOL + " — stopping");
            finish(request, FerriteLink.STATUS_REFUSED, "");
            return;
        }
        finish(request, FerriteLink.STATUS_OK, "");
        if (hello.mayGoOn) {
            startSession();
        } else if (!pin.isEmpty() && !autoAuthBlocked) {
            listener.onConsole("Radio asks for its PIN — sending AUTH…");
            enqueue(new Request(FerriteLink.AUTH,
                    FerriteLink.authPayload(pin), null));
        } else if (!pin.isEmpty()) {
            authNeeded = true;
            listener.onConsole("Radio asks for its PIN, but the saved "
                    + "PIN was refused before — not retrying it "
                    + "automatically (lockout). Check the PIN in "
                    + "Settings → Monkey Talkie and save it to try once.");
            listener.onAuthNeeded();
        } else {
            authNeeded = true;
            listener.onConsole("Radio asks for its PIN — enter it in "
                    + "Settings → Monkey Talkie and reconnect.");
            listener.onAuthNeeded();
        }
    }

    private void onAuthAnswer(Request request, FerriteLink.Frame frame) {
        int status = frame.status();
        finish(request, status, "");
        if (status == FerriteLink.STATUS_OK) {
            authNeeded = false;
            autoAuthBlocked = false;
            listener.onConsole("PIN accepted.");
            startSession();
        } else {
            authNeeded = true;
            autoAuthBlocked = true;
            listener.onConsole("PIN " + FerriteLink.statusName(status)
                    + " — check the PIN in Settings (wrong PINs count "
                    + "toward the radio's lockout).");
            listener.onAuthNeeded();
        }
    }

    private void startSession() {
        // Seed/catch up the log position first (a window of the
        // newest entries: on reconnect, entries newer than the last
        // shown one are delivered; on first connect, old entries are
        // not replayed), then subscribe to new-entry pushes.
        Request seed = new Request(FerriteLink.LOG_READ,
                FerriteLink.logReadPayload(0xFFFFFFFFL, 8), null);
        seed.priority = PRIO_SESSION;
        enqueue(seed);
        enqueue(new Request(FerriteLink.SUBSCRIBE,
                FerriteLink.subscribePayload(subscribeMaskLocked()), null));
        scheduleRenew();
        schedulePoll();
    }

    private void onSubscribeAnswer(Request request, FerriteLink.Frame frame) {
        int status = frame.status();
        finish(request, status, "");
        if (status == FerriteLink.STATUS_OK) {
            if (!ready) {
                ready = true;
                listener.onConsole("Subscribed to the radio event log "
                        + "(JL1 decoder output arrives here).");
                listener.onStatus("Monkey Talkie connected · firmware "
                        + (hello == null ? "" : hello.firmwareVersion));
                listener.onReady(hello);
                showJl1StatusOnce();
            }
        } else {
            listener.onConsole("SUBSCRIBE " + FerriteLink.statusName(status)
                    + " — falling back to LOG_READ polling");
            if (!ready) {
                ready = true;
                listener.onReady(hello);
                showJl1StatusOnce();
            }
        }
    }

    /** One JL1 status line in the console per session, when supported. */
    private void showJl1StatusOnce() {
        if (jl1StatusShown || hello == null || !hello.hasJl1()) return;
        jl1StatusShown = true;
        if (pendingKeySetCheck) {
            // This session's one status request doubles as the
            // post-reset ENC verdict — exactly once, and the
            // passphrase is never resent to "fix" it.
            maybeKeyCheckLocked();
            return;
        }
        jl1Request(FerriteLink.JL1_STATUS,
                FerriteLink::jl1StatusPayload,
                (status, text) -> listener.onConsole(text));
    }

    /**
     * Issue the owed post-interruption ENC check. Caller holds
     * the lock. A failed check stays owed for the next ready
     * session; a still-deriving radio is re-checked a bounded
     * number of times, well spaced. The passphrase is never
     * resent for this.
     */
    private void maybeKeyCheckLocked() {
        if (!pendingKeySetCheck || keyCheckInFlight
                || !connected || !ready
                || hello == null || !hello.hasJl1()
                || keySetInFlightLocked()) return;
        keyCheckInFlight = true;
        listener.onConsole("Checking radio ENC state after the "
                + "interrupted key-set (key not resent)…");
        jl1Request(FerriteLink.JL1_STATUS,
                FerriteLink::jl1StatusPayload, (status, text) -> {
                    synchronized (lock) {
                        keyCheckInFlight = false;
                        if (status != FerriteLink.STATUS_OK) {
                            listener.onConsole("ENC check got no "
                                    + "answer — will check once "
                                    + "more after the next "
                                    + "reconnect");
                            return;
                        }
                        FerriteLink.Jl1Status st = lastJl1Status;
                        if (st != null && st.encKnown
                                && st.derivingKnown && st.deriving) {
                            // Still deriving: no verdict yet.
                            // Re-check a bounded number of times
                            // (one STATUS each, well spaced — no
                            // storm, passphrase never resent).
                            keyCheckAttempts++;
                            listener.onConsole("Key-set check: "
                                    + "radio still deriving ("
                                    + Math.max(0, st.encProgress)
                                    + "%) — checking again shortly, "
                                    + "key not resent");
                            listener.onStatus("🔒 Setting key in "
                                    + "radio… "
                                    + Math.max(0, st.encProgress)
                                    + "%");
                            if (keyCheckAttempts
                                    >= KEY_CHECK_MAX_ATTEMPTS) {
                                pendingKeySetCheck = false;
                                listener.onConsole("Key-set "
                                        + "check: still deriving "
                                        + "after "
                                        + KEY_CHECK_MAX_ATTEMPTS
                                        + " checks — check the ENC "
                                        + "state in Settings "
                                        + "manually");
                                return;
                            }
                            final int gen = generation;
                            timer.after(KEY_CHECK_RETRY_MS, () -> {
                                synchronized (lock) {
                                    if (gen != generation) return;
                                    maybeKeyCheckLocked();
                                }
                            });
                            return;
                        }
                        pendingKeySetCheck = false;
                        if (st != null && st.encKnown
                                && st.encOn && st.hasKey) {
                            listener.onConsole("Key-set check: "
                                    + "radio ENC is ON with a key "
                                    + "— the key was stored before "
                                    + "the interruption ✓");
                            listener.onStatus("🔒 Radio "
                                    + "encryption on (key in radio)");
                        } else if (st != null && st.encKnown) {
                            listener.onConsole("Key-set check: "
                                    + st.encLine() + " — the key "
                                    + "was not stored; set it again "
                                    + "manually in Settings "
                                    + "(not resent automatically, "
                                    + "to avoid a reset loop)");
                            listener.onStatus("Radio ENC: "
                                    + st.encLine().replace(
                                            "radio ENC ", "")
                                    + " — set the key again in "
                                    + "Settings");
                        } else {
                            listener.onConsole("Key-set check: "
                                    + "firmware does not report "
                                    + "ENC state — check ENC on "
                                    + "the radio itself");
                        }
                    }
                });
    }

    private void onJl1Answer(Request request, FerriteLink.Frame frame) {
        if (request.jl1SubOp == FerriteLink.JL1_STATUS) {
            FerriteLink.Jl1Status status =
                    FerriteLink.parseJl1Status(frame.payload);
            if (status.status == FerriteLink.STATUS_BAD_FRAME
                    && SendRouter.shouldRetryBadFrame(request.type,
                            request.jl1SubOp,
                            request.badFrameRetries)
                    && !request.retryScheduled) {
                long delay = SendRouter.badFrameRetryDelayMs(
                        request.badFrameRetries);
                request.badFrameRetries++;
                scheduleRetryLocked(request, delay, true,
                        "JL1 status answer garbled (bad-frame)");
                return;
            }
            if (status.status == FerriteLink.STATUS_OK) {
                lastJl1Status = status;
                listener.onJl1Status(status);
                if (keySetPolling && status.encKnown
                        && status.derivingKnown) {
                    // Key-set poll answer (or any STATUS while
                    // deriving): progress, or completion when
                    // deriving clears. The poll callback in
                    // finish() below then no-ops / re-arms.
                    if (status.deriving) {
                        if (status.encProgress != keySetProgress) {
                            keySetProgress = status.encProgress;
                            listener.onConsole("Setting key in "
                                    + "radio… " + keySetProgress
                                    + "%");
                        }
                        showKeySetProgressLocked();
                    } else {
                        completeKeySetPollLocked(status.encOn,
                                status.hasKey);
                    }
                }
            }
            finish(request, status.status, status.describe());
            return;
        }
        if (request.jl1SubOp == FerriteLink.JL1_ENC) {
            FerriteLink.Jl1Answer answer =
                    FerriteLink.parseJl1EncAnswer(frame.payload);
            // The radio answered the encryption config itself:
            // confirmed either way, no post-reset check owed.
            // Bad-frame/busy answers are never auto-retried for
            // a key-set (resending re-triggers the derivation).
            pendingKeySetCheck = false;
            if (answer.status == FerriteLink.STATUS_OK
                    && answer.derivingKnown && answer.deriving) {
                // Fixed firmware: answered immediately, key
                // deriving in chunks. Park the callback and
                // poll STATUS until deriving=0 (capped by the
                // deadline timer armed in send()).
                startKeySetPollLocked(request, answer);
                finish(request, FerriteLink.STATUS_OK, "");
            } else if (answer.status == FerriteLink.STATUS_OK
                    && answer.encKnown
                    && ((request.keySet && !answer.hasKey)
                            || answer.encOn
                                    != request.encDesiredOn)) {
                // Answered and not deriving, but the final ENC
                // state is not what was asked for.
                finish(request, FerriteLink.STATUS_REFUSED,
                        request.keySet && !answer.hasKey
                                ? "Key not set — radio reports "
                                        + "no key; set the key "
                                        + "again in Settings"
                                : "Radio encryption is "
                                        + (answer.encOn ? "on"
                                                : "off")
                                        + ", not "
                                        + (request.encDesiredOn
                                                ? "on" : "off")
                                        + " as requested — check "
                                        + "Settings");
            } else if (answer.status == FerriteLink.STATUS_OK) {
                // Done: deriving=0 on fixed firmware, or a bare
                // [0] from older firmware that derived before
                // answering.
                if (request.keySet) {
                    listener.onConsole("Key set in radio ✓ "
                            + "radio ENC "
                            + (request.encDesiredOn ? "on" : "off")
                            + " · key set in radio");
                }
                finish(request, FerriteLink.STATUS_OK,
                        "encryption setting saved in radio");
            } else if (answer.status
                    == FerriteLink.STATUS_BAD_FRAME) {
                finish(request, answer.status,
                        "Key not set — Bluetooth garbled the "
                                + "request; move closer to the "
                                + "radio and set the key again");
            } else if (answer.status == FerriteLink.STATUS_BUSY) {
                finish(request, answer.status,
                        "Key not set — radio is busy; wait a "
                                + "moment and set the key again");
            } else {
                finish(request, answer.status,
                        SendRouter.friendlyBtError(answer.status,
                                answer.reason));
            }
            return;
        }
        FerriteLink.Jl1Answer answer =
                FerriteLink.parseJl1Answer(frame.payload);
        if (answer.status == FerriteLink.STATUS_OK) {
            finish(request, FerriteLink.STATUS_OK,
                    answer.msgId >= 0
                            ? "queued · msg id " + answer.msgId
                            : "queued");
            return;
        }
        if (!request.retryScheduled
                && answer.status == FerriteLink.STATUS_BAD_FRAME
                && SendRouter.shouldRetryBadFrame(request.type,
                        request.jl1SubOp, request.badFrameRetries)) {
            long delay = SendRouter.badFrameRetryDelayMs(
                    request.badFrameRetries);
            request.badFrameRetries++;
            scheduleRetryLocked(request, delay, true,
                    "Radio answered bad-frame to the JL1 message; "
                            + "not queued on the radio");
            return;
        }
        if (!request.retryScheduled
                && answer.status == FerriteLink.STATUS_BUSY
                && SendRouter.shouldRetryBusy(request.type,
                        request.jl1SubOp, request.busyRetries)) {
            // Busy = not queued (TX queue full / transmitting):
            // a delayed resend cannot duplicate the message.
            long delay = SendRouter.busyRetryDelayMs(
                    request.busyRetries);
            request.busyRetries++;
            scheduleRetryLocked(request, delay, false,
                    "Radio busy; message not queued yet");
            return;
        }
        finish(request, answer.status,
                SendRouter.friendlyBtError(answer.status,
                        answer.reason));
    }

    private void onLogReadAnswer(Request request, FerriteLink.Frame frame) {
        FerriteLink.LogRead read = FerriteLink.parseLogRead(frame.payload);
        boolean seeding = logTopSeq < 0;
        finish(request, read.status, "");
        if (read.status != FerriteLink.STATUS_OK) {
            if (read.status == FerriteLink.STATUS_NOT_AUTHORISED) {
                authNeeded = true;
                listener.onAuthNeeded();
            }
            return;
        }
        if (seeding) {
            logTopSeq = read.topSeq;
            if (lastDeliveredSeq >= 0
                    && read.topSeq <= lastDeliveredSeq) {
                // Log cleared on the radio (or another radio): the
                // resume position is meaningless, seed fresh.
                lastDeliveredSeq = read.topSeq - 1;
                seedTopSeq = read.topSeq;
                for (FerriteLink.LogRecord r : read.records) {
                    seenLogSeq.add(r.seq);
                }
                listener.onConsole("Event log: " + read.kept
                        + " entries on the radio, next seq "
                        + read.topSeq + " (log was cleared or another "
                        + "radio — old entries not replayed)");
                return;
            }
            if (lastDeliveredSeq < 0) {
                // First connect ever: history stays on the radio.
                seedTopSeq = read.topSeq;
                lastDeliveredSeq = read.topSeq - 1;
                for (FerriteLink.LogRecord r : read.records) {
                    seenLogSeq.add(r.seq);
                }
                listener.onConsole("Event log: " + read.kept
                        + " entries on the radio, next seq "
                        + read.topSeq + " (old entries not replayed)");
                return;
            }
            // Reconnect: deliver what was logged while away (the
            // seed window, oldest first) instead of seeding past it.
            seedTopSeq = lastDeliveredSeq + 1;
            long missedFrom = lastDeliveredSeq + 1;
            int before = (int) Math.max(0,
                    read.topSeq - missedFrom);
            for (int i = read.records.size() - 1; i >= 0; i--) {
                deliverLog(read.records.get(i), false);
            }
            if (before > 0) {
                listener.onConsole("Event log: caught up on "
                        + Math.min(before, read.records.size())
                        + " entr" + (before == 1 ? "y" : "ies")
                        + " logged while disconnected"
                        + (before > read.records.size()
                                ? " (older ones are beyond the catch-up "
                                        + "window, see the radio log)"
                                : ""));
            } else {
                listener.onConsole("Event log: up to date, next seq "
                        + read.topSeq);
            }
            return;
        }
        // Poll: records are newest first; deliver the new ones oldest
        // first so Chats stay in order.
        for (int i = read.records.size() - 1; i >= 0; i--) {
            deliverLog(read.records.get(i), true);
        }
        if (read.topSeq > logTopSeq) logTopSeq = read.topSeq;
    }

    private void deliverLog(FerriteLink.LogRecord record, boolean live) {
        if (record.seq <= lastDeliveredSeq) {
            // Already shown in an earlier session/push: never twice.
            seenLogSeq.add(record.seq);
            return;
        }
        if (seedTopSeq >= 0 && record.seq < seedTopSeq) {
            // History from before we connected (poll window overlaps
            // it): never replay old entries into Chats.
            seenLogSeq.add(record.seq);
            return;
        }
        if (!seenLogSeq.add(record.seq)) return; // duplicate (event + poll)
        if (record.seq >= logTopSeq) logTopSeq = record.seq + 1;
        if (record.seq > lastDeliveredSeq) {
            lastDeliveredSeq = record.seq;
        }
        FerriteLink.Jl1Log jl1 = FerriteLink.parseJl1Log(record);
        if (jl1 != null) listener.onJl1Log(record, jl1, live);
        else listener.onOtherLog(record);
    }

    private void onCmdAnswer(Request request, FerriteLink.Frame frame) {
        FerriteLink.CmdAnswer answer = FerriteLink.parseCmdAnswer(frame.payload);
        if (answer.status == FerriteLink.STATUS_OK) {
            request.cmdText.append(answer.text);
            if (answer.more && request.moreRounds < 40) {
                request.moreRounds++;
                // Ask for the next chunk; a short pause keeps the slow
                // Bluetooth module from dropping bytes.
                final int gen = generation;
                timer.after(120, () -> {
                    synchronized (lock) {
                        if (gen != generation || outstanding != request
                                || request.finished) return;
                        request.type = FerriteLink.MORE;
                        request.payload = new byte[0];
                        send(request, false);
                    }
                });
                return;
            }
            finish(request, FerriteLink.STATUS_OK,
                    request.cmdText.toString());
        } else {
            String text = answer.text.trim();
            finish(request, answer.status,
                    text.isEmpty() ? FerriteLink.statusName(answer.status) : text);
        }
    }

    private void scheduleRenew() {
        final int gen = generation;
        timer.after(SUBSCRIBE_RENEW_MS, () -> {
            synchronized (lock) {
                if (gen != generation || !connected) return;
                if (keySetInFlightLocked()
                        || clock.nowMs() < keySetQuietUntilMs) {
                    // Radio is deriving a key (or may still be):
                    // hold the renew instead of queueing a 0x50
                    // that times out behind it. finish() of the
                    // key-set (or the quiet-period timer) renews
                    // once; the log catch-up covers the gap.
                    scheduleRenew();
                    return;
                }
                // Keepalive: events stop after 10 s without a request.
                // RENEW flag is essential: without it the radio treats
                // this as a fresh subscription and its log cursor jumps
                // to the newest entry, skipping unpushed JL1 messages.
                // Priority + coalescing in enqueue() keep it from
                // starving behind, or piling up behind, user sends.
                enqueue(new Request(FerriteLink.SUBSCRIBE,
                        FerriteLink.subscribePayload(
                                subscribeMaskLocked(), true), null));
                scheduleRenew();
            }
        });
    }

    private void schedulePoll() {
        final int gen = generation;
        timer.after(LOG_POLL_MS, () -> {
            synchronized (lock) {
                if (gen != generation || !connected) return;
                // Polling is only a fallback: never let it delay a
                // user send or the renew. Under load this cycle is
                // skipped; pushes (and the next poll) cover it.
                boolean busyWithSends = queuedSendsLocked() > 0
                        || (outstanding != null
                                && outstanding.isJl1Send())
                        || keySetInFlightLocked()
                        || clock.nowMs() < keySetQuietUntilMs;
                if (!busyWithSends) {
                    Request poll = new Request(FerriteLink.LOG_READ,
                            FerriteLink.logReadPayload(0xFFFFFFFFL, 8),
                            null);
                    poll.priority = PRIO_POLL;
                    enqueue(poll);
                }
                schedulePoll();
            }
        });
    }
}
