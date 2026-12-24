import { createGlobe, subsolarPoint } from './globe.js';

const $ = (id) => document.getElementById(id);
const fmt = new Intl.NumberFormat('en-US');
const clamp = (v, min, max) => Math.min(max, Math.max(min, v));
const reduceMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false;

const state = {
  catalog: null,
  cities: [],
  globe: null,
  selectedCity: null,
  selectedNode: null,
  // The globe stays still until the viewer asks for ORBIT. Nothing should drift on its own.
  orbitOn: false,
  orbitBeforeSelect: false,
  pulsesOn: !reduceMotion,
  currentBps: 0,
  booted: false,
  bearing: -1,
  lastCoordText: '',
  lastHover: null,
  relayWaves: [],
  relayIndex: 0,
  relayTimer: 0,
  dirTab: 'clusters',
};

// ───────────────────────────── Helpers ─────────────────────────────

function setText(id, text) {
  const el = $(id);
  if (el && el.textContent !== text) el.textContent = text;
}

function bump(el) {
  if (!el) return;
  el.classList.remove('bump');
  void el.offsetWidth;
  el.classList.add('bump');
}

function fmtLat(value, digits = 1) {
  const v = Math.abs(value) < 0.05 * Math.pow(10, -digits) ? 0 : value;
  return `${Math.abs(v).toFixed(digits)}°${v >= 0 ? 'N' : 'S'}`;
}

function fmtLng(value, digits = 1) {
  const v = Math.abs(value) < 0.05 * Math.pow(10, -digits) ? 0 : value;
  return `${Math.abs(v).toFixed(digits)}°${v >= 0 ? 'E' : 'W'}`;
}

function resizeCanvas(canvas, ctx) {
  const dpr = Math.min(window.devicePixelRatio || 1, 2);
  const width = canvas.clientWidth;
  const height = canvas.clientHeight;
  if (!width || !height) return null;
  const w = Math.round(width * dpr);
  const h = Math.round(height * dpr);
  if (canvas.width !== w || canvas.height !== h) {
    canvas.width = w;
    canvas.height = h;
  }
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  return { width, height };
}

// ───────────────────────────── Clock + solar readout ─────────────────────────────

function tickClock() {
  setText('utcClock', new Date().toISOString().slice(11, 19));
}

function updateSolarInfo() {
  const point = subsolarPoint(new Date());
  setText('solarInfo', `SUBSOLAR ${fmtLat(point.lat)} · ${fmtLng(point.lng)}`);
}

// ───────────────────────────── Bearing strip ─────────────────────────────

const bearingCanvas = $('bearingStrip');
const bearingCtx = bearingCanvas.getContext('2d');

const CARDINAL_POINTS = { 0: 'N', 90: 'E', 180: 'S', 270: 'W' };
const BEARING_HALF_SPAN = 70;

function bearingTickStyle(angle) {
  const cardinal = angle % 90 === 0;
  const major = angle % 30 === 0;
  const mid = angle % 15 === 0;
  const height = cardinal ? 11 : major ? 8 : mid ? 5 : 3;
  return { cardinal, major, height };
}

function drawBearingTick(ctx, width, height, angle, heading) {
  const delta = ((((angle - heading) % 360) + 540) % 360) - 180;
  const norm = Math.abs(delta) / BEARING_HALF_SPAN;
  if (norm > 1) return;

  const fade = clamp((1 - norm) / 0.22, 0, 1);
  const x = width / 2 + (delta / BEARING_HALF_SPAN) * (width / 2 - 10);
  const tick = bearingTickStyle(angle);

  ctx.strokeStyle = `rgba(150, 226, 220, ${(tick.major ? 0.68 : 0.26) * fade})`;
  ctx.lineWidth = 1;
  ctx.beginPath();
  ctx.moveTo(x, height - tick.height);
  ctx.lineTo(x, height);
  ctx.stroke();
  if (!tick.major) return;

  const label = CARDINAL_POINTS[angle] ?? String(angle).padStart(3, '0');
  ctx.font = `${tick.cardinal ? '600 9px' : '400 7.5px'} "Cascadia Mono", ui-monospace, monospace`;
  ctx.fillStyle = tick.cardinal
    ? `rgba(236, 251, 250, ${0.92 * fade})`
    : `rgba(164, 214, 216, ${0.64 * fade})`;
  ctx.textAlign = 'center';
  ctx.textBaseline = 'alphabetic';
  ctx.fillText(label, x, 9);
}

