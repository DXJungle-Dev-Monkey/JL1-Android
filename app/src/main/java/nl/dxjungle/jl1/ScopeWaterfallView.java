package nl.dxjungle.jl1;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

import java.util.Locale;

/**
 * Band-scope waterfall over Bluetooth (Ferrite LINK-84):
 * each sweep from the radio is one row of RSSI bars,
 * newest on top, scrolling down — the same heat palette
 * as the audio waterfall so both tell the same story.
 * This is swept RSSI, not an FFT: one row per sweep
 * (about 1/s on normal Bluetooth), 60 bars across.
 *
 * Level bytes are dBm+160; 0 means the bar was
 * unreachable and is drawn blank, never as -160 dBm.
 * Grouped sweeps (per > 1) paint their whole bar group
 * with the group's strongest level, as sent.
 *
 * By DX Jungle — dxjungle.nl.
 */
public class ScopeWaterfallView extends View {
    private static final int MAX_ROWS = 140;
    private static final int BG = Color.parseColor("#0B120C");
    private static final int BLANK = Color.parseColor("#16211A");
    private static final float DB_FLOOR = -135f;
    private static final float DB_CEIL = -55f;

    private final Paint paint = new Paint();
    /** Rows newest-first; each row is level bytes, -1 blank. */
    private final int[][] rows = new int[MAX_ROWS][];
    private int rowCount;
    private int bars = 60;
    private FerriteLink.ScopeHead head;

    public ScopeWaterfallView(Context context) {
        super(context);
        setBackgroundColor(BG);
        setContentDescription(
                "Radio band scope waterfall, newest sweep on top");
    }

    public void setHead(FerriteLink.ScopeHead newHead) {
        head = newHead;
        if (newHead != null && newHead.bars > 0
                && newHead.bars != bars) {
            bars = newHead.bars;
            clear();
        }
        invalidate();
    }

    public void clear() {
        rowCount = 0;
        for (int i = 0; i < MAX_ROWS; i++) rows[i] = null;
        invalidate();
    }

    /** One sweep event as a new top row. UI thread only. */
    public void pushSweep(FerriteLink.ScopeEvent event) {
        if (event == null || !event.hasSweep()) return;
        if (event.head != null && event.head.bars > 0) {
            setHead(event.head);
        }
        int[] row = new int[bars];
        for (int i = 0; i < bars; i++) row[i] = -1;
        for (int g = 0; g < event.levels.length; g++) {
            int group = event.first + g;
            int level = event.levels[g];
            for (int b = group * event.per;
                 b < Math.min(bars, (group + 1) * event.per);
                 b++) {
                if (b >= 0) row[b] = level == 0 ? -1 : level;
            }
        }
        System.arraycopy(rows, 0, rows, 1, MAX_ROWS - 1);
        rows[0] = row;
        if (rowCount < MAX_ROWS) rowCount++;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        paint.setColor(BG);
        canvas.drawRect(0, 0, w, h, paint);
        int labelH = Math.max(18, h / 18);
        int plotH = h - labelH;
        if (rowCount == 0) {
            paint.setColor(Color.parseColor("#A5B7A5"));
            paint.setTextSize(labelH * 0.8f);
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("Waiting for sweeps…",
                    w / 2f, plotH / 2f, paint);
        } else {
            float cellW = (float) w / bars;
            float cellH = Math.max(2f, (float) plotH / MAX_ROWS);
            for (int r = 0; r < rowCount; r++) {
                int[] row = rows[r];
                if (row == null) continue;
                float top = r * cellH;
                if (top >= plotH) break;
                for (int b = 0; b < Math.min(bars, row.length);
                     b++) {
                    int level = row[b];
                    paint.setColor(level < 0 ? BLANK
                            : WaterfallPalette.colorForDb(
                                    FerriteLink.scopeLevelDbm(
                                            level),
                                    DB_FLOOR, DB_CEIL));
                    canvas.drawRect(b * cellW, top,
                            (b + 1) * cellW + 1,
                            top + cellH + 1, paint);
                }
            }
            // Centre marker: the JL1 frequency sits here.
            paint.setColor(Color.argb(160, 255, 201, 31));
            float cx = w / 2f;
            canvas.drawRect(cx - 1, 0, cx + 1, plotH, paint);
        }
        // Frequency scale: left edge / centre / right edge.
        paint.setColor(Color.parseColor("#A5B7A5"));
        paint.setTextSize(labelH * 0.72f);
        float y = h - labelH * 0.22f;
        if (head != null && head.centre10Hz > 0
                && head.bars > 0) {
            paint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(mhz(head.barFreq10Hz(0)), 4, y, paint);
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(mhz(head.centre10Hz), w / 2f, y,
                    paint);
            paint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(mhz(head.barFreq10Hz(head.bars - 1)),
                    w - 4, y, paint);
        } else {
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("MHz", w / 2f, y, paint);
        }
    }

    private static String mhz(long freq10Hz) {
        return String.format(Locale.US, "%.3f",
                freq10Hz * 10.0 / 1_000_000.0);
    }
}
