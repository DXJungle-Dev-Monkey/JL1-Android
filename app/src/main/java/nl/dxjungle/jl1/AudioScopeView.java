package nl.dxjungle.jl1;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Professional audio scope for the acoustic path: FFT spectrum with peak
 * hold, waveform strip and level meter, in DX Jungle colours. Fed from
 * the existing capture/playback paths (12 kHz samples) — it never opens
 * the microphone itself, so it cannot disturb the JL1 decoder. Shows RX
 * audio coming in and TX audio going out, so you can see the analogue
 * audio actually arriving at / leaving the phone.
 */
public class AudioScopeView extends View {
    public enum Mode { IDLE, RX, TX }

    private static final int FFT_SIZE = 1024;
    private static final int BINS = FFT_SIZE / 2;
    private static final float SAMPLE_RATE = 12000f;
    private static final float DB_FLOOR = -90f;
    private static final float DB_CEIL = -6f;

    private final float[] ring = new float[FFT_SIZE];
    private int ringPos;
    private final float[] spectrumDb = new float[BINS];
    private final float[] peakDb = new float[BINS];
    private final float[] waveform = new float[FFT_SIZE];
    private volatile Mode mode = Mode.IDLE;
    private volatile float levelDb = DB_FLOOR;
    private volatile float peakLevelDb = DB_FLOOR;
    private long lastPeakAt;
    private boolean dirty = true;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public AudioScopeView(Context context) {
        super(context);
        for (int i = 0; i < BINS; i++) { spectrumDb[i] = DB_FLOOR; peakDb[i] = DB_FLOOR; }
    }

    public void setMode(Mode m) {
        if (mode != m) { mode = m; postInvalidate(); }
    }

    public Mode getMode() { return mode; }

    /** Feed 12 kHz samples from the RX capture or TX playback path. */
    public void pushSamples(float[] samples, Mode sampleMode) {
        if (samples == null || samples.length == 0) return;
        mode = sampleMode;
        synchronized (ring) {
            for (float s : samples) {
                ring[ringPos] = s;
                ringPos = (ringPos + 1) % FFT_SIZE;
            }
            // Snapshot in time order for waveform + FFT.
            for (int i = 0; i < FFT_SIZE; i++) {
                waveform[i] = ring[(ringPos + i) % FFT_SIZE];
            }
        }
        computeSpectrum();
        float rms = 0f;
        for (float s : samples) rms += s * s;
        rms = (float) Math.sqrt(rms / samples.length);
        float db = rms > 1e-6f ? (float) (20 * Math.log10(rms)) : DB_FLOOR;
        levelDb = Math.max(DB_FLOOR, db);
        long now = System.currentTimeMillis();
        if (db >= peakLevelDb || now - lastPeakAt > 1500) {
            peakLevelDb = Math.max(DB_FLOOR, db);
            lastPeakAt = now;
        }
        dirty = true;
        postInvalidate();
    }

    private void computeSpectrum() {
        float[] re = new float[FFT_SIZE];
        float[] im = new float[FFT_SIZE];
        synchronized (ring) {
            for (int i = 0; i < FFT_SIZE; i++) {
                // Hann window.
                float w = 0.5f - 0.5f * (float) Math.cos(2 * Math.PI * i / (FFT_SIZE - 1));
                re[i] = waveform[i] * w;
            }
        }
        fft(re, im);
        for (int bin = 0; bin < BINS; bin++) {
            float mag = (float) Math.hypot(re[bin], im[bin]) / (FFT_SIZE / 4f);
            float db = mag > 1e-7f ? (float) (20 * Math.log10(mag)) : DB_FLOOR;
            db = Math.max(DB_FLOOR, Math.min(DB_CEIL, db));
            // Smooth attack/release so the display is fluid, not jittery.
            spectrumDb[bin] = db > spectrumDb[bin]
                    ? spectrumDb[bin] + (db - spectrumDb[bin]) * 0.65f
                    : spectrumDb[bin] + (db - spectrumDb[bin]) * 0.18f;
            if (spectrumDb[bin] > peakDb[bin]) peakDb[bin] = spectrumDb[bin];
            else peakDb[bin] = Math.max(spectrumDb[bin], peakDb[bin] - 0.35f);
        }
    }

