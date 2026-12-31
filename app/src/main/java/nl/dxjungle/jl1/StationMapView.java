// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Offline station map (v0.2.42-test, DX Jungle —
 * dxjungle.nl): a local canvas "radar globe" for the 🌍
 * tab. No map tiles and no internet — lat/lon grid,
 * range rings and bearing lines around your own position,
 * heard stations plotted with the same monkey avatar as
 * in the chats. Drag to pan, pinch (or the +/- buttons in
 * MainActivity) to zoom, tap a station for distance and
 * heading. Projection maths lives in MapMath (tested);
 * this view only paints and reports taps.
 */
public class StationMapView extends View {

    /** One plotted station (originator, never a repeater). */
    public static final class Marker {
        public final String identity;
        public final double lat, lon;
        public final boolean precise; // GPS vs grid centre
        public final Bitmap avatar;   // may be null

        public Marker(String identity, double lat, double lon,
                      boolean precise, Bitmap avatar) {
            this.identity = identity;
            this.lat = lat;
            this.lon = lon;
            this.precise = precise;
            this.avatar = avatar;
        }
    }

    public interface OnStationTap {
        void onStationTap(String identity);
    }

    /** Tap on empty map (immersive chrome toggle). */
    public interface OnEmptyTap {
        void onEmptyTap();
    }

    private static final int BG = Color.parseColor("#0B1F14");
    private static final int GRID = Color.parseColor("#1E4630");
    private static final int RING = Color.parseColor("#2E6B45");
    private static final int LINE = Color.parseColor("#80D94B");
    private static final int CREAM = Color.parseColor("#FAF3E1");
    private static final int YELLOW = Color.parseColor("#FFC91F");
    private static final int MUTED = Color.parseColor("#A5B7A5");
    private static final int INK = Color.parseColor("#20301F");

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Marker> markers = new ArrayList<>();
    private String selected = "";
    private boolean ownKnown;
    private double ownLat, ownLon;
    private String ownLabel = "YOU";

    private double centreLat = 52.1, centreLon = 5.1;
    private double pxPerDeg = 400.0;
    private boolean fitted;
    private boolean userAdjusted;
    private OnStationTap tapListener;
    private OnEmptyTap emptyTapListener;

    private final ScaleGestureDetector scaler;
    private float downX, downY, lastX, lastY;
    private long downAt;
    private boolean dragging;

