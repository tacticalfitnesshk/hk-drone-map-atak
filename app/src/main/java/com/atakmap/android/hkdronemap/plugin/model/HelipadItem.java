package com.atakmap.android.hkdronemap.plugin.model;

/**
 * Hong Kong helipad / heliport entry parsed from bundled Helipads.kml.
 */
public final class HelipadItem {
    public final String uid;
    public final String name;
    public final String localCode;
    public final String type;
    public final double lat;
    public final double lon;
    public final int elevationFt; // Integer.MIN_VALUE when unknown

    public HelipadItem(
            String uid,
            String name,
            String localCode,
            String type,
            double lat,
            double lon,
            int elevationFt) {
        this.uid = uid;
        this.name = name;
        this.localCode = localCode != null ? localCode : "";
        this.type = type != null ? type : "heliport";
        this.lat = lat;
        this.lon = lon;
        this.elevationFt = elevationFt;
    }

    public boolean hasElevation() {
        return elevationFt != Integer.MIN_VALUE;
    }

    public double getElevationMeters() {
        return hasElevation() ? elevationFt * 0.3048 : 0.0;
    }
}