    /** Iterative radix-2 FFT. */
    static void fft(float[] re, float[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                float t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len;
            float wr = (float) Math.cos(ang), wi = (float) Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                float cwr = 1f, cwi = 0f;
                for (int k = 0; k < len / 2; k++) {
                    int a = i + k, b = i + k + len / 2;
                    float vr = re[b] * cwr - im[b] * cwi;
                    float vi = re[b] * cwi + im[b] * cwr;
                    re[b] = re[a] - vr; im[b] = im[a] - vi;
                    re[a] += vr; im[a] += vi;
                    float nwr = cwr * wr - cwi * wi;
                    cwi = cwr * wi + cwi * wr;
                    cwr = nwr;
                }
            }
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        float density = getResources().getDisplayMetrics().density;
        float pad = 10 * density;
        float meterW = 16 * density;
        float labelH = 16 * density;
        float waveH = h * 0.20f;
        float specTop = pad + labelH;
        float specBottom = h - waveH - labelH - pad;
        float specLeft = pad;
        float specRight = w - pad - meterW - 8 * density;

        // Panel background: deep jungle green with a soft vertical wash.
        paint.setShader(new LinearGradient(0, 0, 0, h,
                Color.parseColor("#0B2E1F"), Color.parseColor("#04150D"),
                Shader.TileMode.CLAMP));
        canvas.drawRoundRect(new RectF(0, 0, w, h), 14 * density, 14 * density, paint);
        paint.setShader(null);

        boolean tx = mode == Mode.TX;
        int accent = tx ? Color.parseColor("#FFD23F") : Color.parseColor("#3ECF7A");

        // Header: mode + level readout.
        paint.setTextSize(12 * density);
        paint.setFakeBoldText(true);
        paint.setColor(accent);
        String modeLabel = mode == Mode.TX ? "● TX AUDIO" : mode == Mode.RX ? "● RX AUDIO" : "○ AUDIO";
        canvas.drawText(modeLabel, specLeft, pad + 11 * density, paint);
        paint.setFakeBoldText(false);
        paint.setColor(Color.parseColor("#C8E6D5"));
        String levelText = String.format(java.util.Locale.US, "%.0f dBFS", levelDb);
        float levelW = paint.measureText(levelText);
        canvas.drawText(levelText, specRight - levelW, pad + 11 * density, paint);

        // dB gridlines.
        paint.setTextSize(9 * density);
        for (int db = -80; db <= -20; db += 20) {
            float y = dbToY(db, specTop, specBottom);
            paint.setColor(Color.argb(46, 200, 230, 213));
            paint.setStrokeWidth(1f);
            canvas.drawLine(specLeft, y, specRight, y, paint);
            paint.setColor(Color.argb(150, 200, 230, 213));
            canvas.drawText(String.valueOf(db), specLeft + 2 * density, y - 2 * density, paint);
        }

        // Spectrum: log-frequency bars, green -> banana gradient, peak hold.
        int bars = 72;
        float barW = (specRight - specLeft) / bars;
        for (int bar = 0; bar < bars; bar++) {
            double f0 = 80 * Math.pow(6000.0 / 80, (double) bar / bars);
            double f1 = 80 * Math.pow(6000.0 / 80, (double) (bar + 1) / bars);
            int bin0 = Math.max(1, (int) (f0 / SAMPLE_RATE * FFT_SIZE));
            int bin1 = Math.max(bin0 + 1, (int) (f1 / SAMPLE_RATE * FFT_SIZE));
            float db = DB_FLOOR, peak = DB_FLOOR;
            for (int bin = bin0; bin < Math.min(bin1, BINS); bin++) {
                db = Math.max(db, spectrumDb[bin]);
                peak = Math.max(peak, peakDb[bin]);
            }
            float x = specLeft + bar * barW;
            float y = dbToY(db, specTop, specBottom);
            float frac = (db - DB_FLOOR) / (DB_CEIL - DB_FLOOR);
            paint.setShader(new LinearGradient(0, specBottom, 0, specTop,
                    Color.parseColor("#14532D"),
                    frac > 0.82f ? Color.parseColor("#FFD23F")
                            : tx ? Color.parseColor("#E8B93C") : Color.parseColor("#3ECF7A"),
                    Shader.TileMode.CLAMP));
            canvas.drawRoundRect(new RectF(x + 0.5f, y, x + barW - 0.5f, specBottom),
                    2 * density, 2 * density, paint);
            paint.setShader(null);
            // Peak-hold tick.
            float peakY = dbToY(peak, specTop, specBottom);
            paint.setColor(Color.argb(220, 255, 255, 255));
            canvas.drawRect(x + 0.5f, peakY - 1.5f * density, x + barW - 0.5f, peakY, paint);
        }

        // Frequency axis labels (audio Hz, this is an audio tool).
        paint.setTextSize(9 * density);
        paint.setColor(Color.argb(170, 200, 230, 213));
        String[] freqLabels = {"100", "300", "1k", "3k", "6k Hz"};
        double[] freqValues = {100, 300, 1000, 3000, 6000};
        for (int i = 0; i < freqLabels.length; i++) {
            double frac = Math.log(freqValues[i] / 80) / Math.log(6000.0 / 80);
            float x = (float) (specLeft + frac * (specRight - specLeft));
            float tw = paint.measureText(freqLabels[i]);
            canvas.drawText(freqLabels[i],
                    Math.max(specLeft, Math.min(x - tw / 2, specRight - tw)),
                    specBottom + 12 * density, paint);
        }

        // Waveform strip.
        float waveTop = specBottom + labelH + 2 * density;
        float waveMid = waveTop + waveH / 2;
        paint.setColor(Color.argb(40, 200, 230, 213));
        canvas.drawLine(specLeft, waveMid, specRight, waveMid, paint);
        path.reset();
        int points = 240;
        for (int i = 0; i < points; i++) {
            float sample = waveform[i * FFT_SIZE / points];
            float x = specLeft + (specRight - specLeft) * i / (points - 1f);
            float y = waveMid - sample * (waveH / 2 - 2 * density);
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.6f * density);
        paint.setColor(accent);
        canvas.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);

