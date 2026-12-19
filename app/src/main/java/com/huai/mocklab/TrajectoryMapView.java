package com.huai.mocklab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Offline schematic coordinate canvas. It deliberately does not download map
 * tiles: the grid, route, accuracy circle and simulated marker are all drawn
 * locally so the test tool works without network access.
 */
public final class TrajectoryMapView extends View {
    private static final double METERS_PER_DEG_LAT = 110_540.0;
    private static final double METERS_PER_DEG_LON_EQUATOR = 111_320.0;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final Path routePath = new Path();
    private final Path headingPath = new Path();
    private final RectF rect = new RectF();
    private final float density;
    private final float scaledDensity;

    private List<GeoPoint> route = Collections.emptyList();
    private GeoPoint marker = new GeoPoint(0.0, 0.0);
    private double accuracyMeters = 5.0;
    private double bearingDegrees = 0.0;
    private double speedMps = 0.0;
    private boolean routeMode = false;
    private boolean loop = false;
    private boolean animate = false;

    public TrajectoryMapView(Context context) {
        this(context, null);
    }

    public TrajectoryMapView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        scaledDensity = context.getResources().getDisplayMetrics().scaledDensity;
        textPaint.setTextAlign(Paint.Align.CENTER);
        setWillNotDraw(false);
    }

    /**
     * @param routePoints waypoints to draw (empty for point mode)
     * @param position    the marker to draw
     * @param accuracy    horizontal accuracy radius in metres
     * @param bearing     travel direction, clockwise from north
     * @param speed       current speed in m/s; drives the heading pointer
     * @param isRoute     whether the route polyline should be drawn
     * @param isLoop      whether to draw the implicit closing leg
     * @param running     whether to animate the pulse
     */
    public void setData(List<GeoPoint> routePoints, GeoPoint position, double accuracy,
                        double bearing, double speed, boolean isRoute, boolean isLoop, boolean running) {
        this.route = routePoints == null ? Collections.emptyList() : new ArrayList<>(routePoints);
        this.marker = position == null ? new GeoPoint(0.0, 0.0) : position;
        this.accuracyMeters = accuracy;
        this.bearingDegrees = bearing;
        this.speedMps = speed;
        this.routeMode = isRoute;
        this.loop = isLoop;
        this.animate = running;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        final float w = getWidth();
        final float h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        final float radius = dp(18);
        clipPath.reset();
        rect.set(0, 0, w, h);
        clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW);
        int save = canvas.save();
        canvas.clipPath(clipPath);

        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0, 0, w, h,
                new int[]{0xFF122A42, 0xFF0A1729}, null, Shader.TileMode.CLAMP));
        canvas.drawRect(rect, paint);
        paint.setShader(null);

        final double refLat = marker.latitude;
        final double refLon = marker.longitude;
        final double cosLat = Math.cos(Math.toRadians(refLat));

        double minX = 0.0;
        double maxX = 0.0;
        double minY = 0.0;
        double maxY = 0.0;
        if (routeMode && route.size() > 1) {
            boolean first = true;
            for (GeoPoint point : route) {
                double x = offsetX(point.longitude - refLon) * METERS_PER_DEG_LON_EQUATOR * cosLat;
                double y = (point.latitude - refLat) * METERS_PER_DEG_LAT;
                if (first) {
                    minX = maxX = x;
                    minY = maxY = y;
                    first = false;
                } else {
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                }
            }
            minX = Math.min(minX, 0.0);
            maxX = Math.max(maxX, 0.0);
            minY = Math.min(minY, 0.0);
            maxY = Math.max(maxY, 0.0);
        }

        float pixelsPerMeter;
        double centerDx;
        double centerDy;
        if (routeMode && route.size() > 1) {
            double spanX = Math.max(1e-9, maxX - minX);
            double spanY = Math.max(1e-9, maxY - minY);
            double availableW = Math.max(1.0, w - dp(30) * 2.0);
            double availableH = Math.max(1.0, h - dp(36) * 2.0);
            double fit = Math.min(availableW / spanX, availableH / spanY);
            pixelsPerMeter = (float) Math.min(fit, 1.8 * density);
            centerDx = (minX + maxX) / 2.0;
            centerDy = (minY + maxY) / 2.0;
        } else {
            pixelsPerMeter = 0.75f * density;
            centerDx = 0.0;
            centerDy = 0.0;
        }

        final float originX = (float) (w / 2.0 - centerDx * pixelsPerMeter);
        final float originY = (float) (h / 2.0 + centerDy * pixelsPerMeter);

        drawGrid(canvas, w, h, pixelsPerMeter);

        final float markerX = originX;
        final float markerY = originY;

        // Horizontal accuracy estimate around the simulated fix.
        float accuracyPx = (float) (accuracyMeters * pixelsPerMeter);
        if (accuracyPx > dp(1.5f)) {
            float bounded = Math.min(accuracyPx, Math.max(w, h) * 2.5f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Ui.withAlpha(Ui.BLUE, 24));
            canvas.drawCircle(markerX, markerY, bounded, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, dp(1f)));
            paint.setColor(Ui.withAlpha(Ui.BLUE, 90));
            canvas.drawCircle(markerX, markerY, bounded, paint);
        }

        drawRoute(canvas);
        drawCompass(canvas, w);
        drawScaleBar(canvas, h, pixelsPerMeter);
        drawBadge(canvas);
        drawMarker(canvas, markerX, markerY);

        canvas.restoreToCount(save);
        if (animate) {
            postInvalidateOnAnimation();
        }
    }

    private static double offsetX(double longitudeDifference) {
        double value = longitudeDifference;
        while (value > 180.0) {
            value -= 360.0;
        }
        while (value < -180.0) {
            value += 360.0;
        }
        return value;
    }

    private void drawGrid(Canvas canvas, float w, float h, float pixelsPerMeter) {
        double targetMeters = (68.0 * density) / pixelsPerMeter;
        double stepMeters = niceStep(targetMeters, true);
        float spacing = (float) (stepMeters * pixelsPerMeter);
        if (spacing < dp(8)) {
            return;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, dp(0.6f)));
        paint.setColor(0x1A7EB6D9);
        float minor = spacing / 2f;
        float startX = (w / 2f) % minor;
        for (float x = startX; x < w; x += minor) {
            canvas.drawLine(x, 0, x, h, paint);
        }
        float startY = (h / 2f) % minor;
        for (float y = startY; y < h; y += minor) {
            canvas.drawLine(0, y, w, y, paint);
        }
        paint.setColor(0x2A7EB6D9);
        float majorStartX = (w / 2f) % spacing;
        for (float x = majorStartX; x < w; x += spacing) {
            canvas.drawLine(x, 0, x, h, paint);
        }
        float majorStartY = (h / 2f) % spacing;
        for (float y = majorStartY; y < h; y += spacing) {
            canvas.drawLine(0, y, w, y, paint);
        }
        // Small crosshair ticks at the centre of the viewport.
        paint.setColor(0x55A8D8EA);
        float cx = w / 2f;
        float cy = h / 2f;
        float tick = dp(5);
        canvas.drawLine(cx - tick, cy, cx + tick, cy, paint);
        canvas.drawLine(cx, cy - tick, cx, cy + tick, paint);
    }

    private void drawRoute(Canvas canvas) {
        if (!routeMode || route.isEmpty()) {
            return;
        }
        final int count = route.size();
        final double refLat = marker.latitude;
        final double refLon = marker.longitude;
        final double cosLat = Math.cos(Math.toRadians(refLat));
        // Recompute the transform exactly as in onDraw.
        double minX = 0.0;
        double maxX = 0.0;
        double minY = 0.0;
        double maxY = 0.0;
        boolean hasBounds = count > 1;
        if (hasBounds) {
            boolean first = true;
            for (GeoPoint point : route) {
                double x = offsetX(point.longitude - refLon) * METERS_PER_DEG_LON_EQUATOR * cosLat;
                double y = (point.latitude - refLat) * METERS_PER_DEG_LAT;
                if (first) {
                    minX = maxX = x;
                    minY = maxY = y;
                    first = false;
                } else {
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                }
            }
            minX = Math.min(minX, 0.0);
            maxX = Math.max(maxX, 0.0);
            minY = Math.min(minY, 0.0);
            maxY = Math.max(maxY, 0.0);
        }
        float pixelsPerMeter;
        double centerDx;
        double centerDy;
        if (hasBounds) {
            double spanX = Math.max(1e-9, maxX - minX);
            double spanY = Math.max(1e-9, maxY - minY);
            double availableW = Math.max(1.0, getWidth() - dp(30) * 2.0);
            double availableH = Math.max(1.0, getHeight() - dp(36) * 2.0);
            double fit = Math.min(availableW / spanX, availableH / spanY);
            pixelsPerMeter = (float) Math.min(fit, 1.8 * density);
            centerDx = (minX + maxX) / 2.0;
            centerDy = (minY + maxY) / 2.0;
        } else {
            pixelsPerMeter = 0.75f * density;
            centerDx = 0.0;
            centerDy = 0.0;
        }
        final float originX = (float) (getWidth() / 2.0 - centerDx * pixelsPerMeter);
        final float originY = (float) (getHeight() / 2.0 + centerDy * pixelsPerMeter);
        float[] xs = new float[count];
        float[] ys = new float[count];
        routePath.reset();
        for (int i = 0; i < count; i++) {
            GeoPoint point = route.get(i);
            double dx = offsetX(point.longitude - refLon) * METERS_PER_DEG_LON_EQUATOR * cosLat;
            double dy = (point.latitude - refLat) * METERS_PER_DEG_LAT;
            xs[i] = (float) (originX + dx * pixelsPerMeter);
            ys[i] = (float) (originY - dy * pixelsPerMeter);
            if (i == 0) {
                routePath.moveTo(xs[i], ys[i]);
            } else {
                routePath.lineTo(xs[i], ys[i]);
            }
        }
        if (loop && count > 1) {
            routePath.lineTo(xs[0], ys[0]);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(dp(10));
        paint.setColor(Ui.withAlpha(Ui.ACCENT, 34));
        canvas.drawPath(routePath, paint);
        paint.setStrokeWidth(dp(2.4f));
        paint.setColor(Ui.ACCENT);
        canvas.drawPath(routePath, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);

        for (int i = 0; i < count; i++) {
            float x = xs[i];
            float y = ys[i];
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(i == 0 ? Ui.ACCENT : 0xFF102A3C);
            canvas.drawCircle(x, y, dp(8.5f), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.5f));
            paint.setColor(i == 0 ? 0xFFE6FFFA : Ui.ACCENT);
            canvas.drawCircle(x, y, dp(8.5f), paint);
            textPaint.setTypeface(Ui.BOLD);
            textPaint.setTextSize(sp(9.2f));
            textPaint.setColor(i == 0 ? Ui.ACCENT_INK : Ui.ACCENT);
            Paint.FontMetrics metrics = textPaint.getFontMetrics();
            float baseline = y - (metrics.ascent + metrics.descent) / 2f;
            canvas.drawText(String.valueOf(i + 1), x, baseline, textPaint);
        }
    }

    private void drawMarker(Canvas canvas, float x, float y) {
        long now = SystemClock.uptimeMillis();
        if (animate) {
            for (int i = 0; i < 2; i++) {
                float phase = ((now % 1800L) / 1800f + i * 0.5f) % 1f;
                float pulseRadius = dp(11 + phase * 27);
                int alpha = (int) (80 * (1f - phase));
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Ui.withAlpha(Ui.ACCENT, alpha));
                canvas.drawCircle(x, y, pulseRadius, paint);
            }
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Ui.withAlpha(Ui.ACCENT, 48));
        canvas.drawCircle(x, y, dp(17), paint);

        boolean heading = routeMode && speedMps > 0.05;
        if (heading) {
            canvas.save();
            canvas.rotate((float) bearingDegrees, x, y);
            headingPath.reset();
            headingPath.moveTo(x, y - dp(21));
            headingPath.lineTo(x + dp(7.2f), y - dp(7));
            headingPath.lineTo(x - dp(7.2f), y - dp(7));
            headingPath.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFE6FFFA);
            canvas.drawPath(headingPath, paint);
            canvas.restore();
        }

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Ui.ACCENT);
        canvas.drawCircle(x, y, dp(10), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(0xFFE9FFFB);
        canvas.drawCircle(x, y, dp(11.5f), paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF063C38);
        canvas.drawCircle(x, y, dp(4.2f), paint);
        paint.setColor(0xFFE9FFFB);
        canvas.drawCircle(x, y, dp(2f), paint);
    }

    private void drawCompass(Canvas canvas, float w) {
        float cx = w - dp(26);
        float cy = dp(26);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x99101F33);
        canvas.drawCircle(cx, cy, dp(14), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(Ui.withAlpha(Ui.ACCENT, 110));
        canvas.drawCircle(cx, cy, dp(14), paint);

        // North-pointing arrow.
        headingPath.reset();
        headingPath.moveTo(cx, cy - dp(9));
        headingPath.lineTo(cx + dp(4), cy - dp(1));
        headingPath.lineTo(cx - dp(4), cy - dp(1));
        headingPath.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Ui.ACCENT);
        canvas.drawPath(headingPath, paint);
        textPaint.setTypeface(Ui.BOLD);
        textPaint.setTextSize(sp(7.5f));
        textPaint.setColor(0xFFD7FFF9);
        Paint.FontMetrics metrics = textPaint.getFontMetrics();
        canvas.drawText("N", cx, cy + dp(8) - (metrics.ascent + metrics.descent) / 2f + dp(1), textPaint);
    }

    private void drawBadge(Canvas canvas) {
        String badge = "离线坐标画布";
        textPaint.setTypeface(Ui.MEDIUM);
        textPaint.setTextSize(sp(10f));
        float textWidth = textPaint.measureText(badge);
        float height = dp(23);
        float left = dp(12);
        float top = dp(12);
        float right = left + textWidth + dp(20);
        rect.set(left, top, right, top + height);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xBB091626);
        canvas.drawRoundRect(rect, dp(11.5f), dp(11.5f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(Ui.withAlpha(Ui.ACCENT, 70));
        canvas.drawRoundRect(rect, dp(11.5f), dp(11.5f), paint);
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setColor(0xFFB6F3EA);
        Paint.FontMetrics metrics = textPaint.getFontMetrics();
        float baseline = top + height / 2f - (metrics.ascent + metrics.descent) / 2f;
        canvas.drawText(badge, left + dp(10), baseline, textPaint);
        textPaint.setTextAlign(Paint.Align.CENTER);
    }

    private void drawScaleBar(Canvas canvas, float h, float pixelsPerMeter) {
        double desiredMeters = (92.0 * density) / pixelsPerMeter;
        double barMeters = niceStep(desiredMeters, false);
        float barPx = (float) Math.max(dp(8), barMeters * pixelsPerMeter);
        float x = dp(17);
        float y = h - dp(20);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.5f));
        paint.setColor(0xFFC2D3E6);
        paint.setStrokeCap(Paint.Cap.SQUARE);
        canvas.drawLine(x, y, x + barPx, y, paint);
        canvas.drawLine(x, y - dp(4), x, y + dp(1), paint);
        canvas.drawLine(x + barPx, y - dp(4), x + barPx, y + dp(1), paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setTypeface(Ui.MEDIUM);
        textPaint.setTextSize(sp(10.5f));
        textPaint.setColor(0xFFD5E2F1);
        canvas.drawText(formatDistance(barMeters), x, y - dp(8), textPaint);
        textPaint.setTextAlign(Paint.Align.CENTER);
        // Small scale caption on the right adds context without hiding the grid.
        textPaint.setTextAlign(Paint.Align.RIGHT);
        textPaint.setTypeface(Ui.REGULAR);
        textPaint.setColor(0x99C2D3E6);
        canvas.drawText("比例尺", getWidth() - dp(14), y + dp(2), textPaint);
        textPaint.setTextAlign(Paint.Align.CENTER);
    }

    static String formatDistance(double meters) {
        if (meters >= 1000.0) {
            double km = meters / 1000.0;
            if (Math.abs(km - Math.rint(km)) < 0.001) {
                return String.format(Locale.US, "%.0f km", km);
            }
            return String.format(Locale.US, "%.1f km", km);
        }
        if (meters >= 10.0) {
            return String.format(Locale.US, "%.0f m", meters);
        }
        if (meters >= 1.0) {
            return String.format(Locale.US, "%.1f m", meters);
        }
        return String.format(Locale.US, "%.2f m", meters);
    }

    static double niceStep(double target, boolean roundUp) {
        if (!(target > 0.0) || !Double.isFinite(target)) {
            return 1.0;
        }
        double exponent = Math.floor(Math.log10(target));
        double base = Math.pow(10.0, exponent);
        double[] multipliers = {1.0, 2.0, 5.0, 10.0};
        if (roundUp) {
            for (double multiplier : multipliers) {
                if (multiplier * base >= target * (1.0 - 1e-9)) {
                    return multiplier * base;
                }
            }
            return 10.0 * base;
        }
        double best = base;
        for (double multiplier : multipliers) {
            if (multiplier * base <= target * (1.0 + 1e-9)) {
                best = multiplier * base;
            }
        }
        return best;
    }

    private float dp(float value) {
        return value * density;
    }

    private float sp(float value) {
        return value * scaledDensity;
    }
}
