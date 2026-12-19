package com.huai.mocklab;

import android.app.AppOpsManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Criteria;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.Process;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;

/**
 * Thin wrapper over Android's official test-provider API.
 *
 * <p>This deliberately does not attempt to hide the mock flag: locations sent
 * through a test provider are marked as mock by the platform and should be
 * observed as such by location software under test.</p>
 */
public final class MockLocationController {
    private final LocationManager locationManager;
    private final List<String> activeProviders = new ArrayList<>();

    public MockLocationController(Context context) {
        Context appContext = context.getApplicationContext();
        this.locationManager = (LocationManager) appContext.getSystemService(Context.LOCATION_SERVICE);
        if (locationManager == null) {
            throw new IllegalStateException("此设备没有可用的 LocationManager");
        }
    }

    /** True when the user selected this app under Developer options → mock location app. */
    public static boolean isMockLocationAllowed(Context context) {
        AppOpsManager appOps = (AppOpsManager) context.getSystemService(Context.APP_OPS_SERVICE);
        if (appOps == null) {
            return false;
        }
        try {
            int mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_MOCK_LOCATION,
                    Process.myUid(), context.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (SecurityException e) {
            return false;
        }
    }

    public static boolean hasFineLocationPermission(Context context) {
        return context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Registers GPS and network test providers. Safe to call repeatedly. */
    public void start() {
        stop();
        RuntimeException lastFailure = null;
        try {
            addProvider(LocationManager.GPS_PROVIDER, Criteria.POWER_HIGH, Criteria.ACCURACY_FINE);
        } catch (RuntimeException e) {
            lastFailure = e;
        }
        try {
            addProvider(LocationManager.NETWORK_PROVIDER, Criteria.POWER_LOW, Criteria.ACCURACY_COARSE);
        } catch (RuntimeException e) {
            lastFailure = e;
        }
        if (activeProviders.isEmpty()) {
            throw new IllegalStateException(lastFailure != null && lastFailure.getMessage() != null
                    ? lastFailure.getMessage() : "无法注册系统测试位置提供者", lastFailure);
        }
    }

    @SuppressWarnings("deprecation")
    private void addProvider(String provider, int powerRequirement, int accuracy) {
        try {
            // Clear a stale provider left by an interrupted earlier session.
            locationManager.removeTestProvider(provider);
        } catch (RuntimeException ignored) {
            // No stale provider existed.
        }
        boolean added = false;
        try {
            locationManager.addTestProvider(provider, false, false, false, false,
                    true, true, true, powerRequirement, accuracy);
            added = true;
            locationManager.setTestProviderEnabled(provider, true);
            activeProviders.add(provider);
        } catch (RuntimeException e) {
            if (added) {
                try {
                    locationManager.removeTestProvider(provider);
                } catch (RuntimeException ignored) {
                    // Best-effort rollback.
                }
            }
            throw e;
        }
    }

    /**
     * Pushes one position to every active test provider.
     *
     * @throws RuntimeException if no provider accepted the location
     */
    public void push(double latitude, double longitude, double altitudeMeters,
                     double accuracyMeters, double speedMps, double bearingDegrees) {
        RuntimeException lastFailure = null;
        boolean delivered = false;
        for (String provider : activeProviders) {
            Location location = new Location(provider);
            location.setLatitude(latitude);
            location.setLongitude(longitude);
            location.setAltitude(altitudeMeters);
            location.setAccuracy((float) accuracyMeters);
            location.setSpeed((float) Math.max(0.0, speedMps));
            location.setBearing((float) bearingDegrees);
            location.setTime(System.currentTimeMillis());
            location.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
            location.setVerticalAccuracyMeters((float) Math.max(0.1, accuracyMeters * 0.6));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                location.setMock(true);
            }
            try {
                locationManager.setTestProviderLocation(provider, location);
                delivered = true;
            } catch (RuntimeException e) {
                lastFailure = e;
            }
        }
        if (!delivered) {
            throw lastFailure != null ? lastFailure : new IllegalStateException("没有可用的测试位置提供者");
        }
    }

    /** Removes this app's test providers and clears the mock state. */
    public void stop() {
        for (String provider : activeProviders) {
            try {
                locationManager.setTestProviderEnabled(provider, false);
            } catch (RuntimeException ignored) {
                // Provider may already be unavailable.
            }
            try {
                locationManager.removeTestProvider(provider);
            } catch (RuntimeException ignored) {
                // Provider may already be removed.
            }
        }
        activeProviders.clear();
    }

    public List<String> activeProviders() {
        return new ArrayList<>(activeProviders);
    }
}
