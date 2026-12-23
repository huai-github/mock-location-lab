package com.huai.mocklab;

/** Built-in test locations shipped with the app. */
public final class DefaultLocations {
    public static final String FAVORITE_NAME = "M01楼";
    public static final String LEGACY_WAVE_NAME = "浪潮产业园M01楼";
    public static final String LEGACY_SHORT_NAME = "浪潮产业园";
    public static final double FAVORITE_LAT = 36.687853;
    public static final double FAVORITE_LON = 117.269474;

    private DefaultLocations() {
    }

    public static FavoritePlace favorite() {
        return new FavoritePlace(FAVORITE_NAME, FAVORITE_LAT, FAVORITE_LON);
    }

    /** True for the pre-1.5 default name saved at the built-in coordinates. */
    public static boolean isLegacyFavoriteNameAtDefault(String name, double latitude, double longitude) {
        boolean legacyName = LEGACY_WAVE_NAME.equals(name) || LEGACY_SHORT_NAME.equals(name);
        return legacyName
                && Math.abs(latitude - FAVORITE_LAT) < 1e-9
                && Math.abs(longitude - FAVORITE_LON) < 1e-9;
    }
}
