package com.atakmap.android.hkdronemap.plugin.model;

import java.util.Collections;
import java.util.List;

/**
 * Represents either a daily CAD Restricted Flying Zone (RFZ) polygon
 * or the static 2.5 km Prohibition Flight Area circle (22.3133 N, 114.0433 E).
 */
public final class RfzZone {

    public enum ZoneKind {
        CAD_RFZ,
        PROHIBITION_CIRCLE
    }

    public static final String PROHIBITION_UID = "hkdm-prohibition-area-2500m";
    public static final double PROHIBITION_CENTER_LAT = 22.3133;
    public static final double PROHIBITION_CENTER_LON = 114.0433;
    public static final double PROHIBITION_RADIUS_METERS = 2500.0;

    public final String uid;
    public final String name;
    public final String effectiveDateTime;
    public final String description;
    public final String authority;
    public final ZoneKind kind;
    public final List<LatLon> vertices;
    public final LatLon center;
    public final double radiusMeters;
    public final double minLat;
    public final double maxLat;
    public final double minLon;
    public final double maxLon;

    private RfzZone(
            String uid,
            String name,
            String effectiveDateTime,
            String description,
            String authority,
            ZoneKind kind,
            List<LatLon> vertices,
            LatLon center,
            double radiusMeters,
            double minLat,
            double maxLat,
            double minLon,
            double maxLon) {
        this.uid = uid;
        this.name = name;
        this.effectiveDateTime = effectiveDateTime;
        this.description = description;
        this.authority = authority;
        this.kind = kind;
        this.vertices = vertices == null ? Collections.emptyList() : Collections.unmodifiableList(vertices);
        this.center = center;
        this.radiusMeters = radiusMeters;
        this.minLat = minLat;
        this.maxLat = maxLat;
        this.minLon = minLon;
        this.maxLon = maxLon;
    }

    public static RfzZone createPolygonZone(
            String uid,
            String name,
            String effectiveDateTime,
            String description,
            String authority,
            List<LatLon> vertices) {
        double minLat = 90.0, maxLat = -90.0, minLon = 180.0, maxLon = -180.0;
        double sumLat = 0.0, sumLon = 0.0;
        for (LatLon pt : vertices) {
            if (pt.lat < minLat) minLat = pt.lat;
            if (pt.lat > maxLat) maxLat = pt.lat;
            if (pt.lon < minLon) minLon = pt.lon;
            if (pt.lon > maxLon) maxLon = pt.lon;
            sumLat += pt.lat;
            sumLon += pt.lon;
        }
        int n = Math.max(1, vertices.size());
        LatLon center = new LatLon(sumLat / n, sumLon / n);
        return new RfzZone(
                uid,
                name,
                effectiveDateTime != null ? effectiveDateTime : "",
                description != null ? description : "",
                authority != null ? authority : "Civil Aviation Department (CAD)",
                ZoneKind.CAD_RFZ,
                vertices,
                center,
                0.0,
                minLat,
                maxLat,
                minLon,
                maxLon);
    }

    public static RfzZone createProhibitionFlightArea() {
        double dLat = PROHIBITION_RADIUS_METERS / 111320.0;
        double dLon = PROHIBITION_RADIUS_METERS
                / (111320.0 * Math.cos(Math.toRadians(PROHIBITION_CENTER_LAT)));
        return new RfzZone(
                PROHIBITION_UID,
                "Prohibition Flight Area (2.5 km)",
                "Permanent — Cap. 448E Air Navigation (Flight Prohibition) Order",
                "Circular flight prohibition zone centered at 22.3133° N, 114.0433° E with radius 2.5 km (2,500 m).",
                "Air Navigation (Flight Prohibition) Order (Cap. 448E)",
                ZoneKind.PROHIBITION_CIRCLE,
                Collections.emptyList(),
                new LatLon(PROHIBITION_CENTER_LAT, PROHIBITION_CENTER_LON),
                PROHIBITION_RADIUS_METERS,
                PROHIBITION_CENTER_LAT - dLat,
                PROHIBITION_CENTER_LAT + dLat,
                PROHIBITION_CENTER_LON - dLon,
                PROHIBITION_CENTER_LON + dLon);
    }

    public boolean isProhibitionCircle() {
        return kind == ZoneKind.PROHIBITION_CIRCLE;
    }
}
