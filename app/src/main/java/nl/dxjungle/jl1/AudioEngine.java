package nl.dxjungle.jl1;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;

import java.util.ArrayList;
import java.util.List;

/**
 * Acoustic coupling: phone microphone/speaker next to a handheld radio.
 * RX records at 48 kHz and decimates to the JL1 modem rate of 12 kHz.
 *
 * Raw audio first (v0.2.4, after a field test where a tablet could hear
 * us on PSK Reporter but could not decode our audio): the capture
 * source is selectable, Auto prefers UNPROCESSED (no AGC / noise
 * suppression / echo cancellation in the HAL) where the device
 * supports it, and the AEC/NS/AGC effect objects are kept alive and
 * disabled for as long as RX runs. Previously they were local
 * variables; once released/GC'd the effect could silently come back.
 *
 * Levels are analysed on the raw 48 kHz PCM before decimation and
 * before the digital RX trim, so clipping at the microphone is seen
 * (and counted) exactly as it arrives.
 *
 * Self-healing (v0.2.16, backlog point 4 — old phone: waterfall
 * stops, app stops, also after restart): the RX thread used to
 * die silently on any scope/decoder exception or read error
 * while {@code running} stayed true, so nothing restarted it
 * and no error was shown. Now every callback is isolated (a
 * scope failure can never kill capture or the decoder, and
 * vice versa), read errors end the loop with a recorded
 * reason, a capture heartbeat lets the host watchdog restart
 * a dead capture with backoff, and all of it is visible in
 * the audio debug panel. See {@link AudioWatchdog}.
 */
public class AudioEngine {
    public interface RxListener { void onSamples(float[] samples12k); }

    /** Scope tap: RX capture samples and TX playback samples (12 kHz). */
    public interface ScopeListener {
        void onRxSamples(float[] samples12k);
        void onTxSamples(float[] samples12k);
        /** Raw (pre-trim) RX levels / TX levels, for the clipping alert. */
        void onLevels(AudioLevels.Stats stats, boolean tx);
    }

    /** Capture source choice from Settings. */
    public enum SourceChoice {
        AUTO("Auto (raw if supported)"),
        UNPROCESSED("Unprocessed (raw)"),
        VOICE_RECOGNITION("Voice recognition"),
        MICROPHONE("Microphone");

        public final String label;
        SourceChoice(String label) { this.label = label; }

        public static SourceChoice fromOrdinal(int ordinal) {
            SourceChoice[] values = values();
            return ordinal >= 0 && ordinal < values.length
                    ? values[ordinal] : AUTO;
        }
    }

    public static final int RECORD_RATE = 48000;

    private final Context context;
    private final RxListener listener;
    private volatile ScopeListener scopeListener;
    private volatile boolean running;
    private volatile boolean txActive;
    private volatile boolean txStopRequested;
    private volatile AudioTrack txTrack;
    private Thread rxThread;
    private AudioRecord record;

    // Capture health for the watchdog + audio debug (v0.2.16).
    private volatile long lastCaptureAtMs;
    private volatile long captureStartedAtMs;
    private volatile String lastError = "";
    private volatile int captureErrors;
    private volatile int scopeErrors;
    private volatile int decoderErrors;
    private volatile boolean scopeDegraded;
    private volatile boolean captureDead;
    /** Bumped per start/stop so a dying old RX thread cannot
     *  mark a fresh capture dead (watchdog restart race). */
    private volatile int rxGeneration;

    private volatile SourceChoice sourceChoice = SourceChoice.AUTO;
    private volatile int trimDb;
    private volatile int actualSource = -1;
    private volatile String fallbackNote = "";
    private volatile AudioLevels.Stats latestStats;
    private final AudioLevels.ClipWindow clipWindow = new AudioLevels.ClipWindow();

    // Effect objects MUST stay referenced while RX runs: releasing (or
    // GC'ing) them can re-enable the effect in the audio HAL.
    private AcousticEchoCanceler echoCanceler;
    private NoiseSuppressor noiseSuppressor;
    private AutomaticGainControl gainControl;
    private volatile String aecStatus = "not started";
    private volatile String nsStatus = "not started";
    private volatile String agcStatus = "not started";

