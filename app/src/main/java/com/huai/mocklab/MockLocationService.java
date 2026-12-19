package com.huai.mocklab;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Foreground service that keeps an official mock-location session alive while
 * the user switches to the app under test. All callbacks run on the main thread.
 */
public final class MockLocationService extends Service {
    public static final String ACTION_START = "com.huai.mocklab.action.START";
    public static final String ACTION_PAUSE = "com.huai.mocklab.action.PAUSE";
    public static final String ACTION_RESUME = "com.huai.mocklab.action.RESUME";
    public static final String ACTION_STOP = "com.huai.mocklab.action.STOP";

    public static final String EXTRA_LAT = "lat";
    public static final String EXTRA_LON = "lon";
    public static final String EXTRA_ALTITUDE = "altitude";
    public static final String EXTRA_ACCURACY = "accuracy";
    public static final String EXTRA_INTERVAL_MS = "interval_ms";
    public static final String EXTRA_ROUTE_MODE = "route_mode";
    public static final String EXTRA_LOOP = "loop";
    public static final String EXTRA_SPEED_MPS = "speed_mps";
    public static final String EXTRA_ROUTE_LATS = "route_lats";
    public static final String EXTRA_ROUTE_LONS = "route_lons";

    private static final String CHANNEL_ID = "mock_location_session";
    private static final int NOTIFICATION_ID = 4217;
    private static final int MIN_INTERVAL_MS = 100;
    private static final int MAX_INTERVAL_MS = 10_000;
    private static final double MAX_TICK_SECONDS = 5.0;

