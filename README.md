# HK Drone Map — ATAK-CIV 5.7.0 Plugin & Browser Preview

Hong Kong Small Unmanned Aircraft (SUA / drone) flight safety & airspace awareness plugin for **ATAK-CIV 5.7.0**, bundled with all Hong Kong spatial databases, a **MacBook Browser Preview**, and a **daily GitHub Actions database sync workflow**.

## Features

1. **HKO Sunrise / Sunset Daylight Status Banner (Pinned Top)**
   - Live Hong Kong Observatory (`dataType=SRS`) Sunrise, Solar Transit, and Sunset times (with offline NOAA astronomical fallback for Hong Kong).
   - Evaluates **HK CAD Cap. 448G legal daylight flying hours** (`Sunrise − 30 min` to `Sunset + 30 min`):
     - **GREENLIGHT**: Inside legal daylight flying hours.
     - **YELLOW WARNING**: More than 30 minutes before sunrise or more than 30 minutes after sunset.
2. **Toggle 1 — CAD Daily RFZ & 2.5 km Prohibition Flight Area (Direct Native ATAK Geofencing)**
   - Daily live updates from CAD eSUA (`POST https://esua.cad.gov.hk/web/droneMap/getData`, ~294 WGS84 polygons, Douglas-Peucker simplified + daily cache + GitHub daily mirror fallback + bundled offline seed).
   - Includes the permanent **Prohibition Flight Area** circle centered at **`22.3133° N, 114.0433° E`** with radius **`2.5 km` (`2,500 m`)** (`DrawingCircle`).
   - One-tap conversion of any RFZ polygon, the 2.5 km Prohibition Circle, nearby RFZs (within 5 km), or all RFZs directly into native ATAK `GeoFence` monitors (`GeoFenceComponent` + `GeoFenceDatabase` + `GeoFenceReceiver.EDIT`).
3. **Toggle 2 — Hong Kong Helipads**
   - 142 Hong Kong helipads parsed from bundled [`app/src/main/assets/helipads.kml`](app/src/main/assets/helipads.kml) (+ [`databases/Helipads.qmd`](databases/Helipads.qmd)) with custom blue `H` icons, local codes, and elevations.
4. **Toggle 3 — Overhead Cables & Electrical Cable Towers (All of Hong Kong)**
   - 235 voltage-coded overhead power lines (`400 kV`, `132 kV`, `<132 kV` / minor) and 1,210 zoom-culled electrical cable towers ([`app/src/main/assets/hk_power_grid.json`](app/src/main/assets/hk_power_grid.json)).
5. **Toggle 4 — CAD Paragliding Activity Areas**
   - Live CAD CSDI WFS (`cad_rcd_1697012233561_39672`) + bundled offline seed ([`app/src/main/assets/cad_paragliding_seed.json`](app/src/main/assets/cad_paragliding_seed.json)) reconstructing all 8 official boundary polygons with operating altitude ceilings (`SFC - 1000..2500 ft AMSL`).
6. **Toggle 5 — Live ADS-B Traffic (30 nm around Hong Kong)**
   - Polls `https://api.airplanes.live/v2/point/22.3193/114.1694/30` every 10 seconds (supports saving an `airplanes.live` `X-API-Key` inside ATAK or `AIRPLANES_LIVE_API_KEY` for the browser preview, with automatic open readsb v2 fallback via `adsb.lol` / `adsb.fi` when no key is set).
   - Displays heading-rotated fixed-wing & helicopter icons (amber-orange for low-altitude `≤ 3,000 ft`, lime-green above `3,000 ft`, slate on ground) with a subtle 30 nm coverage ring, zero map label clutter, and full aircraft telemetry in the side-pane inspector on tap.

## Databases Included in This Repository

See [`databases/README.md`](databases/README.md) for the complete dataset inventory, schemas, and refresh commands. A daily GitHub Actions workflow ([`.github/workflows/update-databases.yml`](.github/workflows/update-databases.yml)) runs at **00:15 HKT** to keep `cad_rfz_seed.json` and `cad_paragliding_seed.json` updated directly on GitHub.

## Preview on MacBook Browser

```bash
./scripts/preview-browser.sh 8765
# Open http://127.0.0.1:8765 in Safari / Chrome
```

## Build, Test & Deploy to TAKwerx Terminal

1. Copy `template.local.properties` to `local.properties` and point to your Android SDK (API 36) and ATAK-CIV 5.7.0 SDK (not committed to git).
2. Run unit tests & build APKs:
   ```bash
   ./gradlew testCivDebugUnitTest assembleCivDebug assembleCivRelease
   ```
3. Install onto a connected Android device or TAKwerx emulator:
   ```bash
   takwerx plugin app/build/outputs/apk/civ/debug/ATAK-Plugin-hk-drone-map-0.1--5.7.0-civ-debug.apk
   takwerx atak
   ```

## Releases & Update History

- See [`CHANGELOG.md`](CHANGELOG.md) for the complete version history and SHA-256 checksums.
- **Current Release**: **V1 (`v1.0.0`)** — `2026-12-13` (TAK.gov signed `civ-release` APK & AAB for ATAK-CIV 5.7.0).
