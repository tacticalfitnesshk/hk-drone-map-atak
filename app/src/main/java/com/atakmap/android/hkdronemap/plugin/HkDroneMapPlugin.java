package com.atakmap.android.hkdronemap.plugin;

import android.content.Context;

import com.atak.plugins.impl.PluginContextProvider;
import com.atakmap.android.hkdronemap.plugin.data.HkDroneRepository;
import com.atakmap.android.hkdronemap.plugin.map.HkDroneMapController;
import com.atakmap.android.hkdronemap.plugin.map.RfzGeoFenceController;
import com.atakmap.android.hkdronemap.plugin.model.AdsbSnapshot;
import com.atakmap.android.hkdronemap.plugin.model.DaylightStatus;
import com.atakmap.android.hkdronemap.plugin.model.DroneMapSnapshot;
import com.atakmap.android.hkdronemap.plugin.ui.HkDronePaneController;
import com.atakmap.android.maps.MapView;
import com.atakmap.coremap.log.Log;

import gov.tak.api.plugin.IPlugin;
import gov.tak.api.plugin.IServiceController;
import gov.tak.api.ui.IHostUIService;
import gov.tak.api.ui.Pane;
import gov.tak.api.ui.PaneBuilder;
import gov.tak.api.ui.ToolbarItem;
import gov.tak.api.ui.ToolbarItemAdapter;
import gov.tak.platform.marshal.MarshalManager;

/**
 * ATAK-CIV 5.7.0 Hong Kong Drone Map Plugin.
 *
 * Features:
 *  - HKO Sunrise / Sunset Daylight Greenlight & Yellow Warning banner (Cap. 448G +/- 30 min rule)
 *  - Toggle 1: Daily CAD RFZ + 2.5 km Prohibition Flight Area (22.3133 N, 114.0433 E) with direct ATAK Geofencing
 *  - Toggle 2: Hong Kong Helipads (142 helipads from bundled Helipads.kml)
 *  - Toggle 3: Overhead Power Cables & Electrical Cable Towers across Hong Kong
 *  - Toggle 4: CAD Paragliding Activity Areas (CSDI WFS)
 */
public class HkDroneMapPlugin implements IPlugin {

    private static final String TAG = "HkDroneMapPlugin";

    private Context pluginContext;
    private IHostUIService uiService;
    private ToolbarItem toolbarItem;
    private Pane mainPane;

    private HkDroneRepository repository;
    private RfzGeoFenceController geoFenceController;
    private HkDroneMapController mapController;
    private HkDronePaneController paneController;

    private final HkDroneRepository.SnapshotListener snapshotListener = this::onSnapshotUpdated;
    private final HkDroneRepository.DaylightTickListener tickListener = this::onDaylightTick;
    private final HkDroneRepository.AdsbListener adsbListener = this::onAdsbUpdated;

    public HkDroneMapPlugin(IServiceController serviceController) {
        final PluginContextProvider ctxProvider = serviceController
                .getService(PluginContextProvider.class);
        if (ctxProvider != null) {
            pluginContext = ctxProvider.getPluginContext();
            pluginContext.setTheme(R.style.ATAKPluginTheme);
        }

        uiService = serviceController.getService(IHostUIService.class);

        if (pluginContext != null) {
            toolbarItem = new ToolbarItem.Builder(
                    pluginContext.getString(R.string.app_name),
                    MarshalManager.marshal(
                            pluginContext.getResources().getDrawable(R.drawable.ic_toolbar_drone),
                            android.graphics.drawable.Drawable.class,
                            gov.tak.api.commons.graphics.Bitmap.class))
                    .setListener(new ToolbarItemAdapter() {
                        @Override
                        public void onClick(ToolbarItem item) {
                            showMainPane();
                        }
                    })
                    .setIdentifier(pluginContext.getPackageName())
                    .build();
        }
    }

    @Override
    public void onStart() {
        if (pluginContext == null) {
            Log.e(TAG, "PluginContext unavailable; cannot start HK Drone Map plugin");
            return;
        }

        if (uiService != null && toolbarItem != null) {
            uiService.addToolbarItem(toolbarItem);
        }

        repository = new HkDroneRepository(pluginContext);
        geoFenceController = new RfzGeoFenceController();

        MapView mapView = MapView.getMapView();
        if (mapView != null) {
            mapController = new HkDroneMapController(mapView, geoFenceController, (kind, uid) -> {
                showMainPane();
                if (paneController != null) {
                    paneController.selectFeature(kind, uid, false);
                }
            });
        }

        repository.addSnapshotListener(snapshotListener);
        repository.addDaylightTickListener(tickListener);
        repository.addAdsbListener(adsbListener);
        repository.start();
        repository.setAdsbPollingEnabled(true);
        Log.i(TAG, "HK Drone Map plugin started");
    }

    @Override
    public void onStop() {
        if (uiService != null) {
            if (mainPane != null && uiService.isPaneVisible(mainPane)) {
                uiService.closePane(mainPane);
            }
            if (toolbarItem != null) {
                uiService.removeToolbarItem(toolbarItem);
            }
        }
        if (repository != null) {
            repository.removeSnapshotListener(snapshotListener);
            repository.removeDaylightTickListener(tickListener);
            repository.removeAdsbListener(adsbListener);
            repository.shutdown();
            repository = null;
        }
        if (paneController != null) {
            paneController.dispose();
            paneController = null;
        }
        if (mapController != null) {
            mapController.dispose();
            mapController = null;
        }
        if (geoFenceController != null) {
            geoFenceController.dispose();
            geoFenceController = null;
        }
        mainPane = null;
        Log.i(TAG, "HK Drone Map plugin stopped");
    }

    private void onSnapshotUpdated(DroneMapSnapshot snapshot) {
        if (mapController != null) {
            mapController.updateSnapshot(snapshot);
        }
        if (paneController != null) {
            paneController.onSnapshotUpdated(snapshot);
        }
    }

    private void onDaylightTick(DaylightStatus status) {
        if (paneController != null) {
            paneController.onDaylightTick(status);
        }
    }

    private void onAdsbUpdated(AdsbSnapshot snapshot) {
        if (mapController != null) {
            mapController.updateAdsbSnapshot(snapshot);
        }
        if (paneController != null) {
            paneController.onAdsbUpdated(snapshot);
        }
    }

    private void showMainPane() {
        if (uiService == null || pluginContext == null || repository == null || mapController == null) {
            return;
        }
        if (mainPane == null) {
            paneController = new HkDronePaneController(
                    pluginContext, repository, mapController, geoFenceController);
            paneController.onSnapshotUpdated(repository.getLatestSnapshot());
            paneController.onAdsbUpdated(repository.getLatestAdsbSnapshot());
            mainPane = new PaneBuilder(paneController.getRootView())
                    .setMetaValue(Pane.RELATIVE_LOCATION, Pane.Location.Default)
                    .setMetaValue(Pane.PREFERRED_WIDTH_RATIO, 0.38D)
                    .setMetaValue(Pane.PREFERRED_HEIGHT_RATIO, 0.62D)
                    .build();
        }
        if (!uiService.isPaneVisible(mainPane)) {
            uiService.showPane(mainPane, null);
        }
    }
}