function drawBearing(heading) {
  const size = resizeCanvas(bearingCanvas, bearingCtx);
  if (!size) return;
  const { width: w, height: h } = size;
  bearingCtx.clearRect(0, 0, w, h);
  for (let angle = 0; angle < 360; angle += 5) {
    drawBearingTick(bearingCtx, w, h, angle, heading);
  }
}

// ───────────────────────────── Throughput sparkline ─────────────────────────────

const SPARK_POINTS = 46;
const sparkHistory = new Array(SPARK_POINTS).fill(0);
const sparkCanvas = $('throughput');
const sparkCtx = sparkCanvas.getContext('2d');

function drawSparkline() {
  const size = resizeCanvas(sparkCanvas, sparkCtx);
  if (!size) return;
  const { width: w, height: h } = size;
  sparkCtx.clearRect(0, 0, w, h);

  for (const ratio of [0.25, 0.5, 0.75]) {
    sparkCtx.strokeStyle = 'rgba(112, 199, 186, 0.08)';
    sparkCtx.lineWidth = 1;
    sparkCtx.beginPath();
    sparkCtx.moveTo(0, Math.round(h * ratio) + 0.5);
    sparkCtx.lineTo(w, Math.round(h * ratio) + 0.5);
    sparkCtx.stroke();
  }

  const max = Math.max(2, ...sparkHistory) * 1.18;
  const top = 4;
  const bottom = h - 3;
  const stepX = w / (SPARK_POINTS - 1);
  const yFor = (value) => bottom - (value / max) * (bottom - top);

  sparkCtx.beginPath();
  sparkCtx.moveTo(0, yFor(sparkHistory[0]));
  for (let i = 1; i < SPARK_POINTS; i++) {
    sparkCtx.lineTo(i * stepX, yFor(sparkHistory[i]));
  }
  const line = new Path2D();
  line.moveTo(0, yFor(sparkHistory[0]));
  for (let i = 1; i < SPARK_POINTS; i++) line.lineTo(i * stepX, yFor(sparkHistory[i]));

  // Area under the trace.
  sparkCtx.beginPath();
  sparkCtx.moveTo(0, bottom);
  for (let i = 0; i < SPARK_POINTS; i++) sparkCtx.lineTo(i * stepX, yFor(sparkHistory[i]));
  sparkCtx.lineTo(w, bottom);
  sparkCtx.closePath();
  const fill = sparkCtx.createLinearGradient(0, top, 0, bottom);
  fill.addColorStop(0, 'rgba(112, 199, 186, 0.26)');
  fill.addColorStop(1, 'rgba(112, 199, 186, 0)');
  sparkCtx.fillStyle = fill;
  sparkCtx.fill();

  sparkCtx.save();
  sparkCtx.strokeStyle = 'rgba(112, 199, 186, 0.92)';
  sparkCtx.lineWidth = 1.35;
  sparkCtx.lineJoin = 'round';
  sparkCtx.lineCap = 'round';
  sparkCtx.shadowColor = 'rgba(112, 199, 186, 0.7)';
  sparkCtx.shadowBlur = 7;
  sparkCtx.stroke(line);
  sparkCtx.restore();

  const lastX = (SPARK_POINTS - 1) * stepX;
  const lastY = yFor(sparkHistory[SPARK_POINTS - 1]);
  sparkCtx.fillStyle = 'rgba(233, 255, 251, 0.96)';
  sparkCtx.shadowColor = 'rgba(112, 199, 186, 0.95)';
  sparkCtx.shadowBlur = 9;
  sparkCtx.beginPath();
  sparkCtx.arc(lastX, lastY, 2, 0, Math.PI * 2);
  sparkCtx.fill();
  sparkCtx.shadowBlur = 0;
}

