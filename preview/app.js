(() => {
  const PROHIBITION = {
    uid: 'hkdm-prohibition-area-2500m',
    name: 'Prohibition Flight Area (2.5 km)',
    lat: 22.3133,
    lon: 114.0433,
    radiusMeters: 2500,
    effective: 'Permanent — Cap. 448E Air Navigation (Flight Prohibition) Order',
    authority: 'Air Navigation (Flight Prohibition) Order (Cap. 448E)',
  };

  // --- Map Setup ---
  const map = L.map('map', {
    center: [22.332, 114.135],
    zoom: 11,
    maxZoom: 22,
    zoomControl: true,
    preferCanvas: true,
  });

  const basemaps = {
    dark: L.tileLayer(
      'https://mapapi.geodata.gov.hk/gs/api/v1.0.0/xyz/basemap/wgs84/{z}/{x}/{y}.png',
      {
        attribution: '&copy; Lands Department, HKSARG',
        maxNativeZoom: 19,
        maxZoom: 22,
        className: 'hk-dark-tiles',
      }
    ),
    satellite: L.tileLayer(
      'https://mapapi.geodata.gov.hk/gs/api/v1.0.0/xyz/imagery/wgs84/{z}/{x}/{y}.png',
      { attribution: '&copy; Lands Department, HKSARG (Aerial Imagery)', maxNativeZoom: 19, maxZoom: 22 }
    ),
    osm: L.tileLayer(
      'https://mapapi.geodata.gov.hk/gs/api/v1.0.0/xyz/basemap/wgs84/{z}/{x}/{y}.png',
      { attribution: '&copy; Lands Department, HKSARG', maxNativeZoom: 19, maxZoom: 22 }
    ),
  };
  let activeBasemap = basemaps.dark.addTo(map);

  document.querySelectorAll('.bm-btn').forEach((btn) => {
    btn.addEventListener('click', () => {
      document.querySelectorAll('.bm-btn').forEach((b) => b.classList.remove('active'));
      btn.classList.add('active');
      map.removeLayer(activeBasemap);
      activeBasemap = basemaps[btn.dataset.bm].addTo(map);
    });
  });

  // --- Layer Groups (all map layers enabled by default) ---
  const rfzLayerGroup = L.layerGroup().addTo(map);
  const helipadLayerGroup = L.layerGroup().addTo(map);
  const powerLineGroup = L.layerGroup();
  const powerTowerGroup = L.layerGroup();
  const paraglidingLayerGroup = L.layerGroup().addTo(map);
  const adsbTrackLayerGroup = L.layerGroup().addTo(map);
  const adsbLayerGroup = L.layerGroup().addTo(map);

  // --- State ---
  const state = {
    rfzZones: [],
    helipads: [],
    powerLines: [],
    powerTowers: [],
    paraglidingAreas: [],
    adsbAircraft: [],
    adsbHistory: new Map(),      // uid -> Array<[lat, lon]>
    adsbLastKnown: new Map(),    // uid -> item
    trackedAdsbUids: new Set(),  // uids actively drawing flight paths
    adsbSource: 'airplanes.live',
    adsbTimer: null,
    adsbApiKey: localStorage.getItem('hkdm_airplanes_live_key') || '',
    mapVisible: true,
    layers: {
      rfz: true,
      helipads: true,
      power: true,
      paragliding: true,
      adsb: true,
    },
    rfzDate: '',
    rfzSource: 'seed',
    pgSource: 'seed',
    srs: { date: '', riseMin: 6 * 60 + 54, setMin: 17 * 60 + 41, source: 'fallback' },
    simMinutes: null, // null => live HKT
    armedUids: new Set(),
    layerByUid: new Map(),
    selected: null,
    droneMarker: null,
  };

  // --- Helpers ---
  function hktNowParts() {
    const now = new Date();
    const hktMs = now.getTime() + (now.getTimezoneOffset() + 480) * 60000;
    const d = new Date(hktMs);
    const yyyy = d.getFullYear();
    const mm = String(d.getMonth() + 1).padStart(2, '0');
    const dd = String(d.getDate()).padStart(2, '0');
    return {
      dateStr: `${yyyy}-${mm}-${dd}`,
      minutes: d.getHours() * 60 + d.getMinutes(),
    };
  }

  function fmtMin(m) {
    const c = ((m % 1440) + 1440) % 1440;
    return `${String(Math.floor(c / 60)).padStart(2, '0')}:${String(c % 60).padStart(2, '0')}`;
  }

  function fmtDur(m) {
    if (m < 60) return `${m}m`;
    return `${Math.floor(m / 60)}h ${m % 60}m`;
  }

  function parseHhMm(str) {
    if (!str) return -1;
    const p = str.trim().split(':');
    if (p.length < 2) return -1;
    return parseInt(p[0], 10) * 60 + parseInt(p[1], 10);
  }

  function haversineMeters(lat1, lon1, lat2, lon2) {
    const R = 6371000;
    const dLat = ((lat2 - lat1) * Math.PI) / 180;
    const dLon = ((lon2 - lon1) * Math.PI) / 180;
    const a =
      Math.sin(dLat / 2) ** 2 +
      Math.cos((lat1 * Math.PI) / 180) *
        Math.cos((lat2 * Math.PI) / 180) *
        Math.sin(dLon / 2) ** 2;
    return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0, 1 - a)));
  }

  function pointInPolygon(lat, lon, ringLatLon) {
    let inside = false;
    for (let i = 0, j = ringLatLon.length - 1; i < ringLatLon.length; j = i++) {
      const yi = ringLatLon[i][0], xi = ringLatLon[i][1];
      const yj = ringLatLon[j][0], xj = ringLatLon[j][1];
      const intersect =
        yi > lat !== yj > lat && lon < ((xj - xi) * (lat - yi)) / (yj - yi + 1e-12) + xi;
      if (intersect) inside = !inside;
    }
    return inside;
  }

  // --- Minimalistic Daylight / Night Flying Hours Banner (HKO SRS ±30m) ---
  function renderDaylightBanner() {
    const nowHkt = hktNowParts();
    const curMin = nowHkt.minutes;
    const rise = state.srs.riseMin;
    const set = state.srs.setMin;
    const legalStart = Math.max(0, rise - 30);
    const legalEnd = Math.min(1439, set + 30);

    const banner = document.getElementById('daylight-banner');
    const dot = document.getElementById('daylight-dot');
    const headline = document.getElementById('daylight-headline');

    const isGreen = curMin >= legalStart && curMin <= legalEnd;
    banner.classList.toggle('red', !isGreen);
    banner.classList.toggle('green', isGreen);
    dot.classList.toggle('red', !isGreen);
    dot.classList.toggle('green', isGreen);
    headline.textContent = isGreen ? 'Daylight Flying Hours' : 'Night Flying Hours';
  }

  // --- Styling & Geofence State ---
  function applyGeofenceStyles() {
    state.layerByUid.forEach((layer, uid) => {
      const armed = state.armedUids.has(uid);
      if (uid === PROHIBITION.uid) {
        layer.setStyle({
          color: armed ? '#facc15' : '#ef4444',
          fillColor: armed ? '#f97316' : '#e53935',
          fillOpacity: armed ? 0.35 : 0.22,
          weight: armed ? 2.8 : 1.3,
        });
      } else if (uid.startsWith('hkdm-pg-')) {
        layer.setStyle({
          color: armed ? '#facc15' : '#00e5ff',
          fillColor: armed ? '#f97316' : '#00bcd4',
          fillOpacity: armed ? 0.32 : 0.22,
          weight: armed ? 3 : 2,
        });
      } else {
        layer.setStyle({
          color: armed ? '#facc15' : '#ef4444',
          fillColor: armed ? '#f97316' : '#e53935',
          fillOpacity: armed ? 0.35 : 0.22,
          weight: armed ? 2.8 : 1.3,
        });
      }
    });

    const badge = document.getElementById('geofence-armed-badge');
    badge.textContent = `${state.armedUids.size} armed`;
    if (state.armedUids.size === 0) {
      document.getElementById('toggle-arm-all').checked = false;
      document.getElementById('toggle-arm-nearby').checked = false;
    }
    refreshInspectorGeofenceButton();
    evaluateDroneBreach();
  }

  function toggleGeofence(uid) {
    if (!uid) return;
    if (state.armedUids.has(uid)) {
      state.armedUids.delete(uid);
    } else {
      state.armedUids.add(uid);
      if (uid === PROHIBITION.uid || uid.startsWith('hkdm-rfz-')) {
        state.mapVisible = true;
        state.layers.rfz = true;
        syncLayerVisibility();
      }
    }
    applyGeofenceStyles();
  }

  function evaluateDroneBreach() {
    const banner = document.getElementById('breach-banner');
    const detail = document.getElementById('breach-detail');
    if (!state.droneMarker || state.armedUids.size === 0) {
      banner.classList.add('hidden');
      if (state.droneMarker) setDroneIcon(false);
      return;
    }
    const ll = state.droneMarker.getLatLng();
    const breached = [];

    for (const z of state.rfzZones) {
      if (!state.armedUids.has(z.uid)) continue;
      if (z.isProhibition) {
        const dist = haversineMeters(ll.lat, ll.lng, z.center[0], z.center[1]);
        if (dist <= z.radiusMeters) {
          breached.push(`${z.name} (${Math.round(dist)} m from center)`);
        }
      } else if (pointInPolygon(ll.lat, ll.lng, z.ring)) {
        breached.push(z.name);
      }
    }
    for (const pg of state.paraglidingAreas) {
      if (!state.armedUids.has(pg.uid)) continue;
      if (pointInPolygon(ll.lat, ll.lng, pg.ring)) {
        breached.push(`Paragliding: ${pg.nameEn}`);
      }
    }

    if (breached.length > 0) {
      setDroneIcon(true);
      detail.textContent = `Simulated UAS entered armed Geofence: ${breached.join(' · ')}`;
      banner.classList.remove('hidden');
    } else {
      setDroneIcon(false);
      banner.classList.add('hidden');
    }
  }

  function setDroneIcon(breach) {
    if (!state.droneMarker) return;
    state.droneMarker.setIcon(
      L.divIcon({
        className: '',
        html: `<div class="drone-icon ${breach ? 'breach' : ''}">UAS</div>`,
        iconSize: [30, 30],
        iconAnchor: [15, 15],
      })
    );
  }

  // --- Inspector ---
  function selectFeature(item, zoom = false) {
    state.selected = item;
    document.getElementById('inspector-category').textContent = item.category;
    document.getElementById('inspector-title').textContent = item.title;
    document.getElementById('inspector-details').textContent = item.details;
    document.getElementById('btn-inspector-zoom').textContent = 'Zoom';
    const gfBtn = document.getElementById('btn-inspector-geofence');
    gfBtn.classList.toggle('hidden', !item.geofenceable);
    refreshInspectorGeofenceButton();

    const trkBtn = document.getElementById('btn-inspector-track');
    trkBtn.classList.toggle('hidden', !item.trackableAdsb);
    refreshTrackButtons();

    const scrollEl = document.querySelector('.pane-scroll');
    if (scrollEl) scrollEl.scrollTo({ top: 0, behavior: 'smooth' });

    if (zoom && item.lat != null && item.lon != null) {
      map.setView([item.lat, item.lon], item.zoom || 13, { animate: true });
    }
  }

  function refreshInspectorGeofenceButton() {
    const gfBtn = document.getElementById('btn-inspector-geofence');
    if (!state.selected || !state.selected.geofenceable) return;
    const armed = state.armedUids.has(state.selected.uid);
    gfBtn.textContent = armed ? 'Disarm Geofence' : 'Make Geofence';
    gfBtn.classList.toggle('danger', armed);
    gfBtn.classList.toggle('primary', !armed);
  }

  // --- Render Layers ---
  function renderRfzLayer(rfzPayload) {
    rfzLayerGroup.clearLayers();
    state.rfzZones = [];

    // Remove old RFZ layer references while preserving paragliding
    for (const k of Array.from(state.layerByUid.keys())) {
      if (k === PROHIBITION.uid || k.startsWith('hkdm-rfz-')) {
        state.layerByUid.delete(k);
      }
    }

    // 1. 2.5 km Prohibition Flight Area Circle (22.3133 N, 114.0433 E)
    const prohibItem = {
      uid: PROHIBITION.uid,
      name: PROHIBITION.name,
      isProhibition: true,
      center: [PROHIBITION.lat, PROHIBITION.lon],
      radiusMeters: PROHIBITION.radiusMeters,
      effective: PROHIBITION.effective,
      authority: PROHIBITION.authority,
    };
    state.rfzZones.push(prohibItem);

    const prohibCircle = L.circle([PROHIBITION.lat, PROHIBITION.lon], {
      radius: PROHIBITION.radiusMeters,
      color: '#ef4444',
      fillColor: '#e53935',
      fillOpacity: 0.22,
      weight: 1.3,
    }).addTo(rfzLayerGroup);

    const openProhib = () =>
      selectFeature({
        uid: PROHIBITION.uid,
        category: 'PROHIBITION FLIGHT AREA (CAP. 448E)',
        title: PROHIBITION.name,
        details:
          `Center: ${PROHIBITION.lat.toFixed(4)}° N, ${PROHIBITION.lon.toFixed(4)}° E · Radius: 2.5 km (2,500 m)\n` +
          `Effective: ${PROHIBITION.effective}\n` +
          `Authority: ${PROHIBITION.authority}`,
        lat: PROHIBITION.lat,
        lon: PROHIBITION.lon,
        zoom: 13,
        geofenceable: true,
      });

    prohibCircle.on('click', openProhib);
    state.layerByUid.set(PROHIBITION.uid, prohibCircle);

    // 2. Daily CAD RFZ Polygons
    const features = (rfzPayload.data && rfzPayload.data.rfzFeatures) || [];
    features.forEach((f, idx) => {
      const coords = f.geometry && f.geometry.coordinates && f.geometry.coordinates[0];
      if (!coords || coords.length < 3) return;
      const ring = coords.map((c) => [c[1], c[0]]);
      const sum = ring.reduce((acc, p) => [acc[0] + p[0], acc[1] + p[1]], [0, 0]);
      const center = [sum[0] / ring.length, sum[1] / ring.length];
      const props = f.properties || {};
      const uid = `hkdm-rfz-${idx}-${(props.name || 'zone').slice(0, 16).replace(/[^a-z0-9]/gi, '')}`;
      const zone = {
        uid,
        name: props.name || `CAD RFZ #${idx + 1}`,
        isProhibition: false,
        ring,
        center,
        radiusMeters: 0,
        effective: props.effectiveDateTime || props.description || '',
        authority: props.description2 || 'Civil Aviation Department (CAD)',
      };
      state.rfzZones.push(zone);

      const poly = L.polygon(ring, {
        color: '#ef4444',
        fillColor: '#e53935',
        fillOpacity: 0.22,
        weight: 1.3,
      }).addTo(rfzLayerGroup);

      poly.on('click', () =>
        selectFeature({
          uid: zone.uid,
          category: 'CAD RESTRICTED FLYING ZONE (RFZ)',
          title: zone.name,
          details:
            `Centroid: ${center[0].toFixed(5)}° N, ${center[1].toFixed(5)}° E · ${ring.length} vertices\n` +
            `Effective: ${zone.effective || 'Active today'}\n` +
            `Authority: ${zone.authority}`,
          lat: center[0],
          lon: center[1],
          zoom: 13,
          geofenceable: true,
        })
      );
      state.layerByUid.set(uid, poly);
    });

    state.rfzDate = rfzPayload.date || '';
    state.rfzSource = rfzPayload.source || 'seed';
    updateLayersSummary();
    applyGeofenceStyles();
  }

  function renderHelipads(kmlText) {
    helipadLayerGroup.clearLayers();
    state.helipads = [];
    const doc = new DOMParser().parseFromString(kmlText, 'text/xml');
    const placemarks = Array.from(doc.getElementsByTagName('Placemark'));

    placemarks.forEach((pm, idx) => {
      const nameEl = pm.getElementsByTagName('name')[0];
      const name = nameEl ? nameEl.textContent.trim() : `Helipad #${idx + 1}`;
      const sd = {};
      Array.from(pm.getElementsByTagName('SimpleData')).forEach((el) => {
        sd[el.getAttribute('name')] = el.textContent.trim();
      });
      let lat = parseFloat(sd.latitude_deg);
      let lon = parseFloat(sd.longitude_deg);
      if (Number.isNaN(lat) || Number.isNaN(lon)) {
        const cEl = pm.getElementsByTagName('coordinates')[0];
        if (cEl) {
          const parts = cEl.textContent.trim().split(/[,\s]+/);
          lon = parseFloat(parts[0]);
          lat = parseFloat(parts[1]);
        }
      }
      if (Number.isNaN(lat) || Number.isNaN(lon)) return;
      state.helipads.push({
        uid: `hkdm-heli-${sd.id || idx}`,
        name,
        localCode: sd.local_code || '',
        type: sd.type || 'heliport',
        elevFt: sd.elevation_ft ? parseInt(sd.elevation_ft, 10) : null,
        lat,
        lon,
      });
    });

    updateLayersSummary();
    refreshVisibleHelipads();
  }

  function refreshVisibleHelipads() {
    helipadLayerGroup.clearLayers();
    if (!state.mapVisible || !state.layers.helipads) return;
    if (map.getZoom() <= 14) return;
    const bounds = map.getBounds();
    const heliIcon = L.divIcon({
      className: '',
      html: '<div class="heli-icon">H</div>',
      iconSize: [24, 24],
      iconAnchor: [12, 12],
    });
    for (const pad of state.helipads) {
      if (!bounds.contains([pad.lat, pad.lon])) continue;
      L.marker([pad.lat, pad.lon], { icon: heliIcon })
        .addTo(helipadLayerGroup)
        .on('click', () =>
          selectFeature({
            uid: pad.uid,
            category: 'HONG KONG HELIPAD (KML)',
            title: pad.localCode ? `${pad.localCode} — ${pad.name}` : pad.name,
            details:
              `Type: ${pad.type} · Elevation: ${pad.elevFt != null ? `${pad.elevFt} ft (${Math.round(pad.elevFt * 0.3048)} m)` : 'Unspecified'}\n` +
              `Coords: ${pad.lat.toFixed(5)}° N, ${pad.lon.toFixed(5)}° E`,
            lat: pad.lat,
            lon: pad.lon,
            zoom: 16,
            geofenceable: false,
          })
        );
    }
  }

  function renderPowerGrid(gridJson) {
    powerLineGroup.clearLayers();
    powerTowerGroup.clearLayers();
    state.powerLines = gridJson.lines || [];
    state.powerTowers = gridJson.towers || [];

    state.powerLines.forEach((line) => {
      if (!line.pts || line.pts.length < 2) return;
      const rawV = line.voltage || '';
      const maxKv = rawV
        .split(/[;,/\s]+/)
        .map((s) => parseFloat(s.replace(/[^0-9.]/g, '')))
        .filter((n) => !Number.isNaN(n))
        .reduce((acc, n) => Math.max(acc, n >= 1000 ? Math.round(n / 1000) : Math.round(n)), 0);

      const color = maxKv >= 300 ? '#ff5722' : maxKv >= 100 ? '#ff9800' : '#facc15';
      const weight = maxKv >= 300 ? 3.2 : maxKv >= 100 ? 2.4 : 1.7;
      const mid = line.pts[Math.floor(line.pts.length / 2)];

      L.polyline(line.pts, { color, weight, opacity: 0.9 })
        .addTo(powerLineGroup)
        .on('click', () =>
          selectFeature({
            uid: `hkdm-pline-${line.id}`,
            category: 'OVERHEAD ELECTRICAL CABLE',
            title: `${maxKv ? `${maxKv} kV ` : ''}Overhead Power Line${line.name ? ` — ${line.name}` : ''}`,
            details:
              `Voltage: ${maxKv ? `${maxKv} kV` : rawV || 'Unspecified'} · Operator: ${line.operator || 'CLP / HK Electric'}\n` +
              `Cables: ${line.cables || 'N/A'} · Vertices: ${line.pts.length}`,
            lat: mid[0],
            lon: mid[1],
            zoom: 15,
            geofenceable: false,
          })
        );
    });

    updateLayersSummary();
    refreshVisibleTowers();
  }

  function refreshVisibleTowers() {
    powerTowerGroup.clearLayers();
    const hudTowers = document.getElementById('hud-towers');
    const powerOn = state.mapVisible && state.layers.power;
    if (!powerOn) {
      if (map.hasLayer(powerLineGroup)) map.removeLayer(powerLineGroup);
      if (map.hasLayer(powerTowerGroup)) map.removeLayer(powerTowerGroup);
      hudTowers.textContent = 'Helipads: zoom > 14 · Power Grid OFF';
      return;
    }
    const z = map.getZoom();
    if (z <= 17) {
      if (map.hasLayer(powerLineGroup)) map.removeLayer(powerLineGroup);
      if (map.hasLayer(powerTowerGroup)) map.removeLayer(powerTowerGroup);
      hudTowers.textContent = 'Helipads: zoom > 14 · Cables & Towers: zoom > 17';
      return;
    }
    if (!map.hasLayer(powerLineGroup)) powerLineGroup.addTo(map);
    if (!map.hasLayer(powerTowerGroup)) powerTowerGroup.addTo(map);
    const bounds = map.getBounds();
    const towerIcon = L.divIcon({
      className: '',
      html: '<div class="tower-icon"></div>',
      iconSize: [14, 14],
      iconAnchor: [7, 7],
    });
    let shown = 0;
    for (const t of state.powerTowers) {
      if (bounds.contains([t.lat, t.lon])) {
        L.marker([t.lat, t.lon], { icon: towerIcon })
          .addTo(powerTowerGroup)
          .on('click', () =>
            selectFeature({
              uid: `hkdm-ptower-${t.id}`,
              category: 'ELECTRICAL CABLE TOWER (PYLON)',
              title: t.ref ? `Cable Tower ${t.ref}` : 'Electrical Cable Tower',
              details:
                `Operator: ${t.operator || 'HK Power Grid'}\n` +
                `Coords: ${t.lat.toFixed(5)}° N, ${t.lon.toFixed(5)}° E`,
              lat: t.lat,
              lon: t.lon,
              zoom: 16,
              geofenceable: false,
            })
          );
        shown++;
        if (shown >= 1250) break;
      }
    }
    hudTowers.textContent = `Showing ${shown} electrical towers in view`;
  }

  function renderParagliding(pgJson) {
    paraglidingLayerGroup.clearLayers();
    state.paraglidingAreas = [];
    for (const k of Array.from(state.layerByUid.keys())) {
      if (k.startsWith('hkdm-pg-')) state.layerByUid.delete(k);
    }

    const feats = pgJson.features || [];
    feats.forEach((f, idx) => {
      const p = f.properties || {};
      const ring = [];
      const lat0 = parseFloat(p.Latitude);
      const lon0 = parseFloat(p.Longitude);
      if (!Number.isNaN(lat0) && !Number.isNaN(lon0)) ring.push([lat0, lon0]);
      for (let b = 1; b <= 10; b++) {
        const bl = parseFloat(p[`Boundary_${b}_Lat`]);
        const bo = parseFloat(p[`Boundary_${b}_Long`]);
        if (!Number.isNaN(bl) && !Number.isNaN(bo)) ring.push([bl, bo]);
      }
      if (ring.length < 3) return;
      const sum = ring.reduce((acc, pt) => [acc[0] + pt[0], acc[1] + pt[1]], [0, 0]);
      const center = [sum[0] / ring.length, sum[1] / ring.length];
      const uid = `hkdm-pg-${(p.GmlID || idx).toString().replace(/[^A-Za-z0-9_-]/g, '_')}`;
      const area = {
        uid,
        nameEn: p.Paragliding_Area_EN || 'Paragliding Area',
        nameTc: p.Paragliding_Area_TC || '',
        alt: p.Operating_Altitude || '',
        remarks: p.Remarks || '',
        ring,
        center,
      };
      state.paraglidingAreas.push(area);

      const openPg = () =>
        selectFeature({
          uid: area.uid,
          category: 'CAD PARAGLIDING ACTIVITY AREA',
          title: area.nameTc ? `${area.nameEn} (${area.nameTc})` : area.nameEn,
          details:
            `Operating Altitude: ${area.alt}\n` +
            `Center: ${center[0].toFixed(5)}° N, ${center[1].toFixed(5)}° E (${ring.length} vertices)\n` +
            `${area.remarks}`,
          lat: center[0],
          lon: center[1],
          zoom: 13,
          geofenceable: true,
        });

      const poly = L.polygon(ring, {
        color: '#00e5ff',
        fillColor: '#00bcd4',
        fillOpacity: 0.22,
        weight: 2.2,
      })
        .addTo(paraglidingLayerGroup)
        .on('click', openPg);

      L.marker(center, {
        icon: L.divIcon({
          className: '',
          html: '<div class="pg-icon">🪂</div>',
          iconSize: [24, 24],
          iconAnchor: [12, 12],
        }),
      })
        .addTo(paraglidingLayerGroup)
        .on('click', openPg);

      state.layerByUid.set(uid, poly);
    });

    state.pgSource = pgJson.source || 'seed';
    updateLayersSummary();
    applyGeofenceStyles();
  }

  const GFS_FLEET_BY_HEX = {
    '780A74': { reg: 'B-LVA', model: 'Bombardier Challenger 605 (CL60)', role: 'Long-Range SAR & Maritime Surveillance', kind: 'JET' },
    '780A75': { reg: 'B-LVB', model: 'Bombardier Challenger 605 (CL60)', role: 'Long-Range SAR & Maritime Surveillance', kind: 'JET' },
    '780A68': { reg: 'B-LVC', model: 'Diamond DA42 NG Twin Star (DA42)', role: 'Patrol & Flight Training', kind: 'PROP' },
    '789208': { reg: 'B-LVD', model: 'Airbus H175 (EC75)', role: 'SAR / Air Ambulance / Firefighting Helicopter', kind: 'HELICOPTER' },
    '789209': { reg: 'B-LVE', model: 'Airbus H175 (EC75)', role: 'SAR / Air Ambulance / Firefighting Helicopter', kind: 'HELICOPTER' },
    '78920A': { reg: 'B-LVF', model: 'Airbus H175 (EC75)', role: 'SAR / Air Ambulance / Firefighting Helicopter', kind: 'HELICOPTER' },
    '78920B': { reg: 'B-LVG', model: 'Airbus H175 (EC75)', role: 'SAR / Air Ambulance / Firefighting Helicopter', kind: 'HELICOPTER' },
    '78920C': { reg: 'B-LVH', model: 'Airbus H175 (EC75)', role: 'SAR / Air Ambulance / Firefighting Helicopter', kind: 'HELICOPTER' },
    '78920D': { reg: 'B-LVI', model: 'Airbus H175 (EC75)', role: 'SAR / Air Ambulance / Firefighting Helicopter', kind: 'HELICOPTER' },
    '78920E': { reg: 'B-LVJ', model: 'Airbus H175 (EC75)', role: 'SAR / Air Ambulance / Firefighting Helicopter', kind: 'HELICOPTER' },
  };
  const GFS_FLEET_BY_REG = Object.values(GFS_FLEET_BY_HEX).reduce((acc, e) => {
    acc[e.reg.replace('-', '')] = e;
    return acc;
  }, {});
  const ROTOR_TYPES = new Set([
    'H60','S70','S76','S76C','S76D','S92','S61','S64','S300',
    'EC75','H175','EC55','H155','EC35','H135','EC45','H145',
    'EC20','EC30','EC25','H160','H225','EC65',
    'AS55','AS50','AS32','AS65','AS3B',
    'AW39','A139','AW139','A109','A119','A169','A189',
    'B429','B412','B407','B06','B206','B212','B222','B430','B505',
    'R22','R44','R66','MD52','H500','BK17','UH1',
    'Z9','Z11','Z15','MI8','MI17','K32',
  ]);

  function classifyGfs(hex, callsign, reg, tCode, desc, ownOp, cat) {
    const cleanReg = reg.replace('-', '');
    const cleanCs = callsign.replace('-', '');
    const entry = GFS_FLEET_BY_HEX[hex] || GFS_FLEET_BY_REG[cleanReg] || GFS_FLEET_BY_REG[cleanCs] || null;
    if (entry) {
      return { isGfs: true, kind: entry.kind, entry };
    }
    const matched =
      /^B-?LV[A-Z]$/.test(reg) ||
      /^B-?LV[A-Z]$/.test(callsign) ||
      /^(HKG|GFS)[0-9A-Z]*$/.test(callsign) ||
      (ownOp || '').toUpperCase().includes('GOVERNMENT FLYING SERVICE');
    if (!matched) {
      return { isGfs: false, kind: 'NONE', entry: null };
    }
    const descUp = (desc || '').toUpperCase();
    if (tCode === 'DA42' || descUp.includes('DA42')) return { isGfs: true, kind: 'PROP', entry: null };
    if (tCode === 'CL60' || tCode === 'CL65' || descUp.includes('CHALLENGER')) return { isGfs: true, kind: 'JET', entry: null };
    if (cat === 'A7' || ROTOR_TYPES.has(tCode) || descUp.includes('HELICOPTER') || !tCode) {
      return { isGfs: true, kind: 'HELICOPTER', entry: null };
    }
    return { isGfs: true, kind: 'JET', entry: null };
  }

  function makeGfsSvg(kind, onGround, trackDeg) {
    const rot = Number.isFinite(trackDeg) ? trackDeg : 0;
    const redFill = onGround ? '#b91c1c' : '#ef4444';
    const ringRed = onGround ? '#991b1b' : '#dc2626';
    const ringYellow = onGround ? 'rgba(245, 158, 11, 0.72)' : '#facc15';
    const bg = onGround ? 'rgba(15, 23, 42, 0.72)' : 'rgba(11, 18, 25, 0.86)';
    let shape = '';
    if (kind === 'HELICOPTER') {
      shape = `
        <ellipse cx="18" cy="16" rx="3.4" ry="5.8" fill="${redFill}" stroke="#ffffff" stroke-width="1.2"/>
        <circle cx="18" cy="12.5" r="1.3" fill="#ffffff"/>
        <line x1="18" y1="21.5" x2="18" y2="30" stroke="${redFill}" stroke-width="2.2" stroke-linecap="round"/>
        <line x1="14.5" y1="29" x2="21.5" y2="29" stroke="${redFill}" stroke-width="1.8" stroke-linecap="round"/>
        <line x1="8.5" y1="8.5" x2="27.5" y2="23.5" stroke="#ffffff" stroke-width="1.8" stroke-linecap="round"/>
        <line x1="27.5" y1="8.5" x2="8.5" y2="23.5" stroke="#ffffff" stroke-width="1.8" stroke-linecap="round"/>
        <circle cx="18" cy="16" r="2.1" fill="#facc15"/>`;
    } else if (kind === 'PROP') {
      shape = `
        <path d="M18 6 L19.8 13 L30.5 14.2 L30.5 16.8 L19.8 17.4 L19.3 26.2 L23.5 27.4 L23.5 29.2 L18 28.2 L12.5 29.2 L12.5 27.4 L16.7 26.2 L16.2 17.4 L5.5 16.8 L5.5 14.2 L16.2 13 Z"
              fill="${redFill}" stroke="#ffffff" stroke-width="1.15" stroke-linejoin="round"/>
        <rect x="11.2" y="12.2" width="2.2" height="5.2" rx="0.6" fill="#facc15"/>
        <rect x="22.6" y="12.2" width="2.2" height="5.2" rx="0.6" fill="#facc15"/>
        <line x1="10.2" y1="12" x2="14.4" y2="12" stroke="#ffffff" stroke-width="1.3" stroke-linecap="round"/>
        <line x1="21.6" y1="12" x2="25.8" y2="12" stroke="#ffffff" stroke-width="1.3" stroke-linecap="round"/>`;
    } else {
      shape = `
        <path d="M18 5.5 L20 11.5 L29.5 18.2 L29.5 20.8 L20 18.4 L19.6 25.2 L24 28 L24 30 L18 28.4 L12 30 L12 28 L16.4 25.2 L16 18.4 L6.5 20.8 L6.5 18.2 L16 11.5 Z"
              fill="${redFill}" stroke="#ffffff" stroke-width="1.15" stroke-linejoin="round"/>
        <line x1="18" y1="9" x2="18" y2="26.5" stroke="#facc15" stroke-width="1.5"/>`;
    }
    return `<div class="adsb-gfs-icon">
      <svg viewBox="0 0 36 36" width="34" height="34">
        <circle cx="18" cy="18" r="16.5" fill="${bg}" stroke="${ringYellow}" stroke-width="1.8"/>
        <circle cx="18" cy="18" r="14.3" fill="none" stroke="${ringRed}" stroke-width="1.8"/>
        <g transform="rotate(${rot} 18 18)">${shape}</g>
      </svg>
    </div>`;
  }

  function makeAdsbSvg(isHeli, color, trackDeg) {
    const rot = Number.isFinite(trackDeg) ? trackDeg : 0;
    if (isHeli) {
      return `<div class="adsb-icon" style="transform:rotate(${rot}deg)">
        <svg viewBox="0 0 32 32" width="24" height="24">
          <ellipse cx="16" cy="14" rx="4" ry="7" fill="${color}" stroke="#0b1219" stroke-width="1.5"/>
          <line x1="16" y1="20" x2="16" y2="29" stroke="${color}" stroke-width="2.5"/>
          <line x1="12" y1="28" x2="20" y2="28" stroke="${color}" stroke-width="2"/>
          <line x1="5" y1="6" x2="27" y2="22" stroke="#ffffff" stroke-width="1.8"/>
          <line x1="27" y1="6" x2="5" y2="22" stroke="#ffffff" stroke-width="1.8"/>
        </svg>
      </div>`;
    }
    return `<div class="adsb-icon" style="transform:rotate(${rot}deg)">
      <svg viewBox="0 0 32 32" width="24" height="24">
        <path d="M16 2 L18.4 10 L29 17.5 L29 20.5 L18.5 17.5 L18 24.5 L23 28 L23 30 L16 28.2 L9 30 L9 28 L14 24.5 L13.5 17.5 L3 20.5 L3 17.5 L13.6 10 Z"
              fill="${color}" stroke="#0b1219" stroke-width="1.4" stroke-linejoin="round"/>
      </svg>
    </div>`;
  }

  function updateLayersSummary() {
    const cadCount = Math.max(0, state.rfzZones.length - 1);
    const el = document.getElementById('layers-summary-text');
    if (el) {
      el.textContent =
        `${cadCount} RFZ + 2.5km · ${state.helipads.length} Helipads (>z14) · ` +
        `${state.powerLines.length} Cables / ${state.powerTowers.length} Towers (>z17) · ` +
        `${state.paraglidingAreas.length} PG (${state.pgSource === 'live' ? 'Live' : 'Seed'})`;
    }
  }

  function recordAdsbPosition(item) {
    state.adsbLastKnown.set(item.uid, item);
    let trail = state.adsbHistory.get(item.uid);
    if (!trail) {
      trail = [];
      state.adsbHistory.set(item.uid, trail);
    }
    const last = trail[trail.length - 1];
    if (!last || haversineMeters(last[0], last[1], item.lat, item.lon) >= 20) {
      trail.push([item.lat, item.lon]);
      if (trail.length > 360) trail.shift();
    }
  }

  function computeTrackDistanceNm(uid) {
    const trail = state.adsbHistory.get(uid);
    if (!trail || trail.length < 2) return 0;
    let m = 0;
    for (let i = 1; i < trail.length; i++) {
      m += haversineMeters(trail[i - 1][0], trail[i - 1][1], trail[i][0], trail[i][1]);
    }
    return m / 1852;
  }

  function renderAdsbTracks() {
    adsbTrackLayerGroup.clearLayers();
    if (!state.mapVisible || !state.layers.adsb) return;
    state.trackedAdsbUids.forEach((uid) => {
      const pts = state.adsbHistory.get(uid);
      if (!pts || pts.length < 2) return;
      const item = state.adsbLastKnown.get(uid);
      const color = item && item.isGfs ? '#facc15' : (item && item.isLow ? '#f97316' : '#38bdf8');
      const weight = item && item.isGfs ? 3.2 : (item && item.isLow ? 2.8 : 2.3);
      L.polyline(pts, { color, weight, opacity: 0.92 })
        .addTo(adsbTrackLayerGroup)
        .on('click', () => {
          if (item) selectAdsbAircraft(item);
        });
    });
    refreshTrackButtons();
  }

  function refreshTrackButtons() {
    const clearBtn = document.getElementById('btn-clear-adsb-tracks');
    if (clearBtn) {
      const n = state.trackedAdsbUids.size;
      clearBtn.classList.toggle('hidden', n === 0);
      if (n > 0) clearBtn.textContent = `Clear Tracks (${n})`;
    }
    const trkBtn = document.getElementById('btn-inspector-track');
    if (trkBtn && state.selected && state.selected.trackableAdsb) {
      const tracked = state.trackedAdsbUids.has(state.selected.uid);
      trkBtn.textContent = tracked ? 'Stop Track' : 'Track Flight';
      trkBtn.classList.toggle('danger', tracked);
      trkBtn.classList.toggle('primary', !tracked);
    }
  }

  function selectAdsbAircraft(item) {
    const altStr = item.altFt != null
      ? `${item.altFt.toLocaleString()} ft (${Math.round(item.altFt * 0.3048)} m)`
      : 'Unknown';
    const vsStr = typeof item.baroRate === 'number'
      ? (Math.abs(item.baroRate) < 64 ? 'Level' : `${item.baroRate > 0 ? '+' : ''}${item.baroRate} fpm`)
      : 'N/A';
    let categoryLabel;
    if (item.isGfs) {
      const kindStr = item.gfsKind === 'HELICOPTER' ? 'HELICOPTER' : (item.gfsKind === 'PROP' ? 'PATROL PROP' : 'SAR JET');
      categoryLabel = `HK GOVERNMENT FLYING SERVICE (GFS) · ${kindStr}`;
    } else {
      categoryLabel = item.isHeli
        ? 'LIVE ADS-B HELICOPTER (30 NM HK)'
        : (item.isLow ? 'LIVE ADS-B AIRCRAFT · LOW ALTITUDE' : 'LIVE ADS-B AIRCRAFT (30 NM HK)');
    }
    const typeStr = item.gfsEntry
      ? item.gfsEntry.model
      : `${item.type || 'Unknown'}${item.desc ? ` · ${item.desc}` : ''}`;
    const agencyLine = item.isGfs
      ? `Agency: HK Government Flying Service${item.gfsEntry ? ` · ${item.gfsEntry.role}` : ''}\n`
      : '';
    const isTracked = state.trackedAdsbUids.has(item.uid);
    const pts = (state.adsbHistory.get(item.uid) || []).length;
    const distTrackNm = computeTrackDistanceNm(item.uid);
    const trackLine = isTracked
      ? `Track: ACTIVE (${pts} pts · ${distTrackNm.toFixed(1)} nm drawn)\n`
      : '';
    selectFeature({
      uid: item.uid,
      category: categoryLabel,
      title: item.reg && item.reg !== item.label ? `${item.label} (${item.reg})` : item.label,
      details:
        agencyLine +
        trackLine +
        `Type: ${typeStr} · Cat: ${item.category || 'N/A'} · ICAO: ${item.hex}\n` +
        `Alt: ${altStr} · V/S: ${vsStr}\n` +
        `Speed: ${typeof item.gs === 'number' ? `${Math.round(item.gs)} kt` : 'N/A'} · Track: ${typeof item.track === 'number' ? `${String(Math.round(item.track)).padStart(3, '0')}°` : 'N/A'} · Squawk: ${item.squawk || 'N/A'}\n` +
        `Dist from HK: ${item.distNm.toFixed(1)} nm · Coords: ${item.lat.toFixed(4)}° N, ${item.lon.toFixed(4)}° E\n` +
        `Feed: ${state.adsbSource}`,
      lat: item.lat,
      lon: item.lon,
      zoom: 12,
      geofenceable: false,
      trackableAdsb: true,
    });
  }

  async function refreshAdsb() {
    if (!state.mapVisible || !state.layers.adsb) return;
    try {
      const headers = state.adsbApiKey ? { 'X-API-Key': state.adsbApiKey } : {};
      const resp = await fetch('/api/adsb', { headers }).then((r) => r.json());
      state.adsbSource = resp.source || 'airplanes.live';
      const raw = resp.ac || [];
      adsbLayerGroup.clearLayers();
      state.adsbAircraft = [];

      // Subtle 30 nm coverage ring around HK (22.3193 N, 114.1694 E)
      L.circle([22.3193, 114.1694], {
        radius: 30 * 1852,
        color: '#a3e635',
        opacity: 0.45,
        weight: 1.4,
        dashArray: '6 6',
        fill: false,
        interactive: false,
      }).addTo(adsbLayerGroup);

      let lowCount = 0;
      let gfsCount = 0;

      raw.forEach((a) => {
        if (a.lat == null || a.lon == null || !a.hex) return;
        const cat = (a.category || '').toUpperCase();
        const onGroundStr =
          String(a.alt_baro).toLowerCase() === 'ground' ||
          String(a.alt_geom).toLowerCase() === 'ground';
        const altFt = typeof a.alt_baro === 'number'
          ? Math.round(a.alt_baro)
          : (typeof a.alt_geom === 'number' ? Math.round(a.alt_geom) : null);
        const onGround =
          onGroundStr ||
          cat.startsWith('C') ||
          (altFt != null && altFt <= 0) ||
          (altFt == null && typeof a.gs === 'number' && a.gs < 30);
        if (onGround) return;
        const isLow = altFt == null || altFt <= 3000;
        if (isLow) lowCount++;
        const tCode = (a.t || '').toUpperCase();
        const callsign = (a.flight || '').trim().toUpperCase();
        const rawReg = (a.r || '').trim().toUpperCase();
        const hex = String(a.hex).trim().toUpperCase();
        const ownOp = (a.ownOp || '').trim();
        const desc = (a.desc || '').trim();

        const gfs = classifyGfs(hex, callsign, rawReg, tCode, desc, ownOp, cat);
        if (gfs.isGfs) gfsCount++;
        const reg = rawReg || (gfs.entry ? gfs.entry.reg : '');
        const isHeli = gfs.isGfs
          ? gfs.kind === 'HELICOPTER'
          : (cat === 'A7' || ROTOR_TYPES.has(tCode) || desc.toUpperCase().includes('HELICOPTER'));
        const color = onGround ? '#94a3b8' : (isLow ? '#f97316' : '#a3e635');
        const label = callsign || reg || hex;
        const distNm = haversineMeters(22.3193, 114.1694, a.lat, a.lon) / 1852;
        const item = {
          uid: `hkdm-adsb-${hex.toLowerCase()}`,
          hex, callsign, reg, type: tCode, desc, ownOp,
          category: cat, lat: a.lat, lon: a.lon,
          altFt, onGround, isLow, isHeli, isGfs: gfs.isGfs, gfsKind: gfs.kind, gfsEntry: gfs.entry,
          gs: a.gs, track: a.track, baroRate: a.baro_rate, squawk: a.squawk || '', distNm, label,
        };
        state.adsbAircraft.push(item);
        recordAdsbPosition(item);

        const isTracked = state.trackedAdsbUids.has(item.uid);
        const markerIcon = gfs.isGfs
          ? L.divIcon({
              className: '',
              html: makeGfsSvg(gfs.kind, onGround, a.track),
              iconSize: [34, 34],
              iconAnchor: [17, 17],
            })
          : L.divIcon({
              className: '',
              html: makeAdsbSvg(isHeli, color, a.track),
              iconSize: [26, 26],
              iconAnchor: [13, 13],
            });

        L.marker([a.lat, a.lon], {
          icon: markerIcon,
          zIndexOffset: isTracked ? 700 : (gfs.isGfs ? 500 : (isLow ? 200 : 0)),
        })
          .addTo(adsbLayerGroup)
          .on('click', () => selectAdsbAircraft(item));
      });

      renderAdsbTracks();
      if (state.selected && state.selected.trackableAdsb) {
        const updated = state.adsbLastKnown.get(state.selected.uid);
        if (updated) selectAdsbAircraft(updated);
      }

      const gfsText = gfsCount > 0 ? ` · ${gfsCount} GFS` : '';
      document.getElementById('adsb-count-text').textContent =
        `${state.adsbAircraft.length} aircraft (${lowCount} ≤3000ft${gfsText}) · 30 nm HK · ${state.adsbSource}`;
    } catch (err) {
      document.getElementById('adsb-count-text').textContent = `ADS-B error: ${err.message}`;
    }
  }

  // --- Data Loader ---
  async function loadAllData(force = false) {
    const syncEl = document.getElementById('sync-status-text');
    syncEl.textContent = 'Syncing live CAD RFZ, Paragliding & HKO SRS...';
    const today = hktNowParts().dateStr;
    const fq = force ? '&force=1' : '';

    const [rfzResp, srsResp, pgResp, kmlText, gridJson] = await Promise.all([
      fetch(`/api/rfz?date=${today}${fq}`).then((r) => r.json()),
      fetch(`/api/srs?date=${today}${fq}`).then((r) => r.json()),
      fetch(`/api/paragliding?_${Date.now()}${force ? '&force=1' : ''}`).then((r) => r.json()),
      fetch('/assets/helipads.kml').then((r) => r.text()),
      fetch('/assets/hk_power_grid.json').then((r) => r.json()),
    ]);

    if (srsResp && srsResp.data && srsResp.data[0]) {
      const row = srsResp.data[0];
      state.srs = {
        date: row[0],
        riseMin: parseHhMm(row[1]),
        setMin: parseHhMm(row[3]),
        source: srsResp.source === 'live' ? 'HKO Live SRS' : 'Offline Calc',
      };
    }

    renderDaylightBanner();
    renderRfzLayer(rfzResp);
    renderHelipads(kmlText);
    renderPowerGrid(gridJson);
    renderParagliding(pgResp);

    const now = hktNowParts();
    const refreshBtn = document.getElementById('btn-refresh');
    refreshBtn.disabled = false;
    refreshBtn.textContent = '↻ Refresh';
    syncEl.textContent = `${fmtMin(now.minutes)} HKT (${rfzResp.source === 'live' ? 'Live' : 'Seed'})`;
    document.getElementById('sync-sub-text').textContent =
      `CAD RFZ ${rfzResp.date || today} · HKO · ADS-B`;
  }

  // --- Wire UI Controls (HK Weather style chip panel) ---
  const btnToggleMap = document.getElementById('btn-toggle-map');
  const btnLayerRfz = document.getElementById('btn-layer-rfz');
  const btnLayerHelipads = document.getElementById('btn-layer-helipads');
  const btnLayerPower = document.getElementById('btn-layer-power');
  const btnLayerParagliding = document.getElementById('btn-layer-paragliding');
  const btnLayerAdsb = document.getElementById('btn-layer-adsb');

  function syncLayerVisibility() {
    const mapOn = state.mapVisible;
    btnToggleMap.textContent = mapOn ? 'Map: ON' : 'Map: OFF';
    btnToggleMap.classList.toggle('active', mapOn);

    btnLayerRfz.classList.toggle('active', mapOn && state.layers.rfz);
    btnLayerHelipads.classList.toggle('active', mapOn && state.layers.helipads);
    btnLayerPower.classList.toggle('active', mapOn && state.layers.power);
    btnLayerParagliding.classList.toggle('active', mapOn && state.layers.paragliding);
    btnLayerAdsb.classList.toggle('active', mapOn && state.layers.adsb);

    if (mapOn && state.layers.rfz) {
      if (!map.hasLayer(rfzLayerGroup)) rfzLayerGroup.addTo(map);
    } else if (map.hasLayer(rfzLayerGroup)) {
      map.removeLayer(rfzLayerGroup);
    }

    if (mapOn && state.layers.helipads) {
      if (!map.hasLayer(helipadLayerGroup)) helipadLayerGroup.addTo(map);
      refreshVisibleHelipads();
    } else {
      if (map.hasLayer(helipadLayerGroup)) map.removeLayer(helipadLayerGroup);
      helipadLayerGroup.clearLayers();
    }

    refreshVisibleTowers();

    if (mapOn && state.layers.paragliding) {
      if (!map.hasLayer(paraglidingLayerGroup)) paraglidingLayerGroup.addTo(map);
    } else if (map.hasLayer(paraglidingLayerGroup)) {
      map.removeLayer(paraglidingLayerGroup);
    }

    const adsbOn = mapOn && state.layers.adsb;
    document.getElementById('adsb-key-row').classList.toggle('hidden', !adsbOn);
    if (adsbOn) {
      if (!map.hasLayer(adsbTrackLayerGroup)) adsbTrackLayerGroup.addTo(map);
      if (!map.hasLayer(adsbLayerGroup)) adsbLayerGroup.addTo(map);
      renderAdsbTracks();
      if (!state.adsbTimer) {
        document.getElementById('adsb-count-text').textContent = 'Fetching live ADS-B (30 nm HK)...';
        refreshAdsb();
        state.adsbTimer = setInterval(refreshAdsb, 10000);
      }
    } else {
      if (map.hasLayer(adsbTrackLayerGroup)) map.removeLayer(adsbTrackLayerGroup);
      if (map.hasLayer(adsbLayerGroup)) map.removeLayer(adsbLayerGroup);
      adsbTrackLayerGroup.clearLayers();
      adsbLayerGroup.clearLayers();
      if (state.adsbTimer) {
        clearInterval(state.adsbTimer);
        state.adsbTimer = null;
      }
      document.getElementById('adsb-count-text').textContent = mapOn
        ? 'ADS-B OFF · airplanes.live API (30 nm · 10s)'
        : 'Map overlay OFF · tap Map: ON to show layers';
    }
  }

  btnToggleMap.addEventListener('click', () => {
    const next = !state.mapVisible;
    if (next && !Object.values(state.layers).some(Boolean)) {
      Object.keys(state.layers).forEach((k) => { state.layers[k] = true; });
    }
    state.mapVisible = next;
    syncLayerVisibility();
  });

  function toggleSingleLayer(key) {
    const next = !state.layers[key];
    if (next && !state.mapVisible) state.mapVisible = true;
    state.layers[key] = next;
    syncLayerVisibility();
  }

  btnLayerRfz.addEventListener('click', () => toggleSingleLayer('rfz'));
  btnLayerHelipads.addEventListener('click', () => toggleSingleLayer('helipads'));
  btnLayerPower.addEventListener('click', () => toggleSingleLayer('power'));
  btnLayerParagliding.addEventListener('click', () => toggleSingleLayer('paragliding'));
  btnLayerAdsb.addEventListener('click', () => toggleSingleLayer('adsb'));

  const adsbKeyInput = document.getElementById('adsb-api-key-input');
  adsbKeyInput.value = state.adsbApiKey;
  document.getElementById('btn-save-adsb-key').addEventListener('click', () => {
    state.adsbApiKey = adsbKeyInput.value.trim();
    localStorage.setItem('hkdm_airplanes_live_key', state.adsbApiKey);
    if (state.mapVisible && state.layers.adsb) refreshAdsb();
  });

  document.getElementById('btn-refresh').addEventListener('click', (e) => {
    e.target.disabled = true;
    e.target.textContent = 'Syncing...';
    loadAllData(true);
    if (state.mapVisible && state.layers.adsb) refreshAdsb();
  });

  const toggleArmAll = document.getElementById('toggle-arm-all');
  const toggleArmNearby = document.getElementById('toggle-arm-nearby');

  toggleArmAll.addEventListener('change', (e) => {
    if (e.target.checked) {
      toggleArmNearby.checked = false;
      state.mapVisible = true;
      state.layers.rfz = true;
      syncLayerVisibility();
      state.rfzZones.forEach((z) => state.armedUids.add(z.uid));
    } else if (!toggleArmNearby.checked) {
      state.armedUids.clear();
    }
    applyGeofenceStyles();
  });

  toggleArmNearby.addEventListener('change', (e) => {
    if (e.target.checked) {
      toggleArmAll.checked = false;
      state.mapVisible = true;
      state.layers.rfz = true;
      syncLayerVisibility();
      state.armedUids.clear();
      const ref = state.droneMarker ? state.droneMarker.getLatLng() : map.getCenter();
      state.rfzZones.forEach((z) => {
        const dist = haversineMeters(ref.lat, ref.lng, z.center[0], z.center[1]);
        if (dist <= 5000 + z.radiusMeters) {
          state.armedUids.add(z.uid);
        }
      });
    } else if (!toggleArmAll.checked) {
      state.armedUids.clear();
    }
    applyGeofenceStyles();
  });

  document.getElementById('btn-toggle-drone').addEventListener('click', (e) => {
    if (state.droneMarker) {
      map.removeLayer(state.droneMarker);
      state.droneMarker = null;
      e.target.textContent = 'Deploy Test UAS';
      evaluateDroneBreach();
    } else {
      const pos = [22.34, 114.07];
      state.droneMarker = L.marker(pos, { draggable: true }).addTo(map);
      setDroneIcon(false);
      state.droneMarker.on('drag', evaluateDroneBreach);
      state.droneMarker.on('dragend', evaluateDroneBreach);
      e.target.textContent = 'Remove Test UAS';
      evaluateDroneBreach();
    }
  });

  document.getElementById('btn-test-breach').addEventListener('click', () => {
    state.mapVisible = true;
    state.layers.rfz = true;
    syncLayerVisibility();
    state.armedUids.add(PROHIBITION.uid);
    if (!state.droneMarker) {
      state.droneMarker = L.marker([PROHIBITION.lat + 0.004, PROHIBITION.lon + 0.004], {
        draggable: true,
      }).addTo(map);
      state.droneMarker.on('drag', evaluateDroneBreach);
      state.droneMarker.on('dragend', evaluateDroneBreach);
      document.getElementById('btn-toggle-drone').textContent = 'Remove Test UAS';
    } else {
      state.droneMarker.setLatLng([PROHIBITION.lat + 0.004, PROHIBITION.lon + 0.004]);
    }
    map.setView([PROHIBITION.lat, PROHIBITION.lon], 13, { animate: true });
    applyGeofenceStyles();
  });

  document.getElementById('btn-inspector-zoom').addEventListener('click', () => {
    if (!state.selected) {
      state.mapVisible = true;
      state.layers.rfz = true;
      syncLayerVisibility();
      selectFeature(
        {
          uid: PROHIBITION.uid,
          category: 'PROHIBITION FLIGHT AREA (CAP. 448E)',
          title: PROHIBITION.name,
          details:
            `Center: ${PROHIBITION.lat.toFixed(4)}° N, ${PROHIBITION.lon.toFixed(4)}° E · Radius: 2.5 km (2,500 m)\n` +
            `Effective: ${PROHIBITION.effective}`,
          lat: PROHIBITION.lat,
          lon: PROHIBITION.lon,
          zoom: 13,
          geofenceable: true,
        },
        true
      );
    } else {
      map.setView([state.selected.lat, state.selected.lon], state.selected.zoom || 13, { animate: true });
    }
  });

  document.getElementById('btn-inspector-track').addEventListener('click', () => {
    if (!state.selected || !state.selected.trackableAdsb) return;
    const uid = state.selected.uid;
    if (state.trackedAdsbUids.has(uid)) {
      state.trackedAdsbUids.delete(uid);
    } else {
      state.trackedAdsbUids.add(uid);
    }
    renderAdsbTracks();
    const ac = state.adsbLastKnown.get(uid);
    if (ac) selectAdsbAircraft(ac);
  });

  document.getElementById('btn-clear-adsb-tracks').addEventListener('click', () => {
    state.trackedAdsbUids.clear();
    renderAdsbTracks();
    if (state.selected && state.selected.trackableAdsb) {
      const ac = state.adsbLastKnown.get(state.selected.uid);
      if (ac) selectAdsbAircraft(ac);
    }
  });

  document.getElementById('btn-inspector-geofence').addEventListener('click', () => {
    if (state.selected && state.selected.geofenceable) {
      toggleGeofence(state.selected.uid);
    }
  });

  // Map HUD updates
  map.on('mousemove', (e) => {
    document.getElementById('hud-coords').textContent =
      `${e.latlng.lat.toFixed(4)}° N, ${e.latlng.lng.toFixed(4)}° E`;
  });
  map.on('moveend zoomend', () => {
    document.getElementById('hud-zoom').textContent = `Zoom ${map.getZoom()}`;
    refreshVisibleTowers();
    refreshVisibleHelipads();
  });

  setInterval(() => {
    if (state.simMinutes === null) renderDaylightBanner();
  }, 30000);

  loadAllData(false);
  syncLayerVisibility();
})();