    public StationMapView(Context context) {
        super(context);
        setBackgroundColor(BG);
        scaler = new ScaleGestureDetector(context,
                new ScaleGestureDetector
                        .SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(
                            ScaleGestureDetector d) {
                        zoomBy(d.getScaleFactor());
                        return true;
                    }
                });
    }

    public void setOnStationTap(OnStationTap listener) {
        tapListener = listener;
    }

    public void setOnEmptyTap(OnEmptyTap listener) {
        emptyTapListener = listener;
    }

    /** Replace plotted stations + own position; refit once. */
    public void setData(List<Marker> newMarkers,
                        boolean ownKnown, double ownLat,
                        double ownLon, String ownLabel,
                        String selected) {
        markers.clear();
        if (newMarkers != null) markers.addAll(newMarkers);
        this.ownKnown = ownKnown;
        this.ownLat = ownLat;
        this.ownLon = ownLon;
        this.ownLabel = ownLabel == null || ownLabel.isEmpty()
                ? "YOU" : ownLabel;
        this.selected = selected == null ? "" : selected;
        // Default view follows the data (own position in
        // the middle, all stations fitted) until the user
        // pans/zooms by hand. Field bug 2026-12-31: the
        // view fitted once on an empty map in
        // onSizeChanged, before setData arrived, so heard
        // stations stayed off-screen at a zoomed-out
        // default centre.
        if (!userAdjusted && getWidth() > 0) fit();
        invalidate();
    }

    public void setSelected(String identity) {
        selected = identity == null ? "" : identity;
        invalidate();
    }

    /**
     * Default view: own position in the middle, zoom so
     * every plotted station fits (centroid fit when own
     * position is unknown). Also the ◎ Fit button.
     */
    public void fit() {
        if (getWidth() == 0 || getHeight() == 0) return;
        double[][] points = new double[markers.size()][2];
        for (int i = 0; i < markers.size(); i++) {
            points[i][0] = markers.get(i).lat;
            points[i][1] = markers.get(i).lon;
        }
        double[] centre = MapMath.fitCentre(points,
                ownKnown, ownLat, ownLon);
        centreLat = centre[0];
        centreLon = centre[1];
        pxPerDeg = MapMath.fitScale(points, centreLat,
                centreLon, getWidth(), getHeight(),
                dp(52));
        fitted = true;
        userAdjusted = false;
        invalidate();
    }

    /**
     * Focus one heard station (v0.2.47-test): centre
     * between station and own position (station alone
     * when own unknown), zoom so both fit. Counts as a
     * user adjustment, so incoming data does not refit
     * the view away; ◎ Fit restores the default.
     */
    public void focusOn(double stationLat,
                        double stationLon) {
        if (getWidth() == 0 || getHeight() == 0) return;
        double[] centre = MapMath.focusCentre(stationLat,
                stationLon, ownKnown, ownLat, ownLon);
        centreLat = centre[0];
        centreLon = centre[1];
        double[][] points = ownKnown
                ? new double[][]{{stationLat, stationLon},
                        {ownLat, ownLon}}
                : new double[][]{{stationLat, stationLon}};
        pxPerDeg = MapMath.fitScale(points, centreLat,
                centreLon, getWidth(), getHeight(), dp(64));
        fitted = true;
        userAdjusted = true;
        invalidate();
    }

    public void zoomBy(double factor) {
        pxPerDeg = Math.max(12.0,
                Math.min(60000.0, pxPerDeg * factor));
        fitted = true;
        userAdjusted = true;
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h,
                                           int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        if (!userAdjusted && w > 0 && h > 0) fit();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        scaler.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = e.getX();
                downY = lastY = e.getY();
                downAt = System.currentTimeMillis();
                dragging = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (e.getPointerCount() == 1) {
                    float dx = e.getX() - lastX;
                    float dy = e.getY() - lastY;
                    if (Math.abs(e.getX() - downX) > dp(8)
                            || Math.abs(e.getY() - downY)
                            > dp(8)) {
                        dragging = true;
                    }
                    if (dragging) {
                        double[] c = MapMath.unproject(
                                getWidth() / 2.0 - dx,
                                getHeight() / 2.0 - dy,
                                centreLat, centreLon,
                                pxPerDeg, getWidth(),
                                getHeight());
                        centreLat = c[0];
                        centreLon = c[1];
                        fitted = true;
                        userAdjusted = true;
                        invalidate();
                    }
                    lastX = e.getX();
                    lastY = e.getY();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging
                        && System.currentTimeMillis() - downAt
                        < 600) {
                    tapAt(e.getX(), e.getY());
                }
                return true;
            default:
                return true;
        }
    }

    private void tapAt(float x, float y) {
        Marker best = null;
        double bestDist = dp(52);
        for (Marker m : markers) {
            double[] p = project(m.lat, m.lon);
            double d = Math.hypot(p[0] - x, p[1] - y);
            if (d < bestDist) {
                bestDist = d;
                best = m;
            }
        }
        if (best != null && tapListener != null) {
            tapListener.onStationTap(best.identity);
        } else if (best == null
                && emptyTapListener != null) {
            emptyTapListener.onEmptyTap();
        }
    }

    private double[] project(double lat, double lon) {
        return MapMath.project(lat, lon, centreLat, centreLon,
                pxPerDeg, getWidth(), getHeight());
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;

        // Rough offline world map (v0.2.46-test): land
        // polygons projected exactly like markers/grid, so
        // coastlines pan/zoom with everything else. Water
        // is the view background; land sits subtly above.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.parseColor("#173D26"));
        for (double[] poly : WorldMap.POLYGONS) {
            Path path = new Path();
            boolean started = false;
            double minX = 1e9, maxX = -1e9;
            double minY = 1e9, maxY = -1e9;
            for (int i = 0; i + 1 < poly.length; i += 2) {
                double[] pt = project(poly[i + 1], poly[i]);
                minX = Math.min(minX, pt[0]);
                maxX = Math.max(maxX, pt[0]);
                minY = Math.min(minY, pt[1]);
                maxY = Math.max(maxY, pt[1]);
                if (!started) {
                    path.moveTo((float) pt[0], (float) pt[1]);
                    started = true;
                } else {
                    path.lineTo((float) pt[0], (float) pt[1]);
                }
            }
            path.close();
            if (maxX < 0 || minX > w || maxY < 0
                    || minY > h) {
                continue;
            }
            canvas.drawPath(path, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setColor(Color.parseColor("#3E7C4F"));
            canvas.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.parseColor("#173D26"));
        }

        // Lat/lon grid with edge labels.
        double step = MapMath.gridStepDeg(pxPerDeg);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        paint.setColor(GRID);
        paint.setTextSize(dp(10));
        double[] tl = MapMath.unproject(0, 0, centreLat,
                centreLon, pxPerDeg, w, h);
        double[] br = MapMath.unproject(w, h, centreLat,
                centreLon, pxPerDeg, w, h);
        for (double lat = Math.floor(br[0] / step) * step;
             lat <= tl[0]; lat += step) {
            double[] p = project(lat, centreLon);
            canvas.drawLine(0, (float) p[1], w,
                    (float) p[1], paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(MUTED);
            canvas.drawText(String.format(Locale.US,
                    "%.2f°%s", Math.abs(lat),
                    lat >= 0 ? "N" : "S"), dp(6),
                    (float) p[1] - dp(3), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(GRID);
        }
        for (double lon = Math.floor(tl[1] / step) * step;
             lon <= br[1]; lon += step) {
            double[] p = project(centreLat, lon);
            canvas.drawLine((float) p[0], 0, (float) p[0],
                    h, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(MUTED);
            canvas.drawText(String.format(Locale.US,
                    "%.2f°%s", Math.abs(lon),
                    lon >= 0 ? "E" : "W"),
                    (float) p[0] + dp(3), h - dp(6), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(GRID);
        }

        // Range rings + bearing lines around own position.
        if (ownKnown) {
            double[] own = project(ownLat, ownLon);
            double halfKm = (h / 2.0) / pxPerDeg
                    * MapMath.KM_PER_DEG_LAT;
            paint.setColor(RING);
            paint.setStrokeWidth(dp(1));
            for (double km : MapMath.ringRadiiKm(halfKm)) {
                float r = (float) (km
                        / MapMath.KM_PER_DEG_LAT * pxPerDeg);
                canvas.drawCircle((float) own[0],
                        (float) own[1], r, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(MUTED);
                canvas.drawText(formatKm(km),
                        (float) own[0] + r * 0.72f,
                        (float) own[1] - r * 0.72f, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(RING);
            }
            paint.setColor(Color.argb(110, 128, 217, 75));
            for (Marker m : markers) {
                double[] p = project(m.lat, m.lon);
                canvas.drawLine((float) own[0],
                        (float) own[1], (float) p[0],
                        (float) p[1], paint);
            }
            drawOwn(canvas, own[0], own[1]);
        }

        for (Marker m : markers) {
            double[] p = project(m.lat, m.lon);
            drawMarker(canvas, m, p[0], p[1],
                    m.identity.equals(selected));
        }

        // North arrow + honest offline note.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(CREAM);
        paint.setTextSize(dp(13));
        paint.setFakeBoldText(true);
        canvas.drawText("N ↑", w - dp(44), dp(22), paint);
        paint.setFakeBoldText(false);
        paint.setTextSize(dp(10));
        paint.setColor(MUTED);
        canvas.drawText("offline map · ≈ = grid centre",
                dp(8), dp(18), paint);
        if (markers.isEmpty()) {
            paint.setColor(CREAM);
            paint.setTextSize(dp(15));
            String msg = ownKnown
                    ? "No stations with a position yet"
                    : "No own position / stations yet";
            float tw = paint.measureText(msg);
            canvas.drawText(msg, (w - tw) / 2f, h / 2f,
                    paint);
        }
    }

    private void drawOwn(Canvas canvas, double x, double y) {
        float r = dp(11);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(YELLOW);
        canvas.drawCircle((float) x, (float) y, r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(INK);
        canvas.drawCircle((float) x, (float) y, r, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(CREAM);
        paint.setTextSize(dp(11));
        paint.setFakeBoldText(true);
        canvas.drawText(ownLabel, (float) x + r + dp(4),
                (float) y + dp(4), paint);
        paint.setFakeBoldText(false);
    }

    private void drawMarker(Canvas canvas, Marker m,
                            double x, double y,
                            boolean isSelected) {
        float r = dp(isSelected ? 24 : 20);
        if (isSelected) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(3));
            paint.setColor(YELLOW);
            canvas.drawCircle((float) x, (float) y,
                    r + dp(5), paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(CREAM);
        canvas.drawCircle((float) x, (float) y, r, paint);
        if (m.avatar != null) {
            canvas.save();
            Path clip = new Path();
            clip.addCircle((float) x, (float) y, r - dp(2),
                    Path.Direction.CW);
            canvas.clipPath(clip);
            canvas.drawBitmap(m.avatar, null,
                    new RectF((float) x - r, (float) y - r,
                            (float) x + r, (float) y + r),
                    paint);
            canvas.restore();
        } else {
            paint.setColor(INK);
            paint.setTextSize(dp(16));
            canvas.drawText("🐵", (float) x - dp(10),
                    (float) y + dp(6), paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(isSelected ? YELLOW : LINE);
        canvas.drawCircle((float) x, (float) y, r, paint);
        // Call + distance label with dark halo.
        String label = (m.precise ? "" : "≈") + m.identity;
        String dist = "";
        if (ownKnown) {
            double km = Distance.distanceKm(ownLat, ownLon,
                    m.lat, m.lon);
            dist = MapMath.distanceLabel(km, m.precise);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(dp(12));
        paint.setFakeBoldText(true);
        float tw = Math.max(paint.measureText(label),
                paint.measureText(dist));
        float boxH = dist.isEmpty() ? dp(18) : dp(34);
        paint.setColor(Color.argb(190, 5, 15, 8));
        canvas.drawRoundRect(
                new RectF((float) x - tw / 2 - dp(5),
                        (float) y + r + dp(3),
                        (float) x + tw / 2 + dp(5),
                        (float) y + r + dp(3) + boxH),
                dp(6), dp(6), paint);
        paint.setColor(CREAM);
        canvas.drawText(label,
                (float) x - paint.measureText(label) / 2,
                (float) y + r + dp(16), paint);
        if (!dist.isEmpty()) {
            paint.setColor(Color.parseColor("#B9E986"));
            paint.setTextSize(dp(11));
            canvas.drawText(dist,
                    (float) x - paint.measureText(dist) / 2,
                    (float) y + r + dp(31), paint);
        }
        paint.setFakeBoldText(false);
    }

    private static String formatKm(double km) {
        return km >= 1 ? Math.round(km) + " km"
                : Math.round(km * 1000) + " m";
    }
}
