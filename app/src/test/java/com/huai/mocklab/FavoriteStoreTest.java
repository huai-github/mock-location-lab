package com.huai.mocklab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class FavoriteStoreTest {
    @Test
    public void savedPlacesRoundTripInOrderAndSurviveNewStoreInstance() {
        Context context = RuntimeEnvironment.getApplication();
        FavoriteStore store = new FavoriteStore(context);
        List<FavoritePlace> initial = store.load();
        assertEquals(1, initial.size());
        assertEquals(DefaultLocations.FAVORITE_NAME, initial.get(0).name);
        assertEquals(DefaultLocations.FAVORITE_LAT, initial.get(0).latitude, 0.0);
        assertEquals(DefaultLocations.FAVORITE_LON, initial.get(0).longitude, 0.0);

        List<FavoritePlace> input = Arrays.asList(
                new FavoritePlace("  家  ", 39.908722, 116.397499),
                new FavoritePlace("公司", 31.230416, 121.473701),
                new FavoritePlace("测试点 A", -33.8688, 151.2093));
        store.save(input);

        List<FavoritePlace> loaded = new FavoriteStore(context).load();
        assertEquals(3, loaded.size());
        assertEquals("家", loaded.get(0).name);
        assertEquals(39.908722, loaded.get(0).latitude, 0.0);
        assertEquals(116.397499, loaded.get(0).longitude, 0.0);
        assertEquals("公司", loaded.get(1).name);
        assertEquals(121.473701, loaded.get(1).longitude, 0.0);
        assertEquals("测试点 A", loaded.get(2).name);
        assertEquals(-33.8688, loaded.get(2).latitude, 0.0);
    }

    @Test
    public void defaultM01FavoriteSeedsLegacyInstallsOnceAndCanBeDeleted() {
        Context context = RuntimeEnvironment.getApplication();
        SharedPreferences preferences = context.getSharedPreferences("mocklab_favorites_v1", Context.MODE_PRIVATE);
        // Simulate a list saved by 1.1.0: it has no defaults_seeded_v1 marker.
        preferences.edit().clear()
                .putInt("count", 1)
                .putString("name_0", "旧收藏")
                .putString("lat_0", "30.0")
                .putString("lon_0", "120.0")
                .commit();
        FavoriteStore store = new FavoriteStore(context);
        List<FavoritePlace> migrated = store.load();
        assertEquals(2, migrated.size());
        assertEquals("M01楼", migrated.get(0).name);
        assertEquals(DefaultLocations.FAVORITE_LAT, migrated.get(0).latitude, 0.0);
        assertEquals(DefaultLocations.FAVORITE_LON, migrated.get(0).longitude, 0.0);
        assertEquals("旧收藏", migrated.get(1).name);
        // A second load must not add it again.
        assertEquals(2, new FavoriteStore(context).load().size());
        // If the user deletes the built-in entry it stays deleted.
        store.save(Collections.singletonList(new FavoritePlace("旧收藏", 30.0, 120.0)));
        List<FavoritePlace> afterDelete = new FavoriteStore(context).load();
        assertEquals(1, afterDelete.size());
        assertEquals("旧收藏", afterDelete.get(0).name);
    }

    @Test
    public void legacyWaveFavoriteAtBuiltInCoordinatesIsRenamedToM01() {
        Context context = RuntimeEnvironment.getApplication();
        SharedPreferences preferences = context.getSharedPreferences("mocklab_favorites_v1", Context.MODE_PRIVATE);
        preferences.edit().clear()
                .putBoolean("defaults_seeded_v1", true)
                .putInt("count", 2)
                .putString("name_0", "浪潮产业园M01楼")
                .putString("lat_0", Double.toString(DefaultLocations.FAVORITE_LAT))
                .putString("lon_0", Double.toString(DefaultLocations.FAVORITE_LON))
                .putString("name_1", "浪潮产业园")
                .putString("lat_1", "30.0")
                .putString("lon_1", "120.0")
                .commit();
        List<FavoritePlace> loaded = new FavoriteStore(context).load();
        assertEquals(2, loaded.size());
        assertEquals("M01楼", loaded.get(0).name);
        assertEquals(DefaultLocations.FAVORITE_LAT, loaded.get(0).latitude, 0.0);
        assertEquals(DefaultLocations.FAVORITE_LON, loaded.get(0).longitude, 0.0);
        // A user-defined place at other coordinates keeps its own name.
        assertEquals("浪潮产业园", loaded.get(1).name);
        assertEquals(30.0, loaded.get(1).latitude, 0.0);
        // The rename is persisted across store instances.
        assertEquals("M01楼", new FavoriteStore(context).load().get(0).name);

        // The short legacy name at the built-in coordinates is migrated too.
        preferences.edit().clear()
                .putBoolean("defaults_seeded_v1", true)
                .putInt("count", 1)
                .putString("name_0", "浪潮产业园")
                .putString("lat_0", Double.toString(DefaultLocations.FAVORITE_LAT))
                .putString("lon_0", Double.toString(DefaultLocations.FAVORITE_LON))
                .commit();
        List<FavoritePlace> shortName = new FavoriteStore(context).load();
        assertEquals(1, shortName.size());
        assertEquals("M01楼", shortName.get(0).name);
        assertEquals(DefaultLocations.FAVORITE_LAT, shortName.get(0).latitude, 0.0);
        assertEquals(DefaultLocations.FAVORITE_LON, shortName.get(0).longitude, 0.0);
    }

    @Test
    public void savingReplacesPreviousListAndCanClear() {
        Context context = RuntimeEnvironment.getApplication();
        FavoriteStore store = new FavoriteStore(context);
        store.save(Arrays.asList(
                new FavoritePlace("旧地点一", 1.0, 2.0),
                new FavoritePlace("旧地点二", 3.0, 4.0)));
        store.save(Collections.singletonList(new FavoritePlace("仅保留", 5.0, 6.0)));
        List<FavoritePlace> loaded = store.load();
        assertEquals(1, loaded.size());
        assertEquals("仅保留", loaded.get(0).name);
        store.save(Collections.emptyList());
        assertTrue(store.load().isEmpty());
    }

    @Test
    public void favoriteModelValidatesAndTrimsInput() {
        FavoritePlace place = new FavoritePlace("  测试点 A  ", 30.0, 120.0);
        assertEquals("测试点 A", place.name);
        assertEquals(30.0, place.point().latitude, 0.0);
        assertThrows(IllegalArgumentException.class, () -> new FavoritePlace(null, 0.0, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new FavoritePlace("   ", 0.0, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new FavoritePlace("1234567890123456789012345678901", 0.0, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new FavoritePlace("超范围纬度", 91.0, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new FavoritePlace("超范围经度", 0.0, -181.0));
        assertThrows(IllegalArgumentException.class, () -> new FavoritePlace("非数值", Double.NaN, 0.0));
    }

    @Test
    public void corruptOrMissingEntriesAreSkipped() {
        Context context = RuntimeEnvironment.getApplication();
        SharedPreferences preferences = context.getSharedPreferences("mocklab_favorites_v1", Context.MODE_PRIVATE);
        preferences.edit().clear()
                .putBoolean("defaults_seeded_v1", true)
                .putInt("count", 4)
                .putString("name_0", "有效地点")
                .putString("lat_0", "39.9")
                .putString("lon_0", "116.4")
                .putString("name_1", "损坏纬度")
                .putString("lat_1", "not-a-number")
                .putString("lon_1", "116.4")
                .putString("name_2", "缺失经度")
                .putString("lat_2", "39.9")
                .putString("name_3", "超界坐标")
                .putString("lat_3", "95.0")
                .putString("lon_3", "116.4")
                .commit();
        List<FavoritePlace> loaded = new FavoriteStore(context).load();
        assertEquals(1, loaded.size());
        assertEquals("有效地点", loaded.get(0).name);

        preferences.edit().clear().putBoolean("defaults_seeded_v1", true).putInt("count", -7).commit();
        assertTrue(new FavoriteStore(context).load().isEmpty());
    }

    @Test
    public void storeCapsAtMaximumFiftyPlaces() {
        Context context = RuntimeEnvironment.getApplication();
        FavoriteStore store = new FavoriteStore(context);
        List<FavoritePlace> many = new ArrayList<>();
        for (int i = 0; i < FavoriteStore.MAX_FAVORITES + 7; i++) {
            many.add(new FavoritePlace("地点 " + i, 20.0 + i * 0.001, 110.0 + i * 0.001));
        }
        store.save(many);
        List<FavoritePlace> loaded = store.load();
        assertEquals(FavoriteStore.MAX_FAVORITES, loaded.size());
        assertEquals("地点 0", loaded.get(0).name);
        assertEquals("地点 49", loaded.get(49).name);
    }
}
