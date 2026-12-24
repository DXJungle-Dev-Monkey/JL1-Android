package nl.dxjungle.jl1;

import java.util.ArrayDeque;
import java.util.Deque;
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
 */
public class FerriteClient {
    public interface Transport {
        void send(byte[] bytes);
    }

    public interface Timer {
        void after(long ms, Runnable r);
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
    }

    public interface CommandCallback {
        /** status is a FerriteLink STATUS_*; text is the full output. */
        void onDone(int status, String text);
    }

    private static final long REQUEST_TIMEOUT_MS = 8000;
    // A bad-frame answer (type 0x80, seq 0) means the radio received
    // bytes it could not parse — the BLE write garbled the frame
    // (field bug 2026-12-24). HELLO is retried a bounded number of
    // times on that answer instead of sitting out the full timeout;
    // the write queue pacing (GattWriteQueue) is the real fix, this
    // is the safety net while the module settles after connect.
    private static final int MAX_HELLO_ATTEMPTS = 4;
    /**
     * Shown when the radio firmware predates binary JL1 (no caps
     * bit 8): receiving/subscribe keep working, sending does not.
     */
    public static final String UPDATE_FIRMWARE_MSG =
            "Update Monkey Talkie firmware to send via Bluetooth "
                    + "(this firmware has no binary JL1 support; "
                    + "receiving still works)";
    private static final long HELLO_RETRY_MS = 400;
    private static final long SUBSCRIBE_RENEW_MS = 8000; // events stop after 10 s quiet
    private static final long LOG_POLL_MS = 15000;

    private final Transport transport;
    private final Timer timer;
    private final Listener listener;
    private final FerriteLink.Parser parser = new FerriteLink.Parser();
    private final Deque<Request> queue = new ArrayDeque<>();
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

    private static final class Request {
        int type;
        byte[] payload;
        final CommandCallback callback; // CMD only
        final StringBuilder cmdText = new StringBuilder();
        int seq;
        int moreRounds;
        int attempts; // HELLO sends so far (bad-frame retries)
        int attemptToken; // invalidates the timeout of a past attempt
        int badFrames; // bad-frame answers seen while waiting
        int jl1SubOp = -1; // JL1 request sub-op, when type is JL1

        Request(int type, byte[] payload, CommandCallback callback) {
            this.type = type;
            this.payload = payload;
            this.callback = callback;
        }
    }

    public FerriteClient(Transport transport, Timer timer, Listener listener) {
        this.transport = transport;
        this.timer = timer;
        this.listener = listener;
    }

    public void setPin(String pin) {
        this.pin = pin == null ? "" : pin.trim();
        autoAuthBlocked = false;
    }

    public boolean isAutoAuthBlocked() { return autoAuthBlocked; }

    /** Re-try AUTH after the user saved a PIN while connected. */
    public void retryAuth() {
        if (!connected || !authNeeded || pin.isEmpty()) return;
        autoAuthBlocked = false; // explicit user action: one attempt
        listener.onConsole("Sending AUTH with the saved PIN…");
        enqueue(new Request(FerriteLink.AUTH,
                FerriteLink.authPayload(pin), null));
    }

    /** Resume position from a previous session (prefs); -1 = none. */
    public void setResumeLogSeq(long seq) { lastDeliveredSeq = seq; }

    /** Newest shown log seq, for MainActivity to persist. */
    public long lastDeliveredSeq() { return lastDeliveredSeq; }

    public boolean isReady() { return ready; }
    /** Newest JL1 STATUS answer this session, or null. */
    public FerriteLink.Jl1Status lastJl1Status() {
        return lastJl1Status;
    }
    public boolean isAuthNeeded() { return authNeeded; }
    public FerriteLink.Hello hello() { return hello; }

    /** GATT is up and a writable characteristic was found: say HELLO. */
    public void onTransportReady() {
        connected = true;
        ready = false;
        authNeeded = false;
        hello = null;
        logTopSeq = -1;
        seedTopSeq = -1;
        seenLogSeq.clear();
        queue.clear();
        outstanding = null;
        jl1StatusShown = false;
        lastJl1Status = null;
        generation++;
        listener.onConsole("Monkey Talkie: sending HELLO…");
        enqueue(new Request(FerriteLink.HELLO,
                FerriteLink.helloPayload("JL1 Chat"), null));
    }

    public void onTransportDown() {
        connected = false;
        ready = false;
        lastJl1Status = null;
        authNeeded = false;
        generation++;
        queue.clear();
        if (outstanding != null && outstanding.callback != null) {
            outstanding.callback.onDone(-1, "Bluetooth disconnected");
        }
        outstanding = null;
    }

    /** Raw bytes from the Bluetooth module. */
    public void feed(byte[] data) {
        List<FerriteLink.Frame> frames = parser.feed(data);
        for (FerriteLink.Frame frame : frames) handle(frame);
    }

