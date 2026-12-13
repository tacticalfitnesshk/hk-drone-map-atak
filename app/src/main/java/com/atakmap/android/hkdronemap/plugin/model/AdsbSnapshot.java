package com.atakmap.android.hkdronemap.plugin.model;

import java.util.Collections;
import java.util.List;

/**
 * Immutable snapshot of live ADS-B aircraft within 30 nm of Hong Kong.
 */
public final class AdsbSnapshot {
    public final List<AdsbAircraft> aircraft;
    public final String sourceName;
    public final long fetchedAtMs;
    public final String errorMessage;

    public AdsbSnapshot(
            List<AdsbAircraft> aircraft,
            String sourceName,
            long fetchedAtMs,
            String errorMessage) {
        this.aircraft = aircraft == null ? Collections.emptyList() : Collections.unmodifiableList(aircraft);
        this.sourceName = sourceName != null ? sourceName : "";
        this.fetchedAtMs = fetchedAtMs;
        this.errorMessage = errorMessage != null ? errorMessage : "";
    }

    public AdsbAircraft findByUid(String uid) {
        if (uid == null) return null;
        for (AdsbAircraft a : aircraft) {
            if (uid.equals(a.uid)) return a;
        }
        return null;
    }

    public int getLowAltitudeCount() {
        int c = 0;
        for (AdsbAircraft a : aircraft) {
            if (a.isLowAltitude()) c++;
        }
        return c;
    }

    public int getGfsCount() {
        int c = 0;
        for (AdsbAircraft a : aircraft) {
            if (a.isGfs()) c++;
        }
        return c;
    }
}
