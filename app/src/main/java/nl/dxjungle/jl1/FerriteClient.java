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
 * Sending JL1 uses the proposed terminal command documented in
 * docs/BT-COMPANION.md — current firmware does not have it yet, so a
 * refusal is reported honestly instead of faked as success.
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
    }

    public interface CommandCallback {
        /** status is a FerriteLink STATUS_*; text is the full output. */
        void onDone(int status, String text);
    }

    private static final long REQUEST_TIMEOUT_MS = 8000;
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

    private static final class Request {
        int type;
        byte[] payload;
        final CommandCallback callback; // CMD only
        final StringBuilder cmdText = new StringBuilder();
        int seq;
        int moreRounds;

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
        generation++;
        listener.onConsole("Ferrite link: sending HELLO…");
        enqueue(new Request(FerriteLink.HELLO,
                FerriteLink.helloPayload("JL1 Chat"), null));
    }

    public void onTransportDown() {
        connected = false;
        ready = false;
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
        if (hello != null && !hello.hasLineCmds()) {
            if (callback != null) {
                callback.onDone(FerriteLink.STATUS_REFUSED,
                        "This firmware build has no terminal commands "
                                + "(LINE_CMDS cap missing)");
            }
            return;
        }
        enqueue(new Request(FerriteLink.CMD,
                FerriteLink.cmdPayload(line), callback));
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
        request.seq = nextSeq;
        nextSeq = (nextSeq + 1) & 0xFF;
        if (nextSeq == 0) nextSeq = 1;
        transport.send(FerriteLink.buildFrame(
                request.type, request.seq, request.payload));
        final int gen = generation;
        final Request sent = request;
        timer.after(REQUEST_TIMEOUT_MS, () -> {
            if (gen != generation || outstanding != sent) return;
            listener.onConsole("Ferrite link: no answer to type 0x"
                    + Integer.toHexString(sent.type) + " (timeout)");
            finish(sent, -1, "No answer from the radio (timeout)");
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
                listener.onConsole("debug: Ferrite EVENT "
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
        Request request = outstanding;
        if (request == null) {
            if (FerriteLink.isKnownFrameType(frame.type)) {
                // Late or duplicate answer (e.g. a SUBSCRIBE renew or
                // LOG_READ poll answered after its timeout on the slow
                // Bluetooth link): expected, ignore quietly.
                return;
            }
            listener.onConsole("debug: Ferrite frame type 0x"
                    + Integer.toHexString(frame.type) + " ignored");
            return;
        }
        if (frame.type != (request.type | FerriteLink.ANSWER)
                || frame.seq != request.seq) {
            if (!FerriteLink.isKnownFrameType(frame.type)) {
                listener.onConsole("debug: Ferrite frame type 0x"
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
            default: finish(request, frame.status(), ""); break;
        }
    }

    private void onHelloAnswer(Request request, FerriteLink.Frame frame) {
        hello = FerriteLink.parseHello(frame.payload);
        if (hello == null) {
            listener.onConsole("Ferrite link: HELLO refused ("
                    + FerriteLink.statusName(frame.status()) + ")");
            finish(request, frame.status(), "");
            return;
        }
        listener.onConsole("Radio: Ferrite " + hello.firmwareVersion
                + " · protocol " + hello.protocol
                + " · caps 0x" + Integer.toHexString(hello.caps)
                + (hello.hasLineCmds() ? " (terminal commands)" : " (no terminal commands)"));
        if (hello.protocol != FerriteLink.PROTOCOL) {
            listener.onConsole("Ferrite link: protocol " + hello.protocol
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
                listener.onStatus("Monkey Talkie connected · Ferrite "
                        + (hello == null ? "" : hello.firmwareVersion));
                listener.onReady(hello);
            }
        } else {
            listener.onConsole("SUBSCRIBE " + FerriteLink.statusName(status)
                    + " — falling back to LOG_READ polling");
            ready = true;
            listener.onReady(hello);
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
