package com.atakmap.android.hkdronemap.plugin.data;

import android.content.Context;

import com.atakmap.android.hkdronemap.plugin.model.AdsbAircraft;
import com.atakmap.android.hkdronemap.plugin.model.AdsbSnapshot;
import com.atakmap.android.hkdronemap.plugin.model.DaylightStatus;
import com.atakmap.android.hkdronemap.plugin.model.DroneMapSnapshot;
import com.atakmap.android.hkdronemap.plugin.model.HelipadItem;
import com.atakmap.android.hkdronemap.plugin.model.ParaglidingArea;
import com.atakmap.android.hkdronemap.plugin.model.PowerLineItem;
import com.atakmap.android.hkdronemap.plugin.model.PowerTowerItem;
import com.atakmap.android.hkdronemap.plugin.model.RfzZone;
import com.atakmap.android.maps.MapView;
import com.atakmap.coremap.log.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Loads bundled offline assets instantaneously on startup and performs daily live refreshes
 * from CAD eSUA (RFZ), CAD CSDI WFS (Paragliding), and Hong Kong Observatory (Sunrise/Sunset).
 */
public final class HkDroneRepository {

    private static final String TAG = "HkDroneRepository";

    private static final String URL_CAD_RFZ = "https://esua.cad.gov.hk/web/droneMap/getData";
    private static final String URL_GITHUB_RAW_BASE =
            "https://raw.githubusercontent.com/tacticalfitnesshk/hk-drone-map-atak/main/app/src/main/assets/";
    private static final String URL_CAD_PARAGLIDING =
            "https://portal.csdi.gov.hk/server/services/common/"
                    + "cad_rcd_1697012233561_39672/MapServer/WFSServer"
                    + "?service=WFS&version=2.0.0&request=GetFeature"
                    + "&typeNames=csdi:geotagging&outputFormat=GEOJSON";
    private static final String URL_HKO_SRS_FMT =
            "https://data.weather.gov.hk/weatherAPI/opendata/opendata.php"
                    + "?dataType=SRS&rformat=json&year=%04d&month=%02d&day=%02d";
    private static final String URL_AIRPLANES_LIVE_HK_30NM =
            "https://api.airplanes.live/v2/point/22.3193/114.1694/30";
    private static final String URL_ADSB_LOL_HK_30NM =
            "https://api.adsb.lol/v2/point/22.3193/114.1694/30";
    private static final String URL_ADSB_FI_HK_30NM =
            "https://opendata.adsb.fi/api/v2/lat/22.3193/lon/114.1694/dist/30";
    private static final String PREF_ADSB_API_KEY = "hkdm_airplanes_live_api_key";

    public interface SnapshotListener {
        void onSnapshotUpdated(DroneMapSnapshot snapshot);
    }

    public interface DaylightTickListener {
        void onDaylightTick(DaylightStatus status);
    }

    public interface AdsbListener {
        void onAdsbUpdated(AdsbSnapshot snapshot);
    }