    public AudioEngine(Context context, RxListener listener) {
        this.context = context == null ? null : context.getApplicationContext();
        this.listener = listener;
    }

    public void setScopeListener(ScopeListener l) { scopeListener = l; }

    public boolean isRunning() { return running; }
    public boolean isTxActive() { return txActive; }
    /** Last successful microphone read (watchdog heartbeat). */
    public long getLastCaptureAtMs() { return lastCaptureAtMs; }
    public long getCaptureStartedAtMs() { return captureStartedAtMs; }
    /** True when the RX loop ended while RX was still wanted. */
    public boolean isCaptureDead() { return captureDead; }
    public String getLastError() { return lastError; }
    public int getCaptureErrors() { return captureErrors; }
    public int getScopeErrors() { return scopeErrors; }
    public int getDecoderErrors() { return decoderErrors; }
    /** Scope feed disabled after repeated scope failures. */
    public boolean isScopeDegraded() { return scopeDegraded; }

    private void noteError(String where, Throwable t) {
        lastError = where + ": " + t.getClass().getSimpleName()
                + (t.getMessage() == null ? "" : " " + t.getMessage());
    }
    public SourceChoice getSourceChoice() { return sourceChoice; }
    public void setSourceChoice(SourceChoice choice) {
        sourceChoice = choice == null ? SourceChoice.AUTO : choice;
    }
    public int getTrimDb() { return trimDb; }
    public void setTrimDb(int db) {
        trimDb = Math.max(-24, Math.min(12, db));
    }

    /** True when the HAL advertises a truly unprocessed capture path. */
    public boolean isUnprocessedSupported() {
        if (context == null) return false;
        try {
            AudioManager am = (AudioManager) context
                    .getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return false;
            String value = am.getProperty(
                    AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED);
            return "true".equalsIgnoreCase(value);
        } catch (Exception e) {
            return false;
        }
    }

    public String getActualSourceLabel() {
        return actualSource < 0 ? "not started" : sourceLabel(actualSource);
    }

    public String getFallbackNote() { return fallbackNote; }
    public AudioLevels.Stats getLatestStats() { return latestStats; }
    public int getClipCountLast10s() {
        return clipWindow.clipCountLast10s(System.currentTimeMillis());
    }
    public double getClipPercentLast10s() {
        return clipWindow.clipPercentLast10s(System.currentTimeMillis());
    }
    public void resetClipCounter() { clipWindow.reset(); }
    public String getAecStatus() { return aecStatus; }
    public String getNsStatus() { return nsStatus; }
    public String getAgcStatus() { return agcStatus; }

    static String sourceLabel(int source) {
        switch (source) {
            case MediaRecorder.AudioSource.UNPROCESSED:
                return "UNPROCESSED (raw)";
            case MediaRecorder.AudioSource.VOICE_RECOGNITION:
                return "VOICE_RECOGNITION";
            case MediaRecorder.AudioSource.MIC:
                return "MIC";
            case MediaRecorder.AudioSource.VOICE_COMMUNICATION:
                return "VOICE_COMMUNICATION";
            default:
                return "source " + source;
        }
    }

    /** Candidate sources in fallback order for the chosen setting. */
    private List<Integer> candidateSources() {
        List<Integer> out = new ArrayList<>();
        boolean raw = isUnprocessedSupported();
        switch (sourceChoice) {
            case UNPROCESSED:
                out.add(MediaRecorder.AudioSource.UNPROCESSED);
                out.add(MediaRecorder.AudioSource.VOICE_RECOGNITION);
                out.add(MediaRecorder.AudioSource.MIC);
                break;
            case VOICE_RECOGNITION:
                out.add(MediaRecorder.AudioSource.VOICE_RECOGNITION);
                out.add(MediaRecorder.AudioSource.MIC);
                break;
            case MICROPHONE:
                out.add(MediaRecorder.AudioSource.MIC);
                out.add(MediaRecorder.AudioSource.VOICE_RECOGNITION);
                break;
            case AUTO:
            default:
                if (raw) out.add(MediaRecorder.AudioSource.UNPROCESSED);
                out.add(MediaRecorder.AudioSource.VOICE_RECOGNITION);
                out.add(MediaRecorder.AudioSource.MIC);
                break;
        }
        return out;
    }

