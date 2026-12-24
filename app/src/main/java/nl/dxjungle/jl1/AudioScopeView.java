package nl.dxjungle.jl1;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Professional audio scope for the acoustic path: FFT spectrum with
 * peak hold and a thin waveform strip on top (about two thirds), a
 * scrolling waterfall of the same FFT below it (about one third) in
 * the Monkey Talkie CW-decoder heat
 * colours, plus a level meter. Fed from
 * the existing capture/playback paths (12 kHz samples) — it never opens
 * the microphone itself, so it cannot disturb the JL1 decoder. Shows RX
 * audio coming in and TX audio going out, so you can see the analogue
 * audio actually arriving at / leaving the phone.
 *
 * Low-end guard (v0.2.16): the FFT/waterfall step is paced
 * adaptively ({@link AudioWatchdog.ScopePacer}) — a slow
 * phone gets a slower waterfall instead of a frozen app —
 * buffers and the Hann window are reused instead of allocated
 * per chunk, onDraw allocates no per-bar gradients, and
 * pushSamples never throws into the capture thread.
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
    // Clipping / hot alert with ~2 s hold, fed from raw pre-trim RX
    // levels (AudioEngine) and from the scope samples themselves (TX).
    private volatile long clippingUntil;
    private volatile long hotUntil;
    private volatile boolean alertTx;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waterfallPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Path path = new Path();
    private final RectF waterfallRect = new RectF();
    private final RectF barRect = new RectF();

    // Waterfall history: one row per ~90 ms of FFT data, newest on top,
    // older rows sink down. Pixels live in a reused array + bitmap, so
    // onDraw never allocates for the waterfall.
    private static final int WATERFALL_COLS = 144;
    private static final int WATERFALL_ROWS = 48;
    private final int[] waterfallPixels = new int[WATERFALL_COLS * WATERFALL_ROWS];
    private final Bitmap waterfallBitmap = Bitmap.createBitmap(
            WATERFALL_COLS, WATERFALL_ROWS, Bitmap.Config.ARGB_8888);
    private long lastWaterfallAt;
    // Reused FFT workspace + window (was allocated per chunk).
    private final float[] fftRe = new float[FFT_SIZE];
    private final float[] fftIm = new float[FFT_SIZE];
    private final float[] hann = new float[FFT_SIZE];
    // Adaptive pacing + health for the audio debug panel.
    private AudioWatchdog.ScopePacer pacer =
            new AudioWatchdog.ScopePacer(false);
    private long lastStepAt;
    private volatile long lastPushAt;
    private volatile long frames;
    private volatile long pacedFrames;
    private volatile int scopeErrors;

    public AudioScopeView(Context context) {
        super(context);
        for (int i = 0; i < FFT_SIZE; i++) {
            hann[i] = 0.5f - 0.5f * (float) Math.cos(
                    2 * Math.PI * i / (FFT_SIZE - 1));
        }
        for (int i = 0; i < BINS; i++) { spectrumDb[i] = DB_FLOOR; peakDb[i] = DB_FLOOR; }
        java.util.Arrays.fill(waterfallPixels, WaterfallPalette.colorForFraction(0f));
        waterfallBitmap.setPixels(waterfallPixels, 0, WATERFALL_COLS,
                0, 0, WATERFALL_COLS, WATERFALL_ROWS);
    }

    public void setMode(Mode m) {
        if (mode != m) { mode = m; postInvalidate(); }
    }

    public Mode getMode() { return mode; }

    /** Start paced down on a low-end device (host decides). */
    public void setLowEndMode(boolean lowEnd) {
        pacer = new AudioWatchdog.ScopePacer(lowEnd);
    }

    public String paceLabel() { return pacer.label(); }
    public long getLastPushAtMs() { return lastPushAt; }
    public long getFrames() { return frames; }
    public long getPacedFrames() { return pacedFrames; }
    public int getScopeErrors() { return scopeErrors; }

    /**
     * Level alert from the raw capture path (pre-trim RX) or the TX
     * feed. CLIPPING holds a red border + banner for ~2 s so it cannot
     * be missed; HOT (peak >= -6 dBFS, no clipping) warns in amber.
     */
    public void setLevelAlert(AudioLevels.Stats stats, boolean tx) {
        if (stats == null) return;
        long now = System.currentTimeMillis();
        switch (stats.alert()) {
            case CLIPPING:
                clippingUntil = now + 2000;
                alertTx = tx;
                postInvalidate();
                break;
            case HOT:
                if (now >= clippingUntil) {
                    hotUntil = now + 2000;
                    alertTx = tx;
                    postInvalidate();
                }
                break;
            default:
                break;
        }
    }

    /**
     * Feed 12 kHz samples from the RX capture or TX playback
     * path. Never throws: a scope failure is counted and the
     * chunk dropped, capture/decoder carry on (the old code
     * let a scope exception kill the RX thread). The FFT +
     * waterfall step is paced: on a slow device chunks still
     * update the ring/level, but the expensive step runs at
     * the pacer's interval instead of every chunk.
     */
    public void pushSamples(float[] samples, Mode sampleMode) {
        if (samples == null || samples.length == 0) return;
        try {
            pushSamplesInner(samples, sampleMode);
        } catch (Throwable t) {
            scopeErrors++;
        }
    }

    private void pushSamplesInner(float[] samples, Mode sampleMode) {
        mode = sampleMode;
        lastPushAt = System.currentTimeMillis();
        frames++;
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
        // The scope samples themselves can clip too (TX level too high,
        // or RX trim pushed into digital clipping).
        setLevelAlert(AudioLevels.analyze(samples, samples.length),
                sampleMode == Mode.TX);
        long now = System.currentTimeMillis();
        if (pacer.due(now, lastStepAt)) {
            long stepStart = System.nanoTime();
            computeSpectrum();
            maybeAddWaterfallRow();
            lastStepAt = now;
            pacer.noteStepMs(
                    (System.nanoTime() - stepStart) / 1_000_000);
        } else {
            pacedFrames++;
        }
        float rms = 0f;
        for (float s : samples) rms += s * s;
        rms = (float) Math.sqrt(rms / samples.length);
        float db = rms > 1e-6f ? (float) (20 * Math.log10(rms)) : DB_FLOOR;
        levelDb = Math.max(DB_FLOOR, db);
        if (db >= peakLevelDb || now - lastPeakAt > 1500) {
            peakLevelDb = Math.max(DB_FLOOR, db);
            lastPeakAt = now;
        }
        dirty = true;
        postInvalidate();
    }

    private void computeSpectrum() {
        float[] re = fftRe;
        float[] im = fftIm;
        synchronized (ring) {
            for (int i = 0; i < FFT_SIZE; i++) {
                re[i] = waveform[i] * hann[i];
                im[i] = 0f;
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

    /**
     * Scroll the waterfall by one row when fresh FFT data arrives
     * (throttled so the history covers several seconds). Columns use
     * the same log-frequency mapping as the spectrum bars above, so a
     * tone lines up vertically between scope and waterfall.
     */
    private void maybeAddWaterfallRow() {
        long now = System.currentTimeMillis();
        if (now - lastWaterfallAt < pacer.waterfallIntervalMs()) return;
        lastWaterfallAt = now;
        // Older rows sink one step down.
        System.arraycopy(waterfallPixels, 0, waterfallPixels,
                WATERFALL_COLS, WATERFALL_COLS * (WATERFALL_ROWS - 1));
        for (int col = 0; col < WATERFALL_COLS; col++) {
            double f0 = 80 * Math.pow(6000.0 / 80, (double) col / WATERFALL_COLS);
            double f1 = 80 * Math.pow(6000.0 / 80, (double) (col + 1) / WATERFALL_COLS);
            int bin0 = Math.max(1, (int) (f0 / SAMPLE_RATE * FFT_SIZE));
            int bin1 = Math.max(bin0 + 1, (int) (f1 / SAMPLE_RATE * FFT_SIZE));
            float db = DB_FLOOR;
            for (int bin = bin0; bin < Math.min(bin1, BINS); bin++) {
                db = Math.max(db, spectrumDb[bin]);
            }
            waterfallPixels[col] = WaterfallPalette.colorForDb(db, DB_FLOOR, DB_CEIL);
        }
        waterfallBitmap.setPixels(waterfallPixels, 0, WATERFALL_COLS,
                0, 0, WATERFALL_COLS, WATERFALL_ROWS);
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
        // Spectrum about two thirds, thin waveform strip, waterfall
        // about one third (panel is 150 dp since v0.2.7).
        float specTop = pad + labelH;
        float specBottom = h * 0.52f;
        float waveH = h * 0.07f;
        float waterfallTop = specBottom + labelH + waveH + 4 * density;
        float waterfallBottom = h - pad;
        float specLeft = pad;
        float specRight = w - pad - meterW - 8 * density;

        // Panel background: Monkey Talkie gradient-top into tile green.
        paint.setShader(new LinearGradient(0, 0, 0, h,
                Color.parseColor("#193B25"), Color.parseColor("#0E1A12"),
                Shader.TileMode.CLAMP));
        canvas.drawRoundRect(new RectF(0, 0, w, h), 14 * density, 14 * density, paint);
        paint.setShader(null);

        boolean tx = mode == Mode.TX;
        int accent = tx ? Color.parseColor("#E8BC60") : Color.parseColor("#80D94B");

        // Header: mode + level readout.
        paint.setTextSize(12 * density);
        paint.setFakeBoldText(true);
        paint.setColor(accent);
        String modeLabel = mode == Mode.TX ? "● TX AUDIO" : mode == Mode.RX ? "● RX AUDIO" : "○ AUDIO";
        canvas.drawText(modeLabel, specLeft, pad + 11 * density, paint);
        paint.setFakeBoldText(false);
        paint.setColor(Color.parseColor("#A5B7A5"));
        String levelText = String.format(java.util.Locale.US, "%.0f dBFS", levelDb);
        float levelW = paint.measureText(levelText);
        canvas.drawText(levelText, specRight - levelW, pad + 11 * density, paint);

        // dB gridlines.
        paint.setTextSize(9 * density);
        for (int db = -80; db <= -20; db += 20) {
            float y = dbToY(db, specTop, specBottom);
            paint.setColor(Color.argb(46, 165, 183, 165));
            paint.setStrokeWidth(1f);
            canvas.drawLine(specLeft, y, specRight, y, paint);
            paint.setColor(Color.argb(150, 165, 183, 165));
            canvas.drawText(String.valueOf(db), specLeft + 2 * density, y - 2 * density, paint);
        }

        // Spectrum: log-frequency bars, RX green / TX amber, peak hold.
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
            // Solid colour, no per-bar gradient allocation:
            // 72 gradients per frame is real work on an old
            // phone's UI thread (v0.2.16 low-end guard).
            paint.setColor(frac > 0.82f || tx
                    ? Color.parseColor("#E8BC60")
                    : Color.parseColor("#9AF36B"));
            barRect.set(x + 0.5f, y, x + barW - 0.5f, specBottom);
            canvas.drawRoundRect(barRect,
                    2 * density, 2 * density, paint);
            // Peak-hold tick.
            float peakY = dbToY(peak, specTop, specBottom);
            paint.setColor(Color.argb(220, 255, 255, 255));
            canvas.drawRect(x + 0.5f, peakY - 1.5f * density, x + barW - 0.5f, peakY, paint);
        }

        // Frequency axis labels (audio Hz, this is an audio tool).
        paint.setTextSize(9 * density);
        paint.setColor(Color.argb(170, 165, 183, 165));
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
        paint.setColor(Color.argb(40, 165, 183, 165));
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

        // Waterfall: scrolling FFT history, newest row at the top,
        // frequency-aligned with the spectrum above it.
        waterfallRect.set(specLeft, waterfallTop, specRight, waterfallBottom);
        canvas.drawBitmap(waterfallBitmap, null, waterfallRect, waterfallPaint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        paint.setColor(Color.argb(70, 165, 183, 165));
        canvas.drawRect(waterfallRect, paint);
        paint.setStyle(Paint.Style.FILL);

        // Level meter with peak marker.
        float meterLeft = specRight + 8 * density;
        float meterTop = specTop, meterBottom = waterfallBottom;
        paint.setColor(Color.argb(50, 165, 183, 165));
        canvas.drawRoundRect(new RectF(meterLeft, meterTop, meterLeft + meterW, meterBottom),
                4 * density, 4 * density, paint);
        float levelFrac = (levelDb - DB_FLOOR) / (0 - DB_FLOOR);
        float levelY = meterBottom - levelFrac * (meterBottom - meterTop);
        paint.setShader(new LinearGradient(0, meterBottom, 0, meterTop,
                Color.parseColor("#36533D"),
                levelDb > -12 ? Color.parseColor("#E8BC60")
                        : tx ? Color.parseColor("#E8BC60") : Color.parseColor("#80D94B"),
                Shader.TileMode.CLAMP));
        canvas.drawRoundRect(new RectF(meterLeft, levelY, meterLeft + meterW, meterBottom),
                4 * density, 4 * density, paint);
        paint.setShader(null);
        float peakFrac = (peakLevelDb - DB_FLOOR) / (0 - DB_FLOOR);
        float peakY = meterBottom - peakFrac * (meterBottom - meterTop);
        paint.setColor(Color.WHITE);
        canvas.drawRect(meterLeft, peakY - density, meterLeft + meterW, peakY, paint);

        drawLevelAlert(canvas, w, h, density);

        // Keep peak decay animating briefly after audio stops.
        if (dirty) {
            dirty = false;
            postInvalidateDelayed(120);
        }
    }

    private void drawLevelAlert(Canvas canvas, float w, float h, float density) {
        long now = System.currentTimeMillis();
        boolean clipping = now < clippingUntil;
        boolean hot = !clipping && now < hotUntil;
        if (!clipping && !hot) return;
        int color = clipping ? Color.parseColor("#FF4444")
                : Color.parseColor("#E8BC60");
        // Unmissable border around the whole scope.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3 * density);
        paint.setColor(color);
        float inset = 1.5f * density;
        canvas.drawRoundRect(new RectF(inset, inset, w - inset, h - inset),
                14 * density, 14 * density, paint);
        paint.setStyle(Paint.Style.FILL);
        // Banner with plain-language text, English + Dutch like the
        // download page: test friends must understand it at a glance.
        String text = clipping
                ? (alertTx ? "\u26a0 CLIPPING \u2014 TX TOO LOUD / TE HARD"
                           : "\u26a0 CLIPPING \u2014 TOO LOUD / TE HARD")
                : "\u26a0 HOT \u2014 near clipping / bijna te hard";
        paint.setTextSize(13 * density);
        paint.setFakeBoldText(true);
        float textW = paint.measureText(text);
        float bannerW = Math.min(w - 16 * density, textW + 24 * density);
        float bannerH = 26 * density;
        float bannerX = (w - bannerW) / 2;
        float bannerY = 8 * density;
        paint.setColor(clipping ? Color.parseColor("#B71C1C")
                : Color.parseColor("#4A3A10"));
        canvas.drawRoundRect(new RectF(bannerX, bannerY,
                        bannerX + bannerW, bannerY + bannerH),
                8 * density, 8 * density, paint);
        paint.setColor(Color.WHITE);
        canvas.drawText(text, bannerX + (bannerW - textW) / 2,
                bannerY + bannerH / 2 + 4.5f * density, paint);
        paint.setFakeBoldText(false);
        // Redraw when the hold expires so the alert clears itself.
        long until = clipping ? clippingUntil : hotUntil;
        postInvalidateDelayed(Math.max(50, until - now + 30));
    }

    private float dbToY(float db, float top, float bottom) {
        float frac = (db - DB_FLOOR) / (DB_CEIL - DB_FLOOR);
        frac = Math.max(0f, Math.min(1f, frac));
        return bottom - frac * (bottom - top);
    }
}
