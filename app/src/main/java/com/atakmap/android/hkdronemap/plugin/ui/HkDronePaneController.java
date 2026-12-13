package com.atakmap.android.hkdronemap.plugin.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.atak.plugins.impl.PluginLayoutInflater;
import com.atakmap.android.hkdronemap.plugin.R;
import com.atakmap.android.hkdronemap.plugin.data.HkDroneRepository;
import com.atakmap.android.hkdronemap.plugin.map.HkDroneMapController;
import com.atakmap.android.hkdronemap.plugin.map.RfzGeoFenceController;
import com.atakmap.android.hkdronemap.plugin.model.AdsbAircraft;
import com.atakmap.android.hkdronemap.plugin.model.AdsbSnapshot;
import com.atakmap.android.hkdronemap.plugin.model.DaylightStatus;
import com.atakmap.android.hkdronemap.plugin.model.DroneMapSnapshot;
import com.atakmap.android.hkdronemap.plugin.model.HelipadItem;
import com.atakmap.android.hkdronemap.plugin.model.ParaglidingArea;
import com.atakmap.android.hkdronemap.plugin.model.PowerLineItem;
import com.atakmap.android.hkdronemap.plugin.model.PowerTowerItem;
import com.atakmap.android.hkdronemap.plugin.model.RfzZone;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Set;

/**
 * Controls the HK Drone Map side-pane UI:
 *  - Pinned HKO Sunrise/Sunset Greenlight & Yellow Warning banner
 *  - Four modular map layer toggles (RFZ+Prohibition, Helipads, Power Cables/Towers, Paragliding)
 *  - Direct native ATAK Geofence quick actions
 *  - Feature inspector & quick search
 */
public final class HkDronePaneController {

    private final Context pluginContext;
    private final HkDroneRepository repository;
    private final HkDroneMapController mapController;
    private final RfzGeoFenceController geoFenceController;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final View rootView;
    private final ScrollView paneScroll;

    private final LinearLayout daylightBanner;
    private final View daylightDot;
    private final TextView daylightHeadline;

    private final TextView syncStatusText;
    private final TextView syncSubText;
    private final Button btnRefresh;
    private final Button btnToggleMap;
    private final TextView layersSummaryText;
    private final TextView adsbCountText;
    private final Button btnClearAdsbTracks;
    private final TextView geofenceArmedBadge;

    private final Button btnLayerRfz;
    private final Button btnLayerHelipads;
    private final Button btnLayerPower;
    private final Button btnLayerParagliding;
    private final Button btnLayerAdsb;
    private final LinearLayout adsbKeyRow;
    private final EditText adsbApiKeyInput;

    private final Switch switchArmAll;
    private final Switch switchArmNearby;
    private boolean updatingFenceSwitches = false;

    private final TextView inspectorCategory;
    private final TextView inspectorTitle;
    private final TextView inspectorDetails;
    private final Button btnInspectorZoom;
    private final Button btnInspectorTrack;
    private final Button btnInspectorGeofence;
    private final Button btnInspectorAtakEdit;

    private DroneMapSnapshot latestSnapshot;
    private AdsbSnapshot latestAdsbSnapshot;
    private String selectedKind;
    private String selectedUid;
    private double selectedLat = RfzZone.PROHIBITION_CENTER_LAT;
    private double selectedLon = RfzZone.PROHIBITION_CENTER_LON;
    private double selectedZoomMpp = 12.0;

    private final RfzGeoFenceController.FenceStateListener fenceListener = armed ->
            mainHandler.post(() -> updateArmedUi(armed));

