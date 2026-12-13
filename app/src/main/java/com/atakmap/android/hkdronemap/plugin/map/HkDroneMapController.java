package com.atakmap.android.hkdronemap.plugin.map;

import android.os.Handler;
import android.os.Looper;

import com.atakmap.android.drawing.mapItems.DrawingCircle;
import com.atakmap.android.drawing.mapItems.DrawingShape;
import com.atakmap.android.hkdronemap.plugin.model.AdsbAircraft;
import com.atakmap.android.hkdronemap.plugin.model.AdsbSnapshot;
import com.atakmap.android.hkdronemap.plugin.model.AdsbTrackHistory;
import com.atakmap.android.hkdronemap.plugin.model.DroneMapSnapshot;
import com.atakmap.android.hkdronemap.plugin.model.HelipadItem;
import com.atakmap.android.hkdronemap.plugin.model.LatLon;
import com.atakmap.android.hkdronemap.plugin.model.ParaglidingArea;
import com.atakmap.android.hkdronemap.plugin.model.PowerLineItem;
import com.atakmap.android.hkdronemap.plugin.model.PowerTowerItem;
import com.atakmap.android.hkdronemap.plugin.model.RfzZone;
import com.atakmap.android.maps.DefaultMapGroup;
import com.atakmap.android.maps.MapEvent;
import com.atakmap.android.maps.MapEventDispatcher;
import com.atakmap.android.maps.MapItem;
import com.atakmap.android.maps.MapView;
import com.atakmap.android.maps.Marker;
import com.atakmap.android.maps.Shape;
import com.atakmap.android.overlay.DefaultMapGroupOverlay;
import com.atakmap.android.util.ATAKUtilities;
import com.atakmap.android.util.Circle;
import com.atakmap.coremap.log.Log;
import com.atakmap.coremap.maps.coords.GeoBounds;
import com.atakmap.coremap.maps.coords.GeoPoint;
import com.atakmap.coremap.maps.coords.GeoPointMetaData;
import com.atakmap.map.CameraController;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Owns the "HK Drone Map" ATAK MapGroup hierarchy with four independent layer toggles:
 *   1. CAD Daily RFZ + 2.5 km Prohibition Flight Area (22.3133 N, 114.0433 E) -> Direct Geofence
 *   2. Hong Kong Helipads (142 from Helipads.kml)
 *   3. Overhead Power Cables & Electrical Cable Towers (235 lines + 1,210 zoom-culled towers)
 *   4. CAD Paragliding Activity Areas (8 official polygons + altitude ceilings)
 */
public final class HkDroneMapController {

    private static final String TAG = "HkDroneMapController";

    public static final String META_KIND = "hkdm_kind";
    public static final String META_TARGET_UID = "hkdm_target_uid";

    public static final String KIND_RFZ = "rfz";
    public static final String KIND_HELIPAD = "helipad";
    public static final String KIND_POWER_LINE = "power_line";
    public static final String KIND_POWER_TOWER = "power_tower";
    public static final String KIND_PARAGLIDING = "paragliding";
    public static final String KIND_ADSB = "adsb";
    private static final String UID_ADSB_RANGE_RING = "hkdm-adsb-30nm-ring";

    // Render electrical cable towers after zoom level 17 (~1.1 m/px) and helipads after zoom level 14 (~8.84 m/px) at HK latitude
    private static final double TOWER_MAX_RESOLUTION_MPP = 1.1;
    private static final double HELIPAD_MAX_RESOLUTION_MPP = 8.84;
    private static final int MAX_VISIBLE_TOWERS = 600;

    public interface FeatureSelectionListener {
        void onFeatureSelected(String kind, String uid);
    }

    private final MapView mapView;
    private final RfzGeoFenceController geoFenceController;
    private final FeatureSelectionListener selectionListener;
    private final DroneIconFactory iconFactory = new DroneIconFactory();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final DefaultMapGroup rootGroup;
    private final DefaultMapGroup rfzGroup;
    private final DefaultMapGroup helipadGroup;
    private final DefaultMapGroup powerLineGroup;
    private final DefaultMapGroup powerTowerGroup;
    private final DefaultMapGroup paraglidingGroup;
    private final DefaultMapGroup adsbGroup;
    private final DefaultMapGroup adsbTrackGroup;
    private final DefaultMapGroupOverlay mapOverlay;
    private final AdsbTrackHistory adsbTrackHistory = new AdsbTrackHistory();

    private final Map<String, Shape> rfzShapesByUid = new HashMap<>();
    private final Map<String, Shape> geofenceableShapesByUid = new HashMap<>();

    private DroneMapSnapshot currentSnapshot;
    private AdsbSnapshot currentAdsbSnapshot;
    private boolean mapVisible = true;
    private boolean showRfz = true;
    private boolean showHelipads = true;
    private boolean showPowerGrid = true;
    private boolean showParagliding = true;
    private boolean showAdsb = true;
    private boolean disposed = false;

    private final Runnable refreshZoomDetailTask = () -> {
        updatePowerGridVisibilityForZoom();
        rebuildHelipadsLayer();
    };

    private final MapEventDispatcher.MapEventDispatchListener itemClickListener =
            this::handleItemClick;

