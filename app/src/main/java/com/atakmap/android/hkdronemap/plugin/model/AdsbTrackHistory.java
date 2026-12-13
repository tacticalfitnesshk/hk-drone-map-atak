package com.atakmap.android.hkdronemap.plugin.model;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Maintains rolling in-memory ADS-B breadcrumb history and active tracked flight UIDs.
 * Every airborne aircraft accumulates recent positions automatically while ADS-B is active,
 * so tapping "Track Flight" immediately draws its recent trail and keeps extending it live.
 */
public final class AdsbTrackHistory {

    public static final double MIN_POINT_STEP_METERS = 20.0;
    public static final int MAX_POINTS_PER_AIRCRAFT = 360; // ~1 hour at 10s polling
    public static final long UNTRACKED_STALE_MS = 10L * 60L * 1000L; // 10 minutes

    private final Map<String, Deque<LatLon>> historyByUid = new HashMap<>();
    private final Map<String, Long> lastSeenMsByUid = new HashMap<>();
    private final Map<String, AdsbAircraft> lastAircraftByUid = new HashMap<>();
    private final Set<String> trackedUids = new HashSet<>();

    public synchronized void recordSnapshot(List<AdsbAircraft> aircraftList, long nowMs) {
        if (aircraftList != null) {
            for (AdsbAircraft ac : aircraftList) {
                if (ac == null || ac.onGround || ac.uid.isEmpty()) continue;
                lastSeenMsByUid.put(ac.uid, nowMs);
                lastAircraftByUid.put(ac.uid, ac);

                Deque<LatLon> trail = historyByUid.get(ac.uid);
                if (trail == null) {
                    trail = new ArrayDeque<>();
                    historyByUid.put(ac.uid, trail);
                }
                LatLon last = trail.peekLast();
                if (last == null || last.distanceMetersTo(ac.lat, ac.lon) >= MIN_POINT_STEP_METERS) {
                    trail.addLast(new LatLon(ac.lat, ac.lon));
                    while (trail.size() > MAX_POINTS_PER_AIRCRAFT) {
                        trail.removeFirst();
                    }
                }
            }
        }

        // Prune stale untracked aircraft so memory stays bounded
        Iterator<Map.Entry<String, Long>> it = lastSeenMsByUid.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Long> entry = it.next();
            String uid = entry.getKey();
            if (!trackedUids.contains(uid) && (nowMs - entry.getValue()) > UNTRACKED_STALE_MS) {
                it.remove();
                historyByUid.remove(uid);
                lastAircraftByUid.remove(uid);
            }
        }
    }

    public synchronized boolean toggleTracking(String uid) {
        if (uid == null || uid.isEmpty()) return false;
        if (trackedUids.contains(uid)) {
            trackedUids.remove(uid);
            return false;
        }
        trackedUids.add(uid);
        return true;
    }

    public synchronized boolean isTracking(String uid) {
        return uid != null && trackedUids.contains(uid);
    }

    public synchronized int clearAllTracked() {
        int count = trackedUids.size();
        trackedUids.clear();
        return count;
    }

    public synchronized int getTrackedCount() {
        return trackedUids.size();
    }

    public synchronized Set<String> getTrackedUids() {
        return Collections.unmodifiableSet(new HashSet<>(trackedUids));
    }

    public synchronized List<LatLon> getTrackPoints(String uid) {
        Deque<LatLon> trail = historyByUid.get(uid);
        if (trail == null || trail.isEmpty()) return Collections.emptyList();
        return new ArrayList<>(trail);
    }

    public synchronized AdsbAircraft getLastKnownAircraft(String uid) {
        return lastAircraftByUid.get(uid);
    }

    public synchronized double getTrackDistanceNm(String uid) {
        Deque<LatLon> trail = historyByUid.get(uid);
        if (trail == null || trail.size() < 2) return 0.0;
        double meters = 0.0;
        LatLon prev = null;
        for (LatLon pt : trail) {
            if (prev != null) {
                meters += prev.distanceMetersTo(pt.lat, pt.lon);
            }
            prev = pt;
        }
        return meters / AdsbAircraft.METERS_PER_NM;
    }

    public synchronized void clearAll() {
        trackedUids.clear();
        historyByUid.clear();
        lastSeenMsByUid.clear();
        lastAircraftByUid.clear();
    }
}
