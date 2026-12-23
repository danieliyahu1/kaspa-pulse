import Globe from 'globe.gl';
import * as THREE from 'three';

const TEAL = new THREE.Color('#70c7ba');
const WHITE = new THREE.Color('#dffcf6');
const $ = (id) => document.getElementById(id);
const fmt = new Intl.NumberFormat('en-US');

// ---------- Node catalog + HUD ----------
const catalog = await fetch('/api/nodes').then((r) => r.json());
$('nodes').textContent = fmt.format(catalog.count);
$('places').textContent = `${fmt.format(catalog.places)} places · ${catalog.countries} countries`;
$('updated').textContent = new Date(catalog.updatedAt).toLocaleDateString();

function bump(el) {
  el.classList.remove('bump');
  void el.offsetWidth;
  el.classList.add('bump');
}

function setStatus(state) {
  const el = $('status');
  el.dataset.state = state === 'live' ? 'live' : 'retrying';
  el.textContent = state === 'live' ? 'LIVE' : state === 'connecting' ? 'CONNECTING' : 'RECONNECTING';
}

function showStats(stats) {
  $('blocks').textContent = fmt.format(stats.blocks);
  $('txs').textContent = fmt.format(stats.txs);
  $('bps').textContent = stats.blocksPerSecond > 0 ? stats.blocksPerSecond.toFixed(1) : '—';
  if (stats.blocksPerSecond > 1) pulseSpacingMs = Math.min(1000, Math.max(20, 1000 / stats.blocksPerSecond));
}

// ---------- Globe ----------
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

// ---------- Node layer: every node is a dot that pulses when a block lands ----------
const positions = new Float32Array(catalog.nodes.length * 3);
catalog.nodes.forEach((node, i) => {
  const c = globe.getCoords(node.lat, node.lng, 0.006);
  positions[i * 3] = c.x;
  positions[i * 3 + 1] = c.y;
  positions[i * 3 + 2] = c.z;
});

const uniforms = {
  uPulseTime: { value: 10 },
  uPulseDuration: { value: 0.9 },
  uPixelRatio: { value: Math.min(window.devicePixelRatio || 1, 2) },
  uColor: { value: TEAL },
  uCoreColor: { value: WHITE },
};

const material = new THREE.ShaderMaterial({
  uniforms,
  transparent: true,
  depthWrite: false,
  depthTest: true,
  blending: THREE.AdditiveBlending,
  vertexShader: /* glsl */ `
    uniform float uPulseTime;
    uniform float uPulseDuration;
    uniform float uPixelRatio;
    varying float vT;
    varying float vCorePx;
    varying float vRingPx;
    varying float vRingWidthPx;
    varying float vSizePx;

    void main() {
      vec4 mv = modelViewMatrix * vec4(position, 1.0);
      gl_Position = projectionMatrix * mv;

      float persp = 260.0 / max(1.0, -mv.z);
      float corePx = 2.4 * uPixelRatio * persp;
      float t = clamp(uPulseTime / max(0.05, uPulseDuration), 0.0, 1.0);
      float ringPx = mix(corePx * 2.0, corePx * 11.0, 1.0 - pow(1.0 - t, 2.0));
      float ringWidthPx = corePx * (1.6 - 0.6 * t);
      float sizePx = (ringPx + ringWidthPx * 2.0) * 2.0;

      gl_PointSize = sizePx;

      vT = t;
      vCorePx = corePx * 2.0;
      vRingPx = ringPx * 2.0;
      vRingWidthPx = ringWidthPx * 2.0;
      vSizePx = sizePx;
    }
  `,
  fragmentShader: /* glsl */ `
    uniform vec3 uColor;
    uniform vec3 uCoreColor;
    varying float vT;
    varying float vCorePx;
    varying float vRingPx;
    varying float vRingWidthPx;
    varying float vSizePx;

    void main() {
      float d = length(gl_PointCoord - 0.5) * vSizePx;

      float core = smoothstep(vCorePx * 0.55, 0.0, d);
      float ring = smoothstep(vRingWidthPx, 0.0, abs(d - vRingPx)) * pow(1.0 - vT, 1.6);
      float halo = smoothstep(vCorePx * 2.2, 0.0, d) * 0.35;

      float a = max(max(core, ring), halo);
      if (a < 0.01) discard;

      vec3 col = mix(uColor, uCoreColor, core * 0.85);
      gl_FragColor = vec4(col * (0.9 + core * 0.8), a);
    }
  `,
});

const geometry = new THREE.BufferGeometry();
geometry.setAttribute('position', new THREE.BufferAttribute(positions, 3));
const points = new THREE.Points(geometry, material);
points.frustumCulled = false;
globe.scene().add(points);

// ---------- Pulse clock ----------
// Blocks arrive in batches; pulses are spread out so the globe beats at the block rate.
let pulseSpacingMs = 100;
const pulseQueue = [];
let nextPulseAt = 0;
let lastPulseAt = -10;
let pulseIntervalEma = 0.1;

function queuePulse() {
  if (pulseQueue.length < 2000) pulseQueue.push(performance.now());
}

function firePulse(nowSec) {
  const delta = nowSec - lastPulseAt;
  if (lastPulseAt > 0 && delta < 2) pulseIntervalEma = pulseIntervalEma * 0.8 + delta * 0.2;
  lastPulseAt = nowSec;
  uniforms.uPulseDuration.value = Math.min(2.0, Math.max(0.35, pulseIntervalEma * 2.4));
  bump($('blocks'));
}

function drainPulses(nowMs) {
  while (pulseQueue.length && nowMs >= nextPulseAt) {
    const queuedAt = pulseQueue.shift();
    nextPulseAt = Math.max(nowMs, queuedAt) + pulseSpacingMs;
    firePulse(nowMs / 1000);
  }
}

function animate() {
  requestAnimationFrame(animate);
  const nowMs = performance.now();
  drainPulses(nowMs);
  uniforms.uPulseTime.value = Math.max(0, nowMs / 1000 - lastPulseAt);
  uniforms.uPixelRatio.value = Math.min(window.devicePixelRatio || 1, 2);
}
animate();

// ---------- Live feed over SSE ----------
const source = new EventSource('/api/events');

source.addEventListener('status', (e) => setStatus(JSON.parse(e.data).state));

source.addEventListener('stats', (e) => showStats(JSON.parse(e.data)));

source.addEventListener('block', () => queuePulse());

source.onerror = () => setStatus('retrying');