    private final Context pluginContext;
    private final CopyOnWriteArrayList<SnapshotListener> snapshotListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<DaylightTickListener> tickListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<AdsbListener> adsbListeners = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "HkDroneRepo");
        t.setDaemon(true);
        return t;
    });
    private final ScheduledExecutorService adsbExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "HkDroneAdsb");
        t.setDaemon(true);
        return t;
    });

    private volatile DroneMapSnapshot latestSnapshot;
    private volatile AdsbSnapshot latestAdsbSnapshot = new AdsbSnapshot(
            Collections.emptyList(), "airplanes.live", 0L, "");
    private volatile String airplanesLiveApiKey = "";
    private volatile boolean adsbEnabled = false;
    private volatile ScheduledFuture<?> adsbPollFuture;
    private volatile String lastSyncedHktDate = "";
    private volatile boolean disposed = false;

    public HkDroneRepository(Context pluginContext) {
        this.pluginContext = pluginContext;
        loadSavedApiKey();
    }

    public void addSnapshotListener(SnapshotListener l) {
        if (l != null) snapshotListeners.addIfAbsent(l);
    }

    public void removeSnapshotListener(SnapshotListener l) {
        snapshotListeners.remove(l);
    }

    public void addDaylightTickListener(DaylightTickListener l) {
        if (l != null) tickListeners.addIfAbsent(l);
    }

    public void removeDaylightTickListener(DaylightTickListener l) {
        tickListeners.remove(l);
    }

    public void addAdsbListener(AdsbListener l) {
        if (l != null) adsbListeners.addIfAbsent(l);
    }

    public void removeAdsbListener(AdsbListener l) {
        adsbListeners.remove(l);
    }

    public AdsbSnapshot getLatestAdsbSnapshot() {
        return latestAdsbSnapshot;
    }

    public String getAirplanesLiveApiKey() {
        return airplanesLiveApiKey;
    }

    public void setAirplanesLiveApiKey(String key) {
        this.airplanesLiveApiKey = key != null ? key.trim() : "";
        saveApiKey(this.airplanesLiveApiKey);
        if (adsbEnabled && !disposed) {
            refreshAdsbNow();
        }
    }

    public void setAdsbPollingEnabled(boolean enabled) {
        this.adsbEnabled = enabled;
        if (disposed) return;
        if (enabled) {
            if (adsbPollFuture == null || adsbPollFuture.isCancelled()) {
                adsbPollFuture = adsbExecutor.scheduleWithFixedDelay(
                        this::fetchAdsbInternal, 0, 10, TimeUnit.SECONDS);
            }
        } else {
            if (adsbPollFuture != null) {
                adsbPollFuture.cancel(false);
                adsbPollFuture = null;
            }
        }
    }

    public void refreshAdsbNow() {
        if (disposed) return;
        adsbExecutor.execute(this::fetchAdsbInternal);
    }

    public DroneMapSnapshot getLatestSnapshot() {
        return latestSnapshot;
    }

    public void start() {
        executor.execute(() -> {
            loadLocalBaseline();
            refreshLiveInternal(false);
        });
        // Tick every 60s to keep daylight Greenlight / Yellow Warning live and catch HKT midnight rollover
        executor.scheduleWithFixedDelay(() -> {
            if (disposed) return;
            String todayHkt = getTodayHktDateStr();
            if (!todayHkt.equals(lastSyncedHktDate)) {
                refreshLiveInternal(false);
            } else {
                DroneMapSnapshot snap = latestSnapshot;
                if (snap != null && snap.daylightStatus != null) {
                    for (DaylightTickListener l : tickListeners) {
                        l.onDaylightTick(snap.daylightStatus);
                    }
                }
            }
        }, 60, 60, TimeUnit.SECONDS);
    }

    public void refreshNow() {
        if (disposed) return;
        executor.execute(() -> refreshLiveInternal(true));
    }

    public void shutdown() {
        disposed = true;
        if (adsbPollFuture != null) {
            adsbPollFuture.cancel(true);
            adsbPollFuture = null;
        }
        snapshotListeners.clear();
        tickListeners.clear();
        adsbListeners.clear();
        executor.shutdownNow();
        adsbExecutor.shutdownNow();
    }

    private void loadSavedApiKey() {
        try {
            MapView mv = MapView.getMapView();
            Context hostCtx = mv != null ? mv.getContext() : null;
            if (hostCtx != null) {
                String saved = hostCtx.getSharedPreferences("hk_drone_map_prefs", Context.MODE_PRIVATE)
                        .getString(PREF_ADSB_API_KEY, "");
                if (saved != null) this.airplanesLiveApiKey = saved.trim();
            }
        } catch (Exception ignored) {}
    }

    private void saveApiKey(String key) {
        try {
            MapView mv = MapView.getMapView();
            Context hostCtx = mv != null ? mv.getContext() : null;
            if (hostCtx != null) {
                hostCtx.getSharedPreferences("hk_drone_map_prefs", Context.MODE_PRIVATE)
                        .edit()
                        .putString(PREF_ADSB_API_KEY, key)
                        .apply();
            }
        } catch (Exception ignored) {}
    }

    private void fetchAdsbInternal() {
        if (disposed) return;
        String apiKey = this.airplanesLiveApiKey;

        // 1. Primary: airplanes.live (30 nm around Hong Kong)
        try {
            String raw = httpGetWithHeader(
                    URL_AIRPLANES_LIVE_HK_30NM,
                    12000,
                    apiKey != null && !apiKey.isEmpty() ? "X-API-Key" : null,
                    apiKey);
            List<AdsbAircraft> ac = AdsbParser.parse(raw);
            publishAdsb(new AdsbSnapshot(ac, "airplanes.live", System.currentTimeMillis(), ""));
            return;
        } catch (Exception e) {
            Log.d(TAG, "airplanes.live ADS-B fetch returned fallback condition: " + e.getMessage());
        }

        // 2. Fallback: adsb.lol (compatible readsb v2 30 nm endpoint, no API key needed)
        try {
            String raw = httpGet(URL_ADSB_LOL_HK_30NM, 12000);
            List<AdsbAircraft> ac = AdsbParser.parse(raw);
            String note = (apiKey == null || apiKey.isEmpty())
                    ? "adsb.lol (set airplanes.live key)"
                    : "adsb.lol fallback";
            publishAdsb(new AdsbSnapshot(ac, note, System.currentTimeMillis(), ""));
            return;
        } catch (Exception e) {
            Log.w(TAG, "adsb.lol ADS-B fallback failed: " + e.getMessage());
        }

        // 3. Secondary fallback: opendata.adsb.fi
        try {
            String raw = httpGet(URL_ADSB_FI_HK_30NM, 12000);
            List<AdsbAircraft> ac = AdsbParser.parse(raw);
            publishAdsb(new AdsbSnapshot(ac, "adsb.fi fallback", System.currentTimeMillis(), ""));
        } catch (Exception e) {
            Log.w(TAG, "All ADS-B endpoints failed: " + e.getMessage());
            AdsbSnapshot prev = latestAdsbSnapshot;
            publishAdsb(new AdsbSnapshot(
                    prev != null ? prev.aircraft : Collections.emptyList(),
                    prev != null ? prev.sourceName : "airplanes.live",
                    prev != null ? prev.fetchedAtMs : System.currentTimeMillis(),
                    "ADS-B sync failed: " + e.getMessage()));
        }
    }

    private void publishAdsb(AdsbSnapshot snap) {
        this.latestAdsbSnapshot = snap;
        for (AdsbListener l : adsbListeners) {
            try {
                l.onAdsbUpdated(snap);
            } catch (Exception e) {
                Log.w(TAG, "AdsbListener error", e);
            }
        }
    }

    private void loadLocalBaseline() {
        Calendar hkt = Calendar.getInstance(DaylightStatus.HKT_ZONE);
        int year = hkt.get(Calendar.YEAR);
        int month = hkt.get(Calendar.MONTH) + 1;
        int day = hkt.get(Calendar.DAY_OF_MONTH);
        String todayHkt = String.format(Locale.US, "%04d-%02d-%02d", year, month, day);

        List<RfzZone> rfzZones = Collections.singletonList(RfzZone.createProhibitionFlightArea());
        boolean rfzFromLive = false;
        String rfzDate = todayHkt;

        // 1. Check today's cached live RFZ first, else fall back to bundled seed
        File cachedRfz = getDailyRfzCacheFile(todayHkt);
        try {
            if (cachedRfz != null && cachedRfz.isFile() && cachedRfz.length() > 100) {
                rfzZones = CadRfzParser.parse(readFileUtf8(cachedRfz));
                rfzFromLive = true;
            } else {
                String seed = readAssetUtf8("cad_rfz_seed.json");
                rfzZones = CadRfzParser.parse(seed);
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to parse local RFZ seed/cache", e);
        }

        // 2. Helipads KML (142 helipads)
        List<HelipadItem> helipads = Collections.emptyList();
        try (InputStream is = pluginContext.getAssets().open("helipads.kml")) {
            helipads = HelipadKmlParser.parse(is);
        } catch (Exception e) {
            Log.w(TAG, "Failed to parse bundled helipads.kml", e);
        }

        // 3. HK Overhead Power Lines & Towers
        List<PowerLineItem> lines = Collections.emptyList();
        List<PowerTowerItem> towers = Collections.emptyList();
        try {
            String gridJson = readAssetUtf8("hk_power_grid.json");
            PowerGridParser.PowerGridData grid = PowerGridParser.parse(gridJson);
            lines = grid.lines;
            towers = grid.towers;
        } catch (Exception e) {
            Log.w(TAG, "Failed to parse bundled hk_power_grid.json", e);
        }

        // 4. CAD Paragliding Areas seed
        List<ParaglidingArea> paragliding = Collections.emptyList();
        try {
            String pgJson = readAssetUtf8("cad_paragliding_seed.json");
            paragliding = ParaglidingParser.parse(pgJson);
        } catch (Exception e) {
            Log.w(TAG, "Failed to parse bundled cad_paragliding_seed.json", e);
        }

        // 5. Offline HKO Daylight fallback
        DaylightStatus daylight = DaylightStatus.computeOfflineHongKongFallback(year, month, day);

        DroneMapSnapshot snap = new DroneMapSnapshot(
                rfzZones,
                rfzDate,
                rfzFromLive,
                helipads,
                lines,
                towers,
                paragliding,
                false,
                daylight,
                System.currentTimeMillis(),
                "Loaded offline baseline; syncing live feeds...");
        publish(snap);
    }

    private void refreshLiveInternal(boolean forceRfz) {
        if (disposed) return;
        DroneMapSnapshot base = latestSnapshot;
        if (base == null) {
            loadLocalBaseline();
            base = latestSnapshot;
        }

        Calendar hkt = Calendar.getInstance(DaylightStatus.HKT_ZONE);
        int year = hkt.get(Calendar.YEAR);
        int month = hkt.get(Calendar.MONTH) + 1;
        int day = hkt.get(Calendar.DAY_OF_MONTH);
        String todayHkt = String.format(Locale.US, "%04d-%02d-%02d", year, month, day);

        List<RfzZone> rfzZones = base.rfzZones;
        boolean rfzLive = base.rfzFromLive;
        List<ParaglidingArea> paragliding = base.paraglidingAreas;
        boolean pgLive = base.paraglidingFromLive;
        DaylightStatus daylight = base.daylightStatus;

        StringBuilder notes = new StringBuilder();

        // 1. Daily CAD eSUA RFZ refresh (with GitHub daily mirror fallback)
        File cachedRfz = getDailyRfzCacheFile(todayHkt);
        boolean needRfzFetch = forceRfz || !rfzLive || cachedRfz == null || !cachedRfz.isFile();
        if (needRfzFetch) {
            try {
                String body = httpPostForm(URL_CAD_RFZ, "date=" + todayHkt, 25000);
                List<RfzZone> parsed = CadRfzParser.parse(body);
                if (parsed.size() > 1) {
                    rfzZones = parsed;
                    rfzLive = true;
                    writeDailyRfzCache(todayHkt, body);
                    Log.i(TAG, "Synced live CAD RFZ (" + (parsed.size() - 1) + " zones + Prohibition Circle) for " + todayHkt);
                }
            } catch (Exception e) {
                Log.w(TAG, "CAD RFZ live fetch failed, trying GitHub mirror: " + e.getMessage());
                try {
                    String mirrorBody = httpGet(URL_GITHUB_RAW_BASE + "cad_rfz_seed.json", 15000);
                    List<RfzZone> parsed = CadRfzParser.parse(mirrorBody);
                    if (parsed.size() > 1) {
                        rfzZones = parsed;
                        rfzLive = true;
                        writeDailyRfzCache(todayHkt, mirrorBody);
                        Log.i(TAG, "Synced CAD RFZ from GitHub mirror (" + (parsed.size() - 1) + " zones)");
                    }
                } catch (Exception e2) {
                    Log.w(TAG, "GitHub RFZ mirror unavailable, using bundled seed: " + e2.getMessage());
                    notes.append("RFZ offline seed");
                }
            }
        }

        // 2. Live HKO Sunrise/Sunset SRS
        try {
            String srsUrl = String.format(Locale.US, URL_HKO_SRS_FMT, year, month, day);
            String srsJson = httpGet(srsUrl, 12000);
            daylight = HkoSunriseSunsetParser.parse(srsJson);
            Log.i(TAG, "Synced live HKO SRS: rise=" + daylight.getSunriseText() + " set=" + daylight.getSunsetText());
        } catch (Exception e) {
            Log.w(TAG, "HKO SRS live fetch failed, using astronomical fallback: " + e.getMessage());
            if (notes.length() > 0) notes.append(" · ");
            notes.append("HKO offline calc");
        }

        // 3. Live CAD Paragliding WFS
        try {
            String pgJson = httpGet(URL_CAD_PARAGLIDING, 15000);
            List<ParaglidingArea> parsedPg = ParaglidingParser.parse(pgJson);
            if (!parsedPg.isEmpty()) {
                paragliding = parsedPg;
                pgLive = true;
            }
        } catch (Exception e) {
            Log.w(TAG, "CAD Paragliding live fetch failed, using bundled seed: " + e.getMessage());
        }

        lastSyncedHktDate = todayHkt;
        String statusMsg = notes.length() == 0
                ? ("Live CAD RFZ (" + todayHkt + ") & HKO SRS synced")
                : ("Synced with fallback: " + notes);

        DroneMapSnapshot updated = new DroneMapSnapshot(
                rfzZones,
                todayHkt,
                rfzLive,
                base.helipads,
                base.powerLines,
                base.powerTowers,
                paragliding,
                pgLive,
                daylight,
                System.currentTimeMillis(),
                statusMsg);
        publish(updated);
    }

    private void publish(DroneMapSnapshot snapshot) {
        this.latestSnapshot = snapshot;
        for (SnapshotListener l : snapshotListeners) {
            try {
                l.onSnapshotUpdated(snapshot);
            } catch (Exception e) {
                Log.e(TAG, "SnapshotListener error", e);
            }
        }
    }

    private File getCacheBaseDir() {
        try {
            MapView mv = MapView.getMapView();
            if (mv != null && mv.getContext() != null) {
                File dir = new File(mv.getContext().getCacheDir(), "hk_drone_map");
                if (dir.isDirectory() || dir.mkdirs()) {
                    return dir;
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private File getDailyRfzCacheFile(String dateStr) {
        File dir = getCacheBaseDir();
        if (dir == null) return null;
        return new File(dir, "cad_rfz_" + dateStr + ".json");
    }

    private void writeDailyRfzCache(String dateStr, String content) {
        try {
            File dir = getCacheBaseDir();
            if (dir == null) return;
            // Clean up older daily cache files
            File[] existing = dir.listFiles();
            if (existing != null) {
                for (File f : existing) {
                    if (f.getName().startsWith("cad_rfz_") && !f.getName().equals("cad_rfz_" + dateStr + ".json")) {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                }
            }
            File out = new File(dir, "cad_rfz_" + dateStr + ".json");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(content.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            Log.w(TAG, "Unable to cache daily RFZ response", e);
        }
    }

    private String readAssetUtf8(String assetName) throws Exception {
        try (InputStream is = pluginContext.getAssets().open(assetName)) {
            return readStreamUtf8(is);
        }
    }

    private static String readFileUtf8(File file) throws Exception {
        try (InputStream is = new FileInputStream(file)) {
            return readStreamUtf8(is);
        }
    }

    private static String readStreamUtf8(InputStream is) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            char[] buf = new char[8192];
            int n;
            while ((n = br.read(buf)) != -1) {
                sb.append(buf, 0, n);
            }
        }
        return sb.toString();
    }

    private static String httpGet(String urlStr, int timeoutMs) throws Exception {
        return httpGetWithHeader(urlStr, timeoutMs, null, null);
    }

    private static String httpGetWithHeader(
            String urlStr, int timeoutMs, String headerName, String headerVal) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(timeoutMs);
        conn.setReadTimeout(timeoutMs);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("User-Agent", "HKDroneMapATAK/1.0");
        if (headerName != null && headerVal != null && !headerVal.isEmpty()) {
            conn.setRequestProperty(headerName, headerVal);
        }
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new RuntimeException("HTTP " + code + " for " + urlStr);
            }
            try (InputStream is = conn.getInputStream()) {
                return readStreamUtf8(is);
            }
        } finally {
            conn.disconnect();
        }
    }

    private static String httpPostForm(String urlStr, String formBody, int timeoutMs) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setConnectTimeout(timeoutMs);
        conn.setReadTimeout(timeoutMs);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
        conn.setRequestProperty("User-Agent", "HKDroneMapATAK/1.0");
        byte[] bytes = formBody.getBytes(StandardCharsets.UTF_8);
        conn.setFixedLengthStreamingMode(bytes.length);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(bytes);
        }
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new RuntimeException("HTTP " + code + " for " + urlStr);
            }
            try (InputStream is = conn.getInputStream()) {
                return readStreamUtf8(is);
            }
        } finally {
            conn.disconnect();
        }
    }

    public static String getTodayHktDateStr() {
        Calendar hkt = Calendar.getInstance(DaylightStatus.HKT_ZONE);
        return String.format(Locale.US, "%04d-%02d-%02d",
                hkt.get(Calendar.YEAR),
                hkt.get(Calendar.MONTH) + 1,
                hkt.get(Calendar.DAY_OF_MONTH));
    }
}