function initSparkline() {
  drawSparkline();
  window.setInterval(() => {
    sparkHistory.push(state.currentBps);
    sparkHistory.shift();
    drawSparkline();
    setText('waveNow', `${state.currentBps.toFixed(1)} b/s`);
  }, 1000);
  window.addEventListener('resize', () => {
    drawSparkline();
    if (state.bearing >= 0) drawBearing(state.bearing);
  });
}

// ───────────────────────────── Telemetry + SSE ─────────────────────────────

let pulseSpacingMs = 100;
const pulseQueue = [];
let nextPulseAt = 0;

function setStatus(feedState) {
  const normalized = feedState === 'live' ? 'live' : feedState === 'connecting' ? 'connecting' : 'retrying';
  const el = $('status');
  el.dataset.state = normalized;
  setText('statusText', normalized === 'retrying' ? 'RECONNECTING' : normalized.toUpperCase());
}

function showStats(stats) {
  const blocks = Number(stats.blocks) || 0;
  const txs = Number(stats.txs) || 0;
  const bps = Number(stats.blocksPerSecond);

  setText('blocks', fmt.format(blocks));
  setText('txs', fmt.format(txs));

  if (Number.isFinite(bps) && bps > 0) {
    setText('bps', bps.toFixed(1));
    state.currentBps = bps;
    pulseSpacingMs = clamp(1000 / bps, 25, 1200);
    state.globe?.setPulseInterval(pulseSpacingMs / 1000);
  } else {
    setText('bps', '—');
    state.currentBps = 0;
  }
}

function queuePulse() {
  if (pulseQueue.length < 2000) pulseQueue.push(performance.now());
}

function firePulse(nowMs) {
  bump($('blocks'));
  state.globe?.pulse(nowMs);
}

function pulseLoop() {
  window.requestAnimationFrame(pulseLoop);
  if (!state.pulsesOn || !state.globe) return;
  const nowMs = performance.now();
  let guard = 0;
  while (pulseQueue.length && nowMs >= nextPulseAt && guard < 200) {
    guard += 1;
    const queuedAt = pulseQueue.shift();
    nextPulseAt = Math.max(nowMs, queuedAt) + pulseSpacingMs;
    firePulse(nowMs);
  }
}

window.requestAnimationFrame(pulseLoop);

function connectFeed(globe) {
  const source = new EventSource('/api/events');

  source.addEventListener('status', (e) => {
    try {
      setStatus(JSON.parse(e.data).state);
    } catch {
      setStatus('retrying');
    }
  });

  source.addEventListener('stats', (e) => {
    try {
      showStats(JSON.parse(e.data));
    } catch {
      /* Ignore malformed frames; the next stats event replaces them. */
    }
  });

  source.addEventListener('block', () => {
    if (state.pulsesOn) queuePulse();
  });

  source.onerror = () => setStatus('retrying');

  return source;
}

// ───────────────────────────── HUD callbacks ─────────────────────────────

function handleCamera(info) {
  const heading = ((info.bearing % 360) + 360) % 360;
  if (state.bearing < 0 || Math.abs(heading - state.bearing) > 0.04) {
    state.bearing = heading;
    drawBearing(heading);
    setText('bearing', `${String(Math.round(heading) % 360).padStart(3, '0')}°`);
  }

  const coords = `LAT ${fmtLat(info.lat, 1)} · LON ${fmtLng(info.lng, 1)} · ALT ${info.altitude.toFixed(2)} R`;
  if (coords !== state.lastCoordText) {
    state.lastCoordText = coords;
    setText('coordReadout', coords);
  }
}

function fillHoverTooltip(city, node) {
  setText('ttCity', city.city);
  const countLabel = city.count === 1 ? 'NODE' : 'NODES';
  setText(
    'ttMeta',
    `${city.country.toUpperCase()} · ${city.count} ${countLabel} · ${fmtLat(city.lat, 2)} ${fmtLng(city.lng, 2)}`,
  );
  const nodeEl = $('ttNode');
  if (!nodeEl) return;
  nodeEl.hidden = !node;
  if (node) nodeEl.textContent = `NODE ${node.id}`;
}

