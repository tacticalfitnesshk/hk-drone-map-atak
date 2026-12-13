package com.atakmap.android.hkdronemap.plugin;

import com.atakmap.android.hkdronemap.plugin.data.AdsbParser;
import com.atakmap.android.hkdronemap.plugin.data.CadRfzParser;
import com.atakmap.android.hkdronemap.plugin.data.HelipadKmlParser;
import com.atakmap.android.hkdronemap.plugin.data.HkoSunriseSunsetParser;
import com.atakmap.android.hkdronemap.plugin.data.ParaglidingParser;
import com.atakmap.android.hkdronemap.plugin.data.PolygonSimplifier;
import com.atakmap.android.hkdronemap.plugin.data.PowerGridParser;
import com.atakmap.android.hkdronemap.plugin.model.AdsbAircraft;
import com.atakmap.android.hkdronemap.plugin.model.AdsbTrackHistory;
import com.atakmap.android.hkdronemap.plugin.model.DaylightStatus;
import com.atakmap.android.hkdronemap.plugin.model.HelipadItem;
import com.atakmap.android.hkdronemap.plugin.model.LatLon;
import com.atakmap.android.hkdronemap.plugin.model.ParaglidingArea;
import com.atakmap.android.hkdronemap.plugin.model.PowerLineItem;
import com.atakmap.android.hkdronemap.plugin.model.RfzZone;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class HkDroneParsersAndDaylightTest {

    private static File assetFile(String name) {
        File f = new File("src/main/assets/" + name);
        if (!f.isFile()) {
            f = new File("app/src/main/assets/" + name);
        }
        assertTrue("Asset missing: " + f.getAbsolutePath(), f.isFile());
        return f;
    }

    @Test
    public void testCadRfzSeedAndProhibitionCircle() throws Exception {
        String json = new String(Files.readAllBytes(assetFile("cad_rfz_seed.json").toPath()), StandardCharsets.UTF_8);
        List<RfzZone> zones = CadRfzParser.parse(json);

        // Must have Prohibition Flight Area circle + ~294 CAD RFZ polygons
        assertTrue("Expected > 200 RFZ zones, got " + zones.size(), zones.size() > 200);

        RfzZone prohib = zones.get(0);
        assertEquals(RfzZone.PROHIBITION_UID, prohib.uid);
        assertTrue(prohib.isProhibitionCircle());
        assertEquals(22.3133, prohib.center.lat, 1e-6);
        assertEquals(114.0433, prohib.center.lon, 1e-6);
        assertEquals(2500.0, prohib.radiusMeters, 1e-3);

        // Verify every CAD RFZ polygon has >= 3 clean vertices
        for (int i = 1; i < zones.size(); i++) {
            RfzZone z = zones.get(i);
            assertFalse(z.isProhibitionCircle());
            assertTrue("Polygon " + z.name + " has < 3 vertices", z.vertices.size() >= 3);
            assertNotNull(z.uid);
        }
    }

    @Test
    public void testHelipadsKmlParsing() throws Exception {
        try (FileInputStream fis = new FileInputStream(assetFile("helipads.kml"))) {
            List<HelipadItem> pads = HelipadKmlParser.parse(fis);
            assertEquals("Expected all 142 HK helipads from Helipads.kml", 142, pads.size());

            HelipadItem first = pads.get(0);
            assertEquals("Black Point Power Station Helipad", first.name);
            assertEquals("CP16", first.localCode);
            assertEquals(22.41326, first.lat, 1e-4);
            assertEquals(113.908782, first.lon, 1e-4);

            HelipadItem second = pads.get(1);
            assertEquals("Black Point Radar Station Heliport", second.name);
            assertTrue(second.hasElevation());
            assertEquals(404, second.elevationFt);
        }
    }

    @Test
    public void testPowerGridParsing() throws Exception {
        String json = new String(Files.readAllBytes(assetFile("hk_power_grid.json").toPath()), StandardCharsets.UTF_8);
        PowerGridParser.PowerGridData grid = PowerGridParser.parse(json);

        assertTrue("Expected > 200 HK overhead lines, got " + grid.lines.size(), grid.lines.size() > 200);
        assertTrue("Expected > 1000 HK electrical towers, got " + grid.towers.size(), grid.towers.size() > 1000);

        assertEquals(400, PowerGridParser.parseMaxVoltageKv("132000;400000"));
        assertEquals(132, PowerGridParser.parseMaxVoltageKv("132000"));
        assertEquals(0, PowerGridParser.parseMaxVoltageKv(""));

        boolean saw400kv = false;
        for (PowerLineItem l : grid.lines) {
            if (l.tier == PowerLineItem.VoltageTier.ULTRA_HIGH_400KV) saw400kv = true;
            assertTrue(l.points.size() >= 2);
        }
        assertTrue("Expected 400kV lines in HK transmission grid", saw400kv);
    }

    @Test
    public void testParaglidingSeedParsing() throws Exception {
        String json = new String(Files.readAllBytes(assetFile("cad_paragliding_seed.json").toPath()), StandardCharsets.UTF_8);
        List<ParaglidingArea> areas = ParaglidingParser.parse(json);

        assertEquals("Expected all 8 CAD Paragliding Areas", 8, areas.size());
        for (ParaglidingArea area : areas) {
            assertTrue("Expected >= 4 vertices for " + area.nameEn, area.vertices.size() >= 4);
            assertFalse(area.operatingAltitude.isEmpty());
        }
        assertEquals("Long Ke Wan", areas.get(0).nameEn);
        assertEquals("SFC - 2000 ft AMSL", areas.get(0).operatingAltitude);
    }

    @Test
    public void testHkoSunriseSunsetAndDaylightThresholds() throws Exception {
        String sample = "{\"fields\":[\"YYYY-MM-DD\",\"RISE\",\"TRAN.\",\"SET\"],"
                + "\"data\":[[\"2026-12-13\",\"06:54\",\"12:17\",\"17:41\"]]}";
        DaylightStatus status = HkoSunriseSunsetParser.parse(sample);

        assertEquals("2026-12-13", status.dateStr);
        assertEquals("06:54", status.getSunriseText());
        assertEquals("17:41", status.getSunsetText());
        assertEquals("06:24 – 18:11 HKT", status.getLegalWindowText());

        // 06:23 HKT = 31 mins before sunrise -> YELLOW WARNING
        DaylightStatus.Evaluation eBefore31 = status.evaluateAtMinutes(6 * 60 + 23);
        assertEquals(DaylightStatus.LightState.YELLOW_NIGHT_WARNING, eBefore31.state);

        // 06:24 HKT = exactly 30 mins before sunrise -> GREENLIGHT (twilight buffer)
        DaylightStatus.Evaluation eBefore30 = status.evaluateAtMinutes(6 * 60 + 24);
        assertEquals(DaylightStatus.LightState.GREEN_DAYLIGHT, eBefore30.state);
        assertTrue(eBefore30.inTwilightBuffer);

        // 12:15 HKT = midday -> GREENLIGHT
        DaylightStatus.Evaluation eNoon = status.evaluateAtMinutes(12 * 60 + 15);
        assertEquals(DaylightStatus.LightState.GREEN_DAYLIGHT, eNoon.state);
        assertFalse(eNoon.inTwilightBuffer);

        // 18:11 HKT = exactly 30 mins after sunset -> GREENLIGHT (twilight buffer)
        DaylightStatus.Evaluation eAfter30 = status.evaluateAtMinutes(18 * 60 + 11);
        assertEquals(DaylightStatus.LightState.GREEN_DAYLIGHT, eAfter30.state);
        assertTrue(eAfter30.inTwilightBuffer);

        // 18:12 HKT = 31 mins after sunset -> YELLOW WARNING
        DaylightStatus.Evaluation eAfter31 = status.evaluateAtMinutes(18 * 60 + 12);
        assertEquals(DaylightStatus.LightState.YELLOW_NIGHT_WARNING, eAfter31.state);

        // Offline NOAA fallback for 2026-12-13 should be within 5 minutes of HKO 06:54 / 17:41
        DaylightStatus fallback = DaylightStatus.computeOfflineHongKongFallback(2026, 12, 13);
        assertTrue("Fallback sunrise off: " + fallback.getSunriseText(),
                Math.abs(fallback.sunriseMinutes - status.sunriseMinutes) <= 5);
        assertTrue("Fallback sunset off: " + fallback.getSunsetText(),
                Math.abs(fallback.sunsetMinutes - status.sunsetMinutes) <= 5);
    }

    @Test
    public void testPolygonSimplifierReducesDenseRing() {
        List<LatLon> circle = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            double ang = 2.0 * Math.PI * i / 400.0;
            circle.add(new LatLon(22.3 + 0.01 * Math.sin(ang), 114.1 + 0.01 * Math.cos(ang)));
        }
        circle.add(circle.get(0)); // duplicate closing vertex

        List<LatLon> simplified = PolygonSimplifier.cleanAndSimplifyRing(circle, 0.00014, 80);
        assertTrue("Expected < 100 vertices after simplification, got " + simplified.size(),
                simplified.size() < 100);
        assertTrue("Expected >= 12 vertices to preserve circle shape", simplified.size() >= 12);
    }

    @Test
    public void testAdsbAirplanesLiveParsing() throws Exception {
        String sample = "{"
                + "\"ac\":["
                + "{\"hex\":\"781978\",\"flight\":\"CCA8352 \",\"r\":\"B-30FU\",\"t\":\"A20N\",\"desc\":\"AIRBUS A-320neo\","
                + "\"alt_baro\":13800,\"gs\":394.8,\"track\":47.05,\"baro_rate\":640,\"squawk\":\"3161\",\"category\":\"A3\","
                + "\"lat\":22.363495,\"lon\":113.63329,\"seen\":0.4},"
                + "{\"hex\":\"78920c\",\"flight\":\"GFS175  \",\"r\":\"B-LVH\",\"t\":\"EC75\",\"desc\":\"AIRBUS H175\","
                + "\"alt_baro\":1200,\"gs\":112.0,\"track\":210.0,\"baro_rate\":-128,\"squawk\":\"7000\",\"category\":\"A7\","
                + "\"lat\":22.3100,\"lon\":114.1700,\"seen\":0.2},"
                + "{\"hex\":\"780001\",\"flight\":\"CPA101  \",\"alt_baro\":\"ground\",\"gs\":12.0,\"track\":90.0,"
                + "\"lat\":22.3080,\"lon\":113.9185,\"seen\":1.0},"
                + "{\"hex\":\"780002\",\"flight\":\"TUG01   \",\"category\":\"C2\",\"gs\":8.0,"
                + "\"lat\":22.3100,\"lon\":113.9200,\"seen\":1.0},"
                + "{\"hex\":\"780003\",\"flight\":\"TAXI99  \",\"gs\":14.0,"
                + "\"lat\":22.3110,\"lon\":113.9210,\"seen\":1.0}"
                + "]}";

        List<AdsbAircraft> list = AdsbParser.parse(sample);
        // Grounded aircraft (alt_baro="ground"), surface vehicles (cat C2), and taxiing unknown-alt (<30 kt) must be excluded
        assertEquals(2, list.size());

        AdsbAircraft jet = list.get(0);
        assertEquals("CCA8352", jet.callsign);
        assertEquals("B-30FU", jet.registration);
        assertEquals(13800, jet.altitudeFt);
        assertFalse(jet.isHelicopter());
        assertFalse(jet.isGfs());
        assertFalse(jet.isLowAltitude());
        assertTrue("Expected distance within 35 nm of HK, got " + jet.distanceNmFromHk,
                jet.distanceNmFromHk > 20.0 && jet.distanceNmFromHk < 35.0);

        AdsbAircraft heli = list.get(1);
        assertEquals("GFS175", heli.callsign);
        assertTrue(heli.isHelicopter());
        assertTrue(heli.isGfs());
        assertEquals(AdsbAircraft.GfsAirframeType.HELICOPTER, heli.getGfsAirframeType());
        assertTrue(heli.isLowAltitude());
        assertEquals("-128 fpm", heli.getVerticalRateText());
    }

    @Test
    public void testHkGfsFleetAndHelicopterIdentification() throws Exception {
        String sample = "{"
                + "\"ac\":["
                // GFS Challenger 605 detected purely by Mode-S hex (no callsign/reg)
                + "{\"hex\":\"780a74\",\"alt_baro\":8500,\"gs\":260,\"track\":180,\"lat\":22.25,\"lon\":114.10},"
                // GFS DA42 NG patrol twin-prop detected by hex/reg
                + "{\"hex\":\"780a68\",\"flight\":\"HKG03   \",\"r\":\"B-LVC\",\"t\":\"DA42\",\"alt_baro\":2200,\"lat\":22.30,\"lon\":114.20},"
                // GFS Airbus H175 detected by Mode-S hex 789208 (B-LVD)
                + "{\"hex\":\"789208\",\"flight\":\"BLVD    \",\"alt_baro\":900,\"lat\":22.28,\"lon\":114.18},"
                // Civilian helicopter (non-GFS Sky Shuttle AW139)
                + "{\"hex\":\"780555\",\"flight\":\"EMU01   \",\"r\":\"B-MHJ\",\"t\":\"A139\",\"alt_baro\":1500,\"category\":\"A7\",\"lat\":22.29,\"lon\":114.15},"
                // Airborne aircraft with unknown altitude -> treated as caution orange (isLowAltitude == true)
                + "{\"hex\":\"780999\",\"flight\":\"UNK99   \",\"lat\":22.32,\"lon\":114.12}"
                + "]}";

        List<AdsbAircraft> list = AdsbParser.parse(sample);
        assertEquals(5, list.size());

        AdsbAircraft gfsJet = list.get(0);
        assertTrue(gfsJet.isGfs());
        assertEquals(AdsbAircraft.GfsAirframeType.JET, gfsJet.getGfsAirframeType());
        assertEquals("B-LVA", gfsJet.registration);
        assertFalse(gfsJet.isHelicopter());

        AdsbAircraft gfsProp = list.get(1);
        assertTrue(gfsProp.isGfs());
        assertEquals(AdsbAircraft.GfsAirframeType.PROP, gfsProp.getGfsAirframeType());
        assertFalse(gfsProp.isHelicopter());

        AdsbAircraft gfsHeli = list.get(2);
        assertTrue(gfsHeli.isGfs());
        assertEquals(AdsbAircraft.GfsAirframeType.HELICOPTER, gfsHeli.getGfsAirframeType());
        assertTrue(gfsHeli.isHelicopter());
        assertEquals("B-LVD", gfsHeli.registration);

        AdsbAircraft civilHeli = list.get(3);
        assertFalse(civilHeli.isGfs());
        assertEquals(AdsbAircraft.GfsAirframeType.NONE, civilHeli.getGfsAirframeType());
        assertTrue(civilHeli.isHelicopter());
        assertTrue(civilHeli.isLowAltitude());

        AdsbAircraft unknownAlt = list.get(4);
        assertFalse(unknownAlt.onGround);
        assertEquals("Unknown", unknownAlt.getAltitudeText());
        assertTrue("Unknown-altitude airborne aircraft should be treated as caution orange",
                unknownAlt.isLowAltitude());
    }

    @Test
    public void testAdsbTrackHistoryRecordingAndPruning() {
        AdsbTrackHistory history = new AdsbTrackHistory();
        long t0 = 1_700_000_000_000L;

        AdsbAircraft p1 = new AdsbAircraft("78920C", "GFS175", "B-LVH", "EC75", "AIRBUS H175", "A7",
                22.3000, 114.1000, 1500, false, 110.0, 90.0, 0, "7000", 0.2);
        // Jitter move (< 20 m) should be deduplicated
        AdsbAircraft p1Jitter = new AdsbAircraft("78920C", "GFS175", "B-LVH", "EC75", "AIRBUS H175", "A7",
                22.30005, 114.10005, 1500, false, 110.0, 90.0, 0, "7000", 0.2);
        // Real move (~1.08 nm north)
        AdsbAircraft p2 = new AdsbAircraft("78920C", "GFS175", "B-LVH", "EC75", "AIRBUS H175", "A7",
                22.3180, 114.1000, 1600, false, 115.0, 0.0, 128, "7000", 0.1);
        AdsbAircraft other = new AdsbAircraft("781978", "CCA8352", "B-30FU", "A20N", "A320neo", "A3",
                22.4000, 114.2000, 12000, false, 380.0, 45.0, 0, "3161", 0.2);

        history.recordSnapshot(java.util.Arrays.asList(p1, other), t0);
        history.recordSnapshot(java.util.Collections.singletonList(p1Jitter), t0 + 10_000L);
        history.recordSnapshot(java.util.Collections.singletonList(p2), t0 + 20_000L);

        assertEquals(2, history.getTrackPoints(p1.uid).size());
        assertTrue("Expected ~1.08 nm track distance", history.getTrackDistanceNm(p1.uid) > 1.0);

        assertTrue(history.toggleTracking(p1.uid));
        assertTrue(history.isTracking(p1.uid));
        assertEquals(1, history.getTrackedCount());

        // After 15 minutes, untracked aircraft is pruned while tracked aircraft trail is preserved
        history.recordSnapshot(java.util.Collections.emptyList(), t0 + 15L * 60L * 1000L);
        assertEquals(0, history.getTrackPoints(other.uid).size());
        assertEquals(2, history.getTrackPoints(p1.uid).size());

        assertEquals(1, history.clearAllTracked());
        assertEquals(0, history.getTrackedCount());
    }
}
