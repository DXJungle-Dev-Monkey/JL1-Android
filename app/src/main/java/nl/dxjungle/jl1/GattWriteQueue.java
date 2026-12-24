package nl.dxjungle.jl1;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Serialised, paced GATT write queue for the Monkey Talkie Bluetooth
 * module. Pure Java (no Android types) so the pacing/queueing rules
 * are unit-tested with a fake transport. By DX Jungle — dxjungle.nl.
 *
 * Why this exists (field bug 2026-12-24, v0.2.11): HELLO and CMD
 * frames arrived garbled at the radio, which answered every one with
 * a bad-frame reply (type 0x80, seq 0) and the app then timed out.
 * The old write path preferred write-without-response (no link-layer
 * acknowledgement), paced chunks only 30 ms apart, let a fresh
 * write() call bypass that pacing gap entirely, ignored the write
 * status, and when Android refused to start a write it logged
 * "retrying shortly" but never actually retried — the chunk sat at
 * the head of the queue until some later write happened to pump it.
 * The firmware learned the same lesson on its side of the module
 * (LINK-36): 20-byte bursts 30 ms apart lost bytes on the bench,
 * 40 ms lost none, and it now uses a 50 ms gap (~280 B/s at the
 * module's 9600 baud resting rate). This queue mirrors that:
 *
 * - one GATT write outstanding at a time, ever (Android rule);
 * - chunks of at most 20 bytes and at most MTU-3, whichever is
 *   smaller (the module forwards in 20-byte pieces);
 * - a 60 ms quiet gap after every chunk completes before the next
 *   chunk may start, and enqueueing more data cannot bypass it;
 * - a chunk is only dropped after a bounded number of failed
 *   attempts (refused start or failed status), with a log line —
 *   never silently, never stuck forever.
 *
 * The caller picks the write type (see {@link #useWriteWithResponse})
 * and reports completion via {@link #onWriteComplete(boolean)}.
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

    public interface Log {
        void log(String line);
    }

    // BluetoothGattCharacteristic property bits (mirrored so this
    // class stays Android-free and testable on the JVM).
    public static final int PROPERTY_WRITE = 0x08;
    public static final int PROPERTY_WRITE_NO_RESPONSE = 0x04;

    /** The module forwards in 20-byte pieces; never write more. */
    public static final int MAX_CHUNK = 20;
    /** Quiet gap after each chunk (firmware LINK-36: 40 ms safe). */
    public static final long PACE_MS = 60;
    /** Delay before retrying a refused/failed chunk. */
    public static final long RETRY_MS = 200;
    /** Total attempts per chunk before it is dropped with a log. */
    public static final int MAX_ATTEMPTS = 4;

    private final Sender sender;
    private final Scheduler scheduler;
    private final Log log;
    private final Deque<byte[]> queue = new ArrayDeque<>();
    private int mtu = 23; // BLE default until negotiated
    private boolean paused; // e.g. while descriptor writes run
    private boolean busy; // a write is outstanding
    private boolean pacing; // inside the quiet gap / retry delay
    private int attempts; // attempts spent on the head chunk
    private int generation; // invalidates scheduled pumps on clear()

    public GattWriteQueue(Sender sender, Scheduler scheduler, Log log) {
        this.sender = sender;
        this.scheduler = scheduler;
        this.log = log;
    }

    /**
     * Prefer write-with-response whenever the characteristic offers
     * it: the completion callback then means the module actually
     * acknowledged the chunk, instead of Android merely queueing a
     * fire-and-forget write that the module may drop under load.
     * Write-without-response is only for characteristics that offer
     * nothing else (then the pacing gap is the only protection).
     */
    public static boolean useWriteWithResponse(int properties) {
        return (properties & PROPERTY_WRITE) != 0;
    }

    /** Chunk size for the negotiated MTU, capped at the module's 20. */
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

    public synchronized int pendingChunks() { return queue.size(); }

    /** Drop everything (disconnect); scheduled pumps become no-ops. */
    public synchronized void clear() {
        queue.clear();
        busy = false;
        pacing = false;
        attempts = 0;
        generation++;
    }

    /** Queue bytes, chunked to the current MTU/module limit, FIFO. */
    public synchronized void enqueue(byte[] data) {
        int chunk = chunkSize();
        for (int i = 0; i < data.length; i += chunk) {
            int n = Math.min(chunk, data.length - i);
            byte[] part = new byte[n];
            System.arraycopy(data, i, part, 0, n);
            queue.add(part);
        }
        pump();
    }

    /**
     * The outstanding write finished. Success retires the head chunk;
     * failure retries it (bounded). Either way the pacing gap runs
     * before the next chunk may start.
     */
    public synchronized void onWriteComplete(boolean success) {
        if (!busy) return; // stale/duplicate callback
        busy = false;
        if (success) {
            queue.poll();
            attempts = 0;
            pace(PACE_MS);
        } else {
            attempts++;
            if (attempts >= MAX_ATTEMPTS) {
                queue.poll();
                attempts = 0;
                log.log("BLE write failed " + MAX_ATTEMPTS
                        + " times; chunk dropped (frame will be "
                        + "retried by the link layer)");
            } else {
                log.log("BLE write failed; retrying chunk (attempt "
                        + (attempts + 1) + "/" + MAX_ATTEMPTS + ")");
            }
            pace(RETRY_MS);
        }
    }

    private void pump() {
        if (paused || busy || pacing || queue.isEmpty()) return;
        byte[] chunk = queue.peek();
        busy = true;
        boolean started;
        try {
            started = sender.send(chunk.clone());
        } catch (RuntimeException e) {
            started = false;
        }
        if (!started) {
            // Android refused (another GATT operation outstanding,
            // stack busy, ...). Actually schedule the retry this
            // time instead of leaving the chunk stuck at the head.
            busy = false;
            attempts++;
            if (attempts >= MAX_ATTEMPTS) {
                queue.poll();
                attempts = 0;
                log.log("BLE write refused by Android " + MAX_ATTEMPTS
                        + " times; chunk dropped (frame will be "
                        + "retried by the link layer)");
            } else {
                log.log("BLE write refused by Android; retrying in "
                        + RETRY_MS + " ms (attempt " + (attempts + 1)
                        + "/" + MAX_ATTEMPTS + ")");
            }
            pace(RETRY_MS);
        }
    }

    private void pace(long ms) {
        pacing = true;
        final int gen = generation;
        scheduler.after(ms, () -> {
            synchronized (GattWriteQueue.this) {
                if (gen != generation) return;
                pacing = false;
                pump();
            }
        });
    }
}
