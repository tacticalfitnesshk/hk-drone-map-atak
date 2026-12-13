package com.atakmap.android.hkdronemap.plugin.model;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Live ADS-B aircraft track within 30 nm of Hong Kong (airplanes.live v2 / readsb JSON schema).
 */
public final class AdsbAircraft {

    public static final double HK_CENTER_LAT = 22.3193;
    public static final double HK_CENTER_LON = 114.1694;
    public static final double DEFAULT_RADIUS_NM = 30.0;
    public static final double METERS_PER_NM = 1852.0;

    private static final Set<String> ROTORCRAFT_TYPES = new HashSet<>(Arrays.asList(
            "H60", "S70", "S76", "S92", "EC75", "H175", "EC55", "EC35", "EC45",
            "AS55", "AS50", "AS32", "AW39", "A139", "AW139", "B429", "B412",
            "B407", "B06", "R22", "R44", "R66", "MD52", "BK17", "UH1"
    ));

    public final String uid;
    public final String hex;
    public final String callsign;
    public final String registration;
    public final String aircraftType;
    public final String description;
    public final String category;
    public final double lat;
    public final double lon;
    public final int altitudeFt;      // Integer.MIN_VALUE when unknown; 0 when onGround
    public final boolean onGround;
    public final double groundSpeedKt; // Double.NaN when unknown
    public final double trackDeg;      // Double.NaN when unknown (0-360 true)
    public final int verticalRateFpm;  // Integer.MIN_VALUE when unknown
    public final String squawk;
    public final double seenSec;
    public final double distanceNmFromHk;

    public AdsbAircraft(
            String hex,
            String callsign,
            String registration,
            String aircraftType,
            String description,
            String category,
            double lat,
            double lon,
            int altitudeFt,
            boolean onGround,
            double groundSpeedKt,
            double trackDeg,
            int verticalRateFpm,
            String squawk,
            double seenSec) {
        this.hex = hex != null ? hex.trim().toUpperCase(Locale.US) : "";
        this.uid = "hkdm-adsb-" + this.hex.toLowerCase(Locale.US);
        this.callsign = callsign != null ? callsign.trim() : "";
        this.registration = registration != null ? registration.trim() : "";
        this.aircraftType = aircraftType != null ? aircraftType.trim().toUpperCase(Locale.US) : "";
        this.description = description != null ? description.trim() : "";
        this.category = category != null ? category.trim().toUpperCase(Locale.US) : "";
        this.lat = lat;
        this.lon = lon;
        this.altitudeFt = altitudeFt;
        this.onGround = onGround;
        this.groundSpeedKt = groundSpeedKt;
        this.trackDeg = trackDeg;
        this.verticalRateFpm = verticalRateFpm;
        this.squawk = squawk != null ? squawk.trim() : "";
        this.seenSec = seenSec;
        this.distanceNmFromHk = new LatLon(HK_CENTER_LAT, HK_CENTER_LON)
                .distanceMetersTo(lat, lon) / METERS_PER_NM;
    }

    public String getDisplayLabel() {
        if (!callsign.isEmpty()) return callsign;
        if (!registration.isEmpty()) return registration;
        return hex.isEmpty() ? "ADS-B Aircraft" : hex;
    }

    public boolean isHelicopter() {
        if ("A7".equals(category)) return true;
        return !aircraftType.isEmpty() && ROTORCRAFT_TYPES.contains(aircraftType);
    }

    /**
     * Low-altitude airborne traffic (<= 3,000 ft MSL) represents the highest conflict risk for SUA.
     */
    public boolean isLowAltitude() {
        return !onGround && altitudeFt != Integer.MIN_VALUE && altitudeFt <= 3000;
    }

    public double getAltitudeMeters() {
        if (onGround || altitudeFt == Integer.MIN_VALUE) return 0.0;
        return altitudeFt * 0.3048;
    }

    public String getAltitudeText() {
        if (onGround) return "ON GROUND";
        if (altitudeFt == Integer.MIN_VALUE) return "Unknown";
        return String.format(Locale.US, "%,d ft (%,.0f m)", altitudeFt, altitudeFt * 0.3048);
    }

    public String getVerticalRateText() {
        if (verticalRateFpm == Integer.MIN_VALUE) return "N/A";
        if (Math.abs(verticalRateFpm) < 64) return "Level";
        return (verticalRateFpm > 0 ? "+" : "") + verticalRateFpm + " fpm";
    }
}