    private void handleItemClick(MapEvent event) {
        if (disposed || event == null) return;
        MapItem item = event.getItem();
        if (item == null) return;
        String kind = item.getMetaString(META_KIND, null);
        String targetUid = item.getMetaString(META_TARGET_UID, null);
        if (kind != null && targetUid != null && selectionListener != null) {
            selectionListener.onFeatureSelected(kind, targetUid);
        }
    }

    private final MapView.OnMapMovedListener mapMovedListener = (view, animate) -> {
        if (disposed || (!showPowerGrid && !showHelipads)) return;
        mainHandler.removeCallbacks(refreshZoomDetailTask);
        mainHandler.postDelayed(refreshZoomDetailTask, 250L);
    };

    private final RfzGeoFenceController.FenceStateListener fenceStateListener = armedUids ->
            mainHandler.post(() -> updateArmedStyles(armedUids));

    public HkDroneMapController(
            MapView mapView,
            RfzGeoFenceController geoFenceController,
            FeatureSelectionListener selectionListener) {
        this.mapView = mapView;
        this.geoFenceController = geoFenceController;
        this.selectionListener = selectionListener;

        this.rootGroup = new DefaultMapGroup("HK Drone Map");
        this.rootGroup.setMetaBoolean("addToObjList", false);
        this.rootGroup.setVisible(true);

        this.rfzGroup = new DefaultMapGroup("CAD RFZ & Prohibition");
        this.helipadGroup = new DefaultMapGroup("HK Helipads");
        this.powerLineGroup = new DefaultMapGroup("Overhead Power Cables");
        this.powerTowerGroup = new DefaultMapGroup("Electrical Cable Towers");
        this.paraglidingGroup = new DefaultMapGroup("CAD Paragliding Areas");
        this.adsbGroup = new DefaultMapGroup("ADS-B Traffic (30 nm HK)");
        this.adsbTrackGroup = new DefaultMapGroup("ADS-B Flight Tracks");

        this.rfzGroup.setVisible(showRfz);
        this.helipadGroup.setVisible(showHelipads);
        this.powerLineGroup.setVisible(false);
        this.powerTowerGroup.setVisible(false);
        this.paraglidingGroup.setVisible(showParagliding);
        this.adsbGroup.setVisible(showAdsb);
        this.adsbTrackGroup.setVisible(showAdsb);

        this.rootGroup.addGroup(rfzGroup);
        this.rootGroup.addGroup(helipadGroup);
        this.rootGroup.addGroup(powerLineGroup);
        this.rootGroup.addGroup(powerTowerGroup);
        this.rootGroup.addGroup(paraglidingGroup);
        this.rootGroup.addGroup(adsbGroup);
        this.rootGroup.addGroup(adsbTrackGroup);

        mapView.getRootGroup().addGroup(rootGroup);
        this.mapOverlay = new DefaultMapGroupOverlay(mapView, rootGroup);
        mapView.getMapOverlayManager().addOverlay(mapOverlay);
        mapView.getMapEventDispatcher().addMapEventListener(MapEvent.ITEM_CLICK, itemClickListener);
        mapView.addOnMapMovedListener(mapMovedListener);

        if (geoFenceController != null) {
            geoFenceController.addListener(fenceStateListener);
        }
    }

    public void updateSnapshot(DroneMapSnapshot snapshot) {
        this.currentSnapshot = snapshot;
        mainHandler.post(() -> {
            if (disposed || snapshot == null) return;
            rebuildRfzLayer();
            rebuildHelipadsLayer();
            rebuildPowerLinesLayer();
            updatePowerGridVisibilityForZoom();
            rebuildParaglidingLayer();
        });
    }

    public boolean isMapVisible() { return mapVisible; }

    public void setMapVisible(boolean visible) {
        this.mapVisible = visible;
        mainHandler.post(() -> {
            if (disposed) return;
            rootGroup.setVisible(visible);
            if (visible) {
                rfzGroup.setVisible(showRfz);
                helipadGroup.setVisible(showHelipads);
                paraglidingGroup.setVisible(showParagliding);
                adsbGroup.setVisible(showAdsb);
                adsbTrackGroup.setVisible(showAdsb);
                if (showHelipads && currentSnapshot != null) rebuildHelipadsLayer();
                if (showPowerGrid && currentSnapshot != null) updatePowerGridVisibilityForZoom();
                if (showAdsb) {
                    rebuildAdsbLayer();
                    rebuildAdsbTracksLayer();
                }
            } else {
                rfzGroup.setVisible(false);
                helipadGroup.setVisible(false);
                powerLineGroup.setVisible(false);
                powerTowerGroup.setVisible(false);
                paraglidingGroup.setVisible(false);
                adsbGroup.setVisible(false);
                adsbTrackGroup.setVisible(false);
            }
        });
    }

    public boolean isShowRfz() { return showRfz; }
    public boolean isShowHelipads() { return showHelipads; }
    public boolean isShowPowerGrid() { return showPowerGrid; }
    public boolean isShowParagliding() { return showParagliding; }
    public boolean isShowAdsb() { return showAdsb; }

    public void updateAdsbSnapshot(AdsbSnapshot snapshot) {
        this.currentAdsbSnapshot = snapshot;
        if (snapshot != null) {
            adsbTrackHistory.recordSnapshot(snapshot.aircraft, snapshot.fetchedAtMs > 0 ? snapshot.fetchedAtMs : System.currentTimeMillis());
        }
        mainHandler.post(() -> {
            if (disposed) return;
            rebuildAdsbLayer();
            rebuildAdsbTracksLayer();
        });
    }