    public HkDronePaneController(
            Context pluginContext,
            HkDroneRepository repository,
            HkDroneMapController mapController,
            RfzGeoFenceController geoFenceController) {
        this.pluginContext = pluginContext;
        this.repository = repository;
        this.mapController = mapController;
        this.geoFenceController = geoFenceController;

        this.rootView = PluginLayoutInflater.inflate(pluginContext, R.layout.main_layout, null);
        this.paneScroll = rootView.findViewById(R.id.pane_scroll);

        daylightBanner = rootView.findViewById(R.id.daylight_banner);
        daylightDot = rootView.findViewById(R.id.daylight_dot);
        daylightHeadline = rootView.findViewById(R.id.daylight_headline);

        syncStatusText = rootView.findViewById(R.id.sync_status_text);
        syncSubText = rootView.findViewById(R.id.sync_sub_text);
        btnRefresh = rootView.findViewById(R.id.btn_refresh);
        btnToggleMap = rootView.findViewById(R.id.btn_toggle_map);
        layersSummaryText = rootView.findViewById(R.id.layers_summary_text);
        adsbCountText = rootView.findViewById(R.id.adsb_count_text);
        btnClearAdsbTracks = rootView.findViewById(R.id.btn_clear_adsb_tracks);
        geofenceArmedBadge = rootView.findViewById(R.id.geofence_armed_badge);

        btnLayerRfz = rootView.findViewById(R.id.btn_layer_rfz);
        btnLayerHelipads = rootView.findViewById(R.id.btn_layer_helipads);
        btnLayerPower = rootView.findViewById(R.id.btn_layer_power);
        btnLayerParagliding = rootView.findViewById(R.id.btn_layer_paragliding);
        btnLayerAdsb = rootView.findViewById(R.id.btn_layer_adsb);
        adsbKeyRow = rootView.findViewById(R.id.adsb_key_row);
        adsbApiKeyInput = rootView.findViewById(R.id.adsb_api_key_input);

        switchArmAll = rootView.findViewById(R.id.switch_arm_all);
        switchArmNearby = rootView.findViewById(R.id.switch_arm_nearby);

        inspectorCategory = rootView.findViewById(R.id.inspector_category);
        inspectorTitle = rootView.findViewById(R.id.inspector_title);
        inspectorDetails = rootView.findViewById(R.id.inspector_details);
        btnInspectorZoom = rootView.findViewById(R.id.btn_inspector_zoom);
        btnInspectorTrack = rootView.findViewById(R.id.btn_inspector_track);
        btnInspectorGeofence = rootView.findViewById(R.id.btn_inspector_geofence);
        btnInspectorAtakEdit = rootView.findViewById(R.id.btn_inspector_atak_edit);

        wireControls();

        if (geoFenceController != null) {
            geoFenceController.addListener(fenceListener);
            updateArmedUi(geoFenceController.getArmedUids());
        }
    }

    public View getRootView() {
        return rootView;
    }

