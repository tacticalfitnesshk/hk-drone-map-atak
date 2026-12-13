package com.atakmap.android.hkdronemap.plugin.data;

import com.atakmap.android.hkdronemap.plugin.model.LatLon;
import com.atakmap.android.hkdronemap.plugin.model.PowerLineItem;
import com.atakmap.android.hkdronemap.plugin.model.PowerTowerItem;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Parses bundled assets/hk_power_grid.json containing Hong Kong overhead power cables
 * and electrical cable towers.
 */
public final class PowerGridParser {

    public static final class PowerGridData {
        public final List<PowerLineItem> lines;
        public final List<PowerTowerItem> towers;

        public PowerGridData(List<PowerLineItem> lines, List<PowerTowerItem> towers) {
            this.lines = lines;
            this.towers = towers;
        }
    }

    private PowerGridParser() {}

    public static PowerGridData parse(String jsonText) throws Exception {
        List<PowerLineItem> lines = new ArrayList<>();
        List<PowerTowerItem> towers = new ArrayList<>();
        if (jsonText == null || jsonText.trim().isEmpty()) {
            return new PowerGridData(lines, towers);
        }

        JSONObject root = new JSONObject(jsonText);

        JSONArray linesArr = root.optJSONArray("lines");
        if (linesArr != null) {
            for (int i = 0; i < linesArr.length(); i++) {
                JSONObject obj = linesArr.optJSONObject(i);
                if (obj == null) continue;
                JSONArray ptsArr = obj.optJSONArray("pts");
                if (ptsArr == null || ptsArr.length() < 2) continue;

                List<LatLon> pts = new ArrayList<>(ptsArr.length());
                for (int j = 0; j < ptsArr.length(); j++) {
                    JSONArray pt = ptsArr.optJSONArray(j);
                    if (pt == null || pt.length() < 2) continue;
                    double lat = pt.optDouble(0, Double.NaN);
                    double lon = pt.optDouble(1, Double.NaN);
                    if (!Double.isNaN(lat) && !Double.isNaN(lon)) {
                        pts.add(new LatLon(lat, lon));
                    }
                }
                if (pts.size() < 2) continue;

                String id = obj.optString("id", String.valueOf(i));
                String name = obj.optString("name", "").trim();
                String power = obj.optString("power", "line").trim();
                String voltageRaw = obj.optString("voltage", "").trim();
                String operator = obj.optString("operator", "").trim();
                String cables = obj.optString("cables", "").trim();
                int kv = parseMaxVoltageKv(voltageRaw);

                lines.add(new PowerLineItem(
                        "hkdm-pline-" + id,
                        name,
                        power,
                        voltageRaw,
                        kv,
                        operator,
                        cables,
                        pts));
            }
        }

        JSONArray towersArr = root.optJSONArray("towers");
        if (towersArr != null) {
            for (int i = 0; i < towersArr.length(); i++) {
                JSONObject obj = towersArr.optJSONObject(i);
                if (obj == null) continue;
                double lat = obj.optDouble("lat", Double.NaN);
                double lon = obj.optDouble("lon", Double.NaN);
                if (Double.isNaN(lat) || Double.isNaN(lon)) continue;
                String id = obj.optString("id", String.valueOf(i));
                String ref = obj.optString("ref", "").trim();
                String operator = obj.optString("operator", "").trim();
                towers.add(new PowerTowerItem("hkdm-ptower-" + id, ref, operator, lat, lon));
            }
        }

        return new PowerGridData(lines, towers);
    }

    /**
     * Parses OSM voltage strings like "400000", "132000;400000", "132000" into max kV.
     */
    public static int parseMaxVoltageKv(String voltageRaw) {
        if (voltageRaw == null || voltageRaw.trim().isEmpty()) return 0;
        String[] parts = voltageRaw.split("[;,/\\s]+");
        int maxKv = 0;
        for (String p : parts) {
            String digits = p.replaceAll("[^0-9.]", "");
            if (digits.isEmpty()) continue;
            try {
                double val = Double.parseDouble(digits);
                int kv = val >= 1000.0 ? (int) Math.round(val / 1000.0) : (int) Math.round(val);
                if (kv > maxKv) maxKv = kv;
            } catch (NumberFormatException ignored) {}
        }
        return maxKv;
    }
}
