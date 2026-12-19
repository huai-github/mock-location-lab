package com.huai.mocklab;

import java.util.Locale;
import java.util.Objects;

/** An immutable WGS-84 coordinate. */
public final class GeoPoint {
    public final double latitude;
    public final double longitude;

    public GeoPoint(double latitude, double longitude) {
        if (!Double.isFinite(latitude) || !Double.isFinite(longitude)) {
            throw new IllegalArgumentException("坐标必须是有限数值");
        }
        if (latitude < -90.0 || latitude > 90.0) {
            throw new IllegalArgumentException("纬度必须在 -90 到 90 之间");
        }
        if (longitude < -180.0 || longitude > 180.0) {
            throw new IllegalArgumentException("经度必须在 -180 到 180 之间");
        }
        this.latitude = latitude;
        this.longitude = longitude;
    }

    public String formatted() {
        return String.format(Locale.US, "%.6f, %.6f", latitude, longitude);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof GeoPoint)) {
            return false;
        }
        GeoPoint point = (GeoPoint) other;
        return Double.compare(latitude, point.latitude) == 0
                && Double.compare(longitude, point.longitude) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(latitude, longitude);
    }

    @Override
    public String toString() {
        return "GeoPoint{" + latitude + ", " + longitude + "}";
    }
}
