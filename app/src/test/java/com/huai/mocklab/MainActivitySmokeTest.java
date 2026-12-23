package com.huai.mocklab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.AlertDialog;
import android.graphics.drawable.RippleDrawable;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.MotionEvent;
import android.widget.EditText;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

import java.util.List;

/**
 * JVM smoke tests for the programmatic UI. Robolectric inflates the real
 * Activity and runs its lifecycle without needing a physical device.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MainActivitySmokeTest {
    @Test
    public void activityBuildsDashboardInIdleState() {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        View decor = activity.getWindow().getDecorView();

        assertNotNull(findExact(decor, "虚拟定位测试台"));
        assertNotNull(findExact(decor, "运行前检查"));
        assertNotNull(findExact(decor, "地图选点"));
        assertNotNull(findExact(decor, "M01楼"));
        assertNull(findExact(decor, "济南 · 浪潮产业园M01楼"));
        assertNull(findExact(decor, "浪潮产业园M01楼"));
        assertNotNull(findExact(decor, "随机偏移：开始模拟时生成（不超过 50 m）"));
        assertNotNull(findExact(decor, "常用地点"));
        assertNotNull(findExact(decor, "＋ 保存当前点"));
        assertNotNull(findExact(decor, "定位到输入坐标"));
        TextView realLocation = findExact(decor, "获取当前真实位置");
        assertNotNull(realLocation);
        assertTrue(realLocation.isClickable());
        assertTrue(realLocation.getBackground() instanceof RippleDrawable);
        assertNotNull(findExact(decor, "模拟设置"));
        assertNotNull(findExact(decor, "● 待机"));
        // Route playback has been removed completely, including its controls.
        assertNull(findExact(decor, "路线轨迹"));
        assertNull(findExact(decor, "定点定位"));
        assertNull(findExact(decor, "＋ 添加途经点"));
        assertNull(findExact(decor, "循环播放 · 开"));
        assertNull(findExact(decor, "路线速度 (m/s)"));

        TextView start = findExact(decor, "开始模拟定位");
        assertNotNull(start);
        assertEquals(View.VISIBLE, start.getVisibility());
        assertTrue(start.isClickable());
        assertTrue(start.getBackground() instanceof RippleDrawable);

        TextView pause = findExact(decor, "暂停");
        assertNotNull(pause);
        assertTrue(pause.getParent() instanceof View);
        assertEquals(View.GONE, ((View) pause.getParent()).getVisibility());
        assertTrue(pause.getBackground() instanceof RippleDrawable);
        TextView update = findExact(decor, "更新");
        TextView stop = findExact(decor, "停止");
        assertNotNull(update);
        assertNotNull(stop);
        assertTrue(update.getBackground() instanceof RippleDrawable);
        assertTrue(stop.getBackground() instanceof RippleDrawable);

        // Defaults are rendered into the five editable fields.
        assertNotNull(findExact(decor, "39.908722"));
        assertNotNull(findExact(decor, "116.397499"));
        assertNotNull(findExact(decor, "50"));
        assertNotNull(findExact(decor, "5"));
        assertNotNull(findExact(decor, "100"));

        controller.pause().stop().destroy();
    }

    @Test
    public void typedCoordinatesCanBeSavedReusedUpdatedAndDeleted() {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        View decor = activity.getWindow().getDecorView();

        // Fresh installs start with the built-in favorite; remove it first so
        // this test can exercise the complete add/update/delete flow.
        TextView removeBuiltIn = findExact(decor, "删除");
        assertNotNull(removeBuiltIn);
        removeBuiltIn.performClick();
        idleMainLooper();
        assertTrue(new FavoriteStore(activity).load().isEmpty());
        assertNotNull(findByFragment(decor, "还没有保存的地点"));

        EditText latField = (EditText) findExact(decor, "39.908722");
        EditText lonField = (EditText) findExact(decor, "116.397499");
        assertNotNull(latField);
        assertNotNull(lonField);
        latField.setText("31.230416");
        lonField.setText("121.473701");

        TextView save = findExact(decor, "＋ 保存当前点");
        assertNotNull(save);
        save.performClick();
        // Dialog.show() delivers its onShow callback through the main looper.
        idleMainLooper();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        EditText nameInput = findFirstEditText(dialog.getWindow().getDecorView());
        assertNotNull(nameInput);
        nameInput.setText("  公司  ");
        assertEquals("  公司  ", nameInput.getText().toString());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idleMainLooper();

        List<FavoritePlace> saved = new FavoriteStore(activity).load();
        assertEquals("保存应写入持久化存储", 1, saved.size());
        assertEquals("公司", saved.get(0).name);
        assertEquals(31.230416, saved.get(0).latitude, 1e-9);
        assertEquals(121.473701, saved.get(0).longitude, 1e-9);
        assertNotNull(findExact(decor, "公司"));
        assertNotNull(findExact(decor, "选用"));
        assertNotNull(findExact(decor, "删除"));

        // Choosing a saved place fills the coordinate inputs.
        latField.setText("0");
        lonField.setText("0");
        TextView use = findExact(decor, "选用");
        assertNotNull(use);
        use.performClick();
        idleMainLooper();
        assertEquals("31.230416", ((EditText) findExact(decor, "31.230416")).getText().toString());
        assertEquals("121.473701", ((EditText) findExact(decor, "121.473701")).getText().toString());

        // Saving again with the same name updates coordinates instead of duplicating.
        latField.setText("39.909000");
        lonField.setText("116.398000");
        save.performClick();
        idleMainLooper();
        dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        nameInput = findFirstEditText(dialog.getWindow().getDecorView());
        assertNotNull(nameInput);
        nameInput.setText("公司");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idleMainLooper();
        saved = new FavoriteStore(activity).load();
        assertEquals(1, saved.size());
        assertEquals(39.909000, saved.get(0).latitude, 1e-9);
        assertEquals(116.398000, saved.get(0).longitude, 1e-9);

        TextView delete = findExact(decor, "删除");
        assertNotNull(delete);
        delete.performClick();
        idleMainLooper();
        assertTrue(new FavoriteStore(activity).load().isEmpty());
        assertNotNull(findByFragment(decor, "还没有保存的地点"));

        controller.pause().stop().destroy();
    }

    @Test
    public void mapSearchFindsBuiltInPlaceAndAcceptsCoordinateInput() {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        View decor = activity.getWindow().getDecorView();

        List<SearchResult> local = activity.findLocalSearchResults("m01楼", null);
        assertEquals(1, local.size());
        assertEquals("M01楼", local.get(0).name);
        assertEquals(36.687853, local.get(0).latitude, 0.0);
        assertEquals(117.269474, local.get(0).longitude, 0.0);
        assertEquals("常用地点", local.get(0).source);
        // The built-in place lives only in favorites, not in quick presets,
        // so an old wave keyword no longer matches a local entry.
        assertTrue(activity.findLocalSearchResults("浪潮", null).isEmpty());
        assertTrue(activity.findLocalSearchResults("不存在的测试地点", null).isEmpty());

        EditText searchInput = (EditText) findByDescription(decor, "地图地点搜索框");
        View searchButton = findByDescription(decor, "搜索地图地点");
        assertNotNull(searchInput);
        assertNotNull(searchButton);
        searchInput.setText("36.687853，117.269474");
        searchButton.performClick();
        idleMainLooper();

        View resultRow = findByDescription(decor, "搜索结果：坐标 36.687853, 117.269474");
        assertNotNull(resultRow);
        resultRow.performClick();
        idleMainLooper();

        assertEquals("坐标 36.687853, 117.269474", searchInput.getText().toString());
        assertEquals("36.687853", ((EditText) findExact(decor, "36.687853")).getText().toString());
        assertEquals("117.269474", ((EditText) findExact(decor, "117.269474")).getText().toString());

        controller.pause().stop().destroy();
    }

    @Test
    public void mapTapSelectsImmediatelyOnPointerUp() {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        View decor = activity.getWindow().getDecorView();

        PickerMapView map = findByType(decor, PickerMapView.class);
        assertNotNull(map);
        map.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY));
        map.layout(0, 0, 600, 600);
        GeoPoint expected = map.getViewCenter();
        final GeoPoint[] picked = new GeoPoint[1];
        map.setOnPointSelectedListener(point -> picked[0] = point);

        long downTime = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 300f, 300f, 0);
        MotionEvent up = MotionEvent.obtain(downTime, downTime + 35L, MotionEvent.ACTION_UP, 300f, 300f, 0);
        try {
            assertTrue(map.onTouchEvent(down));
            assertNull("Selection must not wait for a long-press/double-tap timeout", picked[0]);
            assertTrue(map.onTouchEvent(up));
            // Reported directly from ACTION_UP without advancing the main looper.
            assertNotNull("Selection should be delivered synchronously on pointer up", picked[0]);
            assertEquals(expected.latitude, picked[0].latitude, 1e-7);
            assertEquals(expected.longitude, picked[0].longitude, 1e-7);
        } finally {
            down.recycle();
            up.recycle();
        }

        controller.pause().stop().destroy();
    }

    private static TextView findExact(View view, String expected) {
        if (view instanceof TextView && expected.contentEquals(((TextView) view).getText())) {
            return (TextView) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findExact(group.getChildAt(i), expected);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static TextView findByFragment(View view, String fragment) {
        if (view instanceof TextView && ((TextView) view).getText().toString().contains(fragment)) {
            return (TextView) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findByFragment(group.getChildAt(i), fragment);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static EditText findFirstEditText(View view) {
        if (view instanceof EditText) {
            return (EditText) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                EditText found = findFirstEditText(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static <T extends View> T findByType(View view, Class<T> type) {
        if (type.isInstance(view)) {
            return type.cast(view);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                T found = findByType(group.getChildAt(i), type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static View findByDescription(View view, String description) {
        if (description.equals(view.getContentDescription())) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findByDescription(group.getChildAt(i), description);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void idleMainLooper() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
}
