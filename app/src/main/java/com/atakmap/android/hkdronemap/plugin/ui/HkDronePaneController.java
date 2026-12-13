package com.atakmap.android.hkdronemap.plugin.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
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
    private final TextView daylightClock;
    private final TextView daylightSunTimes;
    private final TextView daylightDetail;

    private final TextView syncStatusText;
    private final TextView rfzCountText;
    private final TextView helipadCountText;
    private final TextView powerCountText;
    private final TextView paraglidingCountText;
    private final TextView adsbCountText;
    private final TextView geofenceArmedBadge;

    private final Switch switchRfz;
    private final Switch switchHelipads;
    private final Switch switchPower;
    private final Switch switchParagliding;
    private final Switch switchAdsb;
    private final LinearLayout adsbKeyRow;
    private final EditText adsbApiKeyInput;

    private final TextView inspectorCategory;
    private final TextView inspectorTitle;
    private final TextView inspectorDetails;
    private final Button btnInspectorZoom;
    private final Button btnInspectorGeofence;
    private final Button btnInspectorAtakEdit;

    private final EditText searchInput;
    private final LinearLayout searchResultsContainer;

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
        daylightClock = rootView.findViewById(R.id.daylight_clock);
        daylightSunTimes = rootView.findViewById(R.id.daylight_sun_times);
        daylightDetail = rootView.findViewById(R.id.daylight_detail);

        syncStatusText = rootView.findViewById(R.id.sync_status_text);
        rfzCountText = rootView.findViewById(R.id.rfz_count_text);
        helipadCountText = rootView.findViewById(R.id.helipad_count_text);
        powerCountText = rootView.findViewById(R.id.power_count_text);
        paraglidingCountText = rootView.findViewById(R.id.paragliding_count_text);
        adsbCountText = rootView.findViewById(R.id.adsb_count_text);
        geofenceArmedBadge = rootView.findViewById(R.id.geofence_armed_badge);

        switchRfz = rootView.findViewById(R.id.switch_rfz);
        switchHelipads = rootView.findViewById(R.id.switch_helipads);
        switchPower = rootView.findViewById(R.id.switch_power);
        switchParagliding = rootView.findViewById(R.id.switch_paragliding);
        switchAdsb = rootView.findViewById(R.id.switch_adsb);
        adsbKeyRow = rootView.findViewById(R.id.adsb_key_row);
        adsbApiKeyInput = rootView.findViewById(R.id.adsb_api_key_input);

        inspectorCategory = rootView.findViewById(R.id.inspector_category);
        inspectorTitle = rootView.findViewById(R.id.inspector_title);
        inspectorDetails = rootView.findViewById(R.id.inspector_details);
        btnInspectorZoom = rootView.findViewById(R.id.btn_inspector_zoom);
        btnInspectorGeofence = rootView.findViewById(R.id.btn_inspector_geofence);
        btnInspectorAtakEdit = rootView.findViewById(R.id.btn_inspector_atak_edit);

        searchInput = rootView.findViewById(R.id.search_input);
        searchResultsContainer = rootView.findViewById(R.id.search_results_container);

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
        switchRfz.setChecked(mapController.isShowRfz());
        switchHelipads.setChecked(mapController.isShowHelipads());
        switchPower.setChecked(mapController.isShowPowerGrid());
        switchParagliding.setChecked(mapController.isShowParagliding());
        switchAdsb.setChecked(mapController.isShowAdsb());
        adsbKeyRow.setVisibility(mapController.isShowAdsb() ? View.VISIBLE : View.GONE);
        adsbApiKeyInput.setText(repository.getAirplanesLiveApiKey());

        switchRfz.setOnCheckedChangeListener((b, checked) -> mapController.setShowRfz(checked));
        switchHelipads.setOnCheckedChangeListener((b, checked) -> mapController.setShowHelipads(checked));
        switchPower.setOnCheckedChangeListener((b, checked) -> mapController.setShowPowerGrid(checked));
        switchParagliding.setOnCheckedChangeListener((b, checked) -> mapController.setShowParagliding(checked));
        switchAdsb.setOnCheckedChangeListener((b, checked) -> {
            mapController.setShowAdsb(checked);
            repository.setAdsbPollingEnabled(checked);
            adsbKeyRow.setVisibility(checked ? View.VISIBLE : View.GONE);
            if (checked) {
                adsbCountText.setText("Fetching live ADS-B (30 nm HK)...");
            } else {
                adsbCountText.setText("airplanes.live API · 30 nm radius · 10s refresh");
            }
        });

        rootView.findViewById(R.id.btn_save_adsb_key).setOnClickListener(v -> {
            String key = adsbApiKeyInput.getText() != null ? adsbApiKeyInput.getText().toString().trim() : "";
            repository.setAirplanesLiveApiKey(key);
            showToast(key.isEmpty() ? "Cleared airplanes.live key (using open fallback)" : "Saved airplanes.live API key");
        });

        rootView.findViewById(R.id.btn_refresh).setOnClickListener(v -> {
            syncStatusText.setText("Refreshing CAD RFZ, HKO & ADS-B...");
            repository.refreshNow();
            if (mapController.isShowAdsb()) {
                repository.refreshAdsbNow();
            }
        });

        rootView.findViewById(R.id.btn_hk_overview).setOnClickListener(v ->
                mapController.panToHongKongOverview());

        rootView.findViewById(R.id.btn_arm_prohibition).setOnClickListener(v -> {
            boolean ok = mapController.armProhibitionCircle();
            switchRfz.setChecked(true);
            selectFeature(HkDroneMapController.KIND_RFZ, RfzZone.PROHIBITION_UID, true);
            showToast(ok ? "Armed 2.5 km Prohibition Area Geofence" : "Prohibition Area unavailable");
        });

        rootView.findViewById(R.id.btn_arm_nearby).setOnClickListener(v -> {
            switchRfz.setChecked(true);
            int n = mapController.armNearbyRfzs(5.0);
            showToast("Armed " + n + " nearby RFZ geofences (within 5 km)");
        });

        rootView.findViewById(R.id.btn_arm_all_rfz).setOnClickListener(v -> {
            switchRfz.setChecked(true);
            int n = mapController.armAllRfzs();
            showToast("Armed " + n + " CAD RFZ + Prohibition geofences");
        });

        rootView.findViewById(R.id.btn_disarm_all).setOnClickListener(v -> {
            int n = mapController.disarmAllGeoFences();
            showToast("Disarmed " + n + " HK Drone Map geofences");
        });

        btnInspectorZoom.setOnClickListener(v -> {
            if (selectedUid == null) {
                switchRfz.setChecked(true);
                selectFeature(HkDroneMapController.KIND_RFZ, RfzZone.PROHIBITION_UID, true);
            } else {
                mapController.panTo(selectedLat, selectedLon, selectedZoomMpp);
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

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                renderSearchResults(s != null ? s.toString() : "");
            }
            @Override public void afterTextChanged(Editable s) {}
        });
    }

    public void onSnapshotUpdated(DroneMapSnapshot snapshot) {
        if (snapshot == null) return;
        this.latestSnapshot = snapshot;
        mainHandler.post(() -> {
            updateDaylightBanner(snapshot.daylightStatus);

            SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.US);
            fmt.setTimeZone(DaylightStatus.HKT_ZONE);
            String timeStr = fmt.format(new Date(snapshot.lastUpdatedMs));
            String rfzMode = snapshot.rfzFromLive ? "Live" : "Seed";
            syncStatusText.setText(String.format(Locale.US,
                    "RFZ %s (%s) · Updated %s HKT",
                    snapshot.rfzDate, rfzMode, timeStr));

            rfzCountText.setText(String.format(Locale.US,
                    "%d CAD RFZs + 2.5km Prohibition (22.3133°N, 114.0433°E)",
                    snapshot.getCadRfzCount()));
            helipadCountText.setText(String.format(Locale.US,
                    "%d HK Helipads (Helipads.kml)", snapshot.helipads.size()));
            powerCountText.setText(String.format(Locale.US,
                    "%d overhead lines · %d cable towers (zoom in for towers)",
                    snapshot.powerLines.size(), snapshot.powerTowers.size()));
            paraglidingCountText.setText(String.format(Locale.US,
                    "%d CAD Paragliding Areas (%s)",
                    snapshot.paraglidingAreas.size(),
                    snapshot.paraglidingFromLive ? "Live WFS" : "Seed"));

            if (selectedKind != null && selectedUid != null) {
                selectFeature(selectedKind, selectedUid, false);
            }
            String q = searchInput.getText() != null ? searchInput.getText().toString() : "";
            if (!q.trim().isEmpty()) {
                renderSearchResults(q);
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
            if (!mapController.isShowAdsb()) return;
            if (!snapshot.errorMessage.isEmpty() && snapshot.aircraft.isEmpty()) {
                adsbCountText.setText(snapshot.errorMessage);
            } else {
                int total = snapshot.aircraft.size();
                int low = snapshot.getLowAltitudeCount();
                adsbCountText.setText(String.format(Locale.US,
                        "%d aircraft (%d ≤3000ft) · 30 nm HK · %s",
                        total, low, snapshot.sourceName));
            }
            if (HkDroneMapController.KIND_ADSB.equals(selectedKind) && selectedUid != null) {
                selectFeature(selectedKind, selectedUid, false);
            }
        });
    }

    private void updateDaylightBanner(DaylightStatus status) {
        if (status == null) return;
        DaylightStatus.Evaluation eval = status.evaluateNow();
        boolean isGreen = eval.state == DaylightStatus.LightState.GREEN_DAYLIGHT;

        daylightBanner.setBackgroundResource(
                isGreen ? R.drawable.bg_daylight_green : R.drawable.bg_daylight_yellow);
        daylightDot.setBackgroundColor(pluginContext.getResources().getColor(
                isGreen ? R.color.hkdm_green_border : R.color.hkdm_yellow_border));
        daylightHeadline.setTextColor(pluginContext.getResources().getColor(
                isGreen ? R.color.hkdm_green_text : R.color.hkdm_yellow_text));

        daylightHeadline.setText(eval.headline);
        daylightClock.setText(eval.currentHktTime);
        daylightSunTimes.setText(String.format(Locale.US,
                "HKO Sunrise %s · Sunset %s · Window %s",
                status.getSunriseText(), status.getSunsetText(), eval.legalWindowText));
        daylightDetail.setText(eval.detail + " (" + status.sourceLabel + ")");
    }

    public void selectFeature(String kind, String uid, boolean zoomToFeature) {
        mainHandler.post(() -> {
            if (latestSnapshot == null || kind == null || uid == null) return;
            selectedKind = kind;
            selectedUid = uid;
            boolean geofenceable = false;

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
                if (ac == null) return;
                selectedLat = ac.lat;
                selectedLon = ac.lon;
                selectedZoomMpp = 12.0;
                inspectorCategory.setText(ac.isHelicopter()
                        ? "LIVE ADS-B HELICOPTER (30 NM HK)"
                        : (ac.isLowAltitude() ? "LIVE ADS-B AIRCRAFT · LOW ALTITUDE" : "LIVE ADS-B AIRCRAFT (30 NM HK)"));
                String title = ac.getDisplayLabel();
                if (!ac.registration.isEmpty() && !ac.registration.equals(title)) {
                    title = title + " (" + ac.registration + ")";
                }
                inspectorTitle.setText(title);
                String spd = Double.isNaN(ac.groundSpeedKt) ? "N/A"
                        : String.format(Locale.US, "%.0f kt", ac.groundSpeedKt);
                String trk = Double.isNaN(ac.trackDeg) ? "N/A"
                        : String.format(Locale.US, "%03.0f°", ac.trackDeg);
                String typeInfo = ac.aircraftType.isEmpty() ? "Unknown"
                        : (ac.description.isEmpty() ? ac.aircraftType : (ac.aircraftType + " · " + ac.description));
                inspectorDetails.setText(String.format(Locale.US,
                        "Type: %s · Cat: %s · ICAO: %s\n"
                                + "Alt: %s · V/S: %s\n"
                                + "Speed: %s · Track: %s · Squawk: %s\n"
                                + "Dist from HK: %.1f nm · Coords: %.4f° N, %.4f° E\n"
                                + "Feed: %s",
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

            btnInspectorGeofence.setVisibility(geofenceable ? View.VISIBLE : View.GONE);
            btnInspectorAtakEdit.setVisibility(geofenceable ? View.VISIBLE : View.GONE);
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
        refreshInspectorGeofenceButtons();
    }

    private void renderSearchResults(String rawQuery) {
        searchResultsContainer.removeAllViews();
        String q = rawQuery.trim().toLowerCase(Locale.US);
        if (q.isEmpty() || latestSnapshot == null) return;

        int shown = 0;
        final int maxResults = 8;

        for (RfzZone z : latestSnapshot.rfzZones) {
            if (shown >= maxResults) break;
            if (z.name.toLowerCase(Locale.US).contains(q)) {
                addSearchRow(z.isProhibitionCircle() ? "[PROHIB]" : "[RFZ]",
                        z.name, HkDroneMapController.KIND_RFZ, z.uid);
                shown++;
            }
        }
        for (HelipadItem h : latestSnapshot.helipads) {
            if (shown >= maxResults) break;
            String hay = (h.name + " " + h.localCode).toLowerCase(Locale.US);
            if (hay.contains(q)) {
                addSearchRow("[HELI]",
                        h.localCode.isEmpty() ? h.name : (h.localCode + " · " + h.name),
                        HkDroneMapController.KIND_HELIPAD, h.uid);
                shown++;
            }
        }
        for (ParaglidingArea p : latestSnapshot.paraglidingAreas) {
            if (shown >= maxResults) break;
            String hay = (p.nameEn + " " + p.nameTc).toLowerCase(Locale.US);
            if (hay.contains(q)) {
                addSearchRow("[PARA]", p.getDisplayName(),
                        HkDroneMapController.KIND_PARAGLIDING, p.uid);
                shown++;
            }
        }
        if (latestAdsbSnapshot != null) {
            for (AdsbAircraft ac : latestAdsbSnapshot.aircraft) {
                if (shown >= maxResults) break;
                String hay = (ac.callsign + " " + ac.registration + " " + ac.hex + " " + ac.aircraftType).toLowerCase(Locale.US);
                if (hay.contains(q)) {
                    addSearchRow("[ADSB]",
                            ac.getDisplayLabel() + " · " + ac.getAltitudeText(),
                            HkDroneMapController.KIND_ADSB, ac.uid);
                    shown++;
                }
            }
        }

        if (shown == 0) {
            TextView empty = new TextView(pluginContext);
            empty.setText("No matching RFZ, Helipad, or Paragliding area.");
            empty.setTextColor(pluginContext.getResources().getColor(R.color.hkdm_text_secondary));
            empty.setTextSize(11f);
            searchResultsContainer.addView(empty);
        }
    }

    private void addSearchRow(String tag, String title, String kind, String uid) {
        Button row = new Button(pluginContext);
        row.setText(tag + " " + title);
        row.setAllCaps(false);
        row.setTextSize(11f);
        row.setTextColor(pluginContext.getResources().getColor(R.color.hkdm_text_primary));
        row.setBackgroundResource(R.drawable.bg_btn_neutral);
        row.setPadding(12, 8, 12, 8);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = 4;
        row.setLayoutParams(lp);
        row.setOnClickListener(v -> {
            if (HkDroneMapController.KIND_RFZ.equals(kind)) switchRfz.setChecked(true);
            if (HkDroneMapController.KIND_HELIPAD.equals(kind)) switchHelipads.setChecked(true);
            if (HkDroneMapController.KIND_PARAGLIDING.equals(kind)) switchParagliding.setChecked(true);
            if (HkDroneMapController.KIND_ADSB.equals(kind)) switchAdsb.setChecked(true);
            selectFeature(kind, uid, true);
        });
        searchResultsContainer.addView(row);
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
