package com.huai.mocklab;

import java.util.Locale;
import java.util.Random;

/**
 * Random horizontal displacement added to the selected test coordinate once per
 * mock-location session. Points are sampled uniformly by area inside a circle
 * whose radius never exceeds {@link #MAX_RADIUS_METERS}.
 */
public final class RandomOffset {
    public static final double MAX_RADIUS_METERS = 50.0;
    private static final double EARTH_RADIUS_METERS = 6_371_008.8;
    private static final String[] DIRECTIONS = {
            "北", "东北", "东", "东南", "南", "西南", "西", "西北"
    };

    /** Signed displacement toward east in metres (negative means west). */
    public final double eastMeters;
    /** Signed displacement toward north in metres (negative means south). */
    public final double northMeters;
    /** Straight-line horizontal distance from the selected point in metres. */
    public final double distanceMeters;
    /** Clockwise angle from true north in degrees [0, 360). */
    public final double bearingDegrees;

    private RandomOffset(double eastMeters, double northMeters, double distanceMeters, double bearingDegrees) {
        this.eastMeters = eastMeters;
        this.northMeters = northMeters;
        this.distanceMeters = distanceMeters;
        this.bearingDegrees = bearingDegrees;
    }

    /** Samples a new offset uniformly by area inside the 50 m circle. */
    public static RandomOffset generate(Random random) {
        if (random == null) {
            throw new IllegalArgumentException("随机数生成器不能为空");
        }
        double radiusSample = random.nextDouble();
        double radius = MAX_RADIUS_METERS * Math.sqrt(Math.max(0.0, Math.min(radiusSample, 1.0)));
        double bearing = random.nextDouble() * 360.0;
        return fromPolar(radius, bearing);
    }

    static RandomOffset fromPolar(double distanceMeters, double bearingDegrees) {
        if (!Double.isFinite(distanceMeters) || distanceMeters < 0.0 || distanceMeters > MAX_RADIUS_METERS) {
            throw new IllegalArgumentException("偏移距离必须在 0 到 50 米之间");
        }
        if (!Double.isFinite(bearingDegrees)) {
            throw new IllegalArgumentException("偏移方向必须是有限数值");
        }
        double normalizedBearing = bearingDegrees % 360.0;
        if (normalizedBearing < 0.0) {
            normalizedBearing += 360.0;
        }
        double radians = Math.toRadians(normalizedBearing);
        double east = distanceMeters * Math.sin(radians);
        double north = distanceMeters * Math.cos(radians);
        return new RandomOffset(east, north, distanceMeters, normalizedBearing);
    }

    /**
     * Applies this offset to the selected coordinate on a spherical earth.
     * The returned point is the location that will be pushed to Android.
     */
    public GeoPoint applyTo(GeoPoint base) {
        if (base == null) {
            throw new IllegalArgumentException("基础坐标不能为空");
        }
        double angularDistance = distanceMeters / EARTH_RADIUS_METERS;
        double bearingRadians = Math.toRadians(bearingDegrees);
        double lat1 = Math.toRadians(base.latitude);
        double lon1 = Math.toRadians(base.longitude);
        double sinLat2 = Math.sin(lat1) * Math.cos(angularDistance)
                + Math.cos(lat1) * Math.sin(angularDistance) * Math.cos(bearingRadians);
        double lat2 = Math.asin(Math.max(-1.0, Math.min(1.0, sinLat2)));
        double lon2 = lon1 + Math.atan2(
                Math.sin(bearingRadians) * Math.sin(angularDistance) * Math.cos(lat1),
                Math.cos(angularDistance) - Math.sin(lat1) * Math.sin(lat2));
        double latitude = Math.toDegrees(lat2);
        double longitude = WebMercator.wrapLongitude(Math.toDegrees(lon2));
        return new GeoPoint(Math.max(-90.0, Math.min(90.0, latitude)), longitude);
    }

    /** Eight-sector Chinese label for the offset direction. */
    public String directionLabel() {
        return directionLabel(bearingDegrees);
    }

    public static String directionLabel(double bearingDegrees) {
        double normalized = bearingDegrees % 360.0;
        if (normalized < 0.0) {
            normalized += 360.0;
        }
        int index = ((int) Math.round(normalized / 45.0)) % DIRECTIONS.length;
        return DIRECTIONS[index];
    }

    public String formatted() {
        return String.format(Locale.US, "偏移 %.2f m · %s方向 · 东向 %+.2f m / 北向 %+.2f m",
                distanceMeters, directionLabel(), normalizeZero(eastMeters), normalizeZero(northMeters));
    }

    private static double normalizeZero(double value) {
        return Math.abs(value) < 0.005 ? 0.0 : value;
    }
}
