package com.huai.mocklab;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class RouteSimulatorTest {
    private static final double EPS = 1e-6;

    @Test
    public void geoPointRejectsInvalidCoordinates() {
        assertThrows(IllegalArgumentException.class, () -> new GeoPoint(91.0, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new GeoPoint(-91.0, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new GeoPoint(0.0, 181.0));
        assertThrows(IllegalArgumentException.class, () -> new GeoPoint(Double.NaN, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new GeoPoint(0.0, Double.POSITIVE_INFINITY));
    }

    @Test
    public void haversineAndBearingMatchKnownGeometry() {
        double oneDegree = GeoUtils.haversineMeters(0.0, 0.0, 1.0, 0.0);
        assertEquals(111_194.93, oneDegree, 0.2);
        assertEquals(90.0, GeoUtils.initialBearingDegrees(0.0, 0.0, 0.0, 0.001), 1e-3);
        assertEquals(0.0, GeoUtils.initialBearingDegrees(0.0, 0.0, 0.001, 0.0), 1e-3);
        double reverse = GeoUtils.initialBearingDegrees(0.0, 0.0, 0.0, 0.001);
        double back = GeoUtils.initialBearingDegrees(0.0, 0.001, 0.0, 0.0);
        assertEquals(90.0, reverse, 1e-3);
        assertEquals(270.0, back, 1e-3);
    }

    @Test
    public void advancesEastAtConfiguredSpeed() {
        RouteSimulator simulator = new RouteSimulator(
                Arrays.asList(new GeoPoint(0.0, 0.0), new GeoPoint(0.0, 0.001)), 10.0, false);
        double total = simulator.totalMeters();
        assertEquals(111.19493, total, 0.01);
        RouteSimulator.Position position = simulator.advance(1.0);
        assertEquals(0.0, position.latitude, 1e-10);
        assertEquals(10.0 / total * 0.001, position.longitude, 1e-10);
        assertEquals(10.0, position.speedMps, 1e-9);
        assertEquals(10.0, position.traveledMeters, 1e-9);
        assertEquals(90.0, position.bearingDegrees, 1e-2);
        assertFalse(position.completed);
        assertFalse(simulator.isCompleted());
    }

    @Test
    public void advancesNorthAndInterpolatesMidpoint() {
        RouteSimulator simulator = new RouteSimulator(
                Arrays.asList(new GeoPoint(0.0, 0.0), new GeoPoint(0.002, 0.0)), 1.0, false);
        double half = simulator.totalMeters() / 2.0;
        RouteSimulator.Position position = simulator.advance(half);
        assertEquals(0.001, position.latitude, 1e-9);
        assertEquals(0.0, position.longitude, 1e-12);
        assertEquals(0.0, position.bearingDegrees, 1e-2);
        assertEquals(1.0, position.speedMps, 1e-9);
    }

    @Test
    public void nonLoopingRouteStopsAtLastWaypoint() {
        RouteSimulator simulator = new RouteSimulator(
                Arrays.asList(new GeoPoint(0.0, 0.0), new GeoPoint(0.0, 0.001)), 20.0, false);
        simulator.advance(10.0);
        RouteSimulator.Position position = simulator.position();
        assertTrue(position.completed);
        assertTrue(simulator.isCompleted());
        assertEquals(0.001, position.longitude, 1e-12);
        assertEquals(0.0, position.latitude, 1e-12);
        assertEquals(0.0, position.speedMps, 0.0);
        assertEquals(simulator.totalMeters(), position.traveledMeters, 1e-9);
        RouteSimulator.Position again = simulator.advance(50.0);
        assertEquals(0.001, again.longitude, 1e-12);
        assertEquals(0.0, again.speedMps, 0.0);
        assertEquals(simulator.totalMeters(), simulator.traveledMeters(), 1e-9);
    }

    @Test
    public void loopingRouteIncludesClosingLegAndWraps() {
        List<GeoPoint> square = Arrays.asList(
                new GeoPoint(0.0, 0.0),
                new GeoPoint(0.0, 0.001),
                new GeoPoint(0.001, 0.001),
                new GeoPoint(0.001, 0.0));
        RouteSimulator looped = new RouteSimulator(square, 10.0, true);
        double closedPerimeter =
                GeoUtils.haversineMeters(0.0, 0.0, 0.0, 0.001)
                        + GeoUtils.haversineMeters(0.0, 0.001, 0.001, 0.001)
                        + GeoUtils.haversineMeters(0.001, 0.001, 0.001, 0.0)
                        + GeoUtils.haversineMeters(0.001, 0.0, 0.0, 0.0);
        RouteSimulator open = new RouteSimulator(square, 10.0, false);
        assertEquals(closedPerimeter, looped.totalMeters(), 1e-6);
        assertTrue(looped.totalMeters() > open.totalMeters());
        assertEquals(open.totalMeters(),
                GeoUtils.haversineMeters(0.0, 0.0, 0.0, 0.001)
                        + GeoUtils.haversineMeters(0.0, 0.001, 0.001, 0.001)
                        + GeoUtils.haversineMeters(0.001, 0.001, 0.001, 0.0), 1e-6);

        double lapSeconds = looped.totalMeters() / 10.0;
        RouteSimulator.Position wrapped = looped.advance(lapSeconds + 1.0);
        assertFalse(wrapped.completed);
        assertFalse(looped.isCompleted());
        assertEquals(10.0, wrapped.speedMps, 1e-9);
        assertEquals(10.0, wrapped.traveledMeters, 1e-6);
        assertEquals(0.0, wrapped.latitude, 1e-10);
        assertEquals(10.0 / GeoUtils.haversineMeters(0.0, 0.0, 0.0, 0.001) * 0.001,
                wrapped.longitude, 1e-9);
        assertEquals(90.0, wrapped.bearingDegrees, 1e-2);

        RouteSimulator afterWrap = new RouteSimulator(square, 10.0, true);
        RouteSimulator.Position justAfterStart = afterWrap.advance(lapSeconds + 1e-6);
        assertFalse(justAfterStart.completed);
        assertTrue(justAfterStart.traveledMeters > 0.0 && justAfterStart.traveledMeters < 1e-4);
        assertEquals(0.0, justAfterStart.latitude, 1e-9);
        assertTrue(justAfterStart.longitude >= 0.0 && justAfterStart.longitude < 1e-9);
    }

    @Test
    public void closingSegmentIsInterpolatedWhenLooping() {
        List<GeoPoint> triangle = Arrays.asList(
                new GeoPoint(0.0, 0.0),
                new GeoPoint(0.0, 0.001),
                new GeoPoint(0.001, 0.001));
        RouteSimulator simulator = new RouteSimulator(triangle, 1.0, true);
        double closing = GeoUtils.haversineMeters(0.001, 0.001, 0.0, 0.0);
        double beforeClosing = simulator.totalMeters() - closing;
        simulator.advance(beforeClosing + closing / 2.0);
        RouteSimulator.Position midway = simulator.position();
        assertEquals(0.0005, midway.latitude, 1e-6);
        assertEquals(0.0005, midway.longitude, 1e-6);
        // Travelling south-west from the last waypoint back toward the first.
        assertTrue(midway.bearingDegrees > 180.0 && midway.bearingDegrees < 270.0);
        assertFalse(midway.completed);
    }

    @Test
    public void zeroTimeDeltaKeepsPositionAndSpeed() {
        RouteSimulator simulator = new RouteSimulator(
                Arrays.asList(new GeoPoint(10.0, 20.0), new GeoPoint(10.0, 20.001)), 3.0, false);
        RouteSimulator.Position before = simulator.position();
        RouteSimulator.Position after = simulator.advance(0.0);
        assertEquals(0.0, after.traveledMeters, 1e-12);
        assertEquals(before.latitude, after.latitude, 0.0);
        assertEquals(before.longitude, after.longitude, 0.0);
        assertEquals(3.0, after.speedMps, 0.0);
    }

    @Test
    public void duplicateConsecutiveWaypointsAreSkipped() {
        GeoPoint a = new GeoPoint(0.0, 0.0);
        GeoPoint b = new GeoPoint(0.0, 0.001);
        RouteSimulator clean = new RouteSimulator(Arrays.asList(a, b), 5.0, false);
        RouteSimulator duplicates = new RouteSimulator(Arrays.asList(a, a, a, b), 5.0, false);
        assertEquals(clean.totalMeters(), duplicates.totalMeters(), 1e-9);
        RouteSimulator.Position moved = duplicates.advance(1.0);
        assertEquals(5.0, moved.traveledMeters, 1e-9);
        assertFalse(moved.completed);
    }

    @Test
    public void degenerateRouteCompletesWithoutMoving() {
        GeoPoint a = new GeoPoint(39.9, 116.4);
        RouteSimulator simulator = new RouteSimulator(Arrays.asList(a, a), 5.0, false);
        assertEquals(0.0, simulator.totalMeters(), 0.0);
        assertTrue(simulator.isCompleted());
        RouteSimulator.Position position = simulator.advance(5.0);
        assertTrue(position.completed);
        assertEquals(39.9, position.latitude, 0.0);
        assertEquals(116.4, position.longitude, 0.0);
        assertEquals(0.0, position.speedMps, 0.0);
        RouteSimulator single = new RouteSimulator(Collections.singletonList(a), 5.0, true);
        assertTrue(single.isCompleted());
        assertEquals(0.0, single.totalMeters(), 0.0);
    }

    @Test
    public void zeroSpeedStaysAtStartWithoutCompleting() {
        RouteSimulator simulator = new RouteSimulator(
                Arrays.asList(new GeoPoint(1.0, 2.0), new GeoPoint(1.001, 2.0)), 0.0, false);
        RouteSimulator.Position position = simulator.advance(10.0);
        assertFalse(position.completed);
        assertEquals(0.0, position.traveledMeters, 0.0);
        assertEquals(1.0, position.latitude, 0.0);
        assertEquals(0.0, position.speedMps, 0.0);
        assertEquals(0.0, position.bearingDegrees, 1e-3);
    }

    @Test
    public void invalidArgumentsAreRejected() {
        GeoPoint a = new GeoPoint(0.0, 0.0);
        GeoPoint b = new GeoPoint(0.0, 0.001);
        assertThrows(IllegalArgumentException.class, () -> new RouteSimulator(Collections.emptyList(), 1.0, false));
        assertThrows(IllegalArgumentException.class, () -> new RouteSimulator(null, 1.0, false));
        assertThrows(IllegalArgumentException.class, () -> new RouteSimulator(Arrays.asList(a, b), -1.0, false));
        assertThrows(IllegalArgumentException.class, () -> new RouteSimulator(Arrays.asList(a, b), Double.NaN, false));
        RouteSimulator simulator = new RouteSimulator(Arrays.asList(a, b), 1.0, false);
        assertThrows(IllegalArgumentException.class, () -> simulator.advance(-0.1));
        assertThrows(IllegalArgumentException.class, () -> simulator.advance(Double.POSITIVE_INFINITY));
    }

    @Test
    public void simulatorDefensivelyCopiesInputList() {
        List<GeoPoint> mutable = new ArrayList<>();
        mutable.add(new GeoPoint(0.0, 0.0));
        mutable.add(new GeoPoint(0.0, 0.001));
        RouteSimulator simulator = new RouteSimulator(mutable, 10.0, false);
        double total = simulator.totalMeters();
        mutable.clear();
        assertEquals(2, simulator.getWaypoints().size());
        assertEquals(total, simulator.totalMeters(), 0.0);
        assertEquals(10.0, simulator.advance(1.0).traveledMeters, EPS);
    }
}