    public boolean toggleAdsbTrack(String uid) {
        boolean nowTracked = adsbTrackHistory.toggleTracking(uid);
        mainHandler.post(() -> {
            if (disposed) return;
            rebuildAdsbLayer();
            rebuildAdsbTracksLayer();
        });
        return nowTracked;
    }

    public boolean isAdsbTracked(String uid) {
        return adsbTrackHistory.isTracking(uid);
    }

    public int getTrackedAdsbCount() {
        return adsbTrackHistory.getTrackedCount();
    }

    public int getTrackedAdsbPointCount(String uid) {
        return adsbTrackHistory.getTrackPoints(uid).size();
    }

    public double getTrackedAdsbDistanceNm(String uid) {
        return adsbTrackHistory.getTrackDistanceNm(uid);
    }

    public AdsbAircraft getLastKnownAdsbAircraft(String uid) {
        return adsbTrackHistory.getLastKnownAircraft(uid);
    }

    public int clearAllAdsbTracks() {
        int cleared = adsbTrackHistory.clearAllTracked();
        mainHandler.post(() -> {
            if (disposed) return;
            rebuildAdsbLayer();
            rebuildAdsbTracksLayer();
        });
        return cleared;
    }

    public void setShowAdsb(boolean visible) {
        this.showAdsb = visible;
        mainHandler.post(() -> {
            if (disposed) return;
            boolean effective = visible && mapVisible;
            adsbGroup.setVisible(effective);
            adsbTrackGroup.setVisible(effective);
            if (effective) {
                rebuildAdsbLayer();
                rebuildAdsbTracksLayer();
            } else {
                adsbGroup.clearItems();
                adsbTrackGroup.clearItems();
            }
        });
    }

    public void setShowRfz(boolean visible) {
        this.showRfz = visible;
        mainHandler.post(() -> {
            if (disposed) return;
            boolean effective = visible && mapVisible;
            rfzGroup.setVisible(effective);
            if (effective && rfzShapesByUid.isEmpty() && currentSnapshot != null) {
                rebuildRfzLayer();
            }
        });
    }

    public void setShowHelipads(boolean visible) {
        this.showHelipads = visible;
        mainHandler.post(() -> {
            if (disposed) return;
            boolean effective = visible && mapVisible;
            helipadGroup.setVisible(effective);
            if (effective && currentSnapshot != null) {
                rebuildHelipadsLayer();
            } else if (!effective) {
                helipadGroup.clearItems();
            }
        });
    }

    public void setShowPowerGrid(boolean visible) {
        this.showPowerGrid = visible;
        mainHandler.post(() -> {
            if (disposed) return;
            boolean effective = visible && mapVisible;
            if (effective && currentSnapshot != null) {
                if (powerLineGroup.getItemCount() == 0) {
                    rebuildPowerLinesLayer();
                }
                updatePowerGridVisibilityForZoom();
            } else if (!effective) {
                powerLineGroup.setVisible(false);
                powerTowerGroup.setVisible(false);
                powerTowerGroup.clearItems();
            }
        });
    }

    public void setShowParagliding(boolean visible) {
        this.showParagliding = visible;
        mainHandler.post(() -> {
            if (disposed) return;
            boolean effective = visible && mapVisible;
            paraglidingGroup.setVisible(effective);
            if (effective && paraglidingGroup.getItemCount() == 0 && currentSnapshot != null) {
                rebuildParaglidingLayer();
            }
        });
    }

    public Shape getGeofenceableShape(String uid) {
        return geofenceableShapesByUid.get(uid);
    }

    public boolean toggleGeoFenceForUid(String uid) {
        if (geoFenceController == null || uid == null) return false;
        if (geoFenceController.isArmed(uid)) {
            geoFenceController.disarmUid(uid);
            return false;
        }
        Shape shape = geofenceableShapesByUid.get(uid);
        if (shape == null) return false;
        if (uid.startsWith("hkdm-rfz-") || RfzZone.PROHIBITION_UID.equals(uid)) {
            if (!showRfz) setShowRfz(true);
        } else if (uid.startsWith("hkdm-pg-")) {
            if (!showParagliding) setShowParagliding(true);
        }
        return geoFenceController.armShape(shape);
    }

    public boolean armProhibitionCircle() {
        if (!showRfz) setShowRfz(true);
        Shape s = geofenceableShapesByUid.get(RfzZone.PROHIBITION_UID);
        if (s == null && currentSnapshot != null) {
            rebuildRfzLayer();
            s = geofenceableShapesByUid.get(RfzZone.PROHIBITION_UID);
        }
        return s != null && geoFenceController.armShape(s);
    }

