package com.huai.mocklab;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable snapshot of the foreground simulation, polled by the UI. */
public final class SessionState {
    public final boolean active;
    public final boolean paused;
    public final boolean completed;
    public final boolean routeMode;
    public final boolean loop;
    public final double latitude;
    public final double longitude;
    public final double altitudeMeters;
    public final double accuracyMeters;
    public final double speedMps;
    public final double bearingDegrees;
    public final double traveledMeters;
    public final double totalMeters;
    public final int intervalMs;
    public final int tickCount;
    public final long updatedAtRealtimeMs;
    public final String error;
    public final List<GeoPoint> route;

    public SessionState(boolean active, boolean paused, boolean completed, boolean routeMode, boolean loop,
                        double latitude, double longitude, double altitudeMeters, double accuracyMeters,
                        double speedMps, double bearingDegrees, double traveledMeters, double totalMeters,
                        int intervalMs, int tickCount, long updatedAtRealtimeMs, String error,
                        List<GeoPoint> route) {
        this.active = active;
        this.paused = paused;
        this.completed = completed;
        this.routeMode = routeMode;
        this.loop = loop;
        this.latitude = latitude;
        this.longitude = longitude;
        this.altitudeMeters = altitudeMeters;
        this.accuracyMeters = accuracyMeters;
        this.speedMps = speedMps;
        this.bearingDegrees = bearingDegrees;
        this.traveledMeters = traveledMeters;
        this.totalMeters = totalMeters;
        this.intervalMs = intervalMs;
        this.tickCount = tickCount;
        this.updatedAtRealtimeMs = updatedAtRealtimeMs;
        this.error = error;
        this.route = route == null ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(route));
    }

    public static SessionState idle() {
        return new SessionState(false, false, false, false, false,
                0, 0, 0, 0, 0, 0, 0, 0, 1000, 0, 0, null, Collections.emptyList());
    }

    public static SessionState error(String message) {
        return new SessionState(false, false, false, false, false,
                0, 0, 0, 0, 0, 0, 0, 0, 1000, 0, 0, message, Collections.emptyList());
    }
}