    /**
     * Run one terminal command line (CMD + MORE paging). The callback
     * gets the final status and the complete output text.
     */
    public void command(String line, CommandCallback callback) {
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
                jl1Status(callback);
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

    /** True when the connected radio supports binary JL1 sending. */
    public boolean hasJl1() {
        return hello != null && hello.hasJl1();
    }

    /** Directed JL1 message via the radio (binary sub-op 1). */
    public void jl1Send(String dst, String text,
                        CommandCallback callback) {
        jl1Request(FerriteLink.JL1_SEND,
                () -> FerriteLink.jl1SendPayload(dst, text), callback);
    }

    /** JL1 CQ broadcast via the radio (binary sub-op 2). */
    public void jl1Cq(String text, CommandCallback callback) {
        jl1Request(FerriteLink.JL1_CQ,
                () -> FerriteLink.jl1CqPayload(text), callback);
    }

    /** JL1 Quick Send template 1-16 via the radio (sub-op 3). */
    public void jl1Quick(int index, CommandCallback callback) {
        jl1Request(FerriteLink.JL1_QUICK,
                () -> FerriteLink.jl1QuickPayload(index), callback);
    }

    /** JL1 decoder status via the radio (binary sub-op 0). */
    public void jl1Status(CommandCallback callback) {
        jl1Request(FerriteLink.JL1_STATUS,
                FerriteLink::jl1StatusPayload, callback);
    }

    private interface PayloadFactory { byte[] build(); }

    private void jl1Request(int subOp, PayloadFactory factory,
                            CommandCallback callback) {
        if (!connected) {
            if (callback != null) callback.onDone(-1, "Not connected");
            return;
        }
        if (!hasJl1()) {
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
                callback.onDone(FerriteLink.STATUS_BAD_ARG,
                        e.getMessage());
            }
            return;
        }
        Request request = new Request(FerriteLink.JL1, payload, callback);
        request.jl1SubOp = subOp;
        enqueue(request);
    }

    // ------------------------------------------------------------ plumbing

    private void enqueue(Request request) {
        // Periodic keepalive/poll requests must not pile up behind a
        // slow Bluetooth link: one queued copy is enough, extra copies
        // only produce stale answers after their timeout.
        if (request.type == FerriteLink.SUBSCRIBE
                || request.type == FerriteLink.LOG_READ) {
            for (Request queued : queue) {
                if (queued.type == request.type) return;
            }
        }
        queue.add(request);
        pump();
    }

    private void pump() {
        if (!connected || outstanding != null || queue.isEmpty()) return;
        outstanding = queue.poll();
        send(outstanding);
    }

    private void send(Request request) {
        request.attempts++;
        final int token = ++request.attemptToken;
        request.seq = nextSeq;
        nextSeq = (nextSeq + 1) & 0xFF;
        if (nextSeq == 0) nextSeq = 1;
        transport.send(FerriteLink.buildFrame(
                request.type, request.seq, request.payload));
        final int gen = generation;
        final Request sent = request;
        timer.after(REQUEST_TIMEOUT_MS, () -> {
            if (gen != generation || outstanding != sent
                    || sent.attemptToken != token) return;
            if (sent.type == FerriteLink.HELLO
                    && sent.attempts < MAX_HELLO_ATTEMPTS) {
                // Field bug 2026-12-24: a second connect's HELLO got
                // no answer at all (module still settling). Retry
                // the same request, bounded — the queue and any
                // session state stay untouched, so a late answer to
                // this attempt (old seq) is ignored as a duplicate
                // and no second session/subscription can start.
                listener.onConsole("Monkey Talkie link: no answer to HELLO "
                        + "(timeout) — retrying HELLO (attempt "
                        + (sent.attempts + 1) + "/" + MAX_HELLO_ATTEMPTS
                        + ")…");
                send(sent);
                return;
            }
            listener.onConsole("Monkey Talkie link: no answer to type 0x"
                    + Integer.toHexString(sent.type) + " (timeout)"
                    + (sent.type == FerriteLink.HELLO
                            ? " after " + MAX_HELLO_ATTEMPTS
                                    + " HELLO attempts — disconnect/"
                                    + "reconnect, keep the phone close "
                                    + "to the radio"
                            : "")
                    + (sent.badFrames > 0
                            ? " — radio answered bad-frame "
                                    + sent.badFrames
                                    + "x, BLE writes are garbling frames"
                            : ""));
            finish(sent, -1, sent.badFrames > 0
                    ? "Radio could not parse the frame (bad-frame) — "
                            + "Bluetooth write problem, try reconnecting"
                    : sent.type == FerriteLink.HELLO
                            ? "No answer to HELLO after "
                                    + MAX_HELLO_ATTEMPTS + " attempts "
                                    + "(timeout) — try reconnecting"
                            : "No answer from the radio (timeout)");
        });
    }