    public int armNearbyRfzs(double radiusKm) {
        if (currentSnapshot == null || geoFenceController == null) return 0;
        if (!showRfz) setShowRfz(true);
        if (rfzShapesByUid.isEmpty()) rebuildRfzLayer();

        geoFenceController.disarmAllPluginFences();
        GeoPoint ref = getReferenceLocation();
        double radiusMeters = radiusKm * 1000.0;
        List<Shape> toArm = new ArrayList<>();
        for (RfzZone zone : currentSnapshot.rfzZones) {
            double distM = zone.center.distanceMetersTo(ref.getLatitude(), ref.getLongitude());
            if (distM <= radiusMeters + zone.radiusMeters) {
                Shape s = rfzShapesByUid.get(zone.uid);
                if (s != null) toArm.add(s);
            }
        }
        return geoFenceController.armShapes(toArm);
    }

    public int armAllRfzs() {
        if (currentSnapshot == null || geoFenceController == null) return 0;
        if (!showRfz) setShowRfz(true);
        if (rfzShapesByUid.isEmpty()) rebuildRfzLayer();
        return geoFenceController.armShapes(rfzShapesByUid.values());
    }

    public int disarmAllGeoFences() {
        return geoFenceController != null ? geoFenceController.disarmAllPluginFences() : 0;
    }

    public GeoPoint getReferenceLocation() {
        try {
            Marker self = mapView.getSelfMarker();
            if (self != null && self.getPoint() != null && self.getPoint().isValid()) {
                double lat = self.getPoint().getLatitude();
                double lon = self.getPoint().getLongitude();
                if (lat >= 21.8 && lat <= 22.8 && lon >= 113.5 && lon <= 114.8) {
                    return self.getPoint();
                }
            }
        } catch (Exception ignored) {}
        GeoPointMetaData center = mapView.getCenterPoint();
        if (center != null && center.get() != null && center.get().isValid()) {
            return center.get();
        }
        return new GeoPoint(22.3193, 114.1694); // Hong Kong center
    }

    public void panTo(double lat, double lon, double targetGsdMpp) {
        if (disposed) return;
        mainHandler.post(() -> {
            if (disposed) return;
            GeoPoint pt = new GeoPoint(lat, lon);
            CameraController.Programmatic.panTo(mapView.getRenderer3(), pt, true);
            if (targetGsdMpp > 0) {
                CameraController.Programmatic.zoomTo(mapView.getRenderer3(), targetGsdMpp, true);
            }
        });
    }

    public void panToHongKongOverview() {
        if (disposed) return;
        mainHandler.post(() -> {
            if (disposed) return;
            GeoPoint[] bounds = new GeoPoint[] {
                    new GeoPoint(22.15, 113.82),
                    new GeoPoint(22.56, 114.44)
            };
            int wPad = (int) (mapView.getWidth() * 0.62);
            int hPad = (int) (mapView.getHeight() * 0.85);
            ATAKUtilities.scaleToFit(mapView, bounds, Math.max(200, wPad), Math.max(200, hPad));
        });
    }

    private void rebuildRfzLayer() {
        if (disposed || currentSnapshot == null) return;
        rfzGroup.clearItems();
        rfzShapesByUid.clear();

        // Keep paragliding shapes in geofenceableShapesByUid while clearing old RFZ entries
        List<String> toRemove = new ArrayList<>();
        for (String key : geofenceableShapesByUid.keySet()) {
            if (key.startsWith("hkdm-rfz-") || RfzZone.PROHIBITION_UID.equals(key)) {
                toRemove.add(key);
            }
        }
        for (String k : toRemove) geofenceableShapesByUid.remove(k);

        Set<String> armed = geoFenceController != null
                ? geoFenceController.getArmedUids()
                : java.util.Collections.emptySet();

        for (RfzZone zone : currentSnapshot.rfzZones) {
            boolean isArmed = armed.contains(zone.uid);
            if (zone.isProhibitionCircle()) {
                try {
                    DrawingCircle circle = new DrawingCircle(mapView, zone.uid);
                    circle.setTitle(zone.name);
                    circle.setCenterPoint(GeoPointMetaData.wrap(
                            new GeoPoint(zone.center.lat, zone.center.lon)));
                    circle.setRadius(zone.radiusMeters);
                    circle.setStrokeColor(isArmed ? 0xFFFACC15 : 0xFFE53935);
                    circle.setFillColor(isArmed ? 0x55F97316 : 0x38E53935);
                    circle.setStrokeWeight(isArmed ? 3.5 : 1.8);
                    circle.setMovable(false);
                    circle.setEditable(false);
                    circle.setClickable(true);
                    circle.setCenterPointVisible(false);
                    circle.setMetaBoolean("archive", false);
                    circle.removeMetaData("labels_on");
                    circle.toggleMetaData("labels_on", false);
                    circle.setMetaString(META_KIND, KIND_RFZ);
                    circle.setMetaString(META_TARGET_UID, zone.uid);
                    rfzGroup.addItem(circle);
                    suppressCircleLabelsAndBindClick(circle, KIND_RFZ, zone.uid);
                    rfzShapesByUid.put(zone.uid, circle);
                    geofenceableShapesByUid.put(zone.uid, circle);
                } catch (Exception e) {
                    Log.e(TAG, "Error rendering Prohibition Circle", e);
                }
            } else {
                if (zone.vertices.size() < 3) continue;
                try {
                    DrawingShape shape = new DrawingShape(mapView, rfzGroup, zone.uid);
                    shape.setTitle(zone.name);
                    shape.setClosed(true);
                    GeoPointMetaData[] pts = new GeoPointMetaData[zone.vertices.size()];
                    for (int i = 0; i < zone.vertices.size(); i++) {
                        LatLon ll = zone.vertices.get(i);
                        pts[i] = GeoPointMetaData.wrap(new GeoPoint(ll.lat, ll.lon));
                    }
                    shape.setPoints(pts);
                    shape.setStrokeColor(isArmed ? 0xFFFACC15 : 0xFFE53935);
                    shape.setFillColor(isArmed ? 0x55F97316 : 0x38E53935);
                    shape.setStrokeWeight(isArmed ? 3.5 : 1.8);
                    shape.setMovable(false);
                    shape.setEditable(false);
                    shape.setClickable(true);
                    shape.setMetaBoolean("archive", false);
                    shape.setMetaBoolean("ignoreMenu", true);
                    shape.setMetaString(META_KIND, KIND_RFZ);
                    shape.setMetaString(META_TARGET_UID, zone.uid);
                    rfzGroup.addItem(shape);
                    suppressShapeLabels(shape);
                    rfzShapesByUid.put(zone.uid, shape);
                    geofenceableShapesByUid.put(zone.uid, shape);
                } catch (Exception e) {
                    Log.w(TAG, "Error rendering RFZ polygon " + zone.name + ": " + e.getMessage());
                }
            }
        }
        rfzGroup.setVisible(showRfz);
        Log.i(TAG, "Rendered " + rfzShapesByUid.size() + " RFZ/Prohibition shapes on ATAK map");
    }

