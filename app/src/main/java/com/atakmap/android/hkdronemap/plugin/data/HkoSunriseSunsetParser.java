package com.atakmap.android.hkdronemap.plugin.data;

import com.atakmap.android.hkdronemap.plugin.model.DaylightStatus;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Parses HKO Open Data Sunrise/Sunset API (dataType=SRS&rformat=json).
 * Example payload:
 *   {"fields":["YYYY-MM-DD","RISE","TRAN.","SET"],"data":[["2026-12-13","06:54","12:17","17:41"]]}
 */
public final class HkoSunriseSunsetParser {

    private HkoSunriseSunsetParser() {}

    public static DaylightStatus parse(String jsonText) throws Exception {
        if (jsonText == null || jsonText.trim().isEmpty()) {
            throw new IllegalArgumentException("Empty HKO SRS response");
        }
        JSONObject root = new JSONObject(jsonText);
        JSONArray data = root.optJSONArray("data");
        if (data == null || data.length() == 0) {
            throw new IllegalArgumentException("Missing data rows in HKO SRS response");
        }
        JSONArray row = data.optJSONArray(0);
        if (row == null || row.length() < 4) {
            throw new IllegalArgumentException("Malformed HKO SRS row");
        }
        String dateStr = row.optString(0, "").trim();
        int riseMin = parseHhMm(row.optString(1, ""));
        int tranMin = parseHhMm(row.optString(2, ""));
        int setMin = parseHhMm(row.optString(3, ""));
        if (riseMin < 0 || setMin < 0) {
            throw new IllegalArgumentException("Invalid sunrise/sunset time in HKO SRS row");
        }
        return new DaylightStatus(
                dateStr,
                riseMin,
                tranMin >= 0 ? tranMin : (riseMin + setMin) / 2,
                setMin,
                true,
                "Hong Kong Observatory (Live SRS)");
    }

    public static int parseHhMm(String hhmm) {
        if (hhmm == null) return -1;
        String[] parts = hhmm.trim().split(":");
        if (parts.length < 2) return -1;
        try {
            int h = Integer.parseInt(parts[0].trim());
            int m = Integer.parseInt(parts[1].trim());
            if (h < 0 || h > 23 || m < 0 || m > 59) return -1;
            return h * 60 + m;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
