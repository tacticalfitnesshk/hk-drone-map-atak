package com.atakmap.android.hkdronemap.plugin.model;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Live ADS-B aircraft track within 30 nm of Hong Kong (airplanes.live v2 / readsb JSON schema).
 * Includes dedicated identification for the Hong Kong Government Flying Service (GFS) fleet.
 */
public final class AdsbAircraft {

    public static final double HK_CENTER_LAT = 22.3193;
    public static final double HK_CENTER_LON = 114.1694;
    public static final double DEFAULT_RADIUS_NM = 30.0;
    public static final double METERS_PER_NM = 1852.0;

    public enum GfsAirframeType {
        NONE,
        HELICOPTER, // Airbus H175 (EC75): B-LVD .. B-LVJ
        JET,        // Bombardier Challenger 605 (CL60): B-LVA, B-LVB
        PROP        // Diamond DA42 NG Twin Star (DA42): B-LVC
    }

    public static final class GfsFleetEntry {
        public final String registration;
        public final String model;
        public final String role;
        public final GfsAirframeType airframeType;

        GfsFleetEntry(String registration, String model, String role, GfsAirframeType airframeType) {
            this.registration = registration;
            this.model = model;
            this.role = role;
            this.airframeType = airframeType;
        }
    }

    private static final Map<String, GfsFleetEntry> GFS_BY_HEX;
    private static final Map<String, GfsFleetEntry> GFS_BY_REG;

    static {
        Map<String, GfsFleetEntry> byHex = new HashMap<>();
        Map<String, GfsFleetEntry> byReg = new HashMap<>();

        addGfs(byHex, byReg, "780A74", "B-LVA", "Bombardier Challenger 605 (CL60)",
                "Long-Range SAR & Maritime Surveillance", GfsAirframeType.JET);
        addGfs(byHex, byReg, "780A75", "B-LVB", "Bombardier Challenger 605 (CL60)",
                "Long-Range SAR & Maritime Surveillance", GfsAirframeType.JET);
        addGfs(byHex, byReg, "780A68", "B-LVC", "Diamond DA42 NG Twin Star (DA42)",
                "Patrol & Flight Training", GfsAirframeType.PROP);

        String[][] h175Fleet = {
                {"789208", "B-LVD"},
                {"789209", "B-LVE"},
                {"78920A", "B-LVF"},
                {"78920B", "B-LVG"},
                {"78920C", "B-LVH"},
                {"78920D", "B-LVI"},
                {"78920E", "B-LVJ"},
        };
        for (String[] row : h175Fleet) {
            addGfs(byHex, byReg, row[0], row[1], "Airbus H175 (EC75)",
                    "SAR / Air Ambulance / Firefighting Helicopter", GfsAirframeType.HELICOPTER);
        }

        GFS_BY_HEX = Collections.unmodifiableMap(byHex);
        GFS_BY_REG = Collections.unmodifiableMap(byReg);
    }

    private static void addGfs(
            Map<String, GfsFleetEntry> byHex,
            Map<String, GfsFleetEntry> byReg,
            String hex,
            String reg,
            String model,
            String role,
            GfsAirframeType type) {
        GfsFleetEntry entry = new GfsFleetEntry(reg, model, role, type);
        byHex.put(hex, entry);
        byReg.put(reg.replace("-", ""), entry);
    }

    private static final Pattern GFS_BLV_PATTERN = Pattern.compile("^B-?LV[A-Z]$");
    private static final Pattern GFS_CALLSIGN_PATTERN = Pattern.compile("^(HKG|GFS)[0-9A-Z]*$");

    private static final Set<String> ROTORCRAFT_TYPES = new HashSet<>(Arrays.asList(
            "H60", "S70", "S76", "S76C", "S76D", "S92", "S61", "S64", "S300",
            "EC75", "H175", "EC55", "H155", "EC35", "H135", "EC45", "H145",
            "EC20", "EC30", "EC25", "H160", "H225", "EC65",
            "AS55", "AS50", "AS32", "AS65", "AS3B",
            "AW39", "A139", "AW139", "A109", "A119", "A169", "A189",
            "B429", "B412", "B407", "B06", "B206", "B212", "B222", "B430", "B505",
            "R22", "R44", "R66", "MD52", "H500", "BK17", "UH1",
            "Z9", "Z11", "Z15", "MI8", "MI17", "K32"
    ));

