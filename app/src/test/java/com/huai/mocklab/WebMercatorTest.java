package com.huai.mocklab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WebMercatorTest {
    private static final double BEIJING_LAT = 39.908722;
    private static final double BEIJING_LON = 116.397499;

    @Test
    public void originAndLimitsMapAsExpected() {
        assertEquals(0.5, WebMercator.lonToNormX(0.0), 1e-15);
        assertEquals(0.5, WebMercator.latToNormY(0.0), 1e-15);
        assertEquals(0.0, WebMercator.latToNormY(WebMercator.MAX_LATITUDE), 1e-12);
        assertEquals(1.0, WebMercator.latToNormY(-WebMercator.MAX_LATITUDE), 1e-12);
        assertEquals(0.0, WebMercator.normYToLat(0.5), 1e-12);
        assertEquals(0.0, WebMercator.normXToLon(0.5), 1e-12);
        assertEquals(-180.0, WebMercator.wrapLongitude(180.0), 0.0);
        assertEquals(-170.0, WebMercator.wrapLongitude(190.0), 1e-12);
        assertEquals(170.0, WebMercator.wrapLongitude(-190.0), 1e-12);
        assertEquals(0.0, WebMercator.lonToNormX(180.0), 1e-15);
    }

    @Test
    public void beijingRoundTripsThroughNormalizedCoordinates() {
        double x = WebMercator.lonToNormX(BEIJING_LON);
        double y = WebMercator.latToNormY(BEIJING_LAT);
        assertTrue(x > 0.8 && x < 0.85);
        assertTrue(y > 0.37 && y < 0.4);
        assertEquals(BEIJING_LON, WebMercator.normXToLon(x), 1e-12);
        assertEquals(BEIJING_LAT, WebMercator.normYToLat(y), 1e-12);
    }

    @Test
    public void worldSizeDoublesWithEachZoomLevel() {
        assertEquals(256.0 * 32768.0, WebMercator.worldSize(256.0, 15.0), 1e-6);
        assertEquals(2.0, WebMercator.worldSize(256.0, 11.0) / WebMercator.worldSize(256.0, 10.0), 1e-12);
        assertEquals(768.0 * Math.pow(2.0, 15.5), WebMercator.worldSize(768.0, 15.5), 1e-6);
    }

    @Test
    public void viewportCenterMapsBackToMapCenter() {
        GeoPoint center = WebMercator.screenToGeo(BEIJING_LAT, BEIJING_LON, 15.0, 768.0, 1080, 960, 540, 480);
        assertEquals(BEIJING_LAT, center.latitude, 1e-10);
        assertEquals(BEIJING_LON, center.longitude, 1e-10);
        double[] screen = WebMercator.geoToScreen(BEIJING_LAT, BEIJING_LON, 15.0, 768.0, 1080, 960,
                BEIJING_LAT, BEIJING_LON);
        assertEquals(540.0, screen[0], 1e-9);
        assertEquals(480.0, screen[1], 1e-9);
    }

    @Test
    public void screenOffsetsMapToEastSouthAndRoundTrip() {
        double zoom = 10.0;
        double tile = 256.0;
        int width = 1000;
        int height = 800;
        double world = WebMercator.worldSize(tile, zoom);
        GeoPoint east = WebMercator.screenToGeo(0.0, 0.0, zoom, tile, width, height, width / 2.0 + 100.0, height / 2.0);
        assertEquals(100.0 / world * 360.0, east.longitude, 1e-12);
        assertEquals(0.0, east.latitude, 1e-12);

        GeoPoint south = WebMercator.screenToGeo(0.0, 0.0, zoom, tile, width, height, width / 2.0, height / 2.0 + 100.0);
        assertTrue(south.latitude < 0.0);
        assertEquals(0.0, south.longitude, 1e-12);

        double[] screen = WebMercator.geoToScreen(0.0, 0.0, zoom, tile, width, height, south.latitude, south.longitude);
        assertEquals(width / 2.0, screen[0], 1e-6);
        assertEquals(height / 2.0 + 100.0, screen[1], 1e-6);
    }

    @Test
    public void northIsUpAndSouthIsDownOnScreen() {
        double[] north = WebMercator.geoToScreen(BEIJING_LAT, BEIJING_LON, 15.0, 768.0, 1000, 1000,
                BEIJING_LAT + 0.001, BEIJING_LON);
        double[] east = WebMercator.geoToScreen(BEIJING_LAT, BEIJING_LON, 15.0, 768.0, 1000, 1000,
                BEIJING_LAT, BEIJING_LON + 0.001);
        assertTrue(north[1] < 500.0);
        assertEquals(500.0, north[0], 1e-9);
        assertTrue(east[0] > 500.0);
        assertEquals(500.0, east[1], 1e-9);
    }

    @Test
    public void projectionClampsAtPolesAndWrapsAntimeridian() {
        GeoPoint north = WebMercator.screenToGeo(80.0, 0.0, 3.0, 256.0, 500, 500, 250, -1_000_000);
        assertEquals(WebMercator.MAX_LATITUDE, north.latitude, 1e-10);
        GeoPoint south = WebMercator.screenToGeo(-80.0, 0.0, 3.0, 256.0, 500, 500, 250, 1_000_000);
        assertEquals(-WebMercator.MAX_LATITUDE, south.latitude, 1e-10);

        double[] across = WebMercator.geoToScreen(10.0, 179.9, 10.0, 256.0, 1000, 800, 10.0, -179.9);
        assertTrue(across[0] > 500.0 && across[0] < 1000.0);
        GeoPoint picked = WebMercator.screenToGeo(10.0, 179.9, 10.0, 256.0, 1000, 800, across[0], across[1]);
        assertEquals(10.0, picked.latitude, 1e-9);
        assertEquals(-179.9, picked.longitude, 1e-9);
    }
}
