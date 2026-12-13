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
    zoomControl: true,
    preferCanvas: true,
  });

  const basemaps = {
    dark: L.tileLayer(
      'https://mapapi.geodata.gov.hk/gs/api/v1.0.0/xyz/basemap/wgs84/{z}/{x}/{y}.png',
      {
        attribution: '&copy; Lands Department, HKSARG',
        maxZoom: 19,
        className: 'hk-dark-tiles',
      }
    ),
    satellite: L.tileLayer(
      'https://mapapi.geodata.gov.hk/gs/api/v1.0.0/xyz/imagery/wgs84/{z}/{x}/{y}.png',
      { attribution: '&copy; Lands Department, HKSARG (Aerial Imagery)', maxZoom: 19 }
    ),
    osm: L.tileLayer(
      'https://mapapi.geodata.gov.hk/gs/api/v1.0.0/xyz/basemap/wgs84/{z}/{x}/{y}.png',
      { attribution: '&copy; Lands Department, HKSARG', maxZoom: 19 }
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

  // --- Layer Groups ---
  const rfzLayerGroup = L.layerGroup().addTo(map);
  const helipadLayerGroup = L.layerGroup();
  const powerLineGroup = L.layerGroup();
  const powerTowerGroup = L.layerGroup();
  const paraglidingLayerGroup = L.layerGroup();

  // --- State ---
  const state = {
    rfzZones: [],
    helipads: [],
    powerLines: [],
    powerTowers: [],
    paraglidingAreas: [],
    srs: { date: '', riseMin: 6 * 60 + 54, setMin: 17 * 60 + 41, source: 'fallback' },
    simMinutes: null, // null => live HKT
    armedUids: new Set(),
    layerByUid: new Map(),
    prohibBadgeMarker: null,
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

  // --- Daylight Banner (HKO SRS) ---
  function renderDaylightBanner() {
    const nowHkt = hktNowParts();
    const curMin = state.simMinutes !== null ? state.simMinutes : nowHkt.minutes;
    const rise = state.srs.riseMin;
    const set = state.srs.setMin;
    const legalStart = Math.max(0, rise - 30);
    const legalEnd = Math.min(1439, set + 30);

    const banner = document.getElementById('daylight-banner');
    const dot = document.getElementById('daylight-dot');
    const headline = document.getElementById('daylight-headline');
    const clock = document.getElementById('daylight-clock');
    const sunTimes = document.getElementById('daylight-sun-times');
    const detail = document.getElementById('daylight-detail');

    const isGreen = curMin >= legalStart && curMin <= legalEnd;
    banner.classList.toggle('yellow', !isGreen);
    banner.classList.toggle('green', isGreen);
    dot.classList.toggle('yellow', !isGreen);
    dot.classList.toggle('green', isGreen);

    clock.textContent = `${fmtMin(curMin)} HKT${state.simMinutes !== null ? ' (SIM)' : ''}`;
    sunTimes.textContent =
      `HKO Sunrise ${fmtMin(rise)} · Sunset ${fmtMin(set)} · Window ${fmtMin(legalStart)}–${fmtMin(legalEnd)} HKT`;

    if (isGreen) {
      const inDawn = curMin < rise;
      const inDusk = curMin > set;
      const left = legalEnd - curMin;
      headline.textContent =
        inDawn || inDusk
          ? 'GREENLIGHT · DAYLIGHT (30m TWILIGHT BUFFER)'
          : 'GREENLIGHT · DAYLIGHT FLYING HOURS';
      detail.textContent = inDawn
        ? `Within 30m pre-sunrise legal window · Sunrise at ${fmtMin(rise)} · ${fmtDur(left)} remaining (${state.srs.source})`
        : inDusk
          ? `Within 30m post-sunset buffer · Legal daylight ends at ${fmtMin(legalEnd)} (${left}m left) (${state.srs.source})`
          : `Daylight OK (Cap. 448G) · Sunset ${fmtMin(set)} · ${fmtDur(left)} remaining (${state.srs.source})`;
    } else {
      const until = curMin < legalStart ? legalStart - curMin : 1440 - curMin + legalStart;
      const reason =
        curMin < legalStart
          ? `More than 30 min before sunrise (${fmtMin(rise)})`
          : `More than 30 min after sunset (${fmtMin(set)})`;
      headline.textContent = 'YELLOW WARNING · NIGHT / OUTSIDE DAYLIGHT';
      detail.textContent = `${reason} · Outside Cap. 448G daylight · Next daylight in ${fmtDur(until)} (${fmtMin(legalStart)} HKT)`;
    }
  }

  // --- Styling & Geofence State ---
  function applyGeofenceStyles() {
    state.layerByUid.forEach((layer, uid) => {
      const armed = state.armedUids.has(uid);
      if (uid === PROHIBITION.uid) {
        layer.setStyle({
          color: armed ? '#facc15' : '#ff1744',
          fillColor: armed ? '#dc2626' : '#d50000',
          fillOpacity: armed ? 0.40 : 0.28,
          weight: armed ? 3.5 : 2.5,
          dashArray: armed ? null : '8 5',
        });
        if (state.prohibBadgeMarker) {
          state.prohibBadgeMarker.setIcon(
            L.divIcon({
              className: '',
              html: `<div class="prohib-icon ${armed ? 'armed' : ''}">NO FLY</div>`,
              iconSize: [34, 34],
              iconAnchor: [17, 17],
            })
          );
        }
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
        document.getElementById('toggle-rfz').checked = true;
        if (!map.hasLayer(rfzLayerGroup)) rfzLayerGroup.addTo(map);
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
      color: '#ff1744',
      fillColor: '#d50000',
      fillOpacity: 0.28,
      weight: 2.5,
      dashArray: '8 5',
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

    state.prohibBadgeMarker = L.marker([PROHIBITION.lat, PROHIBITION.lon], {
      icon: L.divIcon({
        className: '',
        html: '<div class="prohib-icon">NO FLY</div>',
        iconSize: [34, 34],
        iconAnchor: [17, 17],
      }),
    })
      .addTo(rfzLayerGroup)
      .on('click', openProhib);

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

    document.getElementById('rfz-count-text').textContent =
      `${features.length} CAD RFZs + 2.5km Prohibition (22.3133°N, 114.0433°E)`;
    applyGeofenceStyles();
  }

  function renderHelipads(kmlText) {
    helipadLayerGroup.clearLayers();
    state.helipads = [];
    const doc = new DOMParser().parseFromString(kmlText, 'text/xml');
    const placemarks = Array.from(doc.getElementsByTagName('Placemark'));
    const heliIcon = L.divIcon({
      className: '',
      html: '<div class="heli-icon">H</div>',
      iconSize: [24, 24],
      iconAnchor: [12, 12],
    });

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
      const pad = {
        uid: `hkdm-heli-${sd.id || idx}`,
        name,
        localCode: sd.local_code || '',
        type: sd.type || 'heliport',
        elevFt: sd.elevation_ft ? parseInt(sd.elevation_ft, 10) : null,
        lat,
        lon,
      };
      state.helipads.push(pad);

      L.marker([lat, lon], { icon: heliIcon })
        .addTo(helipadLayerGroup)
        .on('click', () =>
          selectFeature({
            uid: pad.uid,
            category: 'HONG KONG HELIPAD (KML)',
            title: pad.localCode ? `${pad.localCode} — ${pad.name}` : pad.name,
            details:
              `Type: ${pad.type} · Elevation: ${pad.elevFt != null ? `${pad.elevFt} ft (${Math.round(pad.elevFt * 0.3048)} m)` : 'Unspecified'}\n` +
              `Coords: ${lat.toFixed(5)}° N, ${lon.toFixed(5)}° E`,
            lat,
            lon,
            zoom: 15,
            geofenceable: false,
          })
        );
    });

    document.getElementById('helipad-count-text').textContent =
      `${state.helipads.length} HK Helipads (Helipads.kml)`;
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

    document.getElementById('power-count-text').textContent =
      `${state.powerLines.length} overhead lines · ${state.powerTowers.length} cable towers`;
    refreshVisibleTowers();
  }

  function refreshVisibleTowers() {
    powerTowerGroup.clearLayers();
    const hudTowers = document.getElementById('hud-towers');
    if (!document.getElementById('toggle-power').checked) {
      hudTowers.textContent = 'Power Grid layer OFF';
      return;
    }
    const z = map.getZoom();
    if (z < 14) {
      hudTowers.textContent = `Lines visible · Zoom to ≥ 14 for ${state.powerTowers.length} towers`;
      return;
    }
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
        if (shown >= 350) break;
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

    document.getElementById('paragliding-count-text').textContent =
      `${state.paraglidingAreas.length} CAD Paragliding Areas (${pgJson.source === 'live' ? 'Live WFS' : 'Seed'})`;
    applyGeofenceStyles();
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
    syncEl.textContent =
      `RFZ ${rfzResp.date || today} (${rfzResp.source === 'live' ? 'Live' : 'Seed'}) · Synced ${fmtMin(now.minutes)} HKT`;
  }

  // --- Wire UI Controls ---
  document.getElementById('toggle-rfz').addEventListener('change', (e) => {
    if (e.target.checked) rfzLayerGroup.addTo(map);
    else map.removeLayer(rfzLayerGroup);
  });
  document.getElementById('toggle-helipads').addEventListener('change', (e) => {
    if (e.target.checked) helipadLayerGroup.addTo(map);
    else map.removeLayer(helipadLayerGroup);
  });
  document.getElementById('toggle-power').addEventListener('change', (e) => {
    if (e.target.checked) {
      powerLineGroup.addTo(map);
      powerTowerGroup.addTo(map);
      refreshVisibleTowers();
    } else {
      map.removeLayer(powerLineGroup);
      map.removeLayer(powerTowerGroup);
      refreshVisibleTowers();
    }
  });
  document.getElementById('toggle-paragliding').addEventListener('change', (e) => {
    if (e.target.checked) paraglidingLayerGroup.addTo(map);
    else map.removeLayer(paraglidingLayerGroup);
  });

  document.getElementById('btn-hk-view').addEventListener('click', () => {
    map.setView([22.332, 114.135], 11, { animate: true });
  });
  document.getElementById('btn-refresh').addEventListener('click', () => loadAllData(true));

  document.getElementById('btn-arm-prohibition').addEventListener('click', () => {
    document.getElementById('toggle-rfz').checked = true;
    if (!map.hasLayer(rfzLayerGroup)) rfzLayerGroup.addTo(map);
    state.armedUids.add(PROHIBITION.uid);
    applyGeofenceStyles();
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
  });

  document.getElementById('btn-arm-nearby').addEventListener('click', () => {
    document.getElementById('toggle-rfz').checked = true;
    if (!map.hasLayer(rfzLayerGroup)) rfzLayerGroup.addTo(map);
    const ref = state.droneMarker ? state.droneMarker.getLatLng() : map.getCenter();
    state.rfzZones.forEach((z) => {
      const dist = haversineMeters(ref.lat, ref.lng, z.center[0], z.center[1]);
      if (z.isProhibition || dist <= 5000 + z.radiusMeters) {
        state.armedUids.add(z.uid);
      }
    });
    applyGeofenceStyles();
  });

  document.getElementById('btn-arm-all').addEventListener('click', () => {
    document.getElementById('toggle-rfz').checked = true;
    if (!map.hasLayer(rfzLayerGroup)) rfzLayerGroup.addTo(map);
    state.rfzZones.forEach((z) => state.armedUids.add(z.uid));
    applyGeofenceStyles();
  });

  document.getElementById('btn-disarm-all').addEventListener('click', () => {
    state.armedUids.clear();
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
    document.getElementById('toggle-rfz').checked = true;
    if (!map.hasLayer(rfzLayerGroup)) rfzLayerGroup.addTo(map);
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
      document.getElementById('btn-arm-prohibition').click();
    } else {
      map.setView([state.selected.lat, state.selected.lon], state.selected.zoom || 13, { animate: true });
    }
  });

  document.getElementById('btn-inspector-geofence').addEventListener('click', () => {
    if (state.selected && state.selected.geofenceable) {
      toggleGeofence(state.selected.uid);
    }
  });

  // Search
  document.getElementById('search-input').addEventListener('input', (e) => {
    const q = e.target.value.trim().toLowerCase();
    const box = document.getElementById('search-results');
    box.innerHTML = '';
    if (!q) return;
    const matches = [];
    for (const z of state.rfzZones) {
      if (z.name.toLowerCase().includes(q)) {
        matches.push({
          label: `${z.isProhibition ? '[PROHIB]' : '[RFZ]'} ${z.name}`,
          onClick: () => {
            document.getElementById('toggle-rfz').checked = true;
            if (!map.hasLayer(rfzLayerGroup)) rfzLayerGroup.addTo(map);
            selectFeature(
              {
                uid: z.uid,
                category: z.isProhibition ? 'PROHIBITION FLIGHT AREA (CAP. 448E)' : 'CAD RESTRICTED FLYING ZONE (RFZ)',
                title: z.name,
                details: z.isProhibition
                  ? `Center: ${z.center[0]}° N, ${z.center[1]}° E · Radius: 2.5 km`
                  : `Effective: ${z.effective || 'Active today'}\nAuthority: ${z.authority}`,
                lat: z.center[0],
                lon: z.center[1],
                zoom: 13,
                geofenceable: true,
              },
              true
            );
          },
        });
      }
      if (matches.length >= 8) break;
    }
    for (const h of state.helipads) {
      if (matches.length >= 8) break;
      if (`${h.name} ${h.localCode}`.toLowerCase().includes(q)) {
        matches.push({
          label: `[HELI] ${h.localCode ? `${h.localCode} · ` : ''}${h.name}`,
          onClick: () => {
            document.getElementById('toggle-helipads').checked = true;
            if (!map.hasLayer(helipadLayerGroup)) helipadLayerGroup.addTo(map);
            selectFeature(
              {
                uid: h.uid,
                category: 'HONG KONG HELIPAD (KML)',
                title: h.localCode ? `${h.localCode} — ${h.name}` : h.name,
                details: `Type: ${h.type} · Elev: ${h.elevFt != null ? `${h.elevFt} ft` : 'N/A'}\nCoords: ${h.lat}, ${h.lon}`,
                lat: h.lat,
                lon: h.lon,
                zoom: 15,
                geofenceable: false,
              },
              true
            );
          },
        });
      }
    }
    for (const pg of state.paraglidingAreas) {
      if (matches.length >= 8) break;
      if (`${pg.nameEn} ${pg.nameTc}`.toLowerCase().includes(q)) {
        matches.push({
          label: `[PARA] ${pg.nameEn} (${pg.nameTc})`,
          onClick: () => {
            document.getElementById('toggle-paragliding').checked = true;
            if (!map.hasLayer(paraglidingLayerGroup)) paraglidingLayerGroup.addTo(map);
            selectFeature(
              {
                uid: pg.uid,
                category: 'CAD PARAGLIDING ACTIVITY AREA',
                title: `${pg.nameEn} (${pg.nameTc})`,
                details: `Altitude: ${pg.alt}\n${pg.remarks}`,
                lat: pg.center[0],
                lon: pg.center[1],
                zoom: 13,
                geofenceable: true,
              },
              true
            );
          },
        });
      }
    }
    matches.forEach((m) => {
      const btn = document.createElement('button');
      btn.className = 'search-row';
      btn.textContent = m.label;
      btn.addEventListener('click', m.onClick);
      box.appendChild(btn);
    });
  });

  // Time Simulator Controls
  const slider = document.getElementById('time-sim-slider');
  const liveBtn = document.getElementById('btn-time-live');
  slider.value = hktNowParts().minutes;
  slider.addEventListener('input', () => {
    state.simMinutes = parseInt(slider.value, 10);
    liveBtn.classList.remove('active');
    renderDaylightBanner();
  });
  liveBtn.addEventListener('click', () => {
    state.simMinutes = null;
    slider.value = hktNowParts().minutes;
    liveBtn.classList.add('active');
    renderDaylightBanner();
  });
  document.querySelectorAll('.preset-time').forEach((btn) => {
    btn.addEventListener('click', () => {
      const m = parseInt(btn.dataset.min, 10);
      state.simMinutes = m;
      slider.value = m;
      liveBtn.classList.remove('active');
      renderDaylightBanner();
    });
  });

  // Map HUD updates
  map.on('mousemove', (e) => {
    document.getElementById('hud-coords').textContent =
      `${e.latlng.lat.toFixed(4)}° N, ${e.latlng.lng.toFixed(4)}° E`;
  });
  map.on('moveend zoomend', () => {
    document.getElementById('hud-zoom').textContent = `Zoom ${map.getZoom()}`;
    refreshVisibleTowers();
  });

  setInterval(() => {
    if (state.simMinutes === null) renderDaylightBanner();
  }, 30000);

  loadAllData(false);
})();