    private void rebuildHelipadsLayer() {
        if (disposed || currentSnapshot == null) return;
        helipadGroup.clearItems();
        if (!mapVisible || !showHelipads) return;

        double mpp = mapView.getMapResolution();
        if (mpp > HELIPAD_MAX_RESOLUTION_MPP) {
            return;
        }

        GeoBounds bounds = mapView.getBounds();
        if (bounds == null) return;
        double north = bounds.getNorth();
        double south = bounds.getSouth();
        double east = bounds.getEast();
        double west = bounds.getWest();

        com.atakmap.coremap.maps.assets.Icon heliIcon = iconFactory.getHelipadIcon(false);
        for (HelipadItem pad : currentSnapshot.helipads) {
            if (pad.lat < south || pad.lat > north || pad.lon < west || pad.lon > east) {
                continue;
            }
            Marker m = new Marker(new GeoPoint(pad.lat, pad.lon, pad.getElevationMeters()), pad.uid);
            String label = pad.localCode.isEmpty() ? pad.name : (pad.localCode + " · " + pad.name);
            m.setTitle(label);
            m.setType("u-d-hkdm-helipad");
            m.setMetaBoolean("adapt_marker_icon", false);
            m.setIcon(heliIcon);
            m.setShowLabel(false);
            m.setClickable(true);
            m.setMetaBoolean("ignoreMenu", true);
            m.setMetaBoolean("nevercot", true);
            m.setMetaBoolean("archive", false);
            m.setMetaBoolean("movable", false);
            m.setMetaString(META_KIND, KIND_HELIPAD);
            m.setMetaString(META_TARGET_UID, pad.uid);
            helipadGroup.addItem(m);
        }
        helipadGroup.setVisible(showHelipads);
    }

    private void rebuildPowerLinesLayer() {
        if (disposed || currentSnapshot == null) return;
        powerLineGroup.clearItems();
        if (!showPowerGrid) return;

        for (PowerLineItem line : currentSnapshot.powerLines) {
            if (line.points.size() < 2) continue;
            try {
                DrawingShape poly = new DrawingShape(mapView, powerLineGroup, line.uid);
                poly.setTitle(line.getDisplayTitle());
                poly.setClosed(false);
                GeoPointMetaData[] pts = new GeoPointMetaData[line.points.size()];
                for (int i = 0; i < line.points.size(); i++) {
                    LatLon ll = line.points.get(i);
                    pts[i] = GeoPointMetaData.wrap(new GeoPoint(ll.lat, ll.lon));
                }
                poly.setPoints(pts);
                int strokeColor;
                double strokeWidth;
                if (line.tier == PowerLineItem.VoltageTier.ULTRA_HIGH_400KV) {
                    strokeColor = 0xFFFF5722; // 400 kV deep orange-red
                    strokeWidth = 3.2;
                } else if (line.tier == PowerLineItem.VoltageTier.HIGH_132KV) {
                    strokeColor = 0xFFFF9800; // 132 kV orange
                    strokeWidth = 2.4;
                } else {
                    strokeColor = 0xFFFACC15; // lower / minor yellow
                    strokeWidth = 1.7;
                }
                poly.setStrokeColor(strokeColor);
                poly.setStrokeWeight(strokeWidth);
                poly.setMovable(false);
                poly.setEditable(false);
                poly.setClickable(true);
                poly.setMetaBoolean("archive", false);
                poly.setMetaBoolean("ignoreMenu", true);
                poly.setMetaString(META_KIND, KIND_POWER_LINE);
                poly.setMetaString(META_TARGET_UID, line.uid);
                powerLineGroup.addItem(poly);
                suppressShapeLabels(poly);
            } catch (Exception e) {
                Log.w(TAG, "Error rendering power line " + line.uid + ": " + e.getMessage());
            }
        }
        powerLineGroup.setVisible(showPowerGrid && mapView.getMapResolution() <= TOWER_MAX_RESOLUTION_MPP);
    }

