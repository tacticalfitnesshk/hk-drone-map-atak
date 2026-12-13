package com.atakmap.android.hkdronemap.plugin.model;

/**
 * Overhead electrical cable tower (pylon) across Hong Kong.
 */
public final class PowerTowerItem {
    public final String uid;
    public final String ref;
    public final String operator;
    public final double lat;
    public final double lon;

    public PowerTowerItem(String uid, String ref, String operator, double lat, double lon) {
        this.uid = uid;
        this.ref = ref != null ? ref : "";
        this.operator = operator != null ? operator : "";
        this.lat = lat;
        this.lon = lon;
    }

    public String getDisplayTitle() {
        return ref.isEmpty() ? "Electrical Cable Tower" : "Cable Tower " + ref;
    }
}
