package com.atakmap.android.hkdronemap.plugin.model;

/**
 * Lightweight immutable WGS84 coordinate pair.
 */
public final class LatLon {
    public final double lat;
    public final double lon;

    public LatLon(double lat, double lon) {
        this.lat = lat;
        this.lon = lon;
    }

    /**
     * Haversine great-circle distance in meters to another coordinate.
     */
    public double distanceMetersTo(double otherLat, double otherLon) {
        final double R = 6371000.0;
        double dLat = Math.toRadians(otherLat - this.lat);
        double dLon = Math.toRadians(otherLon - this.lon);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(this.lat)) * Math.cos(Math.toRadians(otherLat))
                * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
        return R * c;
    }
}