    @SuppressLint("MissingPermission")
    public synchronized boolean startRx() {
        if (running && !captureDead) return true;
        captureStartedAtMs = System.currentTimeMillis();
        if (captureDead && record != null) {
            // Watchdog restart after a dead loop: release the
            // corpse before opening a fresh capture.
            try { record.stop(); } catch (Exception ignored) { }
            try { record.release(); } catch (Exception ignored) { }
            record = null;
            releaseEffects();
        }
        captureDead = false;
        scopeDegraded = false;
        scopeErrors = 0;
        int minBuf = AudioRecord.getMinBufferSize(RECORD_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) return false;
        List<Integer> candidates = candidateSources();
        StringBuilder notes = new StringBuilder();
        for (int source : candidates) {
            AudioRecord candidate = null;
            try {
                candidate = new AudioRecord(source, RECORD_RATE,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        Math.max(minBuf, RECORD_RATE));
                if (candidate.getState() != AudioRecord.STATE_INITIALIZED) {
                    notes.append(sourceLabel(source))
                            .append(" failed to initialise; ");
                    candidate.release();
                    continue;
                }
                candidate.startRecording();
                if (candidate.getRecordingState()
                        != AudioRecord.RECORDSTATE_RECORDING) {
                    notes.append(sourceLabel(source))
                            .append(" did not start recording; ");
                    candidate.release();
                    continue;
                }
            } catch (Exception e) {
                notes.append(sourceLabel(source)).append(" error: ")
                        .append(e.getClass().getSimpleName()).append("; ");
                if (candidate != null) {
                    try { candidate.release(); } catch (Exception ignored) { }
                }
                continue;
            }
            record = candidate;
            actualSource = source;
            fallbackNote = notes.length() == 0 ? ""
                    : notes + "fell back to " + sourceLabel(source);
            disableEffects(record.getAudioSessionId());
            running = true;
            final int generation = ++rxGeneration;
            rxThread = new Thread(() -> rxLoop(generation), "jl1-rx");
            rxThread.start();
            return true;
        }
        actualSource = -1;
        fallbackNote = notes + "no capture source worked";
        lastError = "microphone start failed: " + fallbackNote;
        captureErrors++;
        return false;
    }

    private void disableEffects(int sessionId) {
        // Keep every created effect object in a field until stopRx():
        // a released/GC'd effect object can let the HAL turn the
        // processing back on, which is exactly what mangles JL1 audio.
        try {
            if (!AcousticEchoCanceler.isAvailable()) {
                aecStatus = "not available on this device";
            } else {
                echoCanceler = AcousticEchoCanceler.create(sessionId);
                if (echoCanceler == null) {
                    aecStatus = "available, but create() returned null";
                } else {
                    echoCanceler.setEnabled(false);
                    aecStatus = echoCanceler.getEnabled()
                            ? "STILL ON (disable refused)" : "disabled";
                }
            }
        } catch (Exception e) {
            aecStatus = "error: " + e.getClass().getSimpleName();
        }
        try {
            if (!NoiseSuppressor.isAvailable()) {
                nsStatus = "not available on this device";
            } else {
                noiseSuppressor = NoiseSuppressor.create(sessionId);
                if (noiseSuppressor == null) {
                    nsStatus = "available, but create() returned null";
                } else {
                    noiseSuppressor.setEnabled(false);
                    nsStatus = noiseSuppressor.getEnabled()
                            ? "STILL ON (disable refused)" : "disabled";
                }
            }
        } catch (Exception e) {
            nsStatus = "error: " + e.getClass().getSimpleName();
        }
        try {
            if (!AutomaticGainControl.isAvailable()) {
                agcStatus = "not available on this device";
            } else {
                gainControl = AutomaticGainControl.create(sessionId);
                if (gainControl == null) {
                    agcStatus = "available, but create() returned null";
                } else {
                    gainControl.setEnabled(false);
                    agcStatus = gainControl.getEnabled()
                            ? "STILL ON (disable refused)" : "disabled";
                }
            }
        } catch (Exception e) {
            agcStatus = "error: " + e.getClass().getSimpleName();
        }
    }

