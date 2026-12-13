package com.atakmap.android.hkdronemap.plugin.data;

import com.atakmap.android.hkdronemap.plugin.model.AdsbAircraft;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Parses readsb v2 ADS-B JSON responses from airplanes.live (/v2/point/lat/lon/radius),
 * adsb.lol (/v2/point/lat/lon/radius), and adsb.fi (/api/v2/lat/.../lon/.../dist/...).
 */
public final class AdsbParser {

    private AdsbParser() {}

    public static List<AdsbAircraft> parse(String jsonText) throws Exception {
        List<AdsbAircraft> list = new ArrayList<>();
        if (jsonText == null || jsonText.trim().isEmpty()) {
            return list;
        }
        JSONObject root = new JSONObject(jsonText);
        JSONArray arr = root.optJSONArray("ac");
        if (arr == null) {
            arr = root.optJSONArray("aircraft");
        }
        if (arr == null) {
            return list;
        }

        for (int i = 0; i < arr.length(); i++) {
            JSONObject obj = arr.optJSONObject(i);
            if (obj == null) continue;

            double lat = obj.optDouble("lat", Double.NaN);
            double lon = obj.optDouble("lon", Double.NaN);
            if (Double.isNaN(lat) || Double.isNaN(lon)) continue;

            String hex = obj.optString("hex", "").trim();
            if (hex.isEmpty()) continue;

            String flight = optCleanString(obj, "flight");
            String reg = optCleanString(obj, "r");
            String type = optCleanString(obj, "t");
            String desc = optCleanString(obj, "desc");
            String ownOp = optCleanString(obj, "ownOp");
            String category = optCleanString(obj, "category");
            String squawk = optCleanString(obj, "squawk");

            boolean onGround = false;
            int altFt = Integer.MIN_VALUE;
            Object altRaw = obj.opt("alt_baro");
            if (altRaw == null || altRaw == JSONObject.NULL) {
                altRaw = obj.opt("alt_geom");
            }
            if (altRaw instanceof Number) {
                altFt = (int) Math.round(((Number) altRaw).doubleValue());
            } else if (altRaw != null && altRaw != JSONObject.NULL) {
                String s = altRaw.toString().trim();
                if ("ground".equalsIgnoreCase(s)) {
                    onGround = true;
                    altFt = 0;
                } else {
                    try {
                        altFt = (int) Math.round(Double.parseDouble(s));
                    } catch (NumberFormatException ignored) {}
                }
            }
            if (!onGround && "ground".equalsIgnoreCase(optCleanString(obj, "alt_geom"))) {
                onGround = true;
            }
            // Exclude ADS-B Category C surface vehicles & fixed ground obstructions (C0..C3)
            if (!onGround && category.toUpperCase(java.util.Locale.US).startsWith("C")) {
                onGround = true;
            }
            // Exclude explicit <= 0 ft pressure altitude at sea-level HKIA
            if (!onGround && altFt != Integer.MIN_VALUE && altFt <= 0) {
                onGround = true;
            }
            double gs = obj.optDouble("gs", Double.NaN);
            // Exclude parked/taxiing targets with unknown altitude and surface ground speed (< 30 kt)
            if (!onGround && altFt == Integer.MIN_VALUE && !Double.isNaN(gs) && gs < 30.0) {
                onGround = true;
            }
            // Do not display grounded aircraft on the drone map
            if (onGround) continue;

            double track = obj.optDouble("track", Double.NaN);
            int baroRate = Integer.MIN_VALUE;
            if (obj.has("baro_rate") && !obj.isNull("baro_rate")) {
                baroRate = obj.optInt("baro_rate", Integer.MIN_VALUE);
            } else if (obj.has("geom_rate") && !obj.isNull("geom_rate")) {
                baroRate = obj.optInt("geom_rate", Integer.MIN_VALUE);
            }
            double seen = obj.optDouble("seen", 0.0);

            list.add(new AdsbAircraft(
                    hex, flight, reg, type, desc, ownOp, category,
                    lat, lon, altFt, onGround, gs, track, baroRate, squawk, seen));
        }
        return list;
    }

    private static String optCleanString(JSONObject obj, String key) {
        if (!obj.has(key) || obj.isNull(key)) return "";
        String v = obj.optString(key, "").trim();
        return "null".equalsIgnoreCase(v) ? "" : v;
    }
}
