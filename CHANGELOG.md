# Changelog

All notable changes to **HK Drone Map** (ATAK-CIV Plugin) are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.0] - 2026-12-13

### Added
- **V1 TAK.gov Signed Release** for **ATAK-CIV 5.7.0** (`civ-release` APK & AAB).
- Signed with official TAK.gov Third-Party Pipeline release certificate (`CN=TAK Product Center ATAK Untrusted Plugin Release`, SHA-256 `F2:4A:38:05:72:75:FC:EC:F6:7B:E9:75:AB:80:3D:12:F7:5D:C2:35:81:BE:F6:9C:BA:9E:B0:3A:15:BB:8C:17`).
- Full Hong Kong SUA / drone airspace awareness suite:
  - **HKO Sunrise / Sunset Daylight Status Banner** (HK CAD Cap. 448G legal daylight window with offline NOAA fallback).
  - **CAD Daily RFZ & 2.5 km Prohibition Flight Area** with direct native ATAK `GeoFence` arming (All / Nearby 5 km / per-zone).
  - **142 Hong Kong Helipads** (`helipads.kml`), zoom-culled for map clarity.
  - **Overhead Power Cables & 1,210 Electrical Cable Towers** (`hk_power_grid.json`).
  - **CAD Paragliding Activity Areas** (live CSDI WFS + offline seed).
  - **Live ADS-B Traffic (30 nm around Hong Kong)** with grounded/surface aircraft filtering, HK GFS special markers, and rotorcraft detection.
- Attached sanitized TAK.gov build log, ProGuard mapping, Fortify static analysis report (`1` finding across 27 source files), and CycloneDX SBOM (`bom.json` / `bom.xml`).

### Release Artifacts (`v1.0.0`)
| File | SHA-256 |
| --- | --- |
| `ATAK-Plugin-hk-drone-map-0.1--5.7.0-civ-release.apk` | `99e470fa9a9525995ee0c6d39ca76f4abb33b2ec59f96f95af597cb87a307966` |
| `ATAK-Plugin-hk-drone-map-0.1--5.7.0-civ-release.aab` | `f7532be4ef5e8269d3f29797e930b62e757cc24c6da656003fcc72bd8e02dfda` |
| `HKDroneMap-v1.0.0-takgov-reports.zip` | `ddccbc414beb3e300fcb4613933fc7576ec31bacfabf31322ed370d050915180` |
