package com.huai.mocklab;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Deterministic route playback engine. It has no Android dependencies so the
 * movement maths can be unit-tested on any JVM.
 *
 * <p>Segments are straight lines between consecutive waypoints, measured with
 * great-circle distances. When looping is enabled, an implicit closing leg
 * from the last waypoint back to the first one is included.</p>
 */
public final class RouteSimulator {
    private static final double MIN_SEGMENT_METERS = 1e-6;

    /** Immutable playback sample reported to the mock location provider. */
    public static final class Position {
        public final double latitude;
        public final double longitude;
        public final double bearingDegrees;
        public final double speedMps;
        public final double traveledMeters;
        public final double totalMeters;
        public final boolean completed;

        Position(double latitude, double longitude, double bearingDegrees, double speedMps,
                 double traveledMeters, double totalMeters, boolean completed) {
            this.latitude = latitude;
            this.longitude = longitude;
            this.bearingDegrees = bearingDegrees;
            this.speedMps = speedMps;
            this.traveledMeters = traveledMeters;
            this.totalMeters = totalMeters;
            this.completed = completed;
        }
    }

    private static final class Segment {
        final double lat1;
        final double lon1;
        final double lat2;
        final double lon2;
        final double length;
        final double endDistance;
        final double bearing;

        Segment(GeoPoint a, GeoPoint b, double endDistance) {
            this.lat1 = a.latitude;
            this.lon1 = a.longitude;
            this.lat2 = b.latitude;
            this.lon2 = b.longitude;
            this.length = GeoUtils.haversineMeters(lat1, lon1, lat2, lon2);
            this.endDistance = endDistance + length;
            this.bearing = GeoUtils.initialBearingDegrees(lat1, lon1, lat2, lon2);
        }
    }

    private final List<GeoPoint> waypoints;
    private final List<Segment> segments;
    private final double speedMps;
    private final boolean loop;
    private final double totalMeters;

    private double distanceMeters;
    private boolean completed;
    private Position position;

    public RouteSimulator(List<GeoPoint> waypoints, double speedMps, boolean loop) {
        if (waypoints == null || waypoints.isEmpty()) {
            throw new IllegalArgumentException("路线至少需要一个途经点");
        }
        if (!Double.isFinite(speedMps) || speedMps < 0.0) {
            throw new IllegalArgumentException("移动速度必须是非负有限数值");
        }
        this.waypoints = Collections.unmodifiableList(new ArrayList<>(waypoints));
        this.speedMps = speedMps;
        this.loop = loop;

        List<Segment> built = new ArrayList<>();
        double cumulative = 0.0;
        int lastIndex = waypoints.size() - 1;
        int segmentAttempts = loop && waypoints.size() > 1 ? waypoints.size() : lastIndex;
        for (int i = 0; i < segmentAttempts; i++) {
            GeoPoint from = waypoints.get(i);
            GeoPoint to = waypoints.get((i + 1) % waypoints.size());
            double length = GeoUtils.haversineMeters(from.latitude, from.longitude, to.latitude, to.longitude);
            if (length <= MIN_SEGMENT_METERS) {
                continue;
            }
            Segment segment = new Segment(from, to, cumulative);
            built.add(segment);
            cumulative = segment.endDistance;
        }
        this.segments = Collections.unmodifiableList(built);
        this.totalMeters = cumulative;
        this.distanceMeters = 0.0;
        this.completed = totalMeters <= MIN_SEGMENT_METERS;
        GeoPoint start = waypoints.get(0);
        this.position = new Position(start.latitude, start.longitude, 0.0, 0.0,
                0.0, totalMeters, completed);
        if (!completed) {
            this.position = locate(0.0, false);
        }
    }

    /** Advances playback by deltaSeconds of simulated wall-clock time. */
    public Position advance(double deltaSeconds) {
        if (!Double.isFinite(deltaSeconds) || deltaSeconds < 0.0) {
            throw new IllegalArgumentException("时间增量必须是非负有限数值");
        }
        if (completed || segments.isEmpty() || deltaSeconds == 0.0) {
            return position;
        }
        double next = distanceMeters + speedMps * deltaSeconds;
        if (next >= totalMeters) {
            if (loop) {
                next = next % totalMeters;
                distanceMeters = next;
                position = locate(next, false);
            } else {
                distanceMeters = totalMeters;
                completed = true;
                position = locate(totalMeters, true);
            }
            return position;
        }
        distanceMeters = next;
        position = locate(next, false);
        return position;
    }

    private Position locate(double distance, boolean atEnd) {
        Segment chosen = segments.get(segments.size() - 1);
        if (!atEnd) {
            for (Segment segment : segments) {
                if (distance < segment.endDistance) {
                    chosen = segment;
                    break;
                }
            }
        }
        double segmentStart = chosen.endDistance - chosen.length;
        double fraction = chosen.length <= 0.0 ? 0.0 : (distance - segmentStart) / chosen.length;
        fraction = Math.max(0.0, Math.min(1.0, fraction));
        double latitude = chosen.lat1 + (chosen.lat2 - chosen.lat1) * fraction;
        double longitude = chosen.lon1 + (chosen.lon2 - chosen.lon1) * fraction;
        double reportedSpeed = atEnd ? 0.0 : speedMps;
        return new Position(latitude, longitude, chosen.bearing, reportedSpeed,
                distance, totalMeters, atEnd);
    }

    public List<GeoPoint> getWaypoints() {
        return waypoints;
    }

    public double totalMeters() {
        return totalMeters;
    }

    public double traveledMeters() {
        return distanceMeters;
    }

    public boolean isLoop() {
        return loop;
    }

    public boolean isCompleted() {
        return completed;
    }

    public Position position() {
        return position;
    }
}
