package com.huai.mocklab;

import android.content.Context;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * One-shot real device location request. Only used while this app has no mock
 * test providers registered; it asks the platform GPS / network providers for
 * a fresh fix. A good fix (accuracy <= 100 m) completes immediately, otherwise
 * the most accurate fix received before the timeout is returned.
 */
public final class RealLocationFetcher {
    public interface Callback {
        void onLocation(Location location);

        void onFailure(String message);
    }

    static final long TIMEOUT_MS = 12_000L;
    static final float GOOD_ACCURACY_METERS = 100f;

    private final LocationManager locationManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Callback callback;
    private Location bestFix;
    private boolean running;

    private final Runnable timeout = new Runnable() {
        @Override
        public void run() {
            if (!running) {
                return;
            }
            if (bestFix != null) {
                finish(bestFix);
            } else {
                fail("获取真实位置超时，请到开阔处或开启网络定位后重试");
            }
        }
    };

    private final LocationListener listener = new LocationListener() {
        @Override
        public void onLocationChanged(Location location) {
            if (!running || location == null) {
                return;
            }
            // Never present another app's mocked fix as a real location.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && location.isMock()) {
                return;
            }
            if (!Double.isFinite(location.getLatitude()) || !Double.isFinite(location.getLongitude())
                    || location.getLatitude() < -90.0 || location.getLatitude() > 90.0
                    || location.getLongitude() < -180.0 || location.getLongitude() > 180.0) {
                return;
            }
            if (bestFix == null || normalizedAccuracy(location) < normalizedAccuracy(bestFix)) {
                bestFix = new Location(location);
            }
            if (isGoodEnough(location)) {
                finish(location);
            }
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onStatusChanged(String provider, int status, Bundle extras) {
        }

        @Override
        public void onProviderEnabled(String provider) {
        }

        @Override
        public void onProviderDisabled(String provider) {
        }
    };

    public RealLocationFetcher(Context context) {
        locationManager = (LocationManager) context.getApplicationContext()
                .getSystemService(Context.LOCATION_SERVICE);
    }

    public static boolean isLocationServiceEnabled(Context context) {
        LocationManager manager = (LocationManager) context.getApplicationContext()
                .getSystemService(Context.LOCATION_SERVICE);
        if (manager == null) {
            return false;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return manager.isLocationEnabled();
            }
            return manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                    || manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        } catch (RuntimeException e) {
            return false;
        }
    }

    public boolean isRunning() {
        return running;
    }

    /** A fix without a usable accuracy is accepted only after waiting for a better one. */
    static boolean isGoodEnough(Location location) {
        float accuracy = location.getAccuracy();
        return accuracy > 0f && accuracy <= GOOD_ACCURACY_METERS;
    }

    static float normalizedAccuracy(Location location) {
        float accuracy = location.getAccuracy();
        return accuracy > 0f ? accuracy : Float.MAX_VALUE;
    }

    public void fetch(Callback callback) {
        if (running) {
            return;
        }
        this.callback = callback;
        bestFix = null;
        running = true;
        if (locationManager == null) {
            fail("此设备没有可用的系统定位服务");
            return;
        }
        List<String> providers = new ArrayList<>();
        try {
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                providers.add(LocationManager.GPS_PROVIDER);
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                providers.add(LocationManager.NETWORK_PROVIDER);
            }
        } catch (RuntimeException ignored) {
            // Handled as "no usable provider" below.
        }
        if (providers.isEmpty()) {
            fail("系统定位服务未开启，请先开启定位后再试");
            return;
        }
        boolean permissionDenied = false;
        int registered = 0;
        for (String provider : providers) {
            try {
                locationManager.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper());
                registered++;
            } catch (SecurityException e) {
                permissionDenied = true;
            } catch (RuntimeException ignored) {
                // Try the other provider.
            }
        }
        if (registered == 0) {
            fail(permissionDenied ? "缺少精确位置权限，无法获取真实位置" : "当前设备没有可用的真实定位提供者");
            return;
        }
        mainHandler.postDelayed(timeout, TIMEOUT_MS);
    }

    public void cancel() {
        if (!running) {
            return;
        }
        running = false;
        mainHandler.removeCallbacks(timeout);
        removeUpdates();
        callback = null;
        bestFix = null;
    }

    private void finish(Location location) {
        if (!running) {
            return;
        }
        running = false;
        mainHandler.removeCallbacks(timeout);
        removeUpdates();
        Callback delivered = callback;
        callback = null;
        bestFix = null;
        if (delivered != null) {
            delivered.onLocation(location);
        }
    }

    private void fail(String message) {
        running = false;
        mainHandler.removeCallbacks(timeout);
        removeUpdates();
        Callback delivered = callback;
        callback = null;
        bestFix = null;
        if (delivered != null) {
            delivered.onFailure(message);
        }
    }

    private void removeUpdates() {
        if (locationManager != null) {
            try {
                locationManager.removeUpdates(listener);
            } catch (RuntimeException ignored) {
                // Updates were never registered or permission was revoked.
            }
        }
    }
}