    private void updatePowerGridVisibilityForZoom() {
        if (disposed) return;
        boolean showDetail = mapVisible && showPowerGrid && mapView.getMapResolution() <= TOWER_MAX_RESOLUTION_MPP;
        powerLineGroup.setVisible(showDetail);
        if (!showDetail) {
            powerTowerGroup.clearItems();
            powerTowerGroup.setVisible(false);
            return;
        }
        rebuildVisibleTowers();
    }

    private void rebuildVisibleTowers() {
        if (disposed || currentSnapshot == null) return;
        powerTowerGroup.clearItems();
        if (!showPowerGrid) return;

        double mpp = mapView.getMapResolution();
        if (mpp > TOWER_MAX_RESOLUTION_MPP) {
            // Zoomed out beyond zoom level 17 — hide both cables and towers
            powerLineGroup.setVisible(false);
            powerTowerGroup.setVisible(false);
            return;
        }

        GeoBounds bounds = mapView.getBounds();
        if (bounds == null) return;
        double north = bounds.getNorth();
        double south = bounds.getSouth();
        double east = bounds.getEast();
        double west = bounds.getWest();

        com.atakmap.coremap.maps.assets.Icon towerIcon = iconFactory.getTowerIcon(false);
        int added = 0;
        for (PowerTowerItem tower : currentSnapshot.powerTowers) {
            if (tower.lat >= south && tower.lat <= north && tower.lon >= west && tower.lon <= east) {
                Marker m = new Marker(new GeoPoint(tower.lat, tower.lon), tower.uid);
                m.setTitle(tower.getDisplayTitle());
                m.setType("u-d-hkdm-tower");
                m.setMetaBoolean("adapt_marker_icon", false);
                m.setIcon(towerIcon);
                m.setShowLabel(false);
                m.setClickable(true);
                m.setMetaBoolean("ignoreMenu", true);
                m.setMetaBoolean("nevercot", true);
                m.setMetaBoolean("archive", false);
                m.setMetaBoolean("movable", false);
                m.setMetaString(META_KIND, KIND_POWER_TOWER);
                m.setMetaString(META_TARGET_UID, tower.uid);
                powerTowerGroup.addItem(m);
                added++;
                if (added >= MAX_VISIBLE_TOWERS) break;
            }
        }
        powerTowerGroup.setVisible(showPowerGrid);
    }

    private void rebuildParaglidingLayer() {
        if (disposed || currentSnapshot == null) return;
        paraglidingGroup.clearItems();
        if (!showParagliding) return;

        Set<String> armed = geoFenceController != null
                ? geoFenceController.getArmedUids()
                : java.util.Collections.emptySet();

        for (ParaglidingArea area : currentSnapshot.paraglidingAreas) {
            if (area.vertices.size() < 3) continue;
            boolean isArmed = armed.contains(area.uid);
            try {
                DrawingShape shape = new DrawingShape(mapView, paraglidingGroup, area.uid);
                shape.setTitle(area.getDisplayName() + " (" + area.operatingAltitude + ")");
                shape.setClosed(true);
                GeoPointMetaData[] pts = new GeoPointMetaData[area.vertices.size()];
                for (int i = 0; i < area.vertices.size(); i++) {
                    LatLon ll = area.vertices.get(i);
                    pts[i] = GeoPointMetaData.wrap(new GeoPoint(ll.lat, ll.lon));
                }
                shape.setPoints(pts);
                shape.setStrokeColor(isArmed ? 0xFFFACC15 : 0xFF00E5FF);
                shape.setFillColor(isArmed ? 0x4DF97316 : 0x3800BCD4);
                shape.setStrokeWeight(isArmed ? 3.5 : 2.4);
                shape.setMovable(false);
                shape.setEditable(false);
                shape.setClickable(true);
                shape.setMetaBoolean("archive", false);
                shape.setMetaBoolean("ignoreMenu", true);
                shape.setMetaString(META_KIND, KIND_PARAGLIDING);
                shape.setMetaString(META_TARGET_UID, area.uid);
                paraglidingGroup.addItem(shape);
                suppressShapeLabels(shape);
                geofenceableShapesByUid.put(area.uid, shape);

                Marker badge = new Marker(
                        new GeoPoint(area.center.lat, area.center.lon),
                        area.uid + "-badge");
                badge.setTitle(area.nameEn + " · " + area.operatingAltitude);
                badge.setType("u-d-hkdm-paragliding");
                badge.setMetaBoolean("adapt_marker_icon", false);
                badge.setIcon(iconFactory.getParaglidingBadgeIcon(area.operatingAltitude, isArmed));
                badge.setShowLabel(false);
                badge.setClickable(true);
                badge.setMetaBoolean("ignoreMenu", true);
                badge.setMetaBoolean("nevercot", true);
                badge.setMetaBoolean("archive", false);
                badge.setMetaBoolean("movable", false);
                badge.setMetaString(META_KIND, KIND_PARAGLIDING);
                badge.setMetaString(META_TARGET_UID, area.uid);
                paraglidingGroup.addItem(badge);
            } catch (Exception e) {
                Log.w(TAG, "Error rendering Paragliding area " + area.nameEn, e);
            }
        }
        paraglidingGroup.setVisible(showParagliding);
    }

