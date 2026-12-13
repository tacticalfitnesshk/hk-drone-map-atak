package com.atakmap.android.hkdronemap.plugin.model;

import java.util.Collections;
import java.util.List;

/**
 * CAD Paragliding Activity Area parsed from CSDI WFS (cad_rcd_1697012233561_39672).
 */
public final class ParaglidingArea {
    public final String uid;
    public final String nameEn;
    public final String nameTc;
    public final String operatingAltitude;
    public final LatLon center;
    public final List<LatLon> vertices;
    public final String remarks;
    public final String link;

    public ParaglidingArea(
            String uid,
            String nameEn,
            String nameTc,
            String operatingAltitude,
            List<LatLon> vertices,
            String remarks,
            String link) {
        this.uid = uid;
        this.nameEn = nameEn != null ? nameEn : "Paragliding Area";
        this.nameTc = nameTc != null ? nameTc : "";
        this.operatingAltitude = operatingAltitude != null ? operatingAltitude : "";
        this.vertices = Collections.unmodifiableList(vertices);
        this.remarks = remarks != null ? remarks : "";
        this.link = link != null ? link : "";

        double sumLat = 0.0, sumLon = 0.0;
        for (LatLon pt : vertices) {
            sumLat += pt.lat;
            sumLon += pt.lon;
        }
        int n = Math.max(1, vertices.size());
        this.center = new LatLon(sumLat / n, sumLon / n);
    }

    public String getDisplayName() {
        return nameTc.isEmpty() ? nameEn : (nameEn + " (" + nameTc + ")");
    }
}
