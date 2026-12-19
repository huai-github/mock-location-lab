package com.huai.mocklab;

import java.util.Objects;

/** A named, user-saved coordinate. */
public final class FavoritePlace {
    public static final int MAX_NAME_LENGTH = 30;

    public final String name;
    public final double latitude;
    public final double longitude;

    public FavoritePlace(String name, double latitude, double longitude) {
        if (name == null) {
            throw new IllegalArgumentException("地点名称不能为空");
        }
        String trimmed = name.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("地点名称不能为空");
        }
        if (trimmed.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("地点名称不能超过 " + MAX_NAME_LENGTH + " 个字符");
        }
        // Validates finite values and coordinate ranges.
        new GeoPoint(latitude, longitude);
        this.name = trimmed;
        this.latitude = latitude;
        this.longitude = longitude;
    }

    public GeoPoint point() {
        return new GeoPoint(latitude, longitude);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof FavoritePlace)) {
            return false;
        }
        FavoritePlace place = (FavoritePlace) other;
        return Double.compare(latitude, place.latitude) == 0
                && Double.compare(longitude, place.longitude) == 0
                && name.equals(place.name);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, latitude, longitude);
    }
}
