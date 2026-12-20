package com.huai.mocklab;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.Locale;

/**
 * Interactive OpenStreetMap point picker.
 *
 * <p>Tap selection is reported on {@code ACTION_UP} (via onSingleTapUp) with
 * no double-tap timeout. The relatively expensive background/tile layer is
 * rendered once into a cached bitmap and only rebuilt when the viewport, size
 * or a tile changes. Moving the selection marker therefore redraws just a few
 * lightweight vector overlays instead of re-decoding and rescaling every tile.</p>
 */
public final class PickerMapView extends View implements TileRepository.Callback {
    public interface OnPointSelectedListener {
        void onPointSelected(GeoPoint point);
    }

    public static final float MIN_ZOOM = 3f;
    public static final float MAX_ZOOM = 19f;
    private static final int SOURCE_TILE_SIZE = 256;
    private static final double EARTH_RADIUS_METERS = 6_371_008.8;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tilePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final Path arrowPath = new Path();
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
    private GeoPoint marker = new GeoPoint(39.908722, 116.397499);
    private double accuracyMeters = 5.0;
    private OnPointSelectedListener pointSelectedListener;

    // Cached tile/background layer. Overlays (marker, accuracy circle, scale,
    // compass and hint) are drawn on top on every frame without touching it.
    private Bitmap tileLayer;
    private int tileLayerWidth = -1;
    private int tileLayerHeight = -1;
    private boolean tileLayerDirty = true;
    private int cachedDrawnTiles = 0;
    private int cachedMissingTiles = 0;
    private boolean hadTileFailure = false;

    public PickerMapView(Context context) {
        this(context, null);
    }

