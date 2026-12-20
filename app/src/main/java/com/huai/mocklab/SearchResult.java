package com.huai.mocklab;

import java.util.Objects;

/** One selectable geocoding result shown under the map search bar. */
public final class SearchResult {
    public final String name;
    public final String address;
    public final double latitude;
    public final double longitude;
    public final String source;

    public SearchResult(String name, String address, double latitude, double longitude, String source) {
        this.name = name == null ? "" : name.trim();
        this.address = address == null ? "" : address.trim();
        this.latitude = latitude;
        this.longitude = longitude;
        this.source = source == null ? "" : source;
    }

    public GeoPoint point() {
        return new GeoPoint(latitude, longitude);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SearchResult)) {
            return false;
        }
        SearchResult result = (SearchResult) other;
        return Double.compare(latitude, result.latitude) == 0
                && Double.compare(longitude, result.longitude) == 0
                && name.equals(result.name);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, latitude, longitude);
    }
}