function positionHoverTooltip(tip, x, y) {
  const pad = 12;
  const gap = 16;
  const rect = tip.getBoundingClientRect();
  let left = x + gap;
  let top = y + gap;
  if (left + rect.width > window.innerWidth - pad) left = x - rect.width - gap;
  if (top + rect.height > window.innerHeight - pad) top = y - rect.height - gap;
  tip.style.transform = `translate3d(${Math.round(Math.max(pad, left))}px, ${Math.round(Math.max(pad, top))}px, 0)`;
}

function handleHover(city, node, x, y, pointerType = 'mouse') {
  const tip = $('tooltip');
  if (!city || pointerType === 'touch') {
    tip.hidden = true;
    state.lastHover = null;
    return;
  }

  const hoverKey = `${city.key}|${node ? node.id : ''}`;
  if (state.lastHover !== hoverKey) {
    state.lastHover = hoverKey;
    fillHoverTooltip(city, node);
  }
  tip.hidden = false;
  positionHoverTooltip(tip, x, y);
}

function handleGlobeSelect(city, node = null) {
  if (city) {
    if (!state.selectedCity) state.orbitBeforeSelect = state.orbitOn;
    state.orbitOn = false;
    state.selectedCity = city;
    state.selectedNode = node || null;
    state.globe?.setAutoRotate(false);
  } else {
    const hadSelection = Boolean(state.selectedCity);
    state.selectedCity = null;
    state.selectedNode = null;
    if (hadSelection && state.orbitBeforeSelect) state.orbitOn = true;
    state.orbitBeforeSelect = false;
    state.globe?.setAutoRotate(state.orbitOn);
  }
  renderSelection();
  updateDock();
}

function getSafeArea() {
  const w = window.innerWidth;
  if (w >= 1180) return { left: 352, right: 352, top: 92, bottom: 102 };
  if (w >= 901) return { left: 298, right: 298, top: 86, bottom: 96 };
  return { left: 14, right: 14, top: 212, bottom: 152 };
}

// ───────────────────────────── Selection + clusters ─────────────────────────────

function renderSelection() {
  const city = state.selectedCity;
  const panel = $('cityPanel');
  $('app').classList.toggle('has-selection', Boolean(city));

  for (const row of $('clusterList').querySelectorAll('.cluster-row')) {
    row.classList.toggle('is-selected', Boolean(city) && row.dataset.slug === city.slug);
  }

  if (!city) {
    panel.hidden = true;
    setText('viewMode', 'ORBITAL SCAN');
    return;
  }

  panel.hidden = false;
  setText('detailCountry', city.country.toUpperCase());
  setText('detailCity', city.city);
  setText('detailNodes', String(city.count));
  setText('detailShare', `${((city.count / state.catalog.count) * 100).toFixed(1)}%`);
  setText('detailLat', fmtLat(city.lat, 2));
  setText('detailLng', fmtLng(city.lng, 2));
  const nodeRow = $('detailNodeRow');
  if (nodeRow) {
    nodeRow.hidden = !state.selectedNode;
    if (state.selectedNode) setText('detailNode', state.selectedNode.id);
  }
  setText('viewMode', 'TARGET LOCK');
}

function pickCity(city, node = null) {
  if (!state.globe) return;
  if (!city) {
    state.globe.selectCity(null, { fly: false });
    return;
  }
  $('tooltip').hidden = true;
  state.globe.selectCity(city, { fly: true, node });
}

function showEmptyState(container, message) {
  const empty = document.createElement('div');
  empty.className = 'cluster-empty';
  empty.textContent = message;
  container.append(empty);
}

function setGlobeHover(city) {
  if (state.globe) state.globe.setHoverCity(city);
}

function filterClusters(query) {
  const q = query.trim().toLowerCase();
  if (!q) return state.cities.slice(0, 7);
  const matches = state.cities.filter((city) =>
    `${city.city} ${city.cc} ${city.country}`.toLowerCase().includes(q),
  );
  return matches.slice(0, 60);
}

