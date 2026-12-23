package com.huai.mocklab;

/** Immutable snapshot of the foreground point-mode simulation, polled by the UI. */
public final class SessionState {
    public final boolean active;
    public final boolean paused;
    public final double latitude;
    public final double longitude;
    public final double altitudeMeters;
    public final double accuracyMeters;
    public final int intervalMs;
    public final int tickCount;
    public final long updatedAtRealtimeMs;
    public final double offsetMeters;
    public final double offsetEastMeters;
    public final double offsetNorthMeters;
    public final double offsetBearingDegrees;
    public final String error;

    public SessionState(boolean active, boolean paused,
                        double latitude, double longitude, double altitudeMeters, double accuracyMeters,
                        int intervalMs, int tickCount, long updatedAtRealtimeMs,
                        double offsetMeters, double offsetEastMeters, double offsetNorthMeters,
                        double offsetBearingDegrees, String error) {
        this.active = active;
        this.paused = paused;
        this.latitude = latitude;
        this.longitude = longitude;
        this.altitudeMeters = altitudeMeters;
        this.accuracyMeters = accuracyMeters;
        this.intervalMs = intervalMs;
        this.tickCount = tickCount;
        this.updatedAtRealtimeMs = updatedAtRealtimeMs;
        this.offsetMeters = offsetMeters;
        this.offsetEastMeters = offsetEastMeters;
        this.offsetNorthMeters = offsetNorthMeters;
        this.offsetBearingDegrees = offsetBearingDegrees;
        this.error = error;
    }

    public static SessionState idle() {
        return new SessionState(false, false, 0, 0, 0, 0, 100, 0, 0, 0, 0, 0, 0, null);
    }

    public static SessionState error(String message) {
        return new SessionState(false, false, 0, 0, 0, 0, 100, 0, 0, 0, 0, 0, 0, message);
    }
}
