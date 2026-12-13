package com.atakmap.android.hkdronemap.plugin.data;

import com.atakmap.android.hkdronemap.plugin.model.LatLon;
import com.atakmap.android.hkdronemap.plugin.model.RfzZone;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Parses daily CAD eSUA Drone Map responses (/web/droneMap/getData) and bundled offline seeds,
 * and always injects the permanent 2.5 km Prohibition Flight Area circle (22.3133 N, 114.0433 E).
 */
public final class CadRfzParser {

    private static final double SIMPLIFY_TOL_DEG = 0.00014; // ~15 meters
    private static final int SIMPLIFY_THRESHOLD_VERTICES = 80;

    private CadRfzParser() {}

    public static List<RfzZone> parse(String jsonText) throws Exception {
        List<RfzZone> zones = new ArrayList<>();
        // Always include the 2.5 km Prohibition Flight Area first inside the RFZ toggle
        zones.add(RfzZone.createProhibitionFlightArea());

        if (jsonText == null || jsonText.trim().isEmpty()) {
            return zones;
        }

        JSONObject root = new JSONObject(jsonText);
        JSONObject data = root.optJSONObject("data");
        JSONArray features = data != null
                ? data.optJSONArray("rfzFeatures")
                : root.optJSONArray("features");
        if (features == null) {
            return zones;
        }

        Set<String> seenUids = new HashSet<>();
        seenUids.add(RfzZone.PROHIBITION_UID);

        for (int i = 0; i < features.length(); i++) {
            Object rawItem = features.opt(i);
            JSONObject feature = null;
            if (rawItem instanceof String) {
                String s = ((String) rawItem).trim();
                if (!s.isEmpty()) {
                    feature = new JSONObject(s);
                }
            } else if (rawItem instanceof JSONObject) {
                feature = (JSONObject) rawItem;
            }
            if (feature == null) continue;

            if ("FeatureCollection".equals(feature.optString("type"))) {
                JSONArray inner = feature.optJSONArray("features");
                if (inner != null && inner.length() > 0) {
                    feature = inner.optJSONObject(0);
                } else {
                    continue;
                }
            }
            if (feature == null) continue;

            JSONObject geom = feature.optJSONObject("geometry");
            if (geom == null) continue;
            String geomType = geom.optString("type");
            JSONArray outerRing = extractOuterRing(geomType, geom.optJSONArray("coordinates"));
            if (outerRing == null || outerRing.length() < 3) continue;

            List<LatLon> rawPts = new ArrayList<>(outerRing.length());
            for (int j = 0; j < outerRing.length(); j++) {
                JSONArray coord = outerRing.optJSONArray(j);
                if (coord == null || coord.length() < 2) continue;
                double lon = coord.optDouble(0, Double.NaN);
                double lat = coord.optDouble(1, Double.NaN);
                if (!Double.isNaN(lat) && !Double.isNaN(lon)) {
                    rawPts.add(new LatLon(lat, lon));
                }
            }

            List<LatLon> cleanPts = PolygonSimplifier.cleanAndSimplifyRing(
                    rawPts, SIMPLIFY_TOL_DEG, SIMPLIFY_THRESHOLD_VERTICES);
            if (cleanPts.size() < 3) continue;

            JSONObject props = feature.optJSONObject("properties");
            String name = props != null ? props.optString("name", "").trim() : "";
            if (name.isEmpty()) name = "CAD RFZ #" + (i + 1);
            String effective = props != null ? props.optString("effectiveDateTime", "").trim() : "";
            String desc = props != null ? props.optString("description", "").trim() : "";
            String authority = props != null ? props.optString("description2", "").trim() : "";
            if (authority.isEmpty()) authority = "Civil Aviation Department (CAD)";

            String uid = stableUid(name, cleanPts.get(0));
            int dup = 2;
            String baseUid = uid;
            while (!seenUids.add(uid)) {
                uid = baseUid + "-" + dup++;
            }

            zones.add(RfzZone.createPolygonZone(uid, name, effective, desc, authority, cleanPts));
        }

        return zones;
    }

    private static JSONArray extractOuterRing(String geomType, JSONArray coords) {
        if (coords == null || coords.length() == 0) return null;
        if ("Polygon".equals(geomType)) {
            return coords.optJSONArray(0);
        } else if ("MultiPolygon".equals(geomType)) {
            JSONArray firstPoly = coords.optJSONArray(0);
            return firstPoly != null ? firstPoly.optJSONArray(0) : null;
        }
        return null;
    }

    private static String stableUid(String name, LatLon firstPt) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            String key = name + "|" + String.format(Locale.US, "%.4f,%.4f", firstPt.lat, firstPt.lon);
            byte[] digest = md.digest(key.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("hkdm-rfz-");
            for (int i = 0; i < 8; i++) {
                sb.append(String.format(Locale.US, "%02x", digest[i] & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            return "hkdm-rfz-" + Math.abs((name + firstPt.lat).hashCode());
        }
    }
}