function createClusterRow(city, maxCount) {
  const row = document.createElement('button');
  row.type = 'button';
  row.className = 'cluster-row';
  row.dataset.slug = city.slug;
  row.title = `Lock onto ${city.city}, ${city.country}`;
  if (state.selectedCity && state.selectedCity.slug === city.slug) row.classList.add('is-selected');

  const rank = document.createElement('span');
  rank.className = 'cluster-rank';
  rank.textContent = String(city.index + 1).padStart(2, '0');

  const main = document.createElement('span');
  main.className = 'cluster-main';

  const name = document.createElement('span');
  name.className = 'cluster-name';
  name.append(document.createTextNode(city.city));
  const cc = document.createElement('em');
  cc.textContent = city.cc;
  name.append(cc);

  const bar = document.createElement('span');
  bar.className = 'cluster-bar';
  const fill = document.createElement('i');
  fill.style.width = `${Math.max(6, Math.round((city.count / maxCount) * 100))}%`;
  bar.append(fill);

  main.append(name, bar);

  const count = document.createElement('span');
  count.className = 'cluster-count';
  count.textContent = String(city.count);

  row.append(rank, main, count);
  row.addEventListener('click', () => pickCity(city));
  row.addEventListener('mouseenter', () => setGlobeHover(city));
  row.addEventListener('mouseleave', () => setGlobeHover(null));
  row.addEventListener('focus', () => setGlobeHover(city));
  row.addEventListener('blur', () => setGlobeHover(null));
  return row;
}

function renderClusters(query = '') {
  const listEl = $('clusterList');
  const shown = filterClusters(query);
  listEl.replaceChildren();
  if (!shown.length) {
    showEmptyState(listEl, 'NO CLUSTERS MATCH');
    return;
  }

  const maxCount = state.cities[0].count;
  const fragment = document.createDocumentFragment();
  for (const city of shown) {
    fragment.append(createClusterRow(city, maxCount));
  }
  listEl.append(fragment);
}

// ───────────────────────────── Directory views ─────────────────────────────

function renderBars(container, rows, labelOf, valueOf) {
  container.replaceChildren();
  if (!rows.length) {
    const empty = document.createElement('div');
    empty.className = 'cluster-empty';
    empty.textContent = 'NO BREAKDOWN AVAILABLE';
    container.append(empty);
    return;
  }

  const max = Math.max(1, ...rows.map(valueOf));
  const fragment = document.createDocumentFragment();
  for (const row of rows) {
    const item = document.createElement('div');
    item.className = 'bar-row';

    const label = document.createElement('span');
    label.className = 'bar-label';
    label.textContent = labelOf(row);
    label.title = labelOf(row);

    const track = document.createElement('span');
    track.className = 'bar-track';
    const fill = document.createElement('i');
    fill.style.width = `${Math.max(3, Math.round((valueOf(row) / max) * 100))}%`;
    track.append(fill);

    const value = document.createElement('b');
    value.className = 'bar-value';
    value.textContent = fmt.format(valueOf(row));

    item.append(label, track, value);
    fragment.append(item);
  }
  container.append(fragment);
}

function renderBreakdowns(catalog) {
  const countries = [...(catalog.countryStats ?? [])].sort((a, b) => b.nodes - a.nodes).slice(0, 9);
  const providers = [...(catalog.providers ?? [])].sort((a, b) => b.nodes - a.nodes).slice(0, 9);
  renderBars($('countriesView'), countries, (row) => row.country, (row) => Math.round(row.nodes));
  renderBars($('providersView'), providers, (row) => row.name, (row) => Math.round(row.nodes));
}

function setDirectoryTab(tab) {
  const views = { clusters: $('clustersView'), countries: $('countriesView'), providers: $('providersView') };
  const next = views[tab] ? tab : 'clusters';
  state.dirTab = next;

  for (const button of document.querySelectorAll('[data-dir-tab]')) {
    const active = button.dataset.dirTab === next;
    button.classList.toggle('is-active', active);
    button.setAttribute('aria-selected', String(active));
    button.tabIndex = active ? 0 : -1;
  }
  for (const [key, view] of Object.entries(views)) {
    if (view) view.hidden = key !== next;
  }
}