    public final String uid;
    public final String hex;
    public final String callsign;
    public final String registration;
    public final String aircraftType;
    public final String description;
    public final String operator;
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
    private final GfsFleetEntry gfsFleetEntry;
    private final GfsAirframeType gfsAirframeType;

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
        this(hex, callsign, registration, aircraftType, description, "", category,
                lat, lon, altitudeFt, onGround, groundSpeedKt, trackDeg, verticalRateFpm, squawk, seenSec);
    }

    public AdsbAircraft(
            String hex,
            String callsign,
            String registration,
            String aircraftType,
            String description,
            String operator,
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
        this.callsign = callsign != null ? callsign.trim().toUpperCase(Locale.US) : "";
        String rawReg = registration != null ? registration.trim().toUpperCase(Locale.US) : "";
        this.aircraftType = aircraftType != null ? aircraftType.trim().toUpperCase(Locale.US) : "";
        this.description = description != null ? description.trim() : "";
        this.operator = operator != null ? operator.trim() : "";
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

        GfsFleetEntry matched = GFS_BY_HEX.get(this.hex);
        if (matched == null && !rawReg.isEmpty()) {
            matched = GFS_BY_REG.get(rawReg.replace("-", ""));
        }
        if (matched == null && !this.callsign.isEmpty()) {
            matched = GFS_BY_REG.get(this.callsign.replace("-", ""));
        }
        this.gfsFleetEntry = matched;
        this.registration = !rawReg.isEmpty()
                ? rawReg
                : (matched != null ? matched.registration : "");
        this.gfsAirframeType = resolveGfsAirframeType();
    }

    private GfsAirframeType resolveGfsAirframeType() {
        if (gfsFleetEntry != null) {
            return gfsFleetEntry.airframeType;
        }
        boolean matchedGfs = GFS_BLV_PATTERN.matcher(registration).matches()
                || GFS_BLV_PATTERN.matcher(callsign).matches()
                || GFS_CALLSIGN_PATTERN.matcher(callsign).matches()
                || operator.toUpperCase(Locale.US).contains("GOVERNMENT FLYING SERVICE");
        if (!matchedGfs) {
            return GfsAirframeType.NONE;
        }
        if ("DA42".equals(aircraftType) || description.toUpperCase(Locale.US).contains("DA42")) {
            return GfsAirframeType.PROP;
        }
        if ("CL60".equals(aircraftType) || "CL65".equals(aircraftType)
                || description.toUpperCase(Locale.US).contains("CHALLENGER")) {
            return GfsAirframeType.JET;
        }
        if (isRotorcraftDirect()) {
            return GfsAirframeType.HELICOPTER;
        }
        // Default unknown GFS aircraft type to helicopter if A7/unspecified, otherwise jet
        return aircraftType.isEmpty() ? GfsAirframeType.HELICOPTER : GfsAirframeType.JET;
    }

    private boolean isRotorcraftDirect() {
        if ("A7".equals(category)) return true;
        if (!aircraftType.isEmpty() && ROTORCRAFT_TYPES.contains(aircraftType)) return true;
        String descUp = description.toUpperCase(Locale.US);
        return descUp.contains("HELICOPTER") || descUp.contains("ROTORCRAFT");
    }

    public boolean isGfs() {
        return gfsAirframeType != GfsAirframeType.NONE;
    }

    public GfsAirframeType getGfsAirframeType() {
        return gfsAirframeType;
    }

    public GfsFleetEntry getGfsFleetEntry() {
        return gfsFleetEntry;
    }

    public String getDisplayLabel() {
        if (!callsign.isEmpty()) return callsign;
        if (!registration.isEmpty()) return registration;
        return hex.isEmpty() ? "ADS-B Aircraft" : hex;
    }

    public boolean isHelicopter() {
        if (gfsAirframeType == GfsAirframeType.HELICOPTER) return true;
        if (gfsAirframeType == GfsAirframeType.JET || gfsAirframeType == GfsAirframeType.PROP) return false;
        return isRotorcraftDirect();
    }

    /**
     * Low-altitude (<= 3,000 ft MSL) or unknown-altitude airborne traffic represents
     * elevated conflict risk for SUA and renders in caution orange.
     */
    public boolean isLowAltitude() {
        return !onGround && (altitudeFt == Integer.MIN_VALUE || altitudeFt <= 3000);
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
