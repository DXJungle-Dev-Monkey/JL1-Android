package nl.dxjungle.jl1;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Serialised, paced, frame-atomic GATT write queue for the Monkey
 * Talkie Bluetooth module. Pure Java (no Android types) so the
 * pacing/queueing rules are unit-tested with a fake transport.
 * By DX Jungle — dxjungle.nl.
 *
 * Why this exists (field bug 2026-12-24, v0.2.11): HELLO and CMD
 * frames arrived garbled at the radio, which answered every one
 * with a bad-frame reply (type 0x80, seq 0) and the app then
 * timed out. The old write path preferred write-without-response
 * (no link-layer acknowledgement), paced chunks only 30 ms
 * apart, let a fresh write() call bypass that pacing gap
 * entirely, ignored the write status, and when Android refused
 * to start a write it logged "retrying shortly" but never
 * actually retried. The firmware learned the same lesson on its
 * side of the module (LINK-36): 20-byte bursts 30 ms apart lost
 * bytes on the bench, 40 ms lost none, and it now uses a 50 ms
 * gap (~280 B/s at the module's 9600 baud resting rate).
 *
 * Field bug 2026-12-25 (v0.2.17): short BT messages fine, longer
 * ones (~28-33 chars = a ~42-48 byte frame = 3 chunks) failed
 * with bad-frame, worse under load / app backgrounded. Audit
 * findings in the v0.2.17 queue, fixed here:
 *
 * - Pacing was measured from the write callback. With
 *   write-without-response (or a fast callback) the callback
 *   only means Android queued the write; in the background the
 *   stack can then deliver several queued chunks to the module
 *   in one burst when a connection event finally runs. Pacing
 *   is now a minimum interval measured from chunk *start* and
 *   enforced with an elapsed-time check: a scheduler that fires
 *   early (interrupted sleep, throttled Handler) reschedules
 *   for the remainder instead of bursting, and a scheduler
 *   that fires late never "catches up" — the next interval
 *   starts when the chunk actually goes out.
 * - Multi-chunk frames (anything over one chunk, exactly the
 *   failing size) now use a conservative profile: 16-byte
 *   chunks, 110 ms minimum interval. A retry after bad-frame
 *   uses the slow profile (10-byte chunks, 170 ms) via
 *   {@link #enqueueSlow}, and any chunk failure puts the queue
 *   in cautious mode for the next few frames.
 * - Frames are atomic queue entries: chunks of one frame can
 *   never interleave with another frame's chunks, whatever
 *   thread enqueues (keepalive, event-log poll, JL1 send).
 * - A chunk that exhausts its attempts used to be dropped
 *   alone, leaving the rest of its frame (and, if the tail
 *   chunk with the COBS delimiter was dropped, the whole next
 *   frame) to be parsed as one garbled frame. Now the whole
 *   frame is dropped and a single 0x00 resync delimiter is
 *   sent before the next frame, so the radio parser is clean.
 * - There was no write watchdog: a completion callback that
 *   never arrived (background stack stall) wedged the queue
 *   forever and every later frame piled up behind it. A chunk
 *   with no callback within {@link #WRITE_TIMEOUT_MS} is
 *   retried (bounded); the late callback, if it ever arrives,
 *   is recognised as stale and eaten instead of retiring the
 *   wrong chunk. Repeated watchdog hits notify
 *   {@link #setOnStuck} so the transport can reconnect instead
 *   of sitting silently wedged.
 * Field bug 2026-12-26 (v0.2.27, MTU 23 negotiated): a BBS
 * fragment (64 B payload, ~86 B link frame) answered bad-frame
 * on every attempt — including the slow 10 B/170 ms retry —
 * while smaller chat frames worked, and even a SUBSCRIBE
 * (0x50) was blamed for a garble. Audit: chunkSizeFor was
 * correct (cap min(20, MTU-3)=20, frame>cap => long 16 B),
 * frames are atomic, one write outstanding, stale callbacks
 * eaten. The weak point is delivery spacing at the module:
 * with write-without-response the callback only means Android
 * queued the chunk, and a long BLE connection interval can
 * batch several queued chunks into one burst at the module
 * UART — start-time pacing alone cannot prevent that, and
 * 16 B/110 ms (even 10 B/170 ms slow) was not enough for an
 * 86 B frame on that link. Fixes: an XL profile for frames
 * over {@link #XL_THRESHOLD} bytes (10 B chunks, 250 ms
 * interval; slow retry 8 B/350 ms), a minimum gap after each
 * write callback as well as from chunk start (a late/batched
 * callback pushes the next chunk out instead of letting it
 * chase the previous one into the module), and — in
 * BbsRadio/MainActivity — 32-byte BBS fragments on
 * small-MTU links so the CONNECT frame itself shrinks.
 *
 * Field log 2026-12-26 16:22 (v0.2.32 + firmware v1.0.17)
 * reversed the spacing assumption: every 2-chunk frame
 * (22-40 B, 20 B chunks, 250 ms pace) queued fine, but every
 * 3-chunk frame (44/45/47 B) bad-framed on all 5 attempts,
 * and the 350 ms slow retry was worse, not better. The
 * firmware parser has no partial-frame timeout (Session::feed
 * in link.rs; PARTIAL_HOLD_MS=5000 only holds EVENT pushes,
 * BT_IN ring 256, UART ring 512), so the expiry/corruption
 * sits in the BT module / phone stack path after roughly
 * 250-500 ms of frame time. Earlier 110 ms pacing worked
 * better; stretching to 250 ms made it worse. GATT acks land
 * in 20-60 ms, so the fix is the opposite direction: pace
 * chunks tightly (70 ms, slow retry 120 ms, callback gap
 * 30/50 ms) so the whole frame lands well inside the
 * module/stack window — a 3-chunk frame now spans ~140 ms
 * chunk-start to chunk-start instead of 500 ms. Frame-atomic
 * retry + resync, one write outstanding and ack-gating stay
 * exactly as they were; only the clock changed.
 *
 * - The queue was unbounded: sends under load piled up without
 *   limit and stale frames went out minutes later. It is now
 *   bounded; overflow is refused with a log line (the session
 *   layer above bounds user sends much tighter and reports
 *   "queued (n)" / queue-full to the user).
 *
 * The caller picks the write type (see
 * {@link #useWriteWithResponse}) and reports completion via
 * {@link #onWriteComplete(boolean)}.
 */
public class GattWriteQueue {
    /** Starts one GATT write; false = Android refused to start it. */
    public interface Sender {
        boolean send(byte[] chunk);
    }

    /** Runs a runnable after a delay (Handler/thread in the app). */
    public interface Scheduler {
        void after(long ms, Runnable r);
    }

    /** Monotonic clock for the elapsed-time pacing guard. */
    public interface Clock {
        long nowMs();
    }

    public interface Log {
        void log(String line);
    }

    // BluetoothGattCharacteristic property bits (mirrored so this
    // class stays Android-free and testable on the JVM).
    public static final int PROPERTY_WRITE = 0x08;
    public static final int PROPERTY_WRITE_NO_RESPONSE = 0x04;

    /** The module forwards in 20-byte pieces; never write more. */
    public static final int MAX_CHUNK = 20;
    /** Chunk size for multi-chunk (long) frames. */
    public static final int LONG_CHUNK = 16;
    /** Chunk size for the slow bad-frame retry profile. */
    public static final int SLOW_CHUNK = 10;
    /** Minimum interval between chunk starts, single-chunk frame. */
    public static final long PACE_MS = 60;
    /** Minimum interval between chunk starts, multi-chunk frame. */
    public static final long LONG_PACE_MS = 110;
    /** Minimum interval between chunk starts, slow profile. */
    public static final long SLOW_PACE_MS = 170;
    /**
     * Frames over this many bytes use the XL profile. Field
     * 2026-12-26 (v0.2.28, MTU 23): single-chunk frames
     * (short chat, <=20 B wire) always queued, while every
     * multi-chunk chat frame (23-char text = ~31 B wire,
     * 70-char = ~78 B) garbled repeatedly even on the slow
     * 10 B/170 ms retry, amid radio EVENT pushes. The module
     * link clearly only tolerates the XL spacing once a frame
     * needs more than one chunk, so XL now starts at the
     * first multi-chunk size instead of 64 B.
     */
    public static final int XL_THRESHOLD = 20;
    /**
     * Legacy XL chunk size, unused since v0.2.32: every frame
     * uses module-native min(20, MTU-3) chunks (chunkSizeFor);
     * kept only so the name stays stable for older tooling.
     */
    public static final int XL_CHUNK = 10;
    /**
     * Minimum interval between chunk starts, XL profile.
     * Field 2026-12-26 16:22: 250 ms put a 3-chunk frame's
     * span at 500 ms, past the module/stack partial-frame
     * window (~250-500 ms observed), and every such frame
     * bad-framed; 70 ms keeps the span at ~140 ms while
     * staying above the 20-60 ms GATT ack time and the
     * module UART drain time for 20 B at 9600 baud (~21 ms).
     */
    public static final long XL_PACE_MS = 70;
    /** Legacy XL slow chunk size, unused (see XL_CHUNK). */
    public static final int XL_SLOW_CHUNK = 8;
    /**
     * Minimum interval between chunk starts, XL slow retry.
     * Still a stretch over the normal 70 ms, but 350 ms was
     * field-proven worse: it pushed the frame span further
     * past the module/stack window instead of helping.
     */
    public static final long XL_SLOW_PACE_MS = 120;
    /**
     * Minimum gap after a write callback before the next
     * chunk of a multi-chunk frame (XL frames: the larger
     * gap). Pacing from chunk start is not enough when the
     * stack batches queued writes: the callback is the
     * closest signal to actual delivery.
     */
    public static final long CALLBACK_GAP_MS = 60;
    /**
     * XL callback gap, normal profile. Was 150 ms, which on
     * top of a 20-60 ms ack kept the effective chunk interval
     * at ~180-200 ms no matter the pace; 30 ms keeps a small
     * anti-burst margin after the ack without stretching the
     * frame span back toward the module/stack window.
     */
    public static final long XL_CALLBACK_GAP_MS = 30;
    /**
     * XL callback gap, slow retry. With a 20-60 ms ack this
     * lands at 70-110 ms, so the 120 ms slow pace (measured
     * from chunk start) stays the dominating term.
     */
    public static final long XL_SLOW_CALLBACK_GAP_MS = 50;
    /** Delay before retrying a refused/failed chunk. */
    public static final long RETRY_MS = 200;
    /** Total attempts per chunk before the frame is dropped. */
    public static final int MAX_ATTEMPTS = 4;
    /** No completion callback within this = wedged write. */
    public static final long WRITE_TIMEOUT_MS = 3000;
    /** Bounded queue: frames waiting + in flight. */
    public static final int MAX_QUEUED_FRAMES = 16;
    /** Frames kept cautious after any chunk failure. */
    static final int CAUTIOUS_FRAMES = 4;

    /** One whole frame: the atomic unit of this queue. */
    private static final class Frame {
        final byte[] data;
        final boolean slow;
        final boolean resync;
        int offset; // bytes already acknowledged
        int attempts; // attempts spent on the current chunk
        int chunkLen; // length of the outstanding chunk
        long chunkStartedAt; // clock at chunk start (debug log)

        Frame(byte[] data, boolean slow, boolean resync) {
            this.data = data;
            this.slow = slow;
            this.resync = resync;
        }
    }

    private final Sender sender;
    private final Scheduler scheduler;
    private final Clock clock;
    private final Log log;
    private final Deque<Frame> queue = new ArrayDeque<>();
    private int mtu = 23; // BLE default until negotiated
    private boolean paused; // e.g. while descriptor writes run
    private boolean busy; // a write is outstanding
    private boolean pacing; // a pace timer is already scheduled
    private int generation; // invalidates scheduled pumps on clear()
    private long nextAllowedAt; // earliest next chunk start (clock)
    private int writeToken; // identifies the outstanding chunk
    private int staleCallbacks; // late callbacks still expected
    private int cautiousFrames; // frames left in cautious mode
    private int watchdogHits; // consecutive callback timeouts
    private Runnable onStuck;

    public GattWriteQueue(Sender sender, Scheduler scheduler, Log log) {
        this(sender, scheduler,
                () -> System.nanoTime() / 1000000L, log);
    }

    public GattWriteQueue(Sender sender, Scheduler scheduler,
                          Clock clock, Log log) {
        this.sender = sender;
        this.scheduler = scheduler;
        this.clock = clock;
        this.log = log;
    }

    /**
     * Prefer write-with-response whenever the characteristic
     * offers it: the completion callback then means the module
     * actually acknowledged the chunk, instead of Android merely
     * queueing a fire-and-forget write that the module may drop
     * under load. Write-without-response is only for
     * characteristics that offer nothing else (then the pacing
     * interval is the only protection, which is why it is
     * measured from chunk start, not from the callback).
     */
    public static boolean useWriteWithResponse(int properties) {
        return (properties & PROPERTY_WRITE) != 0;
    }

    /**
     * Chunk size for one frame: slow profile and cautious mode
     * shrink chunks; any frame that needs more than one chunk
     * uses the long profile. Always capped by MTU-3 and by the
     * module's 20-byte forwarding piece.
     */
    public static int chunkSizeFor(int frameLen, boolean slow,
                                   boolean cautious, int mtu) {
        int cap = Math.max(1, Math.min(MAX_CHUNK, mtu - 3));
        // Field 2026-12-26 evening, twice: 10 B chunks at
        // 250 ms garbled deterministically above ~29 chars of
        // text, while single-chunk frames always landed, and
        // a 76 B directed frame in 8x10 B chunks (slow retry
        // 10x8 B) garbled through all 5 attempts while 2-chunk
        // 20 B frames queued fine. Shrinking chunks lengthens
        // the half-in window in which a radio EVENT push (or a
        // mid-frame bad-frame answer) can interleave at the
        // module. Every frame therefore uses module-native
        // chunks of min(20, MTU-3) — slow retry included; the
        // retry only stretches the pace, never shrinks chunks.
        return cap;
    }

    /** Minimum chunk-start interval for one frame profile. */
    public static long paceMsFor(int frameLen, boolean slow,
                                 boolean cautious, int mtu) {
        if (frameLen > XL_THRESHOLD) {
            return slow ? XL_SLOW_PACE_MS : XL_PACE_MS;
        }
        if (slow) return SLOW_PACE_MS;
        int cap = Math.max(1, Math.min(MAX_CHUNK, mtu - 3));
        return (cautious || frameLen > cap) ? LONG_PACE_MS : PACE_MS;
    }

    /** Minimum gap after a chunk callback, by frame size. */
    public static long callbackGapMsFor(int frameLen) {
        return callbackGapMsFor(frameLen, false);
    }

    /** Minimum gap after a chunk callback, by frame profile. */
    public static long callbackGapMsFor(int frameLen,
                                        boolean slow) {
        if (frameLen <= XL_THRESHOLD) return CALLBACK_GAP_MS;
        return slow ? XL_SLOW_CALLBACK_GAP_MS
                : XL_CALLBACK_GAP_MS;
    }

    /** Normal chunk size for the negotiated MTU (module cap 20). */
    public synchronized int chunkSize() {
        return Math.max(1, Math.min(MAX_CHUNK, mtu - 3));
    }

    public synchronized void setMtu(int mtu) {
        if (mtu >= 23) this.mtu = mtu;
    }

    public synchronized int mtu() { return mtu; }

    /** Pause data writes (descriptor writes go first); resume pumps. */
    public synchronized void setPaused(boolean paused) {
        this.paused = paused;
        if (!paused) pump();
    }

    public synchronized boolean isPaused() { return paused; }

    /** Frames waiting + in flight (resync delimiters excluded). */
    public synchronized int pendingFrames() {
        int n = 0;
        for (Frame f : queue) if (!f.resync) n++;
        return n;
    }

    /** Chunks still to go out across all queued frames. */
    public synchronized int pendingChunks() {
        int n = 0;
        for (Frame f : queue) {
            int chunk = chunkSizeFor(f.data.length, f.slow,
                    cautiousFrames > 0, mtu);
            int left = f.data.length - f.offset;
            n += (left + chunk - 1) / chunk;
        }
        return n;
    }

    /**
     * Called when write callbacks keep timing out: the GATT
     * stack is wedged and only a reconnect will clear it.
     */
    public synchronized void setOnStuck(Runnable onStuck) {
        this.onStuck = onStuck;
    }

    /** Drop everything (disconnect); scheduled pumps become no-ops. */
    public synchronized void clear() {
        queue.clear();
        busy = false;
        pacing = false;
        paused = false;
        staleCallbacks = 0;
        watchdogHits = 0;
        nextAllowedAt = 0;
        generation++;
    }

    /**
     * Queue one whole frame, atomically. Returns false (with a
     * log line) when the bounded queue is full — never silently
     * queued forever, never silently dropped.
     */
    public synchronized boolean enqueue(byte[] data) {
        return enqueueFrame(data, false);
    }

    /**
     * Queue one frame on the slow profile (same 20-byte
     * chunks, stretched pace: 120 ms multi-chunk): the
     * bad-frame retry path.
     */
    public synchronized boolean enqueueSlow(byte[] data) {
        return enqueueFrame(data, true);
    }

    private boolean enqueueFrame(byte[] data, boolean slow) {
        if (data == null || data.length == 0) return true;
        if (pendingFrames() >= MAX_QUEUED_FRAMES) {
            log.log("BLE write queue full (" + MAX_QUEUED_FRAMES
                    + " frames); frame refused — link too slow, "
                    + "reconnect if this persists");
            return false;
        }
        queue.add(new Frame(data.clone(), slow, false));
        if (data.length > XL_THRESHOLD) {
            int chunk = chunkSizeFor(data.length, slow,
                    cautiousFrames > 0, mtu);
            log.log("debug: BLE frame " + data.length + " B, "
                    + ((data.length + chunk - 1) / chunk)
                    + " chunks of " + chunk + " B, pace "
                    + paceMsFor(data.length, slow,
                            cautiousFrames > 0, mtu)
                    + " ms" + (slow ? " (slow retry)" : "")
                    + ", mtu " + mtu);
        }
        pump();
        return true;
    }

    /**
     * The outstanding write finished. Success retires the chunk;
     * failure retries it (bounded), then drops the whole frame
     * with a resync delimiter. A callback that arrives after
     * its chunk already timed out is stale and eaten here so it
     * cannot retire the retry chunk by mistake.
     */
    public synchronized void onWriteComplete(boolean success) {
        if (staleCallbacks > 0) {
            staleCallbacks--;
            log.log("BLE write callback arrived after its chunk "
                    + "timed out; ignoring the stale callback");
            return;
        }
        if (!busy) return; // duplicate callback, nothing outstanding
        busy = false;
        Frame frame = queue.peek();
        if (frame == null) return;
        if (success) {
            watchdogHits = 0;
            if (frame.data.length > XL_THRESHOLD) {
                log.log("debug: BLE chunk acked after "
                        + (clock.nowMs() - frame.chunkStartedAt)
                        + " ms (" + (frame.offset + frame.chunkLen)
                        + "/" + frame.data.length + " B)");
            }
            frame.offset += frame.chunkLen;
            frame.attempts = 0;
            if (frame.offset < frame.data.length) {
                // Gap after the callback too, not only from
                // chunk start: if the stack delivered this
                // chunk late (batched connection event), the
                // next chunk must not chase it into the
                // module UART in the same burst.
                nextAllowedAt = Math.max(nextAllowedAt,
                        clock.nowMs()
                                + callbackGapMsFor(
                                        frame.data.length,
                                        frame.slow));
            }
            if (frame.offset >= frame.data.length) {
                queue.poll();
                if (cautiousFrames > 0) cautiousFrames--;
            }
            pace();
        } else {
            failChunk(frame, "BLE write failed");
        }
    }

    private void pump() {
        if (paused || busy || queue.isEmpty()) return;
        long now = clock.nowMs();
        if (now < nextAllowedAt) {
            // Elapsed-time guard: however early the scheduler
            // fired, the next chunk does not start before its
            // interval. Reschedule for the remainder.
            schedulePace(nextAllowedAt - now);
            return;
        }
        Frame frame = queue.peek();
        boolean cautious = cautiousFrames > 0;
        int chunk = chunkSizeFor(frame.data.length, frame.slow,
                cautious, mtu);
        int n = Math.min(chunk, frame.data.length - frame.offset);
        byte[] part = new byte[n];
        System.arraycopy(frame.data, frame.offset, part, 0, n);
        frame.chunkLen = n;
        frame.chunkStartedAt = now;
        if (frame.data.length > XL_THRESHOLD) {
            log.log("debug: BLE chunk " + frame.offset + "+"
                    + n + "/" + frame.data.length + " B out");
        }
        busy = true;
        // Interval measured from chunk start: even an instant
        // callback (write-without-response queued in the stack)
        // cannot make the next chunk start early, and a late
        // scheduler cannot create a catch-up burst.
        nextAllowedAt = now + paceMsFor(frame.data.length,
                frame.slow, cautious, mtu);
        final int token = ++writeToken;
        final int gen = generation;
        boolean started;
        try {
            started = sender.send(part);
        } catch (RuntimeException e) {
            started = false;
        }
        if (!started) {
            // Android refused (another GATT operation
            // outstanding, stack busy, ...). Actually schedule
            // the retry instead of leaving the chunk stuck.
            busy = false;
            failChunk(frame, "BLE write refused by Android");
            return;
        }
        // Watchdog: a callback that never comes must not wedge
        // the queue (and every frame behind it) forever.
        scheduler.after(WRITE_TIMEOUT_MS, () -> {
            synchronized (GattWriteQueue.this) {
                if (gen != generation || !busy
                        || token != writeToken) return;
                busy = false;
                staleCallbacks++;
                watchdogHits++;
                log.log("BLE write callback missing for "
                        + WRITE_TIMEOUT_MS + " ms; retrying chunk "
                        + "(link may be wedged)");
                Frame head = queue.peek();
                if (head != null) failChunk(head, "BLE write timed out");
                if (watchdogHits >= MAX_ATTEMPTS && onStuck != null) {
                    watchdogHits = 0;
                    onStuck.run();
                }
            }
        });
    }

    /**
     * One chunk attempt failed (refused start, failed status or
     * callback timeout). Retry the same chunk bounded times,
     * then drop the whole frame and resync the radio parser
     * with a lone delimiter before anything else goes out.
     */
    private void failChunk(Frame frame, String what) {
        cautiousFrames = Math.max(cautiousFrames, CAUTIOUS_FRAMES);
        frame.attempts++;
        if (frame.attempts >= MAX_ATTEMPTS) {
            queue.poll();
            log.log(what + " " + MAX_ATTEMPTS
                    + " times; whole frame dropped ("
                    + frame.data.length + " B) — the session layer "
                    + "retries it after the radio's bad-frame answer");
            if (!frame.resync && frame.offset > 0) {
                // Part of the frame reached the radio and its
                // COBS delimiter never will: flush the parser so
                // the next frame is not glued onto the remains.
                Frame resync = new Frame(new byte[]{0}, true, true);
                Deque<Frame> rest = new ArrayDeque<>(queue);
                queue.clear();
                queue.add(resync);
                queue.addAll(rest);
            }
        } else {
            log.log(what + "; retrying chunk in " + RETRY_MS
                    + " ms (attempt " + (frame.attempts + 1) + "/"
                    + MAX_ATTEMPTS + ")");
        }
        nextAllowedAt = Math.max(nextAllowedAt,
                clock.nowMs() + RETRY_MS);
        pace();
    }

    /** Schedule the next pump at/after nextAllowedAt (once). */
    private void pace() {
        if (paused || busy || queue.isEmpty()) return;
        long wait = nextAllowedAt - clock.nowMs();
        if (wait <= 0) {
            pump();
        } else {
            schedulePace(wait);
        }
    }

    private void schedulePace(long waitMs) {
        if (pacing) return;
        pacing = true;
        final int gen = generation;
        scheduler.after(Math.max(1, waitMs), () -> {
            synchronized (GattWriteQueue.this) {
                if (gen != generation) return;
                pacing = false;
                pump(); // re-checks elapsed time; may reschedule
            }
        });
    }
}