// ───────────────────────────── Block relay ─────────────────────────────

const SENSOR_PLACES = { 'sensor-sin': 'Singapore', 'sensor-nyc': 'New York', 'sensor-nue': 'Nuremberg' };

function relayOriginCity(wave) {
  const hops = Array.isArray(wave.hops) ? wave.hops : [];
  const first = hops.find((hop) => Number(hop.deltaMs) <= 0) || hops[0];
  return first ? first.label : wave.originRegion || '—';
}

function formatRelayMs(value) {
  const ms = Number(value);
  if (!Number.isFinite(ms)) return '—';
  return ms >= 1000 ? `${(ms / 1000).toFixed(1)} s` : `${Math.round(ms)} ms`;
}

function relaySensorLabel(sensorId) {
  const place = SENSOR_PLACES[sensorId];
  return `${place || sensorId || 'KASNODES'} SENSOR`;
}

function renderRelayStats(wave) {
  const stats = [
    ['HEARD', fmt.format(Number(wave.totalAnnouncers) || 0)],
    ['p50', formatRelayMs(wave.p50Ms)],
    ['p90', formatRelayMs(wave.p90Ms)],
    ['p99', formatRelayMs(wave.p99Ms)],
    ['≤100 ms', `${Math.round(Number(wave.within100msPct) || 0)}%`],
  ];
  const statsEl = $('relayStats');
  statsEl.replaceChildren();
  for (const [label, value] of stats) {
    const cell = document.createElement('div');
    const dt = document.createElement('dt');
    dt.textContent = label;
    const dd = document.createElement('dd');
    dd.textContent = value;
    cell.append(dt, dd);
    statsEl.append(cell);
  }
}

function relaySpread(wave) {
  const p90 = Number(wave.p90Ms) || 100;
  const windowMs = Math.max(100, Math.min(p90, 400));
  const hops = Array.isArray(wave.hops) ? wave.hops : [];
  const timed = hops.filter((hop) => Number(hop.deltaMs) > 0);
  return {
    windowMs,
    total: timed.length,
    within: timed.filter((hop) => Number(hop.deltaMs) <= windowMs).length,
  };
}

function setRelayReadout(wave, origin) {
  const blockLabel = wave.blockHash ? `#${String(wave.blockHash).slice(0, 8)}` : '—';
  const counter = `${String(state.relayIndex + 1).padStart(2, '0')} / ${String(state.relayWaves.length).padStart(2, '0')}`;
  setText('relayBlock', blockLabel);
  setText('relayOrigin', origin);
  setText('relayCounter', counter);
  renderRelayStats(wave);

  const spread = relaySpread(wave);
  setText('relayHops', `${spread.within} of ${spread.total} cities within ${Math.round(spread.windowMs)} ms`);
  setText('relaySensor', relaySensorLabel(wave.sensorId));
}

function setRelayEmpty(button) {
  button.disabled = true;
  setText('relayBlock', 'NO SAMPLES');
  setText('relayOrigin', 'RELAY SNAPSHOT UNAVAILABLE');
  $('relayStats').replaceChildren();
  setText('relayHops', '');
  setText('relaySensor', 'KASNODES SENSOR');
  setText('relayCounter', '— / —');
  if (state.globe) state.globe.setRelayOrigin(null);
}

function showRelayWave(index) {
  const waves = state.relayWaves;
  const button = $('relayWave');
  if (!button) return;
  if (!waves.length) {
    setRelayEmpty(button);
    return;
  }

  state.relayIndex = ((index % waves.length) + waves.length) % waves.length;
  const wave = waves[state.relayIndex];
  const origin = relayOriginCity(wave);
  setRelayReadout(wave, origin);
  if (state.globe) state.globe.setRelayOrigin({ lat: wave.originLat, lng: wave.originLng, label: origin });
}

function scheduleRelayWave() {
  window.clearInterval(state.relayTimer);
  if (state.relayWaves.length < 2) return;
  state.relayTimer = window.setInterval(() => showRelayWave(state.relayIndex + 1), 9000);
}