    private void rebuildAdsbLayer() {
        if (disposed) return;
        adsbGroup.clearItems();
        if (!mapVisible || !showAdsb) return;

        // Subtle label-free 30 nm coverage boundary around Hong Kong (22.3193 N, 114.1694 E)
        try {
            DrawingCircle rangeRing = new DrawingCircle(mapView, UID_ADSB_RANGE_RING);
            rangeRing.setTitle("ADS-B 30 nm Coverage");
            rangeRing.setCenterPoint(GeoPointMetaData.wrap(
                    new GeoPoint(AdsbAircraft.HK_CENTER_LAT, AdsbAircraft.HK_CENTER_LON)));
            rangeRing.setRadius(AdsbAircraft.DEFAULT_RADIUS_NM * AdsbAircraft.METERS_PER_NM);
            rangeRing.setStrokeColor(0x66A3E635);
            rangeRing.setFillColor(0x00000000);
            rangeRing.setStrokeWeight(1.5);
            rangeRing.setMovable(false);
            rangeRing.setEditable(false);
            rangeRing.setClickable(false);
            rangeRing.setCenterPointVisible(false);
            rangeRing.setMetaBoolean("archive", false);
            rangeRing.setMetaBoolean("ignoreMenu", true);
            rangeRing.removeMetaData("labels_on");
            rangeRing.toggleMetaData("labels_on", false);
            adsbGroup.addItem(rangeRing);
            Marker cm = rangeRing.getCenterMarker();
            if (cm != null) { cm.setShowLabel(false); cm.setVisible(false); }
            Marker rm = rangeRing.getRadiusMarker();
            if (rm != null) { rm.setShowLabel(false); rm.setVisible(false); }
            for (Circle ring : rangeRing.getRings()) {
                ring.showLabel(false);
                ring.removeMetaData("labels_on");
                ring.setClickable(false);
            }
        } catch (Exception e) {
            Log.w(TAG, "Error rendering 30 nm ADS-B range ring", e);
        }

        if (currentAdsbSnapshot == null) return;
        for (AdsbAircraft ac : currentAdsbSnapshot.aircraft) {
            if (ac.onGround) continue;
            Marker m = new Marker(new GeoPoint(ac.lat, ac.lon, ac.getAltitudeMeters()), ac.uid);
            m.setTitle(ac.getDisplayLabel());
            m.setType(ac.isGfs() ? "u-d-hkdm-adsb-gfs" : "u-d-hkdm-adsb");
            m.setMetaBoolean("adapt_marker_icon", false);
            if (ac.isGfs()) {
                m.setIcon(iconFactory.getGfsAircraftIcon(ac.getGfsAirframeType(), ac.onGround));
            } else {
                m.setIcon(iconFactory.getAdsbAircraftIcon(ac.isHelicopter(), ac.isLowAltitude(), ac.onGround));
            }
            m.setShowLabel(false);
            m.setClickable(true);
            boolean isTracked = adsbTrackHistory.isTracking(ac.uid);
            m.setZOrder(isTracked ? -4.5 : (ac.isGfs() ? -4.0 : (ac.isLowAltitude() ? -3.0 : -2.0)));
            if (!Double.isNaN(ac.trackDeg)) {
                m.setStyle(m.getStyle()
                        | Marker.STYLE_ROTATE_HEADING_MASK
                        | Marker.STYLE_ROTATE_HEADING_NOARROW_MASK);
                m.setTrack(ac.trackDeg, Double.isNaN(ac.groundSpeedKt) ? 0.0 : ac.groundSpeedKt * 0.514444);
            }
            m.setMetaBoolean("ignoreMenu", true);
            m.setMetaBoolean("nevercot", true);
            m.setMetaBoolean("archive", false);
            m.setMetaBoolean("movable", false);
            m.setMetaString(META_KIND, KIND_ADSB);
            m.setMetaString(META_TARGET_UID, ac.uid);
            adsbGroup.addItem(m);
        }
        adsbGroup.setVisible(showAdsb);
    }

