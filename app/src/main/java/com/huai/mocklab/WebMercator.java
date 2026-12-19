package com.huai.mocklab;

/**
 * Pure-Java Web Mercator (EPSG:3857) maths shared by the tile map and tests.
 * Normalised world coordinates are in [0, 1].
 */
public final class WebMercator {
    /** Largest latitude representable by the standard Web Mercator projection. */
    public static final double MAX_LATITUDE = 85.0511287798066;

    private WebMercator() {
    }

    public static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    /** Wraps a longitude into [-180, 180). */
    public static double wrapLongitude(double longitude) {
        double wrapped = (longitude + 180.0) % 360.0;
        if (wrapped < 0.0) {
            wrapped += 360.0;
        }
        return wrapped - 180.0;
    }

    public static double clampLatitude(double latitude) {
        return clamp(latitude, -MAX_LATITUDE, MAX_LATITUDE);
    }

    public static double lonToNormX(double longitude) {
        return (wrapLongitude(longitude) + 180.0) / 360.0;
    }

    public static double latToNormY(double latitude) {
        double radians = Math.toRadians(clampLatitude(latitude));
        return (1.0 - Math.log(Math.tan(radians) + 1.0 / Math.cos(radians)) / Math.PI) / 2.0;
    }

    public static double normXToLon(double normalizedX) {
        return normalizedX * 360.0 - 180.0;
    }

    public static double normYToLat(double normalizedY) {
        double n = Math.PI * (1.0 - 2.0 * normalizedY);
        return Math.toDegrees(Math.atan(Math.sinh(n)));
    }

    /** World edge in screen pixels at the given fractional zoom. */
    public static double worldSize(double tileSizePx, double zoom) {
        return tileSizePx * Math.pow(2.0, zoom);
    }

    /**
     * Converts a viewport pixel to a geographic coordinate.
     *
     * @param tileSizePx base tile edge in screen pixels (usually 256 × density)
     */
    public static GeoPoint screenToGeo(double centerLat, double centerLon, double zoom,
                                       double tileSizePx, int width, int height,
                                       double screenX, double screenY) {
        double world = worldSize(tileSizePx, zoom);
        double normX = lonToNormX(centerLon) + (screenX - width / 2.0) / world;
        double normY = latToNormY(centerLat) + (screenY - height / 2.0) / world;
        double wrappedX = normX - Math.floor(normX);
        double clampedY = clamp(normY, 0.0, 1.0);
        return new GeoPoint(normYToLat(clampedY), wrapLongitude(normXToLon(wrappedX)));
    }

    /**
     * Projects a geographic coordinate into the viewport. Returns {x, y} in pixels.
     * Longitude differences take the short way around the antimeridian.
     */
    public static double[] geoToScreen(double centerLat, double centerLon, double zoom,
                                       double tileSizePx, int width, int height,
                                       double latitude, double longitude) {
        double world = worldSize(tileSizePx, zoom);
        double deltaX = lonToNormX(longitude) - lonToNormX(centerLon);
        if (deltaX > 0.5) {
            deltaX -= 1.0;
        } else if (deltaX < -0.5) {
            deltaX += 1.0;
        }
        double deltaY = latToNormY(latitude) - latToNormY(centerLat);
        return new double[]{width / 2.0 + deltaX * world, height / 2.0 + deltaY * world};
    }
}
