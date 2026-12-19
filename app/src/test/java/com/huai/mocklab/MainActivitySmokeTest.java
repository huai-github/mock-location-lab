package com.huai.mocklab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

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
        assertNotNull(findExact(decor, "实时位置"));
        assertNotNull(findExact(decor, "模拟设置"));
        assertNotNull(findExact(decor, "● 待机"));

        TextView start = findExact(decor, "开始模拟定位");
        assertNotNull(start);
        assertEquals(View.VISIBLE, start.getVisibility());
        assertTrue(start.isClickable());

        TextView pause = findExact(decor, "暂停");
        assertNotNull(pause);
        assertTrue(pause.getParent() instanceof View);
        assertEquals(View.GONE, ((View) pause.getParent()).getVisibility());

        // Defaults are rendered into the six editable fields.
        assertNotNull(findExact(decor, "39.908722"));
        assertNotNull(findExact(decor, "116.397499"));
        assertNotNull(findExact(decor, "50"));
        assertNotNull(findExact(decor, "5"));
        assertNotNull(findExact(decor, "1000"));
        assertNotNull(findExact(decor, "5.0"));

        controller.pause().stop().destroy();
    }

    @Test
    public void routeTabAndSampleRouteWorkWithoutServices() {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        View decor = activity.getWindow().getDecorView();

        TextView routeTab = findExact(decor, "路线轨迹");
        assertNotNull(routeTab);
        routeTab.performClick();

        TextView squareSample = findExact(decor, "示例 · 广场环线");
        assertNotNull(squareSample);
        squareSample.performClick();

        TextView summary = findByFragment(decor, "4 个途经点 · 全程");
        assertNotNull(summary);
        assertTrue(summary.getText().toString().contains("循环"));
        assertNotNull(findExact(decor, "循环播放 · 开"));
        assertNotNull(findExact(decor, "示例 · 外滩沿江"));
        // Loading the first sample changed the speed input to 5.0 m/s.
        assertNotNull(findExact(decor, "5.0"));

        TextView clear = findExact(decor, "清空路线");
        assertNotNull(clear);
        clear.performClick();
        assertNotNull(findByFragment(decor, "尚未添加途经点"));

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
}
