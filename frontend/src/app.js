import Globe from 'globe.gl';

const $ = (id) => document.getElementById(id);
const fmt = new Intl.NumberFormat('en-US');
const regionNames =
  typeof Intl.DisplayNames === 'function' ? new Intl.DisplayNames(['en'], { type: 'region' }) : null;

function escapeHtml(value) {
  return String(value).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

function countryName(cc) {
  if (!cc) return '';
  if (regionNames) {
    try {
      return regionNames.of(cc) || cc;
    } catch {
      return cc;
    }
  }
  return cc;
}

// ---------- Data: node catalog + block relay snapshot ----------
const [catalog, relay] = await Promise.all([
  fetch('/api/nodes')
    .then((r) => r.json())
    .catch(() => ({ count: 0, places: 0, countries: 0, nodes: [], countryStats: [], providers: [] })),
  fetch('/api/relay')
    .then((r) => r.json())
    .catch(() => ({ countries: [], waves: [] })),
]);

const countryByCc = new Map((catalog.countryStats ?? []).map((c) => [c.cc, c.country]));
const countryLabel = (cc) => countryByCc.get(cc) || countryName(cc);

$('nodes').textContent = fmt.format(catalog.count);
$('places').textContent = `${fmt.format(catalog.places)} places · ${catalog.countries} countries`;
$('updated').textContent = new Date(catalog.updatedAt).toLocaleDateString();

// ---------- HUD: live feed over SSE ----------
function setStatus(state) {
  const el = $('status');
  el.dataset.state = state === 'live' ? 'live' : 'retrying';
  el.textContent = state === 'live' ? 'LIVE' : state === 'connecting' ? 'CONNECTING' : 'RECONNECTING';
}

function showStats(stats) {
  $('blocks').textContent = fmt.format(stats.blocks);
  $('txs').textContent = fmt.format(stats.txs);
  $('bps').textContent = stats.blocksPerSecond > 0 ? stats.blocksPerSecond.toFixed(1) : '—';
}

// ---------- Globe ----------
const TEAL = '#70c7ba';
const AMBER = '#ffc266';

const globe = new Globe($('globe'), { rendererConfig: { antialias: true, alpha: true } })
  .globeImageUrl('/earth-night.jpg')
  .backgroundColor('rgba(0,0,0,0)')
  .atmosphereColor('#3ab7a8')
  .atmosphereAltitude(0.16)
  .pointOfView({ lat: 28, lng: 12, altitude: 2.3 }, 0);

globe.controls().autoRotate = true;
globe.controls().autoRotateSpeed = 0.35;
globe.controls().enablePan = false;
globe.controls().minDistance = 140;
globe.controls().maxDistance = 460;

// ---------- Node dots: one dot per public node, hover for details, click to pin ----------
function nodeTip(node) {
  return (
    `<div class="tip"><strong>${escapeHtml(node.city)}</strong> · ${escapeHtml(countryLabel(node.cc))}` +
    `<br><span>public node · ${escapeHtml(node.id)}</span></div>`
  );
}

function selectNode(node) {
  if (!node) return;
  const section = $('node-section');
  section.hidden = false;
  $('node-card').innerHTML =
    `<div class="node-name">${escapeHtml(node.city)}</div>` +
    `<div class="node-country">${escapeHtml(countryLabel(node.cc))}</div>` +
    `<dl class="node-meta">` +
    `<div><dt>Node</dt><dd>${escapeHtml(node.id)}</dd></div>` +
    `<div><dt>Lat</dt><dd>${node.lat.toFixed(2)}°</dd></div>` +
    `<div><dt>Lng</dt><dd>${node.lng.toFixed(2)}°</dd></div>` +
    `</dl>`;
}

let hoveredNode = null;

globe
  .pointsData(catalog.nodes)
  .pointLat('lat')
  .pointLng('lng')
  .pointAltitude(0.008)
  .pointRadius(0.34)
  .pointColor(() => TEAL)
  .pointsTransitionDuration(0)
  .pointLabel(nodeTip)
  .onPointHover((node) => {
    hoveredNode = node;
  });

// Click (not drag) on a node pins its details in the panel.
const canvas = document.querySelector('#globe canvas');
let pointerDownAt = null;
canvas.addEventListener('pointerdown', (e) => {
  pointerDownAt = { x: e.clientX, y: e.clientY };
});
canvas.addEventListener('pointerup', (e) => {
  if (!pointerDownAt) return;
  const moved = Math.hypot(e.clientX - pointerDownAt.x, e.clientY - pointerDownAt.y);
  pointerDownAt = null;
  if (moved <= 5 && hoveredNode) selectNode(hoveredNode);
});

// ---------- Block relay: pulse the first city to hear each sampled block ----------
const waves = relay.waves ?? [];
const SENSOR_PLACES = { 'sensor-sin': 'Singapore', 'sensor-nyc': 'New York' };
let waveIndex = 0;

function originCity(wave) {
  const hops = wave.hops ?? [];
  const first = hops.find((h) => h.deltaMs <= 0) ?? hops[0];
  return first ? first.label : wave.originRegion;
}

function ms(value) {
  return value >= 1000 ? `${(value / 1000).toFixed(1)} s` : `${Math.round(value)} ms`;
}

function showWave(index) {
  if (!waves.length) return;
  waveIndex = ((index % waves.length) + waves.length) % waves.length;
  const wave = waves[waveIndex];
  const maxMs = Math.max(100, Math.min(wave.p90Ms || 100, 400));
  const timed = (wave.hops ?? []).filter((h) => h.deltaMs > 0);
  const within = timed.filter((h) => h.deltaMs <= maxMs).length;

  globe
    .ringsData([{ lat: wave.originLat, lng: wave.originLng }])
    .ringLat('lat')
    .ringLng('lng')
    .ringAltitude(0.008)
    .ringColor(() => (t) => `rgba(112, 199, 186, ${Math.max(0, 1 - t)})`)
    .ringMaxRadius(2.6)
    .ringPropagationSpeed(2.2)
    .ringRepeatPeriod(1300);

  $('relay-block').textContent = wave.blockHash ? `#${wave.blockHash.slice(0, 8)}` : '—';
  $('relay-origin').textContent = `${originCity(wave)} · announced first`;
  const stats = [
    ['Announcers', fmt.format(wave.totalAnnouncers)],
    ['p50', ms(wave.p50Ms)],
    ['p90', ms(wave.p90Ms)],
    ['p99', ms(wave.p99Ms)],
    ['≤ 100 ms', `${Math.round(wave.within100msPct)}%`],
  ];
  $('relay-stats').innerHTML = stats
    .map(([label, value]) => `<div><dt>${escapeHtml(label)}</dt><dd>${escapeHtml(value)}</dd></div>`)
    .join('');
  const sensor = SENSOR_PLACES[wave.sensorId] ?? wave.sensorId;
  $('relay-hops').textContent =
    `${within} of ${timed.length} cities heard it within ${Math.round(maxMs)} ms · ${sensor} sensor · ` +
    `${waveIndex + 1}/${waves.length}`;
}

$('relay-wave').addEventListener('click', () => showWave(waveIndex + 1));
if (waves.length) {
  showWave(0);
  setInterval(() => showWave(waveIndex + 1), 9000);
}

// ---------- HUD: node breakdowns ----------
function renderBars(el, rows, labelOf, valueOf) {
  const max = Math.max(...rows.map(valueOf), 1);
  el.innerHTML = rows
    .map((row) => {
      const width = Math.max(2, Math.round((valueOf(row) / max) * 100));
      return (
        `<li><span class="bar-label">${escapeHtml(labelOf(row))}</span>` +
        `<span class="bar-track"><span class="bar-fill" style="width:${width}%"></span></span>` +
        `<b>${fmt.format(valueOf(row))}</b></li>`
      );
    })
    .join('');
}

renderBars(
  $('country-list'),
  [...(catalog.countryStats ?? [])].sort((a, b) => b.nodes - a.nodes).slice(0, 8),
  (row) => row.country,
  (row) => row.nodes,
);

renderBars(
  $('provider-list'),
  [...(catalog.providers ?? [])].sort((a, b) => b.nodes - a.nodes).slice(0, 8),
  (row) => row.name,
  (row) => row.nodes,
);

// ---------- Live feed ----------
const source = new EventSource('/api/events');
source.addEventListener('status', (e) => setStatus(JSON.parse(e.data).state));
source.addEventListener('stats', (e) => showStats(JSON.parse(e.data)));
source.onerror = () => setStatus('retrying');
