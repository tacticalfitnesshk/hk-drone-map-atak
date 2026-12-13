# HK Drone Map — Databases & Spatial Datasets

All spatial databases used by both the **ATAK-CIV 5.7.0 Android plugin** and the **MacBook Browser Preview** live in this repository under [`app/src/main/assets/`](../app/src/main/assets/) (single source of truth compiled into the APK and served by `preview/server.py`), alongside original GIS metadata here in `databases/`.

## Dataset Inventory

| Dataset | File Path | Features | Primary Live Source | Update Cadence |
|---|---|---:|---|---|
| **CAD Restricted Flying Zones (RFZ)** | [`app/src/main/assets/cad_rfz_seed.json`](../app/src/main/assets/cad_rfz_seed.json) | 294 polygons | Civil Aviation Department eSUA (`POST https://esua.cad.gov.hk/web/droneMap/getData`) | Daily live sync in app + daily GitHub Actions commit (`00:15 HKT`) |
| **Prohibition Flight Area (2.5 km)** | Built-in constant (`RfzZone.PROHIBITION_UID`) | 1 circle (`22.3133° N, 114.0433° E`, `r = 2.5 km`) | Air Navigation (Flight Prohibition) Order (Cap. 448E) | Permanent |
| **Hong Kong Helipads** | [`app/src/main/assets/helipads.kml`](../app/src/main/assets/helipads.kml) (+ [`databases/Helipads.qmd`](./Helipads.qmd)) | 142 helipads | User-curated HK Helipads KML | Version-controlled in repo |
| **Overhead Cables & Electrical Towers** | [`app/src/main/assets/hk_power_grid.json`](../app/src/main/assets/hk_power_grid.json) | 235 lines · 1,210 towers | OpenStreetMap Hong Kong (`power=line|minor_line`, `power=tower`) | Periodic refresh via `scripts/fetch_assets.py` |
| **CAD Paragliding Activity Areas** | [`app/src/main/assets/cad_paragliding_seed.json`](../app/src/main/assets/cad_paragliding_seed.json) | 8 areas | CAD CSDI WFS (`cad_rcd_1697012233561_39672`, `csdi:geotagging`) | Live WFS sync in app + daily GitHub Actions commit |
| **HKO Sunrise & Sunset (SRS)** | Live API (`dataType=SRS`) + offline NOAA fallback | Daily HKT rise/transit/set | Hong Kong Observatory Open Data API | Live daily sync in app |

## Manual Database Refresh

```bash
# Refresh all databases (CAD RFZ, CAD Paragliding, HK Power Grid)
python3 scripts/fetch_assets.py all

# Refresh individual databases
python3 scripts/fetch_assets.py rfz
python3 scripts/fetch_assets.py paragliding
python3 scripts/fetch_assets.py power
```
