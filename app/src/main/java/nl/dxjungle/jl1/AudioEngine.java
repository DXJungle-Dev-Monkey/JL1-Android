package nl.dxjungle.jl1;

import android.annotation.SuppressLint;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;

/**
 * Acoustic coupling: phone microphone/speaker next to a handheld radio.
 * RX records at 48 kHz and decimates to the JL1 modem rate of 12 kHz.
 * Echo cancellation, noise suppression and AGC are disabled where the
 * device exposes them: they mangle data audio.
 */
public class AudioEngine {
    public interface RxListener { void onSamples(float[] samples12k); }

    /** Scope tap: RX capture samples and TX playback samples (12 kHz). */
    public interface ScopeListener {
        void onRxSamples(float[] samples12k);
        void onTxSamples(float[] samples12k);
    }

    private static final int RECORD_RATE = 48000;
    private final RxListener listener;
    private volatile ScopeListener scopeListener;
    private volatile boolean running;
    private volatile boolean txActive;
    private Thread rxThread;
    private AudioRecord record;

    public AudioEngine(RxListener listener) { this.listener = listener; }

    public void setScopeListener(ScopeListener l) { scopeListener = l; }

    public boolean isRunning() { return running; }
    public boolean isTxActive() { return txActive; }

    @SuppressLint("MissingPermission")
    public synchronized boolean startRx() {
        if (running) return true;
        int minBuf = AudioRecord.getMinBufferSize(RECORD_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) return false;
        record = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                RECORD_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(minBuf, RECORD_RATE));
        if (record.getState() != AudioRecord.STATE_INITIALIZED) {
            record.release(); record = null; return false;
        }
        disableEffects(record.getAudioSessionId());
        running = true;
        record.startRecording();
        rxThread = new Thread(() -> rxLoop(), "jl1-rx");
        rxThread.start();
        return true;
    }

    private void disableEffects(int sessionId) {
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                AcousticEchoCanceler fx = AcousticEchoCanceler.create(sessionId);
                if (fx != null) fx.setEnabled(false);
            }
            if (NoiseSuppressor.isAvailable()) {
                NoiseSuppressor fx = NoiseSuppressor.create(sessionId);
                if (fx != null) fx.setEnabled(false);
            }
            if (AutomaticGainControl.isAvailable()) {
                AutomaticGainControl fx = AutomaticGainControl.create(sessionId);
                if (fx != null) fx.setEnabled(false);
            }
        } catch (Exception ignored) { }
    }

    private void rxLoop() {
        short[] buf = new short[RECORD_RATE / 10]; // 100 ms
        float[] carry = new float[0];
        while (running) {
            int n = record.read(buf, 0, buf.length);
            if (n <= 0) continue;
            if (txActive) continue; // never decode our own speaker
            // Decimate 48k -> 12k with a 4-tap moving average (cheap FIR).
            int outLen = n / 4;
            float[] out = new float[outLen];
            for (int i = 0; i < outLen; i++) {
                int sum = buf[i * 4] + buf[i * 4 + 1] + buf[i * 4 + 2] + buf[i * 4 + 3];
                out[i] = sum / (4f * 32768f);
            }
            ScopeListener scope = scopeListener;
            if (scope != null) scope.onRxSamples(out);
            listener.onSamples(out);
        }
    }

    public synchronized void stopRx() {
        running = false;
        if (record != null) {
            try { record.stop(); } catch (Exception ignored) { }
            record.release();
            record = null;
        }
    }

    /**
     * Play modulated 12 kHz samples through the speaker, upsampled to
     * 48 kHz. Blocks until playback finished; call from a worker thread.
     * level is 0..1.
     */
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
                scope.onTxSamples(chunk);
                try { Thread.sleep(50); } catch (InterruptedException e) { return; }
            }
        }, "jl1-tx-scope").start();
    }

    public void playTx(float[] samples12k, float level) {
        txActive = true;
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
            track.play();
            startTxScopeFeed(samples12k, gain);
            long ms = (long) (samples12k.length * 1000.0 / Jl1Modem.SAMPLE_RATE) + 150;
            Thread.sleep(ms);
        } catch (Exception ignored) {
        } finally {
            if (track != null) {
                try { track.stop(); } catch (Exception ignored) { }
                track.release();
            }
            txActive = false;
        }
    }
}