function initRelay(relay) {
  state.relayWaves = Array.isArray(relay?.waves) ? relay.waves : [];
  showRelayWave(0);
  scheduleRelayWave();
}

function updateDock() {
  const orbitBtn = $('toggleOrbit');
  const pulseBtn = $('togglePulse');

  orbitBtn.classList.toggle('is-active', state.orbitOn);
  orbitBtn.setAttribute('aria-pressed', String(state.orbitOn));
  orbitBtn.title = state.orbitOn ? 'Pause auto-orbit' : 'Start auto-orbit';

  pulseBtn.classList.toggle('is-active', state.pulsesOn);
  pulseBtn.setAttribute('aria-pressed', String(state.pulsesOn));
  pulseBtn.title = state.pulsesOn ? 'Pause block pulses' : 'Resume block pulses';
}

// ───────────────────────────── UI wiring ─────────────────────────────

function onCloseCity() {
  pickCity(null);
}

function onToggleOrbit() {
  if (!state.globe) return;
  if (state.selectedCity) {
    // Orbiting means letting go of the target lock.
    state.orbitBeforeSelect = true;
    state.globe.selectCity(null, { fly: false });
    return;
  }
  state.orbitOn = !state.orbitOn;
  state.globe.setAutoRotate(state.orbitOn);
  updateDock();
}

function onTogglePulse() {
  state.pulsesOn = !state.pulsesOn;
  if (state.pulsesOn) {
    nextPulseAt = performance.now();
  } else {
    pulseQueue.length = 0;
  }
  if (state.globe) state.globe.setPulses(state.pulsesOn);
  updateDock();
}

function onResetView() {
  if (!state.globe) return;
  state.orbitBeforeSelect = false;
  if (state.selectedCity) state.globe.selectCity(null, { fly: false });
  state.orbitOn = false;
  state.globe.setAutoRotate(false);
  state.globe.resetView();
  updateDock();
}

function onRelayNext() {
  if (!state.relayWaves.length) return;
  showRelayWave(state.relayIndex + 1);
  scheduleRelayWave();
}

function onTabClick(event) {
  setDirectoryTab(event.currentTarget.dataset.dirTab);
}

function onTabKeydown(event) {
  if (event.key !== 'ArrowRight' && event.key !== 'ArrowLeft') return;
  event.preventDefault();
  const tabs = [...document.querySelectorAll('[data-dir-tab]')];
  const offset = event.key === 'ArrowRight' ? 1 : -1;
  const next = tabs[(tabs.indexOf(event.currentTarget) + offset + tabs.length) % tabs.length];
  setDirectoryTab(next.dataset.dirTab);
  next.focus();
}

function onSearchFocus() {
  if (state.dirTab !== 'clusters') setDirectoryTab('clusters');
}

function onSearchInput(event) {
  renderClusters(event.currentTarget.value);
}

function clearSearch(search) {
  if (search.value) {
    search.value = '';
    renderClusters('');
  }
  search.blur();
}

function onSearchKeydown(event) {
  if (event.key === 'Enter') {
    const first = $('clusterList').querySelector('.cluster-row');
    if (first) first.click();
  } else if (event.key === 'Escape') {
    clearSearch(event.currentTarget);
  }
}

function isTextInput(element) {
  return element instanceof HTMLInputElement || element instanceof HTMLTextAreaElement;
}

function handleGlobalSlash(event, typing) {
  if (typing) return;
  if (event.metaKey || event.ctrlKey || event.altKey) return;
  event.preventDefault();
  setDirectoryTab('clusters');
  const search = $('clusterSearch');
  search.focus();
  search.select();
}

function onGlobalKeydown(event) {
  const typing = isTextInput(document.activeElement);
  if (event.key === '/') {
    handleGlobalSlash(event, typing);
    return;
  }
  if (event.key === 'Escape' && !typing && state.selectedCity) pickCity(null);
}