    private void releaseEffects() {
        if (echoCanceler != null) {
            try { echoCanceler.release(); } catch (Exception ignored) { }
            echoCanceler = null;
        }
        if (noiseSuppressor != null) {
            try { noiseSuppressor.release(); } catch (Exception ignored) { }
            noiseSuppressor = null;
        }
        if (gainControl != null) {
            try { gainControl.release(); } catch (Exception ignored) { }
            gainControl = null;
        }
    }

    private void rxLoop(int generation) {
        short[] buf = new short[RECORD_RATE / 10]; // 100 ms
        AudioRecord rec = record;
        try {
            while (running && generation == rxGeneration
                    && rec != null) {
                int n;
                try {
                    n = rec.read(buf, 0, buf.length);
                } catch (Throwable t) {
                    if (running && generation == rxGeneration) {
                        captureErrors++;
                        noteError("microphone read", t);
                    }
                    break;
                }
                if (n < 0) {
                    // AudioRecord error code (dead object, bad
                    // value, invalid operation...). The old code
                    // spun continue here at full CPU forever.
                    if (running && generation == rxGeneration) {
                        captureErrors++;
                        lastError = "microphone read error " + n
                                + " — capture will restart";
                    }
                    break;
                }
                if (n == 0) {
                    try { Thread.sleep(20); }
                    catch (InterruptedException e) { break; }
                    continue;
                }
                // Heartbeat even while TX plays: capture is
                // alive, only decoding our own speaker is muted.
                lastCaptureAtMs = System.currentTimeMillis();
                if (txActive) continue;
                try {
                    processChunk(buf, n);
                } catch (Throwable t) {
                    // One bad chunk (incl. OOM in a callback)
                    // must never kill capture: count, surface,
                    // keep reading. Repeated scope failures
                    // degrade the scope only (processChunk).
                    captureErrors++;
                    noteError("RX processing", t);
                }
            }
        } finally {
            if (running && generation == rxGeneration) {
                // Loop ended while RX is still wanted: say so
                // loudly — the host watchdog restarts capture
                // with backoff instead of silent death.
                captureDead = true;
                running = false;
                if (lastError.isEmpty()) {
                    lastError = "capture stopped unexpectedly"
                            + " — watchdog will restart it";
                }
            }
        }
    }

    /**
     * One captured chunk: levels, decimate, scope, decoder.
     * Scope and decoder callbacks are isolated from each
     * other and from capture: a throwing scope (FFT/waterfall
     * on a low-end phone) disables only the scope feed after
     * repeated failures, a throwing decoder only loses that
     * chunk — neither can freeze the waterfall *and* the
     * decoder by killing the RX thread (the old bug).
     */
    private void processChunk(short[] buf, int n) {
        // Raw level analysis BEFORE decimation and trim: this is
        // where analogue clipping shows up.
        AudioLevels.Stats stats = AudioLevels.analyze(buf, n);
        latestStats = stats;
        clipWindow.add(System.currentTimeMillis(),
                stats.clipCount, stats.sampleCount);
        ScopeListener scope = scopeListener;
        if (scope != null && !scopeDegraded) {
            try {
                scope.onLevels(stats, false);
            } catch (Throwable t) {
                noteScopeError(t);
            }
        }
        // Decimate 48k -> 12k with a 4-tap moving average (cheap FIR),
        // then apply the digital RX trim for decoder + scope.
        float gain = (float) AudioLevels.gainForDb(trimDb);
        int outLen = n / 4;
        float[] out = new float[outLen];
        for (int i = 0; i < outLen; i++) {
            int sum = buf[i * 4] + buf[i * 4 + 1] + buf[i * 4 + 2] + buf[i * 4 + 3];
            float v = sum / (4f * 32768f) * gain;
            out[i] = Math.max(-1f, Math.min(1f, v));
        }
        if (scope != null && !scopeDegraded) {
            try {
                scope.onRxSamples(out);
            } catch (Throwable t) {
                noteScopeError(t);
            }
        }
        try {
            listener.onSamples(out);
        } catch (Throwable t) {
            decoderErrors++;
            noteError("decoder", t);
        }
    }

