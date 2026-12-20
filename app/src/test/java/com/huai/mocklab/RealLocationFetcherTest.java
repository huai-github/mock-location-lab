package com.huai.mocklab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.location.Location;
import android.location.LocationManager;
import android.os.Looper;
import android.os.SystemClock;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLocationManager;

import java.time.Duration;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class RealLocationFetcherTest {
    private static final class Capture implements RealLocationFetcher.Callback {
        Location location;
        String error;
        int callbacks = 0;

        @Override
        public void onLocation(Location location) {
            this.location = location;
            callbacks++;
        }

        @Override
        public void onFailure(String message) {
            this.error = message;
            callbacks++;
        }
    }

    private static Location fix(String provider, double lat, double lon, float accuracy) {
        Location location = new Location(provider);
        location.setLatitude(lat);
        location.setLongitude(lon);
        location.setAccuracy(accuracy);
        location.setTime(System.currentTimeMillis());
        location.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        return location;
    }

    private static ShadowLocationManager enableProviders(Context context) {
        LocationManager manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        ShadowLocationManager shadow = Shadows.shadowOf(manager);
        shadow.setProviderEnabled(LocationManager.GPS_PROVIDER, true);
        shadow.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true);
        return shadow;
    }

    private static void idleMainLooper() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void accurateFreshGpsFixCompletesImmediately() {
        Context context = RuntimeEnvironment.getApplication();
        ShadowLocationManager shadow = enableProviders(context);
        RealLocationFetcher fetcher = new RealLocationFetcher(context);
        Capture capture = new Capture();
        fetcher.fetch(capture);
        assertTrue(fetcher.isRunning());

        Location gps = fix(LocationManager.GPS_PROVIDER, 36.687853, 117.269474, 8f);
        shadow.simulateLocation(gps);
        idleMainLooper();

        assertFalse(fetcher.isRunning());
        assertNull(capture.error);
        assertNotNull(capture.location);
        assertEquals(1, capture.callbacks);
        assertEquals(36.687853, capture.location.getLatitude(), 0.0);
        assertEquals(117.269474, capture.location.getLongitude(), 0.0);
        assertEquals(LocationManager.GPS_PROVIDER, capture.location.getProvider());
    }

    @Test
    public void coarseNetworkFixWaitsForBetterGpsFix() {
        Context context = RuntimeEnvironment.getApplication();
        ShadowLocationManager shadow = enableProviders(context);
        RealLocationFetcher fetcher = new RealLocationFetcher(context);
        Capture capture = new Capture();
        fetcher.fetch(capture);

        Location coarse = fix(LocationManager.NETWORK_PROVIDER, 36.68, 117.26, 650f);
        shadow.simulateLocation(coarse);
        idleMainLooper();
        assertTrue("A coarse fix should not finish while a better fix may still arrive", fetcher.isRunning());
        assertNull(capture.location);

        Location gps = fix(LocationManager.GPS_PROVIDER, 36.687853, 117.269474, 11f);
        shadow.simulateLocation(gps);
        idleMainLooper();
        assertFalse(fetcher.isRunning());
        assertNotNull(capture.location);
        assertEquals(LocationManager.GPS_PROVIDER, capture.location.getProvider());
        assertEquals(11f, capture.location.getAccuracy(), 0.0f);
        assertEquals(1, capture.callbacks);
    }

    @Test
    public void timeoutReturnsMostAccurateFixReceivedSoFar() {
        Context context = RuntimeEnvironment.getApplication();
        ShadowLocationManager shadow = enableProviders(context);
        RealLocationFetcher fetcher = new RealLocationFetcher(context);
        Capture capture = new Capture();
        fetcher.fetch(capture);
        shadow.simulateLocation(fix(LocationManager.GPS_PROVIDER, 36.0, 117.0, 380f));
        shadow.simulateLocation(fix(LocationManager.NETWORK_PROVIDER, 36.687, 117.269, 180f));
        assertTrue(fetcher.isRunning());

        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RealLocationFetcher.TIMEOUT_MS + 50L));

        assertFalse(fetcher.isRunning());
        assertNotNull(capture.location);
        assertNull(capture.error);
        assertEquals(1, capture.callbacks);
        assertEquals(LocationManager.NETWORK_PROVIDER, capture.location.getProvider());
        assertEquals(180f, capture.location.getAccuracy(), 0.0f);
        assertEquals(36.687, capture.location.getLatitude(), 0.0);
    }

    @Test
    public void cancelStopsListeningAndSuppressesCallback() {
        Context context = RuntimeEnvironment.getApplication();
        ShadowLocationManager shadow = enableProviders(context);
        RealLocationFetcher fetcher = new RealLocationFetcher(context);
        Capture capture = new Capture();
        fetcher.fetch(capture);
        assertTrue(fetcher.isRunning());
        fetcher.cancel();
        assertFalse(fetcher.isRunning());
        shadow.simulateLocation(fix(LocationManager.GPS_PROVIDER, 36.687853, 117.269474, 5f));
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RealLocationFetcher.TIMEOUT_MS + 50L));
        assertNull(capture.location);
        assertNull(capture.error);
        assertEquals(0, capture.callbacks);
    }

    @Test
    public void disabledProvidersFailWithoutHanging() {
        Context context = RuntimeEnvironment.getApplication();
        LocationManager manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        ShadowLocationManager shadow = Shadows.shadowOf(manager);
        shadow.setProviderEnabled(LocationManager.GPS_PROVIDER, false);
        shadow.setProviderEnabled(LocationManager.NETWORK_PROVIDER, false);
        RealLocationFetcher fetcher = new RealLocationFetcher(context);
        Capture capture = new Capture();
        fetcher.fetch(capture);
        assertFalse(fetcher.isRunning());
        assertNotNull(capture.error);
        assertNull(capture.location);
        assertEquals(1, capture.callbacks);
    }
}
