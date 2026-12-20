package com.huai.mocklab;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Interactive OpenStreetMap raster map with route and marker overlays.
 *
 * <p>Drag to pan, pinch or use the buttons to zoom, and tap to select a
 * coordinate. Tiles are cached locally. When tiles cannot be downloaded the
 * view falls back to a schematic grid and still allows coordinate picking.</p>
 */
public final class TrajectoryMapView extends View implements TileRepository.Callback {
    public interface OnPointSelectedListener {
        void onPointSelected(GeoPoint point);
    }

    public static final float MIN_ZOOM = 3f;
    public static final float MAX_ZOOM = 19f;
    private static final int SOURCE_TILE_SIZE = 256;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tilePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final Path routePath = new Path();
    private final Path headingPath = new Path();
    private final RectF rect = new RectF();
    private final float density;
    private final float scaledDensity;
    private final float tileSizePx;
    private final TileRepository tileRepository;
    private final GestureDetector gestureDetector;
    private final ScaleGestureDetector scaleDetector;

    private float zoom = 15f;
    private double centerLat = 39.908722;
    private double centerLon = 116.397499;
    private List<GeoPoint> route = Collections.emptyList();
    private List<GeoPoint> pendingFitRoute = null;
    private GeoPoint marker = new GeoPoint(39.908722, 116.397499);
    private double accuracyMeters = 5.0;
    private double bearingDegrees = 0.0;
    private double speedMps = 0.0;
    private boolean routeMode = false;
    private boolean loop = false;
    private boolean animate = false;
    private boolean hadTileFailure = false;
    private OnPointSelectedListener pointSelectedListener;

    public TrajectoryMapView(Context context) {
        this(context, null);
    }

