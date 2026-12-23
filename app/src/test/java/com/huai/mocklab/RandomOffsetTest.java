package com.huai.mocklab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

public class RandomOffsetTest {
    private static final double EARTH_RADIUS_METERS = 6_371_008.8;
    private static final GeoPoint BEIJING = new GeoPoint(39.908722, 116.397499);

    private static double haversine(GeoPoint a, GeoPoint b) {
        double phi1 = Math.toRadians(a.latitude);
        double phi2 = Math.toRadians(b.latitude);
        double dPhi = phi2 - phi1;
        double dLambda = Math.toRadians(b.longitude - a.longitude);
        double h = Math.sin(dPhi / 2) * Math.sin(dPhi / 2)
                + Math.cos(phi1) * Math.cos(phi2) * Math.sin(dLambda / 2) * Math.sin(dLambda / 2);
        return 2 * EARTH_RADIUS_METERS * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h));
    }

    @Test
    public void generatedOffsetsAlwaysStayWithinFiftyMetres() {
        Random random = new Random(20261223L);
        for (int i = 0; i < 5000; i++) {
            RandomOffset offset = RandomOffset.generate(random);
            assertTrue(Double.isFinite(offset.eastMeters));
            assertTrue(Double.isFinite(offset.northMeters));
            assertTrue(offset.distanceMeters >= 0.0);
            assertTrue("offset must not exceed 50 m, was " + offset.distanceMeters,
                    offset.distanceMeters <= RandomOffset.MAX_RADIUS_METERS);
            assertEquals(offset.distanceMeters, Math.hypot(offset.eastMeters, offset.northMeters), 1e-10);
            GeoPoint actual = offset.applyTo(BEIJING);
            double measured = haversine(BEIJING, actual);
            assertTrue("geodesic displacement must also stay within 50 m", measured <= 50.000001);
            assertEquals(offset.distanceMeters, measured, 1e-5);
        }
    }

    @Test
    public void generatedOffsetsVaryInDistanceAndDirection() {
        Random random = new Random(42L);
        Set<String> directions = new HashSet<>();
        double farthest = 0.0;
        double nearest = Double.MAX_VALUE;
        for (int i = 0; i < 300; i++) {
            RandomOffset offset = RandomOffset.generate(random);
            directions.add(offset.directionLabel());
            farthest = Math.max(farthest, offset.distanceMeters);
            nearest = Math.min(nearest, offset.distanceMeters);
        }
        assertTrue("offsets should cover all eight compass sectors: " + directions, directions.size() == 8);
        assertTrue("random samples should reach far into the circle, max=" + farthest, farthest > 45.0);
        assertTrue("random samples should also include small offsets, min=" + nearest, nearest < 10.0);
    }

    @Test
    public void cardinalVectorsMapToCorrectSignsAndDirectionLabels() {
        RandomOffset north = RandomOffset.fromPolar(50.0, 0.0);
        assertEquals(50.0, north.northMeters, 1e-10);
        assertEquals(0.0, north.eastMeters, 1e-10);
        assertEquals("北", north.directionLabel());
        GeoPoint northPoint = north.applyTo(BEIJING);
        assertTrue(northPoint.latitude > BEIJING.latitude);
        assertEquals(BEIJING.longitude, northPoint.longitude, 1e-12);
        assertEquals(50.0, haversine(BEIJING, northPoint), 1e-5);

        RandomOffset east = RandomOffset.fromPolar(50.0, 90.0);
        assertEquals(50.0, east.eastMeters, 1e-10);
        assertTrue(Math.abs(east.northMeters) < 1e-10);
        assertEquals("东", east.directionLabel());
        GeoPoint eastPoint = east.applyTo(BEIJING);
        assertTrue(eastPoint.longitude > BEIJING.longitude);
        assertEquals(50.0, haversine(BEIJING, eastPoint), 1e-5);

        RandomOffset south = RandomOffset.fromPolar(50.0, 180.0);
        assertEquals(-50.0, south.northMeters, 1e-10);
        assertEquals("南", south.directionLabel());
        assertTrue(south.applyTo(BEIJING).latitude < BEIJING.latitude);

        RandomOffset west = RandomOffset.fromPolar(50.0, 270.0);
        assertEquals(-50.0, west.eastMeters, 1e-10);
        assertEquals("西", west.directionLabel());
        assertTrue(west.applyTo(BEIJING).longitude < BEIJING.longitude);
    }

    @Test
    public void directionLabelsCoverEightSectorsAndBearingIsNormalized() {
        assertEquals("北", RandomOffset.directionLabel(350.0));
        assertEquals("东北", RandomOffset.directionLabel(45.0));
        assertEquals("东", RandomOffset.directionLabel(90.0));
        assertEquals("东南", RandomOffset.directionLabel(135.0));
        assertEquals("南", RandomOffset.directionLabel(180.0));
        assertEquals("西南", RandomOffset.directionLabel(225.0));
        assertEquals("西", RandomOffset.directionLabel(270.0));
        assertEquals("西北", RandomOffset.directionLabel(315.0));
        assertEquals(270.0, RandomOffset.fromPolar(10.0, -90.0).bearingDegrees, 0.0);
        assertEquals("西南", RandomOffset.fromPolar(30.0, 225.0).directionLabel());
    }

    @Test
    public void zeroOffsetAndAntimeridianAreHandled() {
        RandomOffset zero = RandomOffset.fromPolar(0.0, 123.0);
        GeoPoint unchanged = zero.applyTo(BEIJING);
        assertEquals(BEIJING.latitude, unchanged.latitude, 1e-12);
        assertEquals(BEIJING.longitude, unchanged.longitude, 1e-12);

        GeoPoint nearDateline = new GeoPoint(0.0, 179.9999);
        RandomOffset east = RandomOffset.fromPolar(50.0, 90.0);
        GeoPoint crossed = east.applyTo(nearDateline);
        assertTrue(crossed.longitude < 0.0);
        assertEquals(50.0, haversine(nearDateline, crossed), 1e-5);
    }

    @Test
    public void formattedOffsetShowsDistanceDirectionAndSignedComponents() {
        String northeast = RandomOffset.fromPolar(30.0, 45.0).formatted();
        assertTrue(northeast.contains("偏移 30.00 m"));
        assertTrue(northeast.contains("东北方向"));
        assertTrue(northeast.contains("东向 +21.21 m"));
        assertTrue(northeast.contains("北向 +21.21 m"));
        assertFalse(northeast.contains("-"));

        String southwest = RandomOffset.fromPolar(30.0, 225.0).formatted();
        assertTrue(southwest.contains("西南方向"));
        assertTrue(southwest.contains("东向 -21.21 m"));
        assertTrue(southwest.contains("北向 -21.21 m"));
        String south = RandomOffset.fromPolar(10.0, 180.0).formatted();
        assertTrue(south.contains("偏移 10.00 m"));
        assertTrue(south.contains("南方向"));
        assertTrue("near-zero component should display as +0.00 rather than -0.00",
                south.contains("东向 +0.00 m"));
        assertTrue(south.contains("北向 -10.00 m"));
    }

    @Test
    public void invalidArgumentsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> RandomOffset.generate(null));
        assertThrows(IllegalArgumentException.class, () -> RandomOffset.fromPolar(-0.1, 0.0));
        assertThrows(IllegalArgumentException.class, () -> RandomOffset.fromPolar(50.001, 0.0));
        assertThrows(IllegalArgumentException.class, () -> RandomOffset.fromPolar(Double.NaN, 0.0));
        assertThrows(IllegalArgumentException.class, () -> RandomOffset.fromPolar(1.0, Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> RandomOffset.fromPolar(1.0, 0.0).applyTo(null));
    }
}
