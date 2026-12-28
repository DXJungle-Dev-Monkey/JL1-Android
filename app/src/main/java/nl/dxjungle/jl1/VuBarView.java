package nl.dxjungle.jl1;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * One horizontal VU bar for the analogue status strip
 * (v0.2.37): label (RX/TX) on the left, segmented track
 * (green normal, yellow towards too loud, red clipping),
 * fill up to the current peak, a peak-hold tick, and a
 * TOO LOUD flag while clipping. All level maths lives in
 * {@link VuMeter}; this view only draws it. Fed from the
 * existing AudioEngine level callbacks (raw pre-trim RX,
 * TX playback), so it shows the real analogue level and
 * never touches the decoder path.
 */
public class VuBarView extends View {
    private static final int GREEN = Color.parseColor("#57C84B");
    private static final int YELLOW = Color.parseColor("#FFC91F");
    private static final int RED = Color.parseColor("#E83A2B");
    private static final int TRACK = Color.parseColor("#26332A");
    private static final int LABEL = Color.parseColor("#C9D6C9");

    private final String label;
    private final VuMeter.State state = new VuMeter.State();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    public VuBarView(Context context, String label) {
        super(context);
        this.label = label;
        setContentDescription(label + " audio level");
    }

    /** Feed one analysed chunk (any thread). */
    public void setLevel(AudioLevels.Stats stats) {
        synchronized (state) {
            state.update(stats, System.currentTimeMillis());
        }
        postInvalidate();
    }

    public boolean isClipping() {
        synchronized (state) { return state.clipping(); }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        long now = System.currentTimeMillis();
        double fill;
        double peak;
        VuMeter.Zone zone;
        boolean clipping;
        boolean active;
        synchronized (state) {
            state.decayTo(now);
            fill = state.fillFraction();
            peak = state.peakFraction();
            zone = state.zone();
            clipping = state.clipping();
            active = state.active();
        }
        float w = getWidth();
        float h = getHeight();
        float density = getResources().getDisplayMetrics().density;
        // Label left, bar fills the rest.
        paint.setColor(LABEL);
        paint.setTextSize(11 * density);
        paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        float labelW = paint.measureText(label) + 6 * density;
        canvas.drawText(label, 0, h / 2 + 4 * density, paint);
        float barLeft = labelW;
        float barRight = w - 2 * density;
        float barTop = h * 0.22f;
        float barBottom = h * 0.78f;
        float barW = Math.max(1f, barRight - barLeft);
        float radius = (barBottom - barTop) / 2f;
        // Track with faint zone segments so the operator can
        // see where yellow/red begin before reaching them.
        double yellowAt = VuMeter.fraction(VuMeter.YELLOW_DBFS);
        double redAt = VuMeter.fraction(VuMeter.RED_DBFS);
        drawSegment(canvas, barLeft, barTop,
                barLeft + (float) (barW * yellowAt), barBottom,
                radius, TRACK);
        drawSegment(canvas, barLeft + (float) (barW * yellowAt),
                barTop, barLeft + (float) (barW * redAt),
                barBottom, 0, dim(YELLOW));
        drawSegment(canvas, barLeft + (float) (barW * redAt),
                barTop, barRight, barBottom, radius, dim(RED));
        // Fill, coloured by the current zone.
        if (fill > 0) {
            int color = zone == VuMeter.Zone.RED ? RED
                    : zone == VuMeter.Zone.YELLOW ? YELLOW
                    : GREEN;
            drawSegment(canvas, barLeft, barTop,
                    barLeft + (float) (barW * fill), barBottom,
                    radius, color);
        }
        // Peak-hold tick.
        if (peak > 0) {
            float x = barLeft + (float) (barW * peak);
            paint.setColor(Color.WHITE);
            paint.setStrokeWidth(Math.max(1f, 1.6f * density));
            canvas.drawLine(x, barTop - 1.5f * density, x,
                    barBottom + 1.5f * density, paint);
        }
        if (clipping) {
            paint.setColor(RED);
            paint.setTextSize(10 * density);
            String warn = "TOO LOUD";
            float tw = paint.measureText(warn);
            canvas.drawText(warn, barRight - tw,
                    barTop - 2 * density, paint);
        }
        // Keep decaying smoothly while anything is visible.
        if (active || peak > 0) {
            postInvalidateDelayed(80);
        }
    }

    private void drawSegment(Canvas canvas, float left, float top,
                             float right, float bottom,
                             float radius, int color) {
        if (right <= left) return;
        paint.setColor(color);
        rect.set(left, top, right, bottom);
        canvas.drawRoundRect(rect, radius, radius, paint);
    }

    private static int dim(int color) {
        return Color.argb(70, Color.red(color),
                Color.green(color), Color.blue(color));
    }
}
