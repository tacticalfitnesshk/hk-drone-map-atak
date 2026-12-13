package com.atakmap.android.hkdronemap.plugin.model;

import java.util.Collections;
import java.util.List;

/**
 * Immutable snapshot of all HK Drone Map layers and HKO daylight state.
 */
public final class DroneMapSnapshot {
    public final List<RfzZone> rfzZones;
    public final String rfzDate;
    public final boolean rfzFromLive;

    public final List<HelipadItem> helipads;
    public final List<PowerLineItem> powerLines;
    public final List<PowerTowerItem> powerTowers;

    public final List<ParaglidingArea> paraglidingAreas;
    public final boolean paraglidingFromLive;

    public final DaylightStatus daylightStatus;
    public final long lastUpdatedMs;
    public final String statusMessage;

    public DroneMapSnapshot(
            List<RfzZone> rfzZones,
            String rfzDate,
            boolean rfzFromLive,
            List<HelipadItem> helipads,
            List<PowerLineItem> powerLines,
            List<PowerTowerItem> powerTowers,
            List<ParaglidingArea> paraglidingAreas,
            boolean paraglidingFromLive,
            DaylightStatus daylightStatus,
            long lastUpdatedMs,
            String statusMessage) {
        this.rfzZones = rfzZones == null ? Collections.emptyList() : Collections.unmodifiableList(rfzZones);
        this.rfzDate = rfzDate != null ? rfzDate : "";
        this.rfzFromLive = rfzFromLive;
        this.helipads = helipads == null ? Collections.emptyList() : Collections.unmodifiableList(helipads);
        this.powerLines = powerLines == null ? Collections.emptyList() : Collections.unmodifiableList(powerLines);
        this.powerTowers = powerTowers == null ? Collections.emptyList() : Collections.unmodifiableList(powerTowers);
        this.paraglidingAreas = paraglidingAreas == null ? Collections.emptyList() : Collections.unmodifiableList(paraglidingAreas);
        this.paraglidingFromLive = paraglidingFromLive;
        this.daylightStatus = daylightStatus;
        this.lastUpdatedMs = lastUpdatedMs;
        this.statusMessage = statusMessage != null ? statusMessage : "";
    }

    public int getCadRfzCount() {
        int c = 0;
        for (RfzZone z : rfzZones) {
            if (!z.isProhibitionCircle()) c++;
        }
        return c;
    }

    public RfzZone findRfzByUid(String uid) {
        if (uid == null) return null;
        for (RfzZone z : rfzZones) {
            if (uid.equals(z.uid)) return z;
        }
        return null;
    }

    public HelipadItem findHelipadByUid(String uid) {
        if (uid == null) return null;
        for (HelipadItem h : helipads) {
            if (uid.equals(h.uid)) return h;
        }
        return null;
    }

    public ParaglidingArea findParaglidingByUid(String uid) {
        if (uid == null) return null;
        for (ParaglidingArea p : paraglidingAreas) {
            if (uid.equals(p.uid)) return p;
        }
        return null;
    }

    public PowerLineItem findPowerLineByUid(String uid) {
        if (uid == null) return null;
        for (PowerLineItem l : powerLines) {
            if (uid.equals(l.uid)) return l;
        }
        return null;
    }

    public PowerTowerItem findPowerTowerByUid(String uid) {
        if (uid == null) return null;
        for (PowerTowerItem t : powerTowers) {
            if (uid.equals(t.uid)) return t;
        }
        return null;
    }
}
