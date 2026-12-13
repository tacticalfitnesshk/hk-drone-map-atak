package com.atakmap.android.hkdronemap.plugin.data;

import com.atakmap.android.hkdronemap.plugin.model.LatLon;
import com.atakmap.android.hkdronemap.plugin.model.ParaglidingArea;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Parses CAD Paragliding Activity Areas GeoJSON from CSDI WFS
 * (cad_rcd_1697012233561_39672 / csdi:geotagging).
 *
 * Each feature carries a reference Point plus Boundary_1..7_Lat/Long vertices defining the polygon.
 */
public final class ParaglidingParser {

    private ParaglidingParser() {}

    public static List<ParaglidingArea> parse(String jsonText) throws Exception {
        List<ParaglidingArea> areas = new ArrayList<>();
        if (jsonText == null || jsonText.trim().isEmpty()) return areas;

        JSONObject root = new JSONObject(jsonText);
        JSONArray features = root.optJSONArray("features");
        if (features == null) return areas;

        for (int i = 0; i < features.length(); i++) {
            JSONObject f = features.optJSONObject(i);
            if (f == null) continue;
            JSONObject props = f.optJSONObject("properties");
            if (props == null) continue;

            List<LatLon> vertices = new ArrayList<>();

            // Starting vertex: Latitude / Longitude (or Point geometry coordinates)
            double lat0 = parseDouble(props.opt("Latitude"));
            double lon0 = parseDouble(props.opt("Longitude"));
            if (Double.isNaN(lat0) || Double.isNaN(lon0)) {
                JSONObject geom = f.optJSONObject("geometry");
                if (geom != null) {
                    JSONArray coords = geom.optJSONArray("coordinates");
                    if (coords != null && coords.length() >= 2) {
                        lon0 = coords.optDouble(0, Double.NaN);
                        lat0 = coords.optDouble(1, Double.NaN);
                    }
                }
            }
            if (!Double.isNaN(lat0) && !Double.isNaN(lon0)) {
                vertices.add(new LatLon(lat0, lon0));
            }

            // Boundary_1 through Boundary_7
            for (int b = 1; b <= 10; b++) {
                double bLat = parseDouble(props.opt("Boundary_" + b + "_Lat"));
                double bLon = parseDouble(props.opt("Boundary_" + b + "_Long"));
                if (!Double.isNaN(bLat) && !Double.isNaN(bLon)) {
                    vertices.add(new LatLon(bLat, bLon));
                }
            }

            if (vertices.size() < 3) continue;

            String gmlId = props.optString("GmlID", "pg-" + (i + 1));
            String nameEn = props.optString("Paragliding_Area_EN", "Paragliding Area").trim();
            String nameTc = props.optString("Paragliding_Area_TC", "").trim();
            String alt = props.optString("Operating_Altitude", "").trim();
            String remarks = props.optString("Remarks", "").trim();
            String link = props.optString("Link", "").trim();

            areas.add(new ParaglidingArea(
                    "hkdm-pg-" + gmlId.replaceAll("[^A-Za-z0-9_-]", "_"),
                    nameEn,
                    nameTc,
                    alt,
                    vertices,
                    remarks,
                    link));
        }

        return areas;
    }

    private static double parseDouble(Object val) {
        if (val == null || val == JSONObject.NULL) return Double.NaN;
        if (val instanceof Number) return ((Number) val).doubleValue();
        String s = val.toString().trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return Double.NaN;
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }
}
