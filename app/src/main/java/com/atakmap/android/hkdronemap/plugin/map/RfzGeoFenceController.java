package com.atakmap.android.hkdronemap.plugin.map;

import android.content.Intent;

import com.atakmap.android.geofence.component.GeoFenceComponent;
import com.atakmap.android.geofence.component.GeoFenceReceiver;
import com.atakmap.android.geofence.data.GeoFence;
import com.atakmap.android.geofence.data.GeoFenceDatabase;
import com.atakmap.android.ipc.AtakBroadcast;
import com.atakmap.android.maps.MapItem;
import com.atakmap.coremap.log.Log;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Converts HK Drone Map RFZ polygons, the 2.5 km Prohibition Flight Area circle,
 * and Paragliding Areas directly into native ATAK GeoFences via GeoFenceComponent.
 */
public final class RfzGeoFenceController implements GeoFenceComponent.GeoFenceListener {

    private static final String TAG = "RfzGeoFenceController";
    public static final String UID_PREFIX = "hkdm-";

    public interface FenceStateListener {
        void onFenceStateChanged(Set<String> armedUids);
    }

    private final Set<String> armedUids = Collections.synchronizedSet(new HashSet<>());
    private final CopyOnWriteArrayList<FenceStateListener> listeners = new CopyOnWriteArrayList<>();
    private boolean registered = false;

    public RfzGeoFenceController() {
        GeoFenceComponent comp = GeoFenceComponent.getInstance();
        if (comp != null) {
            comp.addGeoFenceChangedListener(this);
            registered = true;
            syncExistingFromDatabase();
        }
    }

    public void addListener(FenceStateListener l) {
        if (l != null) listeners.addIfAbsent(l);
    }

    public void removeListener(FenceStateListener l) {
        listeners.remove(l);
    }

    public void syncExistingFromDatabase() {
        try {
            GeoFenceDatabase db = GeoFenceDatabase.instance();
            if (db == null) return;
            synchronized (armedUids) {
                for (String uid : new HashSet<>(armedUids)) {
                    GeoFence f = db.getGeoFence(uid, false);
                    if (f == null || !f.isTracking()) {
                        armedUids.remove(uid);
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Error syncing existing geofences", e);
        }
    }

    public boolean isArmed(String uid) {
        if (uid == null) return false;
        if (armedUids.contains(uid)) return true;
        try {
            GeoFenceDatabase db = GeoFenceDatabase.instance();
            if (db != null) {
                GeoFence f = db.getGeoFence(uid, false);
                if (f != null && f.isTracking()) {
                    armedUids.add(uid);
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    public Set<String> getArmedUids() {
        synchronized (armedUids) {
            return new HashSet<>(armedUids);
        }
    }

    public int getArmedCount() {
        return armedUids.size();
    }

    /**
     * Converts a DrawingShape or DrawingCircle directly into an active ATAK GeoFence
     * monitoring Entry for all CoT tracks (including self / UAS tracks).
     */
    public boolean armShape(MapItem shape) {
        if (shape == null) return false;
        GeoFenceComponent comp = GeoFenceComponent.getInstance();
        if (comp == null) {
            Log.w(TAG, "GeoFenceComponent unavailable");
            return false;
        }
        try {
            GeoFence fence = new GeoFence(
                    shape,
                    true,
                    GeoFence.Trigger.Entry,
                    GeoFence.MonitoredTypes.All,
                    GeoFence.DEFAULT_ENTRY_RADIUS_KM);
            comp.dispatch(fence, shape);
            armedUids.add(shape.getUID());
            notifyListeners();
            Log.i(TAG, "Armed native ATAK GeoFence on " + shape.getUID() + " (" + shape.getTitle() + ")");
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to arm GeoFence for " + shape.getUID(), e);
            return false;
        }
    }

    /**
     * Disarms and removes the native ATAK GeoFence for a given map item UID.
     */
    public boolean disarmUid(String uid) {
        if (uid == null) return false;
        GeoFenceComponent comp = GeoFenceComponent.getInstance();
        try {
            GeoFenceDatabase db = GeoFenceDatabase.instance();
            if (db != null) {
                db.remove(uid);
            }
            if (comp != null) {
                comp.dispatchGeoFenceRemoved(uid);
            }
            armedUids.remove(uid);
            notifyListeners();
            Log.i(TAG, "Disarmed native ATAK GeoFence on " + uid);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to disarm GeoFence for " + uid, e);
            return false;
        }
    }

    public int armShapes(Collection<? extends MapItem> shapes) {
        if (shapes == null || shapes.isEmpty()) return 0;
        GeoFenceComponent comp = GeoFenceComponent.getInstance();
        if (comp == null) return 0;
        int count = 0;
        for (MapItem shape : shapes) {
            if (shape == null) continue;
            try {
                GeoFence fence = new GeoFence(
                        shape,
                        true,
                        GeoFence.Trigger.Entry,
                        GeoFence.MonitoredTypes.All,
                        GeoFence.DEFAULT_ENTRY_RADIUS_KM);
                comp.dispatch(fence, shape);
                armedUids.add(shape.getUID());
                count++;
            } catch (Exception e) {
                Log.w(TAG, "Skipping GeoFence for " + shape.getUID() + ": " + e.getMessage());
            }
        }
        if (count > 0) {
            notifyListeners();
        }
        Log.i(TAG, "Batch-armed " + count + " native ATAK GeoFences");
        return count;
    }

    public int disarmAllPluginFences() {
        Set<String> toRemove = getArmedUids();
        GeoFenceDatabase db = GeoFenceDatabase.instance();
        GeoFenceComponent comp = GeoFenceComponent.getInstance();
        int removed = 0;
        for (String uid : toRemove) {
            try {
                if (db != null) db.remove(uid);
                if (comp != null) comp.dispatchGeoFenceRemoved(uid);
                armedUids.remove(uid);
                removed++;
            } catch (Exception e) {
                Log.w(TAG, "Failed disarming " + uid, e);
            }
        }
        if (removed > 0) {
            notifyListeners();
        }
        return removed;
    }

    /**
     * Opens ATAK's native GeoFence configuration dialog for this shape.
     */
    public void openNativeGeoFenceEditor(String uid) {
        if (uid == null) return;
        Intent intent = new Intent(GeoFenceReceiver.EDIT);
        intent.putExtra("uid", uid);
        AtakBroadcast.getInstance().sendBroadcast(intent);
    }

    @Override
    public void onFenceAdded(GeoFence fence, MapItem item) {
        if (fence != null && fence.getMapItemUid() != null
                && fence.getMapItemUid().startsWith(UID_PREFIX)) {
            if (fence.isTracking()) {
                armedUids.add(fence.getMapItemUid());
            } else {
                armedUids.remove(fence.getMapItemUid());
            }
            notifyListeners();
        }
    }

    @Override
    public void onFenceChanged(GeoFence fence, MapItem item) {
        onFenceAdded(fence, item);
    }

    @Override
    public void onFenceRemoved(String mapItemUid) {
        if (mapItemUid != null && armedUids.remove(mapItemUid)) {
            notifyListeners();
        }
    }

    public void dispose() {
        if (registered) {
            GeoFenceComponent comp = GeoFenceComponent.getInstance();
            if (comp != null) {
                comp.removeGeoFenceChangedListener(this);
            }
            registered = false;
        }
        listeners.clear();
    }

    private void notifyListeners() {
        Set<String> copy = getArmedUids();
        for (FenceStateListener l : listeners) {
            try {
                l.onFenceStateChanged(copy);
            } catch (Exception e) {
                Log.w(TAG, "FenceStateListener error", e);
            }
        }
    }
}