    private void rebuildAdsbTracksLayer() {
        if (disposed) return;
        adsbTrackGroup.clearItems();
        if (!mapVisible || !showAdsb) return;

        Set<String> tracked = adsbTrackHistory.getTrackedUids();
        if (tracked.isEmpty()) return;

        for (String uid : tracked) {
            List<LatLon> pts = adsbTrackHistory.getTrackPoints(uid);
            if (pts.size() < 2) continue;
            AdsbAircraft ac = currentAdsbSnapshot != null ? currentAdsbSnapshot.findByUid(uid) : null;
            if (ac == null) {
                ac = adsbTrackHistory.getLastKnownAircraft(uid);
            }
            try {
                DrawingShape track = new DrawingShape(mapView, adsbTrackGroup, uid + "-track");
                track.setTitle((ac != null ? ac.getDisplayLabel() : uid) + " Track");
                track.setClosed(false);
                GeoPointMetaData[] gp = new GeoPointMetaData[pts.size()];
                for (int i = 0; i < pts.size(); i++) {
                    LatLon ll = pts.get(i);
                    gp[i] = GeoPointMetaData.wrap(new GeoPoint(ll.lat, ll.lon));
                }
                track.setPoints(gp);

                int strokeColor;
                double strokeWidth;
                if (ac != null && ac.isGfs()) {
                    strokeColor = 0xFFFACC15; // HK GFS: bright SAR yellow
                    strokeWidth = 3.4;
                } else if (ac != null && ac.isLowAltitude()) {
                    strokeColor = 0xFFF97316; // Low / unknown altitude: orange
                    strokeWidth = 2.8;
                } else {
                    strokeColor = 0xFF38BDF8; // High altitude: crisp tactical cyan
                    strokeWidth = 2.4;
                }
                track.setStrokeColor(strokeColor);
                track.setStrokeWeight(strokeWidth);
                track.setMovable(false);
                track.setEditable(false);
                track.setClickable(true);
                track.setMetaBoolean("archive", false);
                track.setMetaBoolean("ignoreMenu", true);
                track.setMetaString(META_KIND, KIND_ADSB);
                track.setMetaString(META_TARGET_UID, uid);
                adsbTrackGroup.addItem(track);
                suppressShapeLabels(track);
            } catch (Exception e) {
                Log.w(TAG, "Error rendering ADS-B flight track for " + uid + ": " + e.getMessage());
            }
        }
        adsbTrackGroup.setVisible(mapVisible && showAdsb);
    }

    private void updateArmedStyles(Set<String> armedUids) {
        if (disposed) return;
        for (Map.Entry<String, Shape> entry : geofenceableShapesByUid.entrySet()) {
            String uid = entry.getKey();
            Shape shape = entry.getValue();
            boolean isArmed = armedUids.contains(uid);
            if (RfzZone.PROHIBITION_UID.equals(uid)) {
                shape.setStrokeColor(isArmed ? 0xFFFACC15 : 0xFFE53935);
                shape.setFillColor(isArmed ? 0x55F97316 : 0x38E53935);
                shape.setStrokeWeight(isArmed ? 3.5 : 1.8);
                if (shape instanceof DrawingCircle) {
                    suppressCircleLabelsAndBindClick((DrawingCircle) shape, KIND_RFZ, uid);
                }
            } else if (uid.startsWith("hkdm-pg-")) {
                shape.setStrokeColor(isArmed ? 0xFFFACC15 : 0xFF00E5FF);
                shape.setFillColor(isArmed ? 0x4DF97316 : 0x3800BCD4);
                shape.setStrokeWeight(isArmed ? 3.5 : 2.4);
                if (shape instanceof DrawingShape) suppressShapeLabels((DrawingShape) shape);
            } else {
                shape.setStrokeColor(isArmed ? 0xFFFACC15 : 0xFFE53935);
                shape.setFillColor(isArmed ? 0x55F97316 : 0x38E53935);
                shape.setStrokeWeight(isArmed ? 3.5 : 1.8);
                if (shape instanceof DrawingShape) suppressShapeLabels((DrawingShape) shape);
            }
        }
    }

    /**
     * Suppresses all map labels and auto-generated center dot markers on a DrawingShape.
     * Note: ATAK's Polyline checks hasMetaValue("labels_on"), so the key must be removed.
     */
    private static void suppressShapeLabels(DrawingShape shape) {
        if (shape == null) return;
        shape.removeMetaData("labels_on");
        shape.toggleMetaData("labels_on", false);
        shape.setLineLabel("");
        Marker sm = shape.getShapeMarker();
        if (sm != null) {
            sm.setShowLabel(false);
            sm.setVisible(false);
            sm.setClickable(false);
        }
    }

    /**
     * Suppresses ring distance labels & center dot on a DrawingCircle and binds ring taps
     * to our side-pane Feature Inspector.
     */
    private static void suppressCircleLabelsAndBindClick(DrawingCircle circle, String kind, String uid) {
        if (circle == null) return;
        circle.setCenterPointVisible(false);
        circle.removeMetaData("labels_on");
        circle.toggleMetaData("labels_on", false);
        circle.setMetaBoolean("ignoreMenu", true);
        Marker cm = circle.getCenterMarker();
        if (cm != null) {
            cm.setShowLabel(false);
            cm.setVisible(false);
        }
        Marker rm = circle.getRadiusMarker();
        if (rm != null) {
            rm.setShowLabel(false);
            rm.setVisible(false);
        }
        for (Circle ring : circle.getRings()) {
            ring.showLabel(false);
            ring.removeMetaData("labels_on");
            ring.setClickable(true);
            ring.setMetaBoolean("ignoreMenu", true);
            ring.setMetaString(META_KIND, kind);
            ring.setMetaString(META_TARGET_UID, uid);
        }
    }

    public void dispose() {
        disposed = true;
        mainHandler.removeCallbacksAndMessages(null);
        if (geoFenceController != null) {
            geoFenceController.removeListener(fenceStateListener);
        }
        mapView.removeOnMapMovedListener(mapMovedListener);
        mapView.getMapEventDispatcher().removeMapEventListener(MapEvent.ITEM_CLICK, itemClickListener);
        mapView.getMapOverlayManager().removeOverlay(mapOverlay);
        rootGroup.clearItems();
        mapView.getRootGroup().removeGroup(rootGroup);
        rfzShapesByUid.clear();
        geofenceableShapesByUid.clear();
        adsbTrackHistory.clearAll();
    }
}