    private void wireControls() {
        adsbApiKeyInput.setText(repository.getAirplanesLiveApiKey());
        refreshLayerChipStyles();

        btnToggleMap.setOnClickListener(v -> {
            boolean next = !mapController.isMapVisible();
            if (next && !anyLayerEnabled()) {
                // Turning Map ON when every individual layer was OFF restores all 5 layers
                mapController.setShowRfz(true);
                mapController.setShowHelipads(true);
                mapController.setShowPowerGrid(true);
                mapController.setShowParagliding(true);
                mapController.setShowAdsb(true);
            }
            mapController.setMapVisible(next);
            repository.setAdsbPollingEnabled(next && mapController.isShowAdsb());
            refreshLayerChipStyles();
            if (next && mapController.isShowAdsb()) {
                adsbCountText.setText("Fetching live ADS-B (30 nm HK)...");
            } else if (!next) {
                adsbCountText.setText("Map overlay OFF · tap Map: ON to show layers");
            }
        });

        btnLayerRfz.setOnClickListener(v -> {
            boolean next = !mapController.isShowRfz();
            if (next && !mapController.isMapVisible()) mapController.setMapVisible(true);
            mapController.setShowRfz(next);
            refreshLayerChipStyles();
        });

        btnLayerHelipads.setOnClickListener(v -> {
            boolean next = !mapController.isShowHelipads();
            if (next && !mapController.isMapVisible()) mapController.setMapVisible(true);
            mapController.setShowHelipads(next);
            refreshLayerChipStyles();
        });

        btnLayerPower.setOnClickListener(v -> {
            boolean next = !mapController.isShowPowerGrid();
            if (next && !mapController.isMapVisible()) mapController.setMapVisible(true);
            mapController.setShowPowerGrid(next);
            refreshLayerChipStyles();
        });

        btnLayerParagliding.setOnClickListener(v -> {
            boolean next = !mapController.isShowParagliding();
            if (next && !mapController.isMapVisible()) mapController.setMapVisible(true);
            mapController.setShowParagliding(next);
            refreshLayerChipStyles();
        });

        btnLayerAdsb.setOnClickListener(v -> {
            boolean next = !mapController.isShowAdsb();
            if (next && !mapController.isMapVisible()) mapController.setMapVisible(true);
            mapController.setShowAdsb(next);
            repository.setAdsbPollingEnabled(next && mapController.isMapVisible());
            refreshLayerChipStyles();
            if (next) {
                adsbCountText.setText("Fetching live ADS-B (30 nm HK)...");
            } else {
                adsbCountText.setText("ADS-B OFF · airplanes.live API (30 nm · 10s)");
            }
        });

        rootView.findViewById(R.id.btn_save_adsb_key).setOnClickListener(v -> {
            String key = adsbApiKeyInput.getText() != null ? adsbApiKeyInput.getText().toString().trim() : "";
            repository.setAirplanesLiveApiKey(key);
            showToast(key.isEmpty() ? "Cleared airplanes.live key (using open fallback)" : "Saved airplanes.live API key");
        });

        btnRefresh.setOnClickListener(v -> {
            btnRefresh.setEnabled(false);
            btnRefresh.setText("Syncing...");
            syncSubText.setText("Fetching CAD RFZ, HKO & ADS-B...");
            repository.refreshNow();
            if (mapController.isMapVisible() && mapController.isShowAdsb()) {
                repository.refreshAdsbNow();
            }
        });

        switchArmAll.setOnCheckedChangeListener((b, checked) -> {
            if (updatingFenceSwitches) return;
            updatingFenceSwitches = true;
            try {
                if (checked) {
                    switchArmNearby.setChecked(false);
                    if (!mapController.isMapVisible()) mapController.setMapVisible(true);
                    if (!mapController.isShowRfz()) mapController.setShowRfz(true);
                    refreshLayerChipStyles();
                    int n = mapController.armAllRfzs();
                    showToast("Armed all " + n + " RFZ + Prohibition geofences");
                } else if (!switchArmNearby.isChecked()) {
                    int n = mapController.disarmAllGeoFences();
                    showToast("Disarmed " + n + " RFZ geofences");
                }
            } finally {
                updatingFenceSwitches = false;
            }
        });

        switchArmNearby.setOnCheckedChangeListener((b, checked) -> {
            if (updatingFenceSwitches) return;
            updatingFenceSwitches = true;
            try {
                if (checked) {
                    switchArmAll.setChecked(false);
                    if (!mapController.isMapVisible()) mapController.setMapVisible(true);
                    if (!mapController.isShowRfz()) mapController.setShowRfz(true);
                    refreshLayerChipStyles();
                    int n = mapController.armNearbyRfzs(5.0);
                    showToast("Armed " + n + " nearby RFZ geofences (within 5 km)");
                } else if (!switchArmAll.isChecked()) {
                    int n = mapController.disarmAllGeoFences();
                    showToast("Disarmed " + n + " RFZ geofences");
                }
            } finally {
                updatingFenceSwitches = false;
            }
        });

        btnInspectorZoom.setOnClickListener(v -> {
            if (selectedUid == null) {
                if (!mapController.isMapVisible()) mapController.setMapVisible(true);
                if (!mapController.isShowRfz()) mapController.setShowRfz(true);
                refreshLayerChipStyles();
                selectFeature(HkDroneMapController.KIND_RFZ, RfzZone.PROHIBITION_UID, true);
            } else {
                mapController.panTo(selectedLat, selectedLon, selectedZoomMpp);
            }
        });

        btnInspectorTrack.setOnClickListener(v -> {
            if (selectedUid == null || !HkDroneMapController.KIND_ADSB.equals(selectedKind)) return;
            boolean tracked = mapController.toggleAdsbTrack(selectedUid);
            showToast(tracked ? "Flight track ON — drawing live path" : "Flight track stopped");
            refreshTrackButtons();
            selectFeature(selectedKind, selectedUid, false);
        });

        btnClearAdsbTracks.setOnClickListener(v -> {
            int n = mapController.clearAllAdsbTracks();
            showToast("Cleared " + n + " ADS-B flight track" + (n == 1 ? "" : "s"));
            refreshTrackButtons();
            if (HkDroneMapController.KIND_ADSB.equals(selectedKind) && selectedUid != null) {
                selectFeature(selectedKind, selectedUid, false);
            }
        });

        btnInspectorGeofence.setOnClickListener(v -> {
            if (selectedUid == null) return;
            boolean armed = mapController.toggleGeoFenceForUid(selectedUid);
            showToast(armed ? "Native ATAK Geofence ARMED" : "Geofence DISARMED");
            refreshInspectorGeofenceButtons();
        });

        btnInspectorAtakEdit.setOnClickListener(v -> {
            if (selectedUid != null && geoFenceController != null) {
                geoFenceController.openNativeGeoFenceEditor(selectedUid);
            }
        });
    }