    private void finish(Request request, int status, String text) {
        if (outstanding == request) outstanding = null;
        if (request.callback != null) request.callback.onDone(status, text);
        pump();
    }

    private void handle(FerriteLink.Frame frame) {
        if (frame.type == FerriteLink.EVENT) {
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
        if (frame.type == FerriteLink.ANSWER && frame.seq == 0) {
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

    private void onBadFrame() {
        Request request = outstanding;
        if (request == null) {
            listener.onConsole("Radio answered bad-frame (0x80): a "
                    + "Bluetooth write arrived garbled; no request "
                    + "was waiting");
            return;
        }
        request.badFrames++;
        if (request.type == FerriteLink.HELLO
                && request.attempts < MAX_HELLO_ATTEMPTS) {
            listener.onConsole("Radio answered bad-frame (0x80): "
                    + "HELLO arrived garbled over Bluetooth — "
                    + "retrying HELLO (attempt "
                    + (request.attempts + 1) + "/" + MAX_HELLO_ATTEMPTS
                    + ")…");
            final int gen = generation;
            final Request retry = request;
            // Invalidate the running timeout; send() arms a fresh one.
            retry.attemptToken++;
            timer.after(HELLO_RETRY_MS, () -> {
                if (gen != generation || outstanding != retry) return;
                send(retry);
            });
            return;
        }
        if (request.type == FerriteLink.HELLO) {
            listener.onConsole("Radio keeps answering bad-frame "
                    + "(0x80) after " + MAX_HELLO_ATTEMPTS
                    + " HELLO attempts — Bluetooth writes are not "
                    + "arriving intact. Disconnect/reconnect, keep "
                    + "the phone close to the radio.");
            finish(request, -1, "Radio could not parse HELLO "
                    + "(bad-frame) — Bluetooth write problem");
            return;
        }
        listener.onConsole("Radio answered bad-frame (0x80): a frame "
                + "arrived garbled over Bluetooth; still waiting for "
                + "the answer to type 0x"
                + Integer.toHexString(request.type));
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
        enqueue(new Request(FerriteLink.LOG_READ,
                FerriteLink.logReadPayload(0xFFFFFFFFL, 8), null));
        enqueue(new Request(FerriteLink.SUBSCRIBE,
                FerriteLink.subscribePayload(FerriteLink.SUB_LOG), null));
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
            ready = true;
            listener.onReady(hello);
            showJl1StatusOnce();
        }
    }

    /** One JL1 status line in the console per session, when supported. */
    private void showJl1StatusOnce() {
        if (jl1StatusShown || !hasJl1()) return;
        jl1StatusShown = true;
        jl1Status((status, text) -> listener.onConsole(text));
    }

    private void onJl1Answer(Request request, FerriteLink.Frame frame) {
        if (request.jl1SubOp == FerriteLink.JL1_STATUS) {
            FerriteLink.Jl1Status status =
                    FerriteLink.parseJl1Status(frame.payload);
            if (status.status == FerriteLink.STATUS_OK) {
                lastJl1Status = status;
                listener.onJl1Status(status);
            }
            finish(request, status.status, status.describe());
            return;
        }
        FerriteLink.Jl1Answer answer =
                FerriteLink.parseJl1Answer(frame.payload);
        if (answer.status == FerriteLink.STATUS_OK) {
            finish(request, FerriteLink.STATUS_OK, answer.msgId >= 0
                    ? "queued · msg id " + answer.msgId : "queued");
        } else {
            finish(request, answer.status, answer.reason.isEmpty()
                    ? FerriteLink.statusName(answer.status)
                    : answer.reason);
        }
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
                    if (gen != generation || outstanding != request) return;
                    request.type = FerriteLink.MORE;
                    request.payload = new byte[0];
                    send(request);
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
            if (gen != generation || !connected) return;
            // Keepalive: events stop after 10 s without a request.
            // RENEW flag is essential: without it the radio treats
            // this as a fresh subscription and its log cursor jumps
            // to the newest entry, skipping unpushed JL1 messages.
            enqueue(new Request(FerriteLink.SUBSCRIBE,
                    FerriteLink.subscribePayload(
                            FerriteLink.SUB_LOG, true), null));
            scheduleRenew();
        });
    }

    private void schedulePoll() {
        final int gen = generation;
        timer.after(LOG_POLL_MS, () -> {
            if (gen != generation || !connected) return;
            enqueue(new Request(FerriteLink.LOG_READ,
                    FerriteLink.logReadPayload(0xFFFFFFFFL, 8), null));
            schedulePoll();
        });
    }
}
