package com.huai.mocklab;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** Persists the user's saved places in private SharedPreferences. */
public final class FavoriteStore {
    public static final int MAX_FAVORITES = 50;
    private static final String PREFS_NAME = "mocklab_favorites_v1";
    private static final String KEY_COUNT = "count";
    private static final String KEY_DEFAULTS_SEEDED = "defaults_seeded_v1";

    private final SharedPreferences preferences;

    public FavoriteStore(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public List<FavoritePlace> load() {
        List<FavoritePlace> result = new ArrayList<>();
        int count;
        try {
            count = preferences.getInt(KEY_COUNT, 0);
        } catch (ClassCastException e) {
            count = 0;
        }
        count = Math.max(0, Math.min(count, MAX_FAVORITES));
        for (int i = 0; i < count; i++) {
            String name = preferences.getString("name_" + i, null);
            String latRaw = preferences.getString("lat_" + i, null);
            String lonRaw = preferences.getString("lon_" + i, null);
            if (name == null || latRaw == null || lonRaw == null) {
                continue;
            }
            try {
                result.add(new FavoritePlace(name, Double.parseDouble(latRaw), Double.parseDouble(lonRaw)));
            } catch (IllegalArgumentException ignored) {
                // Skip an invalid entry instead of breaking the whole list.
            }
        }
        boolean defaultsSeeded;
        try {
            defaultsSeeded = preferences.getBoolean(KEY_DEFAULTS_SEEDED, false);
        } catch (ClassCastException e) {
            defaultsSeeded = false;
        }
        if (!defaultsSeeded) {
            // One-time migration: existing installs also receive the built-in
            // location. Afterwards the user is free to delete or rename it.
            boolean present = false;
            for (FavoritePlace place : result) {
                if (place.name.equals(DefaultLocations.WAVE_NAME)
                        && Math.abs(place.latitude - DefaultLocations.WAVE_LAT) < 1e-9
                        && Math.abs(place.longitude - DefaultLocations.WAVE_LON) < 1e-9) {
                    present = true;
                    break;
                }
            }
            if (!present) {
                result.add(0, DefaultLocations.waveFavorite());
            }
            save(result);
        }
        return result;
    }

    public void save(List<FavoritePlace> favorites) {
        SharedPreferences.Editor editor = preferences.edit().clear();
        editor.putBoolean(KEY_DEFAULTS_SEEDED, true);
        int count = Math.min(favorites.size(), MAX_FAVORITES);
        editor.putInt(KEY_COUNT, count);
        for (int i = 0; i < count; i++) {
            FavoritePlace place = favorites.get(i);
            editor.putString("name_" + i, place.name);
            editor.putString("lat_" + i, Double.toString(place.latitude));
            editor.putString("lon_" + i, Double.toString(place.longitude));
        }
        editor.commit();
    }
}
