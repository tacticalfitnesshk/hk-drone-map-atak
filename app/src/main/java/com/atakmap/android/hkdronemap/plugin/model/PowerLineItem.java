package com.atakmap.android.hkdronemap.plugin.model;

import java.util.Collections;
import java.util.List;

/**
 * Overhead electrical cable line across Hong Kong.
 */
public final class PowerLineItem {

    public enum VoltageTier {
        ULTRA_HIGH_400KV,   // >= 300 kV (400 kV transmission backbone)
        HIGH_132KV,         // 100-299 kV (132 kV transmission)
        MEDIUM_OR_MINOR     // < 100 kV or unspecified / minor_line
    }

    public final String uid;
    public final String name;
    public final String powerType;
    public final String voltageRaw;
    public final int voltageKv;
    public final String operator;
    public final String cables;
    public final VoltageTier tier;
    public final List<LatLon> points;
    public final LatLon midpoint;

    public PowerLineItem(
            String uid,
            String name,
            String powerType,
            String voltageRaw,
            int voltageKv,
            String operator,
            String cables,
            List<LatLon> points) {
        this.uid = uid;
        this.name = name != null ? name : "";
        this.powerType = powerType != null ? powerType : "line";
        this.voltageRaw = voltageRaw != null ? voltageRaw : "";
        this.voltageKv = voltageKv;
        this.operator = operator != null ? operator : "";
        this.cables = cables != null ? cables : "";
        this.tier = classifyTier(voltageKv, this.powerType);
        this.points = Collections.unmodifiableList(points);
        this.midpoint = points.isEmpty() ? new LatLon(22.32, 114.17) : points.get(points.size() / 2);
    }

    private static VoltageTier classifyTier(int kv, String powerType) {
        if (kv >= 300) return VoltageTier.ULTRA_HIGH_400KV;
        if (kv >= 100) return VoltageTier.HIGH_132KV;
        if ("minor_line".equalsIgnoreCase(powerType)) return VoltageTier.MEDIUM_OR_MINOR;
        return VoltageTier.MEDIUM_OR_MINOR;
    }

    public String getDisplayTitle() {
        StringBuilder sb = new StringBuilder();
        if (voltageKv > 0) {
            sb.append(voltageKv).append(" kV ");
        } else if ("minor_line".equalsIgnoreCase(powerType)) {
            sb.append("Minor ");
        }
        sb.append("Overhead Power Line");
        if (!name.isEmpty()) {
            sb.append(" — ").append(name);
        }
        return sb.toString();
    }
}