    public TrajectoryMapView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        scaledDensity = context.getResources().getDisplayMetrics().scaledDensity;
        tileSizePx = SOURCE_TILE_SIZE * density;
        tileRepository = TileRepository.getInstance(context);
        textPaint.setTextAlign(Paint.Align.CENTER);
        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
                if (scaleDetector.isInProgress()) {
                    return false;
                }
                panBy(distanceX, distanceY);
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (scaleDetector.isInProgress()) {
                    return false;
                }
                performClick();
                GeoPoint picked = WebMercator.screenToGeo(centerLat, centerLon, zoom, tileSizePx,
                        getWidth(), getHeight(), e.getX(), e.getY());
                if (pointSelectedListener != null) {
                    pointSelectedListener.onPointSelected(picked);
                }
                return true;
            }
        });
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                float factor = detector.getScaleFactor();
                if (!Float.isFinite(factor) || factor <= 0f) {
                    return false;
                }
                zoomAround((float) (Math.log(factor) / Math.log(2.0)), detector.getFocusX(), detector.getFocusY());
                return true;
            }
        });
        setWillNotDraw(false);
        setFocusable(true);
        setClickable(true);
        setContentDescription("交互地图：拖动平移，双指缩放，轻触选择坐标");
    }

    public void setOnPointSelectedListener(OnPointSelectedListener listener) {
        this.pointSelectedListener = listener;
    }

    /**
     * Updates the overlays without changing the user's current viewport.
     *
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

    public float getZoom() {
        return zoom;
    }

    /** Geographic coordinate at the centre of the current viewport. */
    public GeoPoint getViewCenter() {
        return new GeoPoint(WebMercator.clampLatitude(centerLat), WebMercator.wrapLongitude(centerLon));
    }

    /** Moves the viewport to a coordinate at the requested zoom. */
    public void focusOn(GeoPoint point, float targetZoom) {
        if (point == null) {
            return;
        }
        pendingFitRoute = null;
        centerLat = WebMercator.clampLatitude(point.latitude);
        centerLon = WebMercator.wrapLongitude(point.longitude);
        zoom = (float) WebMercator.clamp(targetZoom, MIN_ZOOM, MAX_ZOOM);
        invalidate();
    }

    /** Fits the given waypoints into the viewport with breathing room. */
    public void fitRoute(List<GeoPoint> points) {
        if (points == null || points.isEmpty()) {
            return;
        }
        if (points.size() == 1) {
            focusOn(points.get(0), 15f);
            return;
        }
        pendingFitRoute = new ArrayList<>(points);
        if (getWidth() > 0 && getHeight() > 0) {
            List<GeoPoint> pending = pendingFitRoute;
            pendingFitRoute = null;
            fitRouteInternal(pending);
        }
    }

    private void fitRouteInternal(List<GeoPoint> points) {
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0 || points == null || points.isEmpty()) {
            return;
        }
        double refX = WebMercator.lonToNormX(points.get(0).longitude);
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (GeoPoint point : points) {
            double dx = WebMercator.lonToNormX(point.longitude) - refX;
            if (dx > 0.5) {
                dx -= 1.0;
            } else if (dx < -0.5) {
                dx += 1.0;
            }
            double x = refX + dx;
            double y = WebMercator.latToNormY(point.latitude);
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
        }
        double spanX = Math.max(1e-12, maxX - minX);
        double spanY = Math.max(1e-12, maxY - minY);
        double availableWidth = Math.max(dp(20), width - dp(54) * 2.0);
        double availableHeight = Math.max(dp(20), height - dp(58) * 2.0);
        double zoomForX = Math.log(availableWidth / (tileSizePx * spanX)) / Math.log(2.0);
        double zoomForY = Math.log(availableHeight / (tileSizePx * spanY)) / Math.log(2.0);
        double best = Math.min(zoomForX, zoomForY);
        zoom = (float) WebMercator.clamp(best, MIN_ZOOM, MAX_ZOOM);
        double centerX = (minX + maxX) / 2.0;
        double centerY = (minY + maxY) / 2.0;
        setCenterNormalized(centerX, centerY);
        invalidate();
    }

    public void zoomIn() {
        zoomAtCenterBy(1f);
    }

    public void zoomOut() {
        zoomAtCenterBy(-1f);
    }

    private void zoomAtCenterBy(float delta) {
        pendingFitRoute = null;
        float next = (float) WebMercator.clamp(zoom + delta, MIN_ZOOM, MAX_ZOOM);
        if (next != zoom) {
            zoom = next;
            invalidate();
        }
    }

    private void zoomAround(float deltaZoom, float focusX, float focusY) {
        if (!Float.isFinite(deltaZoom) || deltaZoom == 0f) {
            return;
        }
        pendingFitRoute = null;
        float next = (float) WebMercator.clamp(zoom + deltaZoom, MIN_ZOOM, MAX_ZOOM);
        if (next == zoom) {
            return;
        }
        int width = getWidth();
        int height = getHeight();
        double oldWorld = WebMercator.worldSize(tileSizePx, zoom);
        double focusNormX = WebMercator.lonToNormX(centerLon) + (focusX - width / 2.0) / oldWorld;
        double focusNormY = WebMercator.latToNormY(centerLat) + (focusY - height / 2.0) / oldWorld;
        double newWorld = WebMercator.worldSize(tileSizePx, next);
        double centerX = focusNormX - (focusX - width / 2.0) / newWorld;
        double centerY = focusNormY - (focusY - height / 2.0) / newWorld;
        zoom = next;
        setCenterNormalized(centerX, centerY);
        invalidate();
    }

    private void panBy(double distanceX, double distanceY) {
        pendingFitRoute = null;
        double world = WebMercator.worldSize(tileSizePx, zoom);
        double normX = WebMercator.lonToNormX(centerLon) + distanceX / world;
        double normY = WebMercator.latToNormY(centerLat) + distanceY / world;
        setCenterNormalized(normX, normY);
        invalidate();
    }

    private void setCenterNormalized(double normX, double normY) {
        double wrapped = normX - Math.floor(normX);
        double clampedY = WebMercator.clamp(normY, 0.0, 1.0);
        centerLon = WebMercator.normXToLon(wrapped);
        centerLat = WebMercator.normYToLat(clampedY);
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(true);
            }
        }
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(false);
            }
        }
        return true;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (pendingFitRoute != null && w > 0 && h > 0) {
            List<GeoPoint> pending = pendingFitRoute;
            pendingFitRoute = null;
            fitRouteInternal(pending);
        }
    }

    @Override
    public void onTileLoaded(int z, int x, int y, Bitmap bitmap) {
        hadTileFailure = false;
        invalidate();
    }

    @Override
    public void onTileFailed(int z, int x, int y) {
        hadTileFailure = true;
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
        final float corner = dp(18);
        clipPath.reset();
        rect.set(0, 0, w, h);
        clipPath.addRoundRect(rect, corner, corner, Path.Direction.CW);
        int save = canvas.save();
        canvas.clipPath(clipPath);

        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0, 0, w, h,
                new int[]{0xFF10283F, 0xFF091727}, null, Shader.TileMode.CLAMP));
        canvas.drawRect(rect, paint);
        paint.setShader(null);

        drawBackgroundGrid(canvas, w, h);
        int[] tileCounts = drawTiles(canvas, w, h);
        final int drawnTiles = tileCounts[0];
        final int missingTiles = tileCounts[1];

        final double world = WebMercator.worldSize(tileSizePx, zoom);
        final double pixelsPerMeter = world / (2.0 * Math.PI * GeoUtils.EARTH_RADIUS_METERS
                * Math.max(0.02, Math.cos(Math.toRadians(WebMercator.clampLatitude(centerLat)))));
        double[] markerPoint = WebMercator.geoToScreen(centerLat, centerLon, zoom, tileSizePx, getWidth(), getHeight(),
                marker.latitude, marker.longitude);
        final float markerX = (float) markerPoint[0];
        final float markerY = (float) markerPoint[1];

        float accuracyPx = (float) (accuracyMeters * pixelsPerMeter);
        if (accuracyPx > dp(1.5f)) {
            float bounded = Math.min(accuracyPx, Math.max(w, h) * 3f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Ui.withAlpha(Ui.BLUE, 34));
            canvas.drawCircle(markerX, markerY, bounded, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, dp(1.2f)));
            paint.setColor(Ui.withAlpha(Ui.BLUE, 150));
            canvas.drawCircle(markerX, markerY, bounded, paint);
        }

        drawRoute(canvas);
        drawCompass(canvas, w);
        drawScaleBar(canvas, h, pixelsPerMeter);
        drawHintBadge(canvas);
        drawMarker(canvas, markerX, markerY);

        if (drawnTiles == 0 && missingTiles > 0) {
            drawTileStatus(canvas, w, h);
        }
        canvas.restoreToCount(save);
        if (animate) {
            postInvalidateOnAnimation();
        }
    }

    private void drawBackgroundGrid(Canvas canvas, float w, float h) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, dp(0.6f)));
        paint.setColor(0x167EB6D9);
        float spacing = dp(38);
        for (float x = 0; x < w; x += spacing) {
            canvas.drawLine(x, 0, x, h, paint);
        }
        for (float y = 0; y < h; y += spacing) {
            canvas.drawLine(0, y, w, y, paint);
        }
    }

    /** Draws visible tiles and returns {drawnFromCacheCount, missingCount}. */
    private int[] drawTiles(Canvas canvas, float w, float h) {
        final int tileZ = (int) WebMercator.clamp(Math.round(zoom), MIN_ZOOM, MAX_ZOOM);
        final float scale = (float) Math.pow(2.0, zoom - tileZ);
        final double worldAtTileZoom = WebMercator.worldSize(tileSizePx, tileZ);
        final double centerWorldX = WebMercator.lonToNormX(centerLon) * worldAtTileZoom;
        final double centerWorldY = WebMercator.latToNormY(centerLat) * worldAtTileZoom;
        final int tilesPerAxis = 1 << tileZ;
        final float scaledTile = tileSizePx * scale;
        final double minWorldX = centerWorldX - (w / 2.0) / scale;
        final double maxWorldX = centerWorldX + (w / 2.0) / scale;
        final double minWorldY = centerWorldY - (h / 2.0) / scale;
        final double maxWorldY = centerWorldY + (h / 2.0) / scale;
        final int startX = (int) Math.floor(minWorldX / tileSizePx);
        final int endX = (int) Math.floor(maxWorldX / tileSizePx);
        final int startY = Math.max(0, (int) Math.floor(minWorldY / tileSizePx));
        final int endY = Math.min(tilesPerAxis - 1, (int) Math.floor(maxWorldY / tileSizePx));
        int drawn = 0;
        int missing = 0;
        for (int ty = startY; ty <= endY; ty++) {
            for (int rawTx = startX; rawTx <= endX; rawTx++) {
                int tx = ((rawTx % tilesPerAxis) + tilesPerAxis) % tilesPerAxis;
                float left = (float) (w / 2.0 + (rawTx * tileSizePx - centerWorldX) * scale);
                float top = (float) (h / 2.0 + (ty * tileSizePx - centerWorldY) * scale);
                rect.set(left, top, left + scaledTile + 0.8f, top + scaledTile + 0.8f);
                Bitmap tile = tileRepository.getOrRequest(tileZ, tx, ty, this);
                if (tile != null && !tile.isRecycled()) {
                    canvas.drawBitmap(tile, null, rect, tilePaint);
                    drawn++;
                } else {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(((tx + ty) & 1) == 0 ? 0xFF0E2033 : 0xFF0C1B2C);
                    canvas.drawRect(rect, paint);
                    missing++;
                }
            }
        }
        return new int[]{drawn, missing};
    }

    private void drawRoute(Canvas canvas) {
        if (!routeMode || route.isEmpty()) {
            return;
        }
        final int count = route.size();
        float[] xs = new float[count];
        float[] ys = new float[count];
        routePath.reset();
        for (int i = 0; i < count; i++) {
            GeoPoint point = route.get(i);
            double[] screen = WebMercator.geoToScreen(centerLat, centerLon, zoom, tileSizePx, getWidth(), getHeight(),
                    point.latitude, point.longitude);
            xs[i] = (float) screen[0];
            ys[i] = (float) screen[1];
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
        paint.setStrokeWidth(dp(8));
        paint.setColor(0xCC06111E);
        canvas.drawPath(routePath, paint);
        paint.setStrokeWidth(dp(4));
        paint.setColor(Ui.ACCENT);
        canvas.drawPath(routePath, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);

        for (int i = 0; i < count; i++) {
            float x = xs[i];
            float y = ys[i];
            if (x < -dp(30) || y < -dp(30) || x > getWidth() + dp(30) || y > getHeight() + dp(30)) {
                continue;
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(i == 0 ? Ui.ACCENT : 0xFF0B2238);
            canvas.drawCircle(x, y, dp(9), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.7f));
            paint.setColor(i == 0 ? 0xFFE6FFFA : Ui.ACCENT);
            canvas.drawCircle(x, y, dp(9), paint);
            textPaint.setTextAlign(Paint.Align.CENTER);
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
                int alpha = (int) (95 * (1f - phase));
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Ui.withAlpha(Ui.ACCENT, alpha));
                canvas.drawCircle(x, y, pulseRadius, paint);
            }
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x6606111E);
        canvas.drawCircle(x, y + dp(1), dp(14), paint);

        boolean heading = routeMode && speedMps > 0.05;
        if (heading) {
            canvas.save();
            canvas.rotate((float) bearingDegrees, x, y);
            headingPath.reset();
            headingPath.moveTo(x, y - dp(22));
            headingPath.lineTo(x + dp(7.6f), y - dp(7));
            headingPath.lineTo(x - dp(7.6f), y - dp(7));
            headingPath.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFF7D6);
            canvas.drawPath(headingPath, paint);
            canvas.restore();
        }

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFF7A59);
        canvas.drawCircle(x, y, dp(10.5f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(0xFFFFFFFF);
        canvas.drawCircle(x, y, dp(11.8f), paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF5A1D10);
        canvas.drawCircle(x, y, dp(4.3f), paint);
        paint.setColor(0xFFFFF0E8);
        canvas.drawCircle(x, y, dp(2f), paint);
    }

    private void drawCompass(Canvas canvas, float w) {
        float cx = w - dp(26);
        float cy = dp(26);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xDD0A1929);
        canvas.drawCircle(cx, cy, dp(14), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(Ui.withAlpha(Ui.ACCENT, 150));
        canvas.drawCircle(cx, cy, dp(14), paint);
        headingPath.reset();
        headingPath.moveTo(cx, cy - dp(9));
        headingPath.lineTo(cx + dp(4), cy - dp(1));
        headingPath.lineTo(cx - dp(4), cy - dp(1));
        headingPath.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Ui.ACCENT);
        canvas.drawPath(headingPath, paint);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Ui.BOLD);
        textPaint.setTextSize(sp(7.5f));
        textPaint.setColor(0xFFD7FFF9);
        Paint.FontMetrics metrics = textPaint.getFontMetrics();
        canvas.drawText("N", cx, cy + dp(8) - (metrics.ascent + metrics.descent) / 2f + dp(1), textPaint);
    }

    private void drawHintBadge(Canvas canvas) {
        drawPill(canvas, "轻触地图选点", dp(12), dp(12), 0xDD081726, Ui.withAlpha(Ui.ACCENT, 110), 0xFFD5F8F1);
    }

    private void drawTileStatus(Canvas canvas, float w, float h) {
        String message = hadTileFailure ? "底图暂不可用 · 仍可轻触选点" : "正在加载地图底图…";
        int border = hadTileFailure ? Ui.withAlpha(Ui.AMBER, 150) : Ui.withAlpha(Ui.BLUE, 150);
        int textColor = hadTileFailure ? 0xFFFFE2A0 : 0xFFD7ECFF;
        textPaint.setTypeface(Ui.MEDIUM);
        textPaint.setTextSize(sp(11.5f));
        Paint.FontMetrics metrics = textPaint.getFontMetrics();
        float textWidth = textPaint.measureText(message);
        float width = textWidth + dp(28);
        float height = dp(34);
        float left = (w - width) / 2f;
        float top = h / 2f - height / 2f;
        rect.set(left, top, left + width, top + height);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xEE081726);
        canvas.drawRoundRect(rect, dp(17), dp(17), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(border);
        canvas.drawRoundRect(rect, dp(17), dp(17), paint);
        textPaint.setColor(textColor);
        textPaint.setTextAlign(Paint.Align.CENTER);
        titleBaseline(canvas, message, w / 2f, top + height / 2f, metrics);
    }

    private void drawPill(Canvas canvas, String label, float left, float top, int fill, int border, int textColor) {
        textPaint.setTypeface(Ui.MEDIUM);
        textPaint.setTextSize(sp(10.5f));
        float textWidth = textPaint.measureText(label);
        float height = dp(23);
        rect.set(left, top, left + textWidth + dp(20), top + height);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fill);
        canvas.drawRoundRect(rect, dp(11.5f), dp(11.5f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(border);
        canvas.drawRoundRect(rect, dp(11.5f), dp(11.5f), paint);
        Paint.FontMetrics metrics = textPaint.getFontMetrics();
        textPaint.setColor(textColor);
        textPaint.setTextAlign(Paint.Align.LEFT);
        float baseline = top + height / 2f - (metrics.ascent + metrics.descent) / 2f;
        canvas.drawText(label, left + dp(10), baseline, textPaint);
        textPaint.setTextAlign(Paint.Align.CENTER);
    }

    private void titleBaseline(Canvas canvas, String text, float centerX, float centerY, Paint.FontMetrics metrics) {
        float baseline = centerY - (metrics.ascent + metrics.descent) / 2f;
        canvas.drawText(text, centerX, baseline, textPaint);
    }

    private void drawScaleBar(Canvas canvas, float h, double pixelsPerMeter) {
        double desiredMeters = (92.0 * density) / pixelsPerMeter;
        double barMeters = niceStep(desiredMeters, false);
        float barPx = (float) Math.max(dp(8), barMeters * pixelsPerMeter);
        float x = dp(17);
        float y = h - dp(20);
        paint.setStyle(Paint.Style.FILL);
        rect.set(x - dp(7), y - dp(21), x + Math.max(barPx, dp(74)) + dp(7), y + dp(8));
        paint.setColor(0x99081524);
        canvas.drawRoundRect(rect, dp(8), dp(8), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.5f));
        paint.setColor(0xFFF0F6FC);
        paint.setStrokeCap(Paint.Cap.SQUARE);
        canvas.drawLine(x, y, x + barPx, y, paint);
        canvas.drawLine(x, y - dp(4), x, y + dp(1), paint);
        canvas.drawLine(x + barPx, y - dp(4), x + barPx, y + dp(1), paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setTypeface(Ui.MEDIUM);
        textPaint.setTextSize(sp(10.5f));
        textPaint.setColor(0xFFF2F8FF);
        canvas.drawText(formatDistance(barMeters), x, y - dp(8), textPaint);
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