    public PickerMapView(Context context, AttributeSet attrs) {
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
            public boolean onSingleTapUp(MotionEvent e) {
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
     * Updates the selection marker and accuracy radius without rebuilding the
     * cached tile layer. No-op calls (for example the 200 ms lifecycle poll
     * while the position is unchanged) do not schedule a redraw at all.
     */
    public void setData(GeoPoint position, double accuracy) {
        if (position == null) {
            return;
        }
        boolean changed = !position.equals(marker) || Double.compare(accuracy, accuracyMeters) != 0;
        if (!changed) {
            return;
        }
        marker = position;
        accuracyMeters = accuracy;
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
        centerLat = WebMercator.clampLatitude(point.latitude);
        centerLon = WebMercator.wrapLongitude(point.longitude);
        zoom = (float) WebMercator.clamp(targetZoom, MIN_ZOOM, MAX_ZOOM);
        markTileLayerDirty();
        invalidate();
    }

    public void zoomIn() {
        zoomAtCenterBy(1f);
    }

    public void zoomOut() {
        zoomAtCenterBy(-1f);
    }

    private void zoomAtCenterBy(float delta) {
        float next = (float) WebMercator.clamp(zoom + delta, MIN_ZOOM, MAX_ZOOM);
        if (next != zoom) {
            zoom = next;
            markTileLayerDirty();
            invalidate();
        }
    }

    private void zoomAround(float deltaZoom, float focusX, float focusY) {
        if (!Float.isFinite(deltaZoom) || deltaZoom == 0f) {
            return;
        }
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
        markTileLayerDirty();
        invalidate();
    }

    private void panBy(double distanceX, double distanceY) {
        double world = WebMercator.worldSize(tileSizePx, zoom);
        double normX = WebMercator.lonToNormX(centerLon) + distanceX / world;
        double normY = WebMercator.latToNormY(centerLat) + distanceY / world;
        setCenterNormalized(normX, normY);
        markTileLayerDirty();
        invalidate();
    }

    private void setCenterNormalized(double normX, double normY) {
        double wrapped = normX - Math.floor(normX);
        double clampedY = WebMercator.clamp(normY, 0.0, 1.0);
        centerLon = WebMercator.normXToLon(wrapped);
        centerLat = WebMercator.normYToLat(clampedY);
    }

    private void markTileLayerDirty() {
        tileLayerDirty = true;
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
        recycleTileLayer();
    }

    @Override
    protected void onDetachedFromWindow() {
        recycleTileLayer();
        super.onDetachedFromWindow();
    }

    private void recycleTileLayer() {
        if (tileLayer != null && !tileLayer.isRecycled()) {
            tileLayer.recycle();
        }
        tileLayer = null;
        tileLayerWidth = -1;
        tileLayerHeight = -1;
        tileLayerDirty = true;
    }

    @Override
    public void onTileLoaded(int z, int x, int y, Bitmap bitmap) {
        hadTileFailure = false;
        markTileLayerDirty();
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

        ensureTileLayer(w, h);
        if (tileLayerDirty) {
            rebuildTileLayer(w, h);
        }
        canvas.drawBitmap(tileLayer, 0, 0, tilePaint);

        final double world = WebMercator.worldSize(tileSizePx, zoom);
        final double pixelsPerMeter = world / (2.0 * Math.PI * EARTH_RADIUS_METERS
                * Math.max(0.02, Math.cos(Math.toRadians(WebMercator.clampLatitude(centerLat)))));
        double[] markerPoint = WebMercator.geoToScreen(centerLat, centerLon, zoom, tileSizePx, getWidth(), getHeight(),
                marker.latitude, marker.longitude);
        final float markerX = (float) markerPoint[0];
        final float markerY = (float) markerPoint[1];

        drawAccuracy(canvas, markerX, markerY, (float) (accuracyMeters * pixelsPerMeter), w, h);
        drawCompass(canvas, w);
        drawScaleBar(canvas, h, pixelsPerMeter);
        drawHintBadge(canvas);
        drawMarker(canvas, markerX, markerY);
        if (cachedDrawnTiles == 0 && cachedMissingTiles > 0) {
            drawTileStatus(canvas, w, h);
        }
        canvas.restoreToCount(save);
    }

    private void ensureTileLayer(float w, float h) {
        int width = (int) Math.ceil(w);
        int height = (int) Math.ceil(h);
        if (tileLayer == null || tileLayer.isRecycled()
                || tileLayerWidth != width || tileLayerHeight != height) {
            recycleTileLayer();
            tileLayer = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            tileLayerWidth = width;
            tileLayerHeight = height;
            tileLayerDirty = true;
        }
    }

    /** Draws the expensive background + raster tiles once into the cached layer. */
    private void rebuildTileLayer(float w, float h) {
        if (tileLayer == null || tileLayer.isRecycled()) {
            return;
        }
        Canvas layerCanvas = new Canvas(tileLayer);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0, 0, w, h,
                new int[]{0xFF10283F, 0xFF091727}, null, Shader.TileMode.CLAMP));
        layerCanvas.drawRect(0, 0, w, h, paint);
        paint.setShader(null);
        drawBackgroundGrid(layerCanvas, w, h);
        int[] counts = drawTiles(layerCanvas, w, h);
        cachedDrawnTiles = counts[0];
        cachedMissingTiles = counts[1];
        tileLayerDirty = false;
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

    /** Draws visible tiles into the layer and returns {drawnCount, missingCount}. */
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

    private void drawAccuracy(Canvas canvas, float x, float y, float accuracyPx, float w, float h) {
        if (accuracyPx <= dp(1.5f)) {
            return;
        }
        float bounded = Math.min(accuracyPx, Math.max(w, h) * 3f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Ui.withAlpha(Ui.BLUE, 34));
        canvas.drawCircle(x, y, bounded, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, dp(1.2f)));
        paint.setColor(Ui.withAlpha(Ui.BLUE, 150));
        canvas.drawCircle(x, y, bounded, paint);
    }

    private void drawMarker(Canvas canvas, float x, float y) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x6606111E);
        canvas.drawCircle(x, y + dp(1), dp(14), paint);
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
        arrowPath.reset();
        arrowPath.moveTo(cx, cy - dp(9));
        arrowPath.lineTo(cx + dp(4), cy - dp(1));
        arrowPath.lineTo(cx - dp(4), cy - dp(1));
        arrowPath.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Ui.ACCENT);
        canvas.drawPath(arrowPath, paint);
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
        float baseline = top + height / 2f - (metrics.ascent + metrics.descent) / 2f;
        canvas.drawText(message, w / 2f, baseline, textPaint);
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