    private boolean anyLayerEnabled() {
        return mapController.isShowRfz()
                || mapController.isShowHelipads()
                || mapController.isShowPowerGrid()
                || mapController.isShowParagliding()
                || mapController.isShowAdsb();
    }

    private void refreshLayerChipStyles() {
        boolean mapOn = mapController.isMapVisible();
        btnToggleMap.setText(mapOn ? "Map: ON" : "Map: OFF");
        btnToggleMap.setBackgroundResource(mapOn ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);

        btnLayerRfz.setBackgroundResource(
                mapOn && mapController.isShowRfz() ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);
        btnLayerHelipads.setBackgroundResource(
                mapOn && mapController.isShowHelipads() ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);
        btnLayerPower.setBackgroundResource(
                mapOn && mapController.isShowPowerGrid() ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);
        btnLayerParagliding.setBackgroundResource(
                mapOn && mapController.isShowParagliding() ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);
        btnLayerAdsb.setBackgroundResource(
                mapOn && mapController.isShowAdsb() ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);

        adsbKeyRow.setVisibility(mapOn && mapController.isShowAdsb() ? View.VISIBLE : View.GONE);
    }

    public void onSnapshotUpdated(DroneMapSnapshot snapshot) {
        if (snapshot == null) return;
        this.latestSnapshot = snapshot;
        mainHandler.post(() -> {
            updateDaylightBanner(snapshot.daylightStatus);

            btnRefresh.setEnabled(true);
            btnRefresh.setText("↻ Refresh");

            SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.US);
            fmt.setTimeZone(DaylightStatus.HKT_ZONE);
            String timeStr = fmt.format(new Date(snapshot.lastUpdatedMs));
            String rfzMode = snapshot.rfzFromLive ? "Live" : "Seed";
            syncStatusText.setText(String.format(Locale.US, "%s HKT (%s)", timeStr, rfzMode));
            syncSubText.setText(String.format(Locale.US, "CAD RFZ %s · HKO · ADS-B", snapshot.rfzDate));

            layersSummaryText.setText(String.format(Locale.US,
                    "%d RFZ + 2.5km · %d Helipads (>z14) · %d Cables / %d Towers (>z17) · %d PG (%s)",
                    snapshot.getCadRfzCount(),
                    snapshot.helipads.size(),
                    snapshot.powerLines.size(),
                    snapshot.powerTowers.size(),
                    snapshot.paraglidingAreas.size(),
                    snapshot.paraglidingFromLive ? "Live" : "Seed"));

            if (selectedKind != null && selectedUid != null) {
                selectFeature(selectedKind, selectedUid, false);
            }
        });
    }

    public void onDaylightTick(DaylightStatus status) {
        if (status == null) return;
        mainHandler.post(() -> updateDaylightBanner(status));
    }

    public void onAdsbUpdated(AdsbSnapshot snapshot) {
        if (snapshot == null) return;
        this.latestAdsbSnapshot = snapshot;
        mainHandler.post(() -> {
            if (!mapController.isMapVisible() || !mapController.isShowAdsb()) return;
            if (!snapshot.errorMessage.isEmpty() && snapshot.aircraft.isEmpty()) {
                adsbCountText.setText(snapshot.errorMessage);
            } else {
                int total = snapshot.aircraft.size();
                int low = snapshot.getLowAltitudeCount();
                int gfs = snapshot.getGfsCount();
                String gfsPart = gfs > 0 ? String.format(Locale.US, " · %d GFS", gfs) : "";
                adsbCountText.setText(String.format(Locale.US,
                        "%d aircraft (%d ≤3000ft%s) · 30 nm HK · %s",
                        total, low, gfsPart, snapshot.sourceName));
            }
            if (HkDroneMapController.KIND_ADSB.equals(selectedKind) && selectedUid != null) {
                selectFeature(selectedKind, selectedUid, false);
            }
            refreshTrackButtons();
        });
    }

    private void updateDaylightBanner(DaylightStatus status) {
        if (status == null) return;
        DaylightStatus.Evaluation eval = status.evaluateNow();
        boolean isGreen = eval.state == DaylightStatus.LightState.GREEN_DAYLIGHT;

        daylightBanner.setBackgroundResource(
                isGreen ? R.drawable.bg_daylight_green : R.drawable.bg_daylight_red);
        daylightDot.setBackgroundColor(pluginContext.getResources().getColor(
                isGreen ? R.color.hkdm_green_border : R.color.hkdm_red_border));
        daylightHeadline.setTextColor(pluginContext.getResources().getColor(
                isGreen ? R.color.hkdm_green_text : R.color.hkdm_red_text));
        daylightHeadline.setText(isGreen ? "Daylight Flying Hours" : "Night Flying Hours");
    }

    public void selectFeature(String kind, String uid, boolean zoomToFeature) {
        mainHandler.post(() -> {
            if (latestSnapshot == null || kind == null || uid == null) return;
            selectedKind = kind;
            selectedUid = uid;
            boolean geofenceable = false;
            boolean trackableAdsb = false;

            if (HkDroneMapController.KIND_RFZ.equals(kind)) {
                RfzZone z = latestSnapshot.findRfzByUid(uid);
                if (z == null) return;
                geofenceable = true;
                selectedLat = z.center.lat;
                selectedLon = z.center.lon;
                selectedZoomMpp = z.isProhibitionCircle() ? 14.0 : 12.0;

                inspectorCategory.setText(z.isProhibitionCircle()
                        ? "PROHIBITION FLIGHT AREA (CAP. 448E)"
                        : "CAD RESTRICTED FLYING ZONE (RFZ)");
                inspectorTitle.setText(z.name);
                StringBuilder sb = new StringBuilder();
                if (z.isProhibitionCircle()) {
                    sb.append(String.format(Locale.US,
                            "Center: %.4f° N, %.4f° E · Radius: 2.5 km (2,500 m)\n",
                            z.center.lat, z.center.lon));
                } else {
                    sb.append(String.format(Locale.US,
                            "Centroid: %.5f° N, %.5f° E · %d vertices\n",
                            z.center.lat, z.center.lon, z.vertices.size()));
                }
                if (!z.effectiveDateTime.isEmpty()) {
                    sb.append("Effective: ").append(z.effectiveDateTime).append("\n");
                }
                if (!z.description.isEmpty() && !z.description.equals(z.effectiveDateTime)) {
                    sb.append("Details: ").append(z.description).append("\n");
                }
                if (!z.authority.isEmpty()) {
                    sb.append("Authority: ").append(z.authority).append("\n");
                }
                boolean isArmed = geoFenceController != null && geoFenceController.isArmed(z.uid);
                sb.append("Geofence: ").append(isArmed ? "ARMED (Entry Alert Active)" : "Not Armed");
                inspectorDetails.setText(sb.toString().trim());
                btnInspectorZoom.setText("Zoom");
            } else if (HkDroneMapController.KIND_HELIPAD.equals(kind)) {
                HelipadItem h = latestSnapshot.findHelipadByUid(uid);
                if (h == null) return;
                selectedLat = h.lat;
                selectedLon = h.lon;
                selectedZoomMpp = 3.0;
                inspectorCategory.setText("HONG KONG HELIPAD (KML)");
                inspectorTitle.setText(h.localCode.isEmpty() ? h.name : (h.localCode + " — " + h.name));
                String elev = h.hasElevation()
                        ? String.format(Locale.US, "%d ft (%.0f m)", h.elevationFt, h.getElevationMeters())
                        : "Unspecified";
                inspectorDetails.setText(String.format(Locale.US,
                        "Type: %s · Elevation: %s\nCoords: %.5f° N, %.5f° E",
                        h.type, elev, h.lat, h.lon));
                btnInspectorZoom.setText("Zoom");
            } else if (HkDroneMapController.KIND_POWER_LINE.equals(kind)) {
                PowerLineItem l = latestSnapshot.findPowerLineByUid(uid);
                if (l == null) return;
                selectedLat = l.midpoint.lat;
                selectedLon = l.midpoint.lon;
                selectedZoomMpp = 5.0;
                inspectorCategory.setText("OVERHEAD ELECTRICAL CABLE");
                inspectorTitle.setText(l.getDisplayTitle());
                inspectorDetails.setText(String.format(Locale.US,
                        "Voltage: %s · Operator: %s · Cables: %s\nSegments: %d vertices",
                        l.voltageKv > 0 ? (l.voltageKv + " kV") : (l.voltageRaw.isEmpty() ? "Unspecified" : l.voltageRaw),
                        l.operator.isEmpty() ? "CLP / HK Electric" : l.operator,
                        l.cables.isEmpty() ? "N/A" : l.cables,
                        l.points.size()));
                btnInspectorZoom.setText("Zoom");
            } else if (HkDroneMapController.KIND_POWER_TOWER.equals(kind)) {
                PowerTowerItem t = latestSnapshot.findPowerTowerByUid(uid);
                if (t == null) return;
                selectedLat = t.lat;
                selectedLon = t.lon;
                selectedZoomMpp = 2.0;
                inspectorCategory.setText("ELECTRICAL CABLE TOWER (PYLON)");
                inspectorTitle.setText(t.getDisplayTitle());
                inspectorDetails.setText(String.format(Locale.US,
                        "Operator: %s\nCoords: %.5f° N, %.5f° E",
                        t.operator.isEmpty() ? "HK Power Grid" : t.operator, t.lat, t.lon));
                btnInspectorZoom.setText("Zoom");
            } else if (HkDroneMapController.KIND_PARAGLIDING.equals(kind)) {
                ParaglidingArea p = latestSnapshot.findParaglidingByUid(uid);
                if (p == null) return;
                geofenceable = true;
                selectedLat = p.center.lat;
                selectedLon = p.center.lon;
                selectedZoomMpp = 12.0;
                inspectorCategory.setText("CAD PARAGLIDING ACTIVITY AREA");
                inspectorTitle.setText(p.getDisplayName());
                inspectorDetails.setText(String.format(Locale.US,
                        "Operating Altitude: %s\nCenter: %.5f° N, %.5f° E (%d vertices)\n%s",
                        p.operatingAltitude, p.center.lat, p.center.lon, p.vertices.size(), p.remarks));
                btnInspectorZoom.setText("Zoom");
            } else if (HkDroneMapController.KIND_ADSB.equals(kind)) {
                AdsbAircraft ac = latestAdsbSnapshot != null ? latestAdsbSnapshot.findByUid(uid) : null;
                if (ac == null) {
                    ac = mapController.getLastKnownAdsbAircraft(uid);
                }
                if (ac == null) return;
                trackableAdsb = true;
                selectedLat = ac.lat;
                selectedLon = ac.lon;
                selectedZoomMpp = 12.0;
                if (ac.isGfs()) {
                    String gfsKind;
                    if (ac.getGfsAirframeType() == AdsbAircraft.GfsAirframeType.HELICOPTER) {
                        gfsKind = "HELICOPTER";
                    } else if (ac.getGfsAirframeType() == AdsbAircraft.GfsAirframeType.PROP) {
                        gfsKind = "PATROL PROP";
                    } else {
                        gfsKind = "SAR JET";
                    }
                    inspectorCategory.setText("HK GOVERNMENT FLYING SERVICE (GFS) · " + gfsKind);
                } else {
                    inspectorCategory.setText(ac.isHelicopter()
                            ? "LIVE ADS-B HELICOPTER (30 NM HK)"
                            : (ac.isLowAltitude() ? "LIVE ADS-B AIRCRAFT · LOW ALTITUDE" : "LIVE ADS-B AIRCRAFT (30 NM HK)"));
                }
                String title = ac.getDisplayLabel();
                if (!ac.registration.isEmpty() && !ac.registration.equals(title)) {
                    title = title + " (" + ac.registration + ")";
                }
                inspectorTitle.setText(title);
                String spd = Double.isNaN(ac.groundSpeedKt) ? "N/A"
                        : String.format(Locale.US, "%.0f kt", ac.groundSpeedKt);
                String trk = Double.isNaN(ac.trackDeg) ? "N/A"
                        : String.format(Locale.US, "%03.0f°", ac.trackDeg);
                AdsbAircraft.GfsFleetEntry gfsEntry = ac.getGfsFleetEntry();
                String typeInfo;
                if (gfsEntry != null) {
                    typeInfo = gfsEntry.model;
                } else if (ac.aircraftType.isEmpty()) {
                    typeInfo = "Unknown";
                } else {
                    typeInfo = ac.description.isEmpty()
                            ? ac.aircraftType
                            : (ac.aircraftType + " · " + ac.description);
                }
                String gfsLine = "";
                if (ac.isGfs()) {
                    gfsLine = gfsEntry != null
                            ? ("Agency: HK Government Flying Service · " + gfsEntry.role + "\n")
                            : "Agency: HK Government Flying Service (GFS)\n";
                }
                boolean isTracked = mapController.isAdsbTracked(ac.uid);
                int trackPts = mapController.getTrackedAdsbPointCount(ac.uid);
                double trackNm = mapController.getTrackedAdsbDistanceNm(ac.uid);
                String trackLine = isTracked
                        ? String.format(Locale.US, "Track: ACTIVE (%d pts · %.1f nm drawn)\n", trackPts, trackNm)
                        : "";
                inspectorDetails.setText(String.format(Locale.US,
                        "%s%sType: %s · Cat: %s · ICAO: %s\n"
                                + "Alt: %s · V/S: %s\n"
                                + "Speed: %s · Track: %s · Squawk: %s\n"
                                + "Dist from HK: %.1f nm · Coords: %.4f° N, %.4f° E\n"
                                + "Feed: %s",
                        gfsLine,
                        trackLine,
                        typeInfo,
                        ac.category.isEmpty() ? "N/A" : ac.category,
                        ac.hex,
                        ac.getAltitudeText(),
                        ac.getVerticalRateText(),
                        spd, trk,
                        ac.squawk.isEmpty() ? "N/A" : ac.squawk,
                        ac.distanceNmFromHk,
                        ac.lat, ac.lon,
                        latestAdsbSnapshot != null ? latestAdsbSnapshot.sourceName : "airplanes.live"));
                btnInspectorZoom.setText("Zoom");
            }

            btnInspectorTrack.setVisibility(trackableAdsb ? View.VISIBLE : View.GONE);
            btnInspectorGeofence.setVisibility(geofenceable ? View.VISIBLE : View.GONE);
            btnInspectorAtakEdit.setVisibility(geofenceable ? View.VISIBLE : View.GONE);
            if (trackableAdsb) {
                refreshTrackButtons();
            }
            if (geofenceable) {
                refreshInspectorGeofenceButtons();
            }

            if (paneScroll != null) {
                paneScroll.smoothScrollTo(0, 0);
            }
            if (zoomToFeature) {
                mapController.panTo(selectedLat, selectedLon, selectedZoomMpp);
            }
        });
    }

    private void refreshTrackButtons() {
        int trackedCount = mapController.getTrackedAdsbCount();
        btnClearAdsbTracks.setVisibility(trackedCount > 0 ? View.VISIBLE : View.GONE);
        if (trackedCount > 0) {
            btnClearAdsbTracks.setText("Clear Tracks (" + trackedCount + ")");
        }
        if (selectedUid != null && HkDroneMapController.KIND_ADSB.equals(selectedKind)) {
            boolean tracked = mapController.isAdsbTracked(selectedUid);
            btnInspectorTrack.setText(tracked ? "Stop Track" : "Track Flight");
            btnInspectorTrack.setBackgroundResource(
                    tracked ? R.drawable.bg_btn_danger : R.drawable.bg_btn_primary);
        }
    }

    private void refreshInspectorGeofenceButtons() {
        if (selectedUid == null || geoFenceController == null) return;
        boolean armed = geoFenceController.isArmed(selectedUid);
        btnInspectorGeofence.setText(armed ? "Disarm Geofence" : "Make Geofence");
        btnInspectorGeofence.setBackgroundResource(
                armed ? R.drawable.bg_btn_danger : R.drawable.bg_btn_primary);
    }

    private void updateArmedUi(Set<String> armedUids) {
        int count = armedUids != null ? armedUids.size() : 0;
        geofenceArmedBadge.setText(count + " armed");
        geofenceArmedBadge.setTextColor(pluginContext.getResources().getColor(
                count > 0 ? R.color.hkdm_yellow_text : R.color.hkdm_text_secondary));
        if (count == 0) {
            updatingFenceSwitches = true;
            try {
                switchArmAll.setChecked(false);
                switchArmNearby.setChecked(false);
            } finally {
                updatingFenceSwitches = false;
            }
        }
        refreshInspectorGeofenceButtons();
    }

    private void showToast(String msg) {
        mainHandler.post(() -> Toast.makeText(pluginContext, msg, Toast.LENGTH_SHORT).show());
    }

    public void dispose() {
        mainHandler.removeCallbacksAndMessages(null);
        if (geoFenceController != null) {
            geoFenceController.removeListener(fenceListener);
        }
    }
}