    private void noteScopeError(Throwable t) {
        scopeErrors++;
        noteError("scope", t);
        if (scopeErrors >= 3) {
            // Waterfall/scope is a display: sacrifice it, keep
            // capture + decoder alive, and say so in debug.
            scopeDegraded = true;
            lastError = "scope disabled after " + scopeErrors
                    + " errors (" + t.getClass().getSimpleName()
                    + ") — decoder keeps running";
        }
    }

    public synchronized void stopRx() {
        running = false;
        captureDead = false;
        rxGeneration++;
        if (record != null) {
            try { record.stop(); } catch (Exception ignored) { }
            record.release();
            record = null;
        }
        releaseEffects();
        actualSource = -1;
    }

    /** Feed the scope the TX waveform in real time while it plays. */
    private void startTxScopeFeed(final float[] samples12k, final float gain) {
        final ScopeListener scope = scopeListener;
        if (scope == null) return;
        new Thread(() -> {
            int slice = Jl1Modem.SAMPLE_RATE / 20; // 50 ms
            for (int off = 0; off < samples12k.length && txActive; off += slice) {
                int len = Math.min(slice, samples12k.length - off);
                float[] chunk = new float[len];
                for (int i = 0; i < len; i++) chunk[i] = samples12k[off + i] * gain;
                if (scopeDegraded) return;
                try {
                    scope.onTxSamples(chunk);
                    // TX level check too: a TX level that clips here will
                    // also distort in the radio's FM limiter.
                    scope.onLevels(AudioLevels.analyze(chunk, len), true);
                } catch (Throwable t) {
                    noteScopeError(t);
                    return;
                }
                try { Thread.sleep(50); } catch (InterruptedException e) { return; }
            }
        }, "jl1-tx-scope").start();
    }

    /**
     * Play modulated 12 kHz samples through the speaker, upsampled to
     * 48 kHz. Blocks until playback finished; call from a worker thread.
     * level is 0..1.
     */
    /**
     * Stop TX playback now (VOX/manual Stop button). The radio
     * unkeys when the audio ends (VOX) or the operator releases
     * PTT; RX stays muted until playTx returns.
     */
    public void stopTx() {
        txStopRequested = true;
        AudioTrack track = txTrack;
        if (track != null) {
            try { track.pause(); } catch (Exception ignored) { }
            try { track.flush(); } catch (Exception ignored) { }
        }
    }

    public void playTx(float[] samples12k, float level) {
        txActive = true;
        txStopRequested = false;
        AudioTrack track = null;
        try {
            int outLen = samples12k.length * 4;
            short[] pcm = new short[outLen];
            float gain = Math.max(0f, Math.min(1f, level));
            for (int i = 0; i < samples12k.length; i++) {
                float a = samples12k[i];
                float b = i + 1 < samples12k.length ? samples12k[i + 1] : a;
                for (int k = 0; k < 4; k++) {
                    float v = a + (b - a) * (k / 4f);
                    int s = Math.round(v * gain * 32767f);
                    pcm[i * 4 + k] = (short) Math.max(-32768, Math.min(32767, s));
                }
            }
            int minBuf = AudioTrack.getMinBufferSize(RECORD_RATE,
                    AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(RECORD_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build())
                    .setBufferSizeInBytes(Math.max(minBuf, pcm.length * 2))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build();
            track.write(pcm, 0, pcm.length);
            txTrack = track;
            track.play();
            startTxScopeFeed(samples12k, gain);
            long ms = (long) (samples12k.length * 1000.0 / Jl1Modem.SAMPLE_RATE) + 150;
            // Sleep in slices so Stop takes effect immediately.
            long waited = 0;
            while (waited < ms && !txStopRequested) {
                long slice = Math.min(50, ms - waited);
                Thread.sleep(slice);
                waited += slice;
            }
        } catch (Exception ignored) {
        } finally {
            txTrack = null;
            if (track != null) {
                try { track.stop(); } catch (Exception ignored) { }
                track.release();
            }
            txActive = false;
        }
    }
}