        // Level meter with peak marker.
        float meterLeft = specRight + 8 * density;
        float meterTop = specTop, meterBottom = waveTop + waveH;
        paint.setColor(Color.argb(50, 200, 230, 213));
        canvas.drawRoundRect(new RectF(meterLeft, meterTop, meterLeft + meterW, meterBottom),
                4 * density, 4 * density, paint);
        float levelFrac = (levelDb - DB_FLOOR) / (0 - DB_FLOOR);
        float levelY = meterBottom - levelFrac * (meterBottom - meterTop);
        paint.setShader(new LinearGradient(0, meterBottom, 0, meterTop,
                Color.parseColor("#2A6B4A"),
                levelDb > -12 ? Color.parseColor("#FFD23F") : Color.parseColor("#3ECF7A"),
                Shader.TileMode.CLAMP));
        canvas.drawRoundRect(new RectF(meterLeft, levelY, meterLeft + meterW, meterBottom),
                4 * density, 4 * density, paint);
        paint.setShader(null);
        float peakFrac = (peakLevelDb - DB_FLOOR) / (0 - DB_FLOOR);
        float peakY = meterBottom - peakFrac * (meterBottom - meterTop);
        paint.setColor(Color.WHITE);
        canvas.drawRect(meterLeft, peakY - density, meterLeft + meterW, peakY, paint);

        // Keep peak decay animating briefly after audio stops.
        if (dirty) {
            dirty = false;
            postInvalidateDelayed(120);
        }
    }

    private float dbToY(float db, float top, float bottom) {
        float frac = (db - DB_FLOOR) / (DB_CEIL - DB_FLOOR);
        frac = Math.max(0f, Math.min(1f, frac));
        return bottom - frac * (bottom - top);
    }
}