function bindUi() {
  $('closeCity').addEventListener('click', onCloseCity);
  $('toggleOrbit').addEventListener('click', onToggleOrbit);
  $('togglePulse').addEventListener('click', onTogglePulse);
  $('resetView').addEventListener('click', onResetView);
  $('relayWave').addEventListener('click', onRelayNext);

  for (const tab of document.querySelectorAll('[data-dir-tab]')) {
    tab.addEventListener('click', onTabClick);
    tab.addEventListener('keydown', onTabKeydown);
  }

  const search = $('clusterSearch');
  search.addEventListener('focus', onSearchFocus);
  search.addEventListener('input', onSearchInput);
  search.addEventListener('keydown', onSearchKeydown);
  window.addEventListener('keydown', onGlobalKeydown);
}

function populateCatalog(catalog) {
  setText('nodes', fmt.format(catalog.count));
  setText('countries', fmt.format(catalog.countries));
  setText('clusterTotal', `${fmt.format(catalog.places)} PLACES`);
  renderBreakdowns(catalog);
  const updated = new Date(catalog.updatedAt);
  if (Number.isNaN(updated.getTime())) {
    setText('updated', '—');
  } else {
    setText(
      'updated',
      updated.toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' }).toUpperCase(),
    );
  }
}

function finishBoot() {
  if (state.booted) return;
  state.booted = true;
  $('app').dataset.ready = 'true';
  const boot = $('boot');
  boot.classList.add('is-done');
  window.setTimeout(() => {
    boot.style.display = 'none';
  }, 950);
}

function showFatal(error) {
  console.error(error);
  const boot = $('boot');
  boot.classList.add('is-error');
  $('bootMsg').textContent = `UPLINK FAILED — ${error?.message || 'UNABLE TO INITIALIZE THE GLOBE'}`;
}

// ───────────────────────────── Main ─────────────────────────────

function hasNodes(catalog) {
  return Boolean(catalog) && Array.isArray(catalog.nodes) && catalog.nodes.length > 0;
}

function fetchJson(url) {
  return fetch(url, { headers: { Accept: 'application/json' }, cache: 'no-store' });
}

async function loadCatalog() {
  const response = await fetchJson('/api/nodes');
  if (!response.ok) throw new Error(`NODE CATALOG HTTP ${response.status}`);
  const catalog = await response.json();
  if (!hasNodes(catalog)) throw new Error('NODE CATALOG IS EMPTY');
  return catalog;
}

async function loadRelay() {
  const empty = { countries: [], waves: [] };
  try {
    const response = await fetchJson('/api/relay');
    if (!response.ok) return empty;
    const payload = await response.json();
    return Array.isArray(payload.waves) ? payload : empty;
  } catch {
    return empty;
  }
}

async function loadData() {
  const [catalog, relay] = await Promise.all([loadCatalog(), loadRelay()]);
  return { catalog, relay };
}

function refreshSun() {
  if (state.globe) state.globe.updateSun(new Date());
}

function startRealtimeHud() {
  tickClock();
  window.setInterval(tickClock, 1000);
  updateSolarInfo();
  window.setInterval(updateSolarInfo, 60000);
  initSparkline();
}

function finishBootSoon() {
  window.requestAnimationFrame(() => {
    window.setTimeout(finishBoot, 280);
  });
}

async function main() {
  startRealtimeHud();
  bindUi();
  updateDock();

  const { catalog, relay } = await loadData();
  state.catalog = catalog;
  populateCatalog(catalog);
  setDirectoryTab('clusters');

  const globe = await createGlobe({
    container: $('globe'),
    catalog,
    labelsEl: $('city-labels'),
    targetEl: $('target'),
    relayMarkerEl: $('relayMarker'),
    getSafeArea,
    onHover: handleHover,
    onSelect: handleGlobeSelect,
    onCamera: handleCamera,
    initialOrbit: state.orbitOn,
  });

  state.globe = globe;
  state.cities = globe.cities;
  globe.setPulses(state.pulsesOn);
  globe.setPulseInterval(pulseSpacingMs / 1000);
  globe.setAutoRotate(state.orbitOn);

  renderClusters('');
  initRelay(relay);
  updateDock();
  handleCamera(globe.getCameraInfo());
  connectFeed(globe);
  window.setInterval(refreshSun, 60000);
  finishBootSoon();
}

main().catch(showFatal);