    private static volatile SessionState snapshot = SessionState.idle();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            onTick();
        }
    };

    private NotificationManager notificationManager;
    private MockLocationController controller;
    private RouteSimulator simulator;
    private GeoPoint fixedPoint;
    private List<GeoPoint> routePoints = Collections.emptyList();
    private boolean sessionActive;
    private boolean paused;
    private boolean routeMode;
    private boolean loop;
    private double altitudeMeters;
    private double accuracyMeters;
    private double configuredSpeedMps;
    private int intervalMs;
    private long lastTickRealtime;
    private int tickCount;

    /** Latest state; never null. */
    public static SessionState getState() {
        return snapshot;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_START.equals(action)) {
            handleStart(intent);
        } else if (ACTION_PAUSE.equals(action)) {
            handlePause();
        } else if (ACTION_RESUME.equals(action)) {
            handleResume();
        } else if (ACTION_STOP.equals(action)) {
            handleStop();
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(ticker);
        if (sessionActive) {
            releaseController();
            snapshot = SessionState.idle();
        }
        super.onDestroy();
    }

    private void handleStart(Intent intent) {
        releaseController();
        paused = false;
        tickCount = 0;
        snapshot = SessionState.idle();
        try {
            startForegroundCompat(buildNotification("正在准备模拟位置…", "虚拟定位测试台", false, false));
        } catch (RuntimeException e) {
            fail("无法启动前台定位服务：" + readable(e));
            return;
        }

        try {
            double latitude = requireFinite(intent, EXTRA_LAT, "纬度");
            double longitude = requireFinite(intent, EXTRA_LON, "经度");
            altitudeMeters = requireFinite(intent, EXTRA_ALTITUDE, "海拔");
            accuracyMeters = requireFinite(intent, EXTRA_ACCURACY, "定位精度");
            configuredSpeedMps = intent.getDoubleExtra(EXTRA_SPEED_MPS, 0.0);
            intervalMs = intent.getIntExtra(EXTRA_INTERVAL_MS, 1000);
            routeMode = intent.getBooleanExtra(EXTRA_ROUTE_MODE, false);
            loop = intent.getBooleanExtra(EXTRA_LOOP, false);

            if (!Double.isFinite(configuredSpeedMps) || configuredSpeedMps < 0.0) {
                throw new IllegalArgumentException("无效的移动速度");
            }
            if (intervalMs < MIN_INTERVAL_MS || intervalMs > MAX_INTERVAL_MS) {
                throw new IllegalArgumentException("刷新间隔超出范围");
            }
            if (!(accuracyMeters > 0.0) || !(accuracyMeters <= 10_000.0)) {
                throw new IllegalArgumentException("无效的定位精度");
            }
            if (!(altitudeMeters >= -500.0) || !(altitudeMeters <= 12_000.0)) {
                throw new IllegalArgumentException("无效的海拔高度");
            }

            if (routeMode) {
                double[] lats = intent.getDoubleArrayExtra(EXTRA_ROUTE_LATS);
                double[] lons = intent.getDoubleArrayExtra(EXTRA_ROUTE_LONS);
                if (lats == null || lons == null || lats.length != lons.length || lats.length < 2) {
                    throw new IllegalArgumentException("路线至少需要两个有效途经点");
                }
                if (lats.length > 24) {
                    throw new IllegalArgumentException("路线途经点过多");
                }
                List<GeoPoint> parsed = new ArrayList<>(lats.length);
                for (int i = 0; i < lats.length; i++) {
                    parsed.add(new GeoPoint(lats[i], lons[i]));
                }
                routePoints = Collections.unmodifiableList(parsed);
                if (!(configuredSpeedMps > 0.0)) {
                    throw new IllegalArgumentException("路线移动速度必须大于零");
                }
                simulator = new RouteSimulator(routePoints, configuredSpeedMps, loop);
                if (simulator.totalMeters() <= 1e-6) {
                    throw new IllegalArgumentException("路线总长度为 0，请添加不同的途经点");
                }
                fixedPoint = null;
            } else {
                fixedPoint = new GeoPoint(latitude, longitude);
                routePoints = Collections.emptyList();
                simulator = null;
                configuredSpeedMps = 0.0;
                loop = false;
            }

            controller = new MockLocationController(this);
            controller.start();
            sessionActive = true;
            lastTickRealtime = SystemClock.elapsedRealtime();
            publish();
            if (!sessionActive) {
                return;
            }
            updateNotification();
            scheduleNextTick();
        } catch (SecurityException e) {
            fail("模拟位置权限被拒绝。请确认已在开发者选项中将本应用设为模拟位置应用，并授予精确位置权限。");
        } catch (RuntimeException e) {
            fail("无法开始模拟：" + readable(e));
        }
    }

    private void onTick() {
        if (!sessionActive || paused) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        double deltaSeconds = Math.max(0.0, (now - lastTickRealtime) / 1000.0);
        deltaSeconds = Math.min(deltaSeconds, MAX_TICK_SECONDS);
        lastTickRealtime = now;
        if (simulator != null) {
            simulator.advance(deltaSeconds);
        }
        publish();
        if (!sessionActive) {
            return;
        }
        if (simulator != null && simulator.isCompleted()) {
            updateNotification();
            return;
        }
        scheduleNextTick();
    }

    private void scheduleNextTick() {
        handler.removeCallbacks(ticker);
        if (sessionActive && !paused) {
            handler.postDelayed(ticker, intervalMs);
        }
    }

    private void publish() {
        GeoPoint point;
        double speed;
        double bearing;
        double traveled;
        double total;
        boolean completed = false;
        if (routeMode) {
            RouteSimulator.Position pos = simulator.position();
            point = new GeoPoint(pos.latitude, pos.longitude);
            speed = pos.speedMps;
            bearing = pos.bearingDegrees;
            traveled = pos.traveledMeters;
            total = pos.totalMeters;
            completed = pos.completed;
        } else {
            point = fixedPoint;
            speed = 0.0;
            bearing = 0.0;
            traveled = 0.0;
            total = 0.0;
        }
        if (paused) {
            speed = 0.0;
        }
        try {
            controller.push(point.latitude, point.longitude, altitudeMeters, accuracyMeters, speed, bearing);
        } catch (SecurityException e) {
            fail("系统拒绝推送模拟位置。请确认模拟位置应用设置和定位权限仍然有效。");
            return;
        } catch (RuntimeException e) {
            fail("推送模拟位置失败：" + readable(e));
            return;
        }
        tickCount++;
        snapshot = new SessionState(true, paused, completed, routeMode, loop,
                point.latitude, point.longitude, altitudeMeters, accuracyMeters,
                speed, bearing, traveled, total, intervalMs, tickCount,
                SystemClock.elapsedRealtime(), null, routeMode ? routePoints : Collections.emptyList());
    }

    private void handlePause() {
        if (!sessionActive || paused || snapshot.completed) {
            return;
        }
        paused = true;
        handler.removeCallbacks(ticker);
        publish();
        if (sessionActive) {
            updateNotification();
        }
    }

    private void handleResume() {
        if (!sessionActive || !paused) {
            return;
        }
        paused = false;
        lastTickRealtime = SystemClock.elapsedRealtime();
        publish();
        if (!sessionActive) {
            return;
        }
        updateNotification();
        if (simulator == null || !simulator.isCompleted()) {
            scheduleNextTick();
        }
    }

    private void handleStop() {
        handler.removeCallbacks(ticker);
        releaseController();
        paused = false;
        snapshot = SessionState.idle();
        try {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } catch (RuntimeException ignored) {
            // Nothing to remove.
        }
        if (notificationManager != null) {
            notificationManager.cancel(NOTIFICATION_ID);
        }
        stopSelf();
    }

    private void releaseController() {
        sessionActive = false;
        handler.removeCallbacks(ticker);
        if (controller != null) {
            controller.stop();
            controller = null;
        }
        simulator = null;
        fixedPoint = null;
        routePoints = Collections.emptyList();
    }

    private void fail(String message) {
        handler.removeCallbacks(ticker);
        releaseController();
        paused = false;
        snapshot = SessionState.error(message);
        try {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } catch (RuntimeException ignored) {
            // Foreground promotion may never have happened.
        }
        if (notificationManager != null) {
            notificationManager.cancel(NOTIFICATION_ID);
        }
        stopSelf();
    }

    private void updateNotification() {
        if (notificationManager == null || !sessionActive) {
            return;
        }
        String title;
        String text;
        if (paused) {
            title = "虚拟定位已暂停";
            text = "点击“继续”恢复推送模拟位置";
        } else if (snapshot.completed) {
            title = "路线模拟已完成";
            text = "已到达终点 · 持续保持最终位置，直到停止会话";
        } else if (routeMode) {
            title = "虚拟定位测试运行中";
            text = String.format(Locale.US, "路线 · 已行进 %.0f m / %.0f m", snapshot.traveledMeters, snapshot.totalMeters);
        } else {
            title = "虚拟定位测试运行中";
            text = String.format(Locale.US, "定点 · %.6f, %.6f", snapshot.latitude, snapshot.longitude);
        }
        notificationManager.notify(NOTIFICATION_ID,
                buildNotification(title, text, paused, snapshot.completed));
    }

    private Notification buildNotification(String title, String text, boolean isPaused, boolean completed) {
        Intent openIntent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_pin)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setColor(0xFF2DD4BF)
                .setCategory(Notification.CATEGORY_SERVICE);

        if (!completed) {
            Intent toggleIntent = new Intent(this, MockLocationService.class)
                    .setAction(isPaused ? ACTION_RESUME : ACTION_PAUSE);
            PendingIntent togglePending = PendingIntent.getService(this, isPaused ? 2 : 1, toggleIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Action toggleAction = new Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_pause),
                    isPaused ? "继续" : "暂停", togglePending).build();
            builder.addAction(toggleAction);
        }
        Intent stopIntent = new Intent(this, MockLocationService.class).setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(this, 3, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Action stopAction = new Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                "停止", stopPending).build();
        builder.addAction(stopAction);
        return builder.build();
    }

    private void createNotificationChannel() {
        if (notificationManager == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.channel_description));
        channel.setShowBadge(false);
        notificationManager.createNotificationChannel(channel);
    }

    private void startForegroundCompat(Notification notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private static double requireFinite(Intent intent, String key, String label) {
        double value = intent.getDoubleExtra(key, Double.NaN);
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("缺少有效的" + label);
        }
        return value;
    }

    private static String readable(RuntimeException e) {
        return e.getMessage() == null || e.getMessage().trim().isEmpty()
                ? e.getClass().getSimpleName() : e.getMessage();
    }
}
