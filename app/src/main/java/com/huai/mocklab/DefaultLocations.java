package com.huai.mocklab;

/** Built-in test locations shipped with the app. */
public final class DefaultLocations {
    public static final String WAVE_NAME = "浪潮产业园M01楼";
    public static final double WAVE_LAT = 36.687853;
    public static final double WAVE_LON = 117.269474;

    private DefaultLocations() {
    }

    public static FavoritePlace waveFavorite() {
        return new FavoritePlace(WAVE_NAME, WAVE_LAT, WAVE_LON);
    }
}
