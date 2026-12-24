import * as THREE from 'three';
import { OrbitControls } from 'three/addons/controls/OrbitControls.js';
import { EffectComposer } from 'three/addons/postprocessing/EffectComposer.js';
import { RenderPass } from 'three/addons/postprocessing/RenderPass.js';
import { UnrealBloomPass } from 'three/addons/postprocessing/UnrealBloomPass.js';
import { OutputPass } from 'three/addons/postprocessing/OutputPass.js';

const DEG = Math.PI / 180;
const TAU = Math.PI * 2;
const GLOBE_RADIUS = 1;
const FOV = 37;
const TAN_HALF_FOV = Math.tan(((FOV / 2) * Math.PI) / 180);
const BASE_INITIAL_DISTANCE = 3.58;
const BASE_FOCUS_DISTANCE = 2.82;

const clamp = (v, min, max) => Math.min(max, Math.max(min, v));
const lerp = (a, b, t) => a + (b - a) * t;

/**
 * Pull the camera back on narrow/portrait viewports so the whole globe still
 * fits horizontally. On normal landscape screens the base distances are kept.
 */
function fitDistance(baseDistance, aspect) {
  const baseRadius = 1 / Math.sqrt(baseDistance * baseDistance - 1) / TAN_HALF_FOV;
  const targetRadius = Math.min(baseRadius, aspect * 0.86);
  if (targetRadius >= baseRadius - 0.002) return baseDistance;
  const t = targetRadius * TAN_HALF_FOV;
  return Math.sqrt(1 + 1 / (t * t));
}

/** City-level coordinates -> point on a sphere whose texture seam is at -180°. */
export function latLngToVector3(lat, lng, radius = GLOBE_RADIUS) {
  const phi = (90 - lat) * DEG;
  const theta = (lng + 180) * DEG;
  return new THREE.Vector3(
    -radius * Math.sin(phi) * Math.cos(theta),
    radius * Math.cos(phi),
    radius * Math.sin(phi) * Math.sin(theta),
  );
}

export function vector3ToLatLng(v) {
  const r = v.length() || 1;
  const lat = 90 - Math.acos(clamp(v.y / r, -1, 1)) / DEG;
  let lng = Math.atan2(v.z, -v.x) / DEG - 180;
  while (lng < -180) lng += 360;
  while (lng > 180) lng -= 360;
  return { lat, lng };
}

/** Low-precision NOAA solar position: good to a fraction of a degree. */
export function subsolarPoint(date = new Date()) {
  const start = Date.UTC(date.getUTCFullYear(), 0, 0);
  const dayOfYear = (date.getTime() - start) / 86_400_000;
  const hour = date.getUTCHours() + date.getUTCMinutes() / 60 + date.getUTCSeconds() / 3600;
  const gamma = (TAU / 365) * (dayOfYear - 1 + (hour - 12) / 24);
  const eqTime =
    229.18 *
    (0.000075 +
      0.001868 * Math.cos(gamma) -
      0.032077 * Math.sin(gamma) -
      0.014615 * Math.cos(2 * gamma) -
      0.040849 * Math.sin(2 * gamma));
  const decl =
    0.006918 -
    0.399912 * Math.cos(gamma) +
    0.070257 * Math.sin(gamma) -
    0.006758 * Math.cos(2 * gamma) +
    0.000907 * Math.sin(2 * gamma) -
    0.002697 * Math.cos(3 * gamma) +
    0.00148 * Math.sin(3 * gamma);
  let lng = -(hour * 60 + eqTime - 720) / 4;
  while (lng < -180) lng += 360;
  while (lng > 180) lng -= 360;
  return { lat: decl / DEG, lng };
}

const REGION_NAMES = new Intl.DisplayNames(['en'], { type: 'region' });

function countryName(cc) {
  try {
    return REGION_NAMES.of(cc);
  } catch {
    return cc;
  }
}

function nodeCountLabel(count) {
  return `${count} NODE${count === 1 ? '' : 'S'}`;
}

function selectNodeFor(city, node) {
  return city ? node || null : null;
}

/**
 * Pick the opening shot: the hemisphere that best balances sunlit continents
 * with a healthy share of visible public nodes. As the UTC clock moves the
 * preferred view follows the daylight side of the planet.
 */
function chooseInitialView(cities, sunDir) {
  const sampleOffsets = [
    [0, 0],
    [22, 0],
    [-22, 0],
    [0, 32],
    [0, -32],
    [22, 32],
    [22, -32],
    [-22, 32],
    [-22, -32],
  ];
  let best = { lat: 24, lng: 0, score: -Infinity };

  for (const lat of [6, 20, 34, 48]) {
    for (let lng = -180; lng < 180; lng += 12) {
      const center = latLngToVector3(lat, lng, 1);
      let nodeScore = 0;

      for (const city of cities) {
        const centrality = city.vector.dot(center);
        if (centrality < 0.3) continue;
        const sunlit = clamp((city.vector.dot(sunDir) + 0.12) / 0.36, 0, 1);
        nodeScore += city.count * Math.pow(centrality, 2.0) * (0.08 + 0.92 * sunlit);
      }

      let daylight = 0;
      for (const [dLat, dLng] of sampleOffsets) {
        const dir = latLngToVector3(clamp(lat + dLat, -88, 88), lng + dLng, 1);
        daylight += clamp((dir.dot(sunDir) + 0.1) / 0.5, 0, 1);
      }
      daylight /= sampleOffsets.length;

      const score = nodeScore + daylight * 18 - Math.abs(lat - 24) * 0.4;
      if (score > best.score) best = { lat, lng, score };
    }
  }
  return best;
}

/** Collapse individual nodes into city clusters, sorted by node count. */
export function buildCities(nodes) {
  const byCity = new Map();
  for (const node of nodes) {
    const key = `${node.cc}|${node.city}`;
    let entry = byCity.get(key);
    if (!entry) {
      entry = { key, city: node.city, cc: node.cc, latSum: 0, lngSum: 0, count: 0 };
      byCity.set(key, entry);
    }
    entry.latSum += node.lat;
    entry.lngSum += node.lng;
    entry.count += 1;
  }

  const maxCount = Math.max(1, ...[...byCity.values()].map((c) => c.count));
  const cities = [...byCity.values()].map((entry) => {
    const lat = entry.latSum / entry.count;
    const lng = entry.lngSum / entry.count;
    const slug = `${entry.cc}-${entry.city}`
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, '-')
      .replace(/^-|-$/g, '');
    const vector = latLngToVector3(lat, lng, GLOBE_RADIUS);
    return {
      key: entry.key,
      slug,
      city: entry.city,
      cc: entry.cc,
      country: countryName(entry.cc),
      lat,
      lng,
      count: entry.count,
      share: entry.count / maxCount,
      vector,
      surface: latLngToVector3(lat, lng, GLOBE_RADIUS * 1.0065),
    };
  });

  cities.sort((a, b) => b.count - a.count || a.city.localeCompare(b.city));
  cities.forEach((city, index) => {
    city.index = index;
  });
  return cities;
}

function mulberry32(seed) {
  let a = seed >>> 0;
  return () => {
    a |= 0;
    a = (a + 0x6d2b79f5) | 0;
    let t = Math.imul(a ^ (a >>> 15), 1 | a);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

function loadTexture(loader, url, { srgb = false, repeatS = false, anisotropy = 8 } = {}) {
  return new Promise((resolve, reject) => {
    loader.load(
      url,
      (texture) => {
        texture.colorSpace = srgb ? THREE.SRGBColorSpace : THREE.NoColorSpace;
        if (repeatS) texture.wrapS = THREE.RepeatWrapping;
        texture.anisotropy = anisotropy;
        texture.needsUpdate = true;
        resolve(texture);
      },
      undefined,
      () => reject(new Error(`Unable to load ${url}`)),
    );
  });
}

// ───────────────────────────── Shaders ─────────────────────────────

const BACKDROP_VERTEX = /* glsl */ `
  varying vec3 vDir;
  void main() {
    vDir = normalize(position);
    gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
  }
`;

const BACKDROP_FRAGMENT = /* glsl */ `
  varying vec3 vDir;

  float hash(vec3 p) {
    p = fract(p * 0.3183099 + vec3(0.1, 0.2, 0.3));
    p *= 17.0;
    return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
  }

  float noise(vec3 x) {
    vec3 i = floor(x);
    vec3 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return mix(
      mix(mix(hash(i + vec3(0, 0, 0)), hash(i + vec3(1, 0, 0)), f.x),
          mix(hash(i + vec3(0, 1, 0)), hash(i + vec3(1, 1, 0)), f.x), f.y),
      mix(mix(hash(i + vec3(0, 0, 1)), hash(i + vec3(1, 0, 1)), f.x),
          mix(hash(i + vec3(0, 1, 1)), hash(i + vec3(1, 1, 1)), f.x), f.y),
      f.z
    );
  }

  float fbm(vec3 p) {
    float value = 0.0;
    float amp = 0.5;
    for (int i = 0; i < 4; i++) {
      value += amp * noise(p);
      p = p * 2.03 + vec3(4.1, 1.7, 3.3);
      amp *= 0.5;
    }
    return value;
  }

  void main() {
    vec3 d = normalize(vDir);
    float horizon = smoothstep(-0.85, 0.9, d.y);
    vec3 col = mix(vec3(0.0014, 0.0028, 0.0055), vec3(0.0032, 0.0085, 0.0155), horizon);

    float band = fbm(d * vec3(2.1, 3.4, 2.1) + vec3(1.7, 0.2, -0.5));
    float wisps = fbm(d * 5.2 + vec3(-0.8, 1.4, 0.2));
    float cloud = smoothstep(0.40, 0.78, band) * (0.35 + 0.65 * wisps);
    col += vec3(0.011, 0.030, 0.055) * cloud * 0.55;
    col += vec3(0.024, 0.020, 0.034) * smoothstep(0.56, 0.90, wisps) * 0.16;

    gl_FragColor = vec4(col, 1.0);
  }
`;

const EARTH_VERTEX = /* glsl */ `
  varying vec2 vUv;
  varying vec3 vNormalW;
  varying vec3 vPosW;

  void main() {
    vUv = uv;
    vNormalW = normalize(mat3(modelMatrix) * normal);
    vec4 world = modelMatrix * vec4(position, 1.0);
    vPosW = world.xyz;
    gl_Position = projectionMatrix * viewMatrix * world;
  }
`;

const EARTH_FRAGMENT = /* glsl */ `
  uniform sampler2D uDayMap;
  uniform sampler2D uBathyMap;
  uniform sampler2D uNightMap;
  uniform sampler2D uTopoMap;
  uniform sampler2D uWaterMap;
  uniform vec3 uSunDir;
  uniform vec3 uAtmoColor;
  uniform vec3 uRimColor;

  varying vec2 vUv;
  varying vec3 vNormalW;
  varying vec3 vPosW;

  void main() {
    vec3 N = normalize(vNormalW);
    vec3 V = normalize(cameraPosition - vPosW);
    vec3 L = normalize(uSunDir);

    float ndl = dot(N, L);
    float dayMix = smoothstep(-0.16, 0.26, ndl);

    // Natural satellite-atlas base: crisp 8K land colours, with ocean-floor
    // bathymetry folded back in where the water mask is solid.
    vec3 dayCol = texture2D(uDayMap, vUv).rgb;
    float water = texture2D(uWaterMap, vUv).r;
    vec3 bathy = texture2D(uBathyMap, vUv).rgb;
    float bathyLum = dot(bathy, vec3(0.299, 0.587, 0.114));
    float oceanDetail = clamp(bathyLum / 0.016, 0.25, 2.6);
    dayCol = mix(dayCol, dayCol * (0.60 + 0.62 * oceanDetail), water * 0.92);
    // Deepen the uniform royal-blue atlas ocean toward satellite-photo navy.
    dayCol = mix(dayCol, dayCol * vec3(0.80, 0.86, 0.93), water);

    float luma = dot(dayCol, vec3(0.299, 0.587, 0.114));
    dayCol = mix(vec3(luma), dayCol, 1.06);
    dayCol = pow(max(dayCol, vec3(0.0)), vec3(0.95));
    dayCol *= vec3(0.99, 1.01, 1.02);

    // Relief: bend the normal with the topology gradient.
    float h0 = texture2D(uTopoMap, vUv).r;
    float hx = texture2D(uTopoMap, vUv + vec2(1.0 / 1024.0, 0.0)).r;
    float hy = texture2D(uTopoMap, vUv + vec2(0.0, 1.0 / 512.0)).r;
    vec3 T = normalize(cross(vec3(0.0, 1.0, 0.0), N) + vec3(0.00001, 0.0, 0.0));
    vec3 B = normalize(cross(N, T));
    vec3 Np = normalize(N + T * (hx - h0) * 4.2 + B * (h0 - hy) * 4.2);

    float sun = smoothstep(0.0, 0.88, max(dot(Np, L), 0.0));
    float terminator = smoothstep(-0.12, 0.24, ndl);
    vec3 litCol = dayCol * (0.22 + 0.99 * sun * terminator);

    // Thin, pale-blue limb haze on the lit side. No synthetic ocean spotlight.
    float fres = pow(1.0 - clamp(dot(N, V), 0.0, 1.0), 3.8);
    litCol += uAtmoColor * fres * (0.20 + 0.80 * dayMix) * 0.36;

    // Night side: deep blue oceans, warm city lights, faint earthshine.
    vec3 lights = texture2D(uNightMap, vUv).rgb;
    lights = pow(lights, vec3(1.06)) * vec3(1.16, 0.95, 0.70) * 2.10;
    vec3 nightCol = dayCol * vec3(0.020, 0.036, 0.060) + lights;
    nightCol += uRimColor * fres * 0.16;

    vec3 col = mix(nightCol, litCol, dayMix);
    gl_FragColor = vec4(col, 1.0);
  }
`;

const CLOUD_VERTEX = /* glsl */ `
  varying vec2 vUv;
  varying vec3 vNormalW;
  varying vec3 vPosW;
  void main() {
    vUv = uv;
    vNormalW = normalize(mat3(modelMatrix) * normal);
    vec4 world = modelMatrix * vec4(position, 1.0);
    vPosW = world.xyz;
    gl_Position = projectionMatrix * viewMatrix * world;
  }
`;

const CLOUD_FRAGMENT = /* glsl */ `
  uniform sampler2D uCloudsMap;
  uniform vec3 uSunDir;
  uniform vec3 uAtmoColor;
  uniform float uOpacity;

  varying vec2 vUv;
  varying vec3 vNormalW;
  varying vec3 vPosW;

  void main() {
    vec4 cloud = texture2D(uCloudsMap, vUv);
    float alpha = smoothstep(0.015, 0.62, cloud.a) * uOpacity;
    if (alpha < 0.004) discard;

    vec3 N = normalize(vNormalW);
    vec3 V = normalize(cameraPosition - vPosW);
    vec3 L = normalize(uSunDir);
    float ndl = dot(N, L);
    float day = smoothstep(-0.22, 0.30, ndl);
    float direct = smoothstep(-0.06, 0.62, ndl);

    vec3 col = mix(vec3(0.022, 0.045, 0.080), vec3(0.98, 0.995, 1.0), direct);
    col += uAtmoColor * pow(1.0 - clamp(dot(N, V), 0.0, 1.0), 3.0) * 0.16;
    gl_FragColor = vec4(col, alpha * mix(0.12, 1.0, day));
  }
`;

const ATMOSPHERE_VERTEX = /* glsl */ `
  varying vec3 vNormalW;
  varying vec3 vPosW;
  void main() {
    vNormalW = normalize(mat3(modelMatrix) * normal);
    vec4 world = modelMatrix * vec4(position, 1.0);
    vPosW = world.xyz;
    gl_Position = projectionMatrix * viewMatrix * world;
  }
`;

const ATMOSPHERE_FRAGMENT = /* glsl */ `
  uniform vec3 uColor;
  uniform vec3 uSunDir;
  uniform float uPower;
  uniform float uStrength;

  varying vec3 vNormalW;
  varying vec3 vPosW;

  void main() {
    vec3 N = normalize(vNormalW);
    vec3 V = normalize(cameraPosition - vPosW);
    float rim = pow(1.0 - clamp(dot(N, V), 0.0, 1.0), uPower);
    float sunSide = smoothstep(-0.55, 0.45, dot(N, normalize(uSunDir)));
    float intensity = rim * uStrength * mix(0.55, 1.0, sunSide);
    gl_FragColor = vec4(uColor * intensity, intensity);
  }
`;

const STAR_VERTEX = /* glsl */ `
  attribute float aSize;
  attribute float aPhase;
  attribute vec3 aColor;
  uniform float uPixelRatio;
  varying vec3 vColor;
  varying float vTwinkle;

  void main() {
    vec4 mv = modelViewMatrix * vec4(position, 1.0);
    gl_Position = projectionMatrix * mv;
    // Fixed brightness per star: the sky stays put while the viewer reads the map.
    float tw = 0.82 + 0.18 * sin(aPhase * 6.28318);
    vTwinkle = tw;
    vColor = aColor;
    gl_PointSize = aSize * uPixelRatio * tw;
  }
`;

const STAR_FRAGMENT = /* glsl */ `
  varying vec3 vColor;
  varying float vTwinkle;

  void main() {
    vec2 p = gl_PointCoord - 0.5;
    float d = length(p);
    float core = 1.0 - smoothstep(0.0, 0.5, d);
    float glow = exp(-d * d * 26.0) * 0.42;
    float a = (core + glow) * vTwinkle;
    if (a < 0.02) discard;
    gl_FragColor = vec4(vColor * (0.9 + core * 1.0), a);
  }
`;

const NODE_VERTEX = /* glsl */ `
  attribute float aCity;
  attribute float aPhase;
  attribute float aImportance;

  uniform float uScale;
  uniform float uCap;
  uniform float uPixelRatio;
  uniform float uHoverCity;
  uniform float uSelectedCity;

  varying float vSizePx;
  varying float vCorePx;
  varying float vEmphasis;
  varying float vPhase;

  void main() {
    vec4 mv = modelViewMatrix * vec4(position, 1.0);
    gl_Position = projectionMatrix * mv;

    // Perspective-scaled, but capped in CSS pixels so dense clusters do not
    // swell into a single white mass when the camera moves close.
    float cssPx = min(uScale / max(0.5, -mv.z), uCap);
    float px = min(cssPx * uPixelRatio, 250.0);
    gl_PointSize = px;

    float emphasis = 0.0;
    if (abs(aCity - uHoverCity) < 0.5) emphasis = max(emphasis, 0.6);
    if (abs(aCity - uSelectedCity) < 0.5) emphasis = max(emphasis, 1.0);

    vSizePx = px;
    vCorePx = px * (0.050 + 0.018 * aImportance + 0.023 * emphasis);
    vEmphasis = emphasis;
    vPhase = aPhase;
  }
`;

const NODE_FRAGMENT = /* glsl */ `
  uniform vec3 uColor;
  uniform vec3 uCoreColor;
  uniform vec3 uAccentColor;
  uniform float uPulseT;
  uniform float uPulseInterval;
  uniform float uPulseLife;
  uniform float uPulseOn;

  varying float vSizePx;
  varying float vCorePx;
  varying float vEmphasis;
  varying float vPhase;

  void main() {
    float d = length(gl_PointCoord - 0.5) * vSizePx;
    float cr = vCorePx;

    float core = 1.0 - smoothstep(cr * 0.15, cr * 1.36, d);
    float halo = exp(-(d * d) / (cr * cr * 6.5 + 0.0001)) * (0.15 + 0.11 * vEmphasis);

    float rings = 0.0;
    float flash = 0.0;
    if (uPulseOn > 0.5) {
      float interval = max(uPulseInterval, 0.03);
      float life = max(uPulseLife, 0.2);
      for (int k = 0; k < 4; k++) {
        float age = uPulseT + float(k) * interval;
        if (age >= 0.0 && age < life) {
          float t = age / life;
          float ease = 1.0 - pow(1.0 - t, 2.2);
          float radius = mix(cr * 1.9, vSizePx * 0.46, ease);
          float width = max(0.62, cr * mix(0.95, 0.34, t));
          float ring = 1.0 - smoothstep(0.0, width, abs(d - radius));
          float echo = 1.0 - smoothstep(0.0, width * 2.6, abs(d - radius + cr * 0.7));
          rings += (ring + echo * 0.22) * pow(1.0 - t, 1.65);
        }
      }
      flash = exp(-uPulseT * 5.4);
    }

    float alpha = core + halo * (0.42 + flash * 0.22) + rings * 0.25;
    alpha = clamp(alpha, 0.0, 1.0);
    if (alpha < 0.012) discard;

    float hot = clamp(core + flash * 0.38 * core, 0.0, 1.0);
    vec3 col = mix(uColor, uCoreColor, hot);
    col = mix(col, uAccentColor, vEmphasis * 0.28);
    col *= 1.0 + core * 0.98 + flash * 0.60 + rings * 0.16 + vEmphasis * 0.42;
    col *= 0.90 + 0.10 * sin(vPhase * 6.28318);

    gl_FragColor = vec4(col, alpha);
  }
`;

const GLOW_VERTEX = /* glsl */ `
  attribute float aSpan;
  attribute float aIndex;

  uniform float uGlowScale;
  uniform float uPixelRatio;
  uniform float uHoverCity;
  uniform float uSelectedCity;

  varying float vSpan;
  varying float vEmphasis;
  varying float vFacing;

  void main() {
    vec4 world = modelMatrix * vec4(position, 1.0);
    vec4 mv = viewMatrix * world;
    gl_Position = projectionMatrix * mv;

    vec3 normal = normalize(mat3(modelMatrix) * normal);
    vec3 toCam = normalize(cameraPosition - world.xyz);
    vFacing = clamp(dot(normal, toCam), 0.0, 1.0);

    float emphasis = 0.0;
    if (abs(aIndex - uHoverCity) < 0.5) emphasis = max(emphasis, 0.65);
    if (abs(aIndex - uSelectedCity) < 0.5) emphasis = max(emphasis, 1.0);
    vEmphasis = emphasis;
    vSpan = aSpan;

    float cssPx = min(uGlowScale * aSpan / max(0.5, -mv.z), 32.0 + emphasis * 7.0);
    gl_PointSize = cssPx * uPixelRatio * (1.0 + emphasis * 0.18);
  }
`;

const GLOW_FRAGMENT = /* glsl */ `
  uniform vec3 uColor;
  varying float vSpan;
  varying float vEmphasis;
  varying float vFacing;

  void main() {
    float d = length(gl_PointCoord - 0.5) * 2.0;
    if (d > 1.0) discard;

    float glow = exp(-d * d * 6.0) * 0.088;
    float ring = (1.0 - smoothstep(0.0, 0.08, abs(d - 0.72))) * 0.018;
    float a = (glow + ring + vEmphasis * glow * 0.55) * smoothstep(0.02, 0.28, vFacing + 0.08);
    if (a < 0.008) discard;

    gl_FragColor = vec4(uColor * (0.82 + vEmphasis * 0.9), a);
  }
`;

// ───────────────────────────── Scene ─────────────────────────────

function createStarfield() {
  const rand = mulberry32(0x5a17c0de);
  const count = 5200;
  const positions = new Float32Array(count * 3);
  const colors = new Float32Array(count * 3);
  const sizes = new Float32Array(count);
  const phases = new Float32Array(count);

  const bandNormal = new THREE.Vector3(0.35, 0.82, 0.45).normalize();
  const tmp = new THREE.Vector3();

  for (let i = 0; i < count; i++) {
    const inBand = rand() < 0.34;
    if (inBand) {
      // A loose galactic band: mostly uniform along the band, gaussian-ish across it.
      const u = rand() * TAU;
      const g = (rand() + rand() + rand() + rand() - 2) * 0.20;
      const t1 = new THREE.Vector3(1, 0, 0).cross(bandNormal).normalize();
      const t2 = new THREE.Vector3().crossVectors(bandNormal, t1).normalize();
      tmp.copy(t1).multiplyScalar(Math.cos(u)).addScaledVector(t2, Math.sin(u)).addScaledVector(bandNormal, g);
      tmp.normalize();
    } else {
      const z = rand() * 2 - 1;
      const a = rand() * TAU;
      const r = Math.sqrt(Math.max(0, 1 - z * z));
      tmp.set(r * Math.cos(a), z, r * Math.sin(a));
    }

    const radius = 72 + rand() * 42;
    positions[i * 3] = tmp.x * radius;
    positions[i * 3 + 1] = tmp.y * radius;
    positions[i * 3 + 2] = tmp.z * radius;

    const tint = rand();
    let r;
    let g;
    let b;
    if (tint < 0.62) {
      r = 0.82 + rand() * 0.16;
      g = 0.88 + rand() * 0.12;
      b = 1.0;
    } else if (tint < 0.86) {
      r = 1.0;
      g = 0.9 + rand() * 0.08;
      b = 0.78 + rand() * 0.14;
    } else {
      r = 0.68 + rand() * 0.16;
      g = 0.9 + rand() * 0.1;
      b = 1.0;
    }
    const dim = 0.45 + Math.pow(rand(), 2.2) * 0.85;
    colors[i * 3] = r * dim;
    colors[i * 3 + 1] = g * dim;
    colors[i * 3 + 2] = b * dim;
    sizes[i] = 0.85 + Math.pow(rand(), 3.4) * 2.9;
    phases[i] = rand();
  }

  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.BufferAttribute(positions, 3));
  geometry.setAttribute('aColor', new THREE.BufferAttribute(colors, 3));
  geometry.setAttribute('aSize', new THREE.BufferAttribute(sizes, 1));
  geometry.setAttribute('aPhase', new THREE.BufferAttribute(phases, 1));
  geometry.boundingSphere = new THREE.Sphere(new THREE.Vector3(), 130);

  const material = new THREE.ShaderMaterial({
    uniforms: {
      uPixelRatio: { value: 1 },
    },
    vertexShader: STAR_VERTEX,
    fragmentShader: STAR_FRAGMENT,
    transparent: true,
    depthWrite: false,
    depthTest: true,
    blending: THREE.AdditiveBlending,
  });

  const points = new THREE.Points(geometry, material);
  points.frustumCulled = false;
  points.renderOrder = 1;
  return points;
}

// ───────────────────────────── Globe ─────────────────────────────

function makeAtmosphere(radius, power, strength, sunDirection, atmoColor) {
  const mesh = new THREE.Mesh(
    new THREE.SphereGeometry(radius, 72, 48),
    new THREE.ShaderMaterial({
      uniforms: {
        uColor: { value: atmoColor },
        uSunDir: sunDirection,
        uPower: { value: power },
        uStrength: { value: strength },
      },
      vertexShader: ATMOSPHERE_VERTEX,
      fragmentShader: ATMOSPHERE_FRAGMENT,
      transparent: true,
      blending: THREE.AdditiveBlending,
      side: THREE.FrontSide,
      depthWrite: false,
      depthTest: true,
    }),
  );
  mesh.renderOrder = 9;
  return mesh;
}

function createLabelPool(labelsEl) {
  const pool = [];
  if (!labelsEl) return pool;
  for (let i = 0; i < 10; i++) {
    const el = document.createElement('div');
    el.className = 'city-label';
    el.setAttribute('aria-hidden', 'true');
    el.innerHTML =
      '<span class="city-label-tick"></span><span class="city-label-name"></span><span class="city-label-count"></span>';
    labelsEl.appendChild(el);
    pool.push({ el, name: el.querySelector('.city-label-name'), count: el.querySelector('.city-label-count') });
  }
  return pool;
}

function maxLabelCount(width) {
  return width < 760 ? 6 : 9;
}

function screenPixelRatio() {
  return Math.min(window.devicePixelRatio || 1, 2);
}

export async function createGlobe({
  container,
  catalog,
  labelsEl,
  targetEl,
  relayMarkerEl,
  getSafeArea,
  onHover,
  onSelect,
  onCamera,
  initialOrbit = false,
}) {
  const cities = buildCities(catalog.nodes);
  const cityByKey = new Map(cities.map((city) => [city.key, city]));
  const maxCount = cities[0].count;

  const startSun = subsolarPoint(new Date());
  const startSunVec = latLngToVector3(startSun.lat, startSun.lng, 1);
  const initialView = chooseInitialView(cities, startSunVec);
  const initialVec = latLngToVector3(initialView.lat, initialView.lng, 1);

  let width = container.clientWidth;
  let height = container.clientHeight;
  const initialDistance = fitDistance(BASE_INITIAL_DISTANCE, width / height);
  const focusDistance = fitDistance(BASE_FOCUS_DISTANCE, width / height);

  const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: false, powerPreference: 'high-performance' });
  renderer.setPixelRatio(screenPixelRatio());
  renderer.setSize(width, height, false);
  renderer.outputColorSpace = THREE.SRGBColorSpace;
  renderer.toneMapping = THREE.NeutralToneMapping;
  renderer.toneMappingExposure = 1.05;
  renderer.setClearColor(0x010308, 1);
  renderer.domElement.classList.add('globe-canvas');
  renderer.domElement.setAttribute('aria-label', '3D globe of public Kaspa nodes');
  renderer.domElement.setAttribute('role', 'img');
  container.appendChild(renderer.domElement);

  const scene = new THREE.Scene();
  scene.background = new THREE.Color(0x010308);

  const camera = new THREE.PerspectiveCamera(FOV, width / height, 0.05, 320);
  camera.position.copy(initialVec).multiplyScalar(initialDistance);

  const controls = new OrbitControls(camera, renderer.domElement);
  controls.target.set(0, 0, 0);
  controls.enableDamping = true;
  controls.dampingFactor = 0.06;
  controls.enablePan = false;
  controls.rotateSpeed = 0.52;
  controls.zoomSpeed = 0.72;
  controls.minDistance = 1.72;
  controls.maxDistance = Math.max(6.8, initialDistance * 1.3);
  controls.autoRotate = initialOrbit;
  controls.autoRotateSpeed = 0.42;
  controls.update();

  // Textures
  const loader = new THREE.TextureLoader();
  const anisotropy = Math.min(8, renderer.capabilities.getMaxAnisotropy());
  const [dayMap, bathyMap, nightMap, topoMap, waterMap, cloudsMap] = await Promise.all([
    loadTexture(loader, '/earth-day.webp', { srgb: true, anisotropy }),
    loadTexture(loader, '/earth-bathy.webp', { srgb: true, anisotropy }),
    loadTexture(loader, '/earth-night.jpg', { srgb: true, anisotropy }),
    loadTexture(loader, '/earth-topology.webp', { anisotropy }),
    loadTexture(loader, '/earth-water.webp', { anisotropy }),
    loadTexture(loader, '/earth-clouds.webp', { repeatS: true, anisotropy }),
  ]);

  const sunDirection = { value: startSunVec.clone() };
  const atmoColor = new THREE.Color('#5c93df');
  const rimColor = new THREE.Color('#7fc4f0');
  const tealColor = new THREE.Color('#5ff0dd');
  const coreColor = new THREE.Color('#e9fffb');
  const accentColor = new THREE.Color('#ffbf66');

  // Deep-space backdrop
  const backdrop = new THREE.Mesh(
    new THREE.SphereGeometry(150, 32, 24),
    new THREE.ShaderMaterial({
      vertexShader: BACKDROP_VERTEX,
      fragmentShader: BACKDROP_FRAGMENT,
      side: THREE.BackSide,
      depthWrite: false,
      depthTest: false,
    }),
  );
  backdrop.renderOrder = -10;
  backdrop.frustumCulled = false;
  scene.add(backdrop);

  // Stars
  const stars = createStarfield();
  scene.add(stars);

  // Earth
  const earth = new THREE.Mesh(
    new THREE.SphereGeometry(GLOBE_RADIUS, 128, 96),
    new THREE.ShaderMaterial({
      uniforms: {
        uDayMap: { value: dayMap },
        uBathyMap: { value: bathyMap },
        uNightMap: { value: nightMap },
        uTopoMap: { value: topoMap },
        uWaterMap: { value: waterMap },
        uSunDir: sunDirection,
        uAtmoColor: { value: atmoColor },
        uRimColor: { value: rimColor },
      },
      vertexShader: EARTH_VERTEX,
      fragmentShader: EARTH_FRAGMENT,
    }),
  );
  earth.renderOrder = 0;
  scene.add(earth);

  // Clouds
  const cloudUniforms = {
    uCloudsMap: { value: cloudsMap },
    uSunDir: sunDirection,
    uAtmoColor: { value: atmoColor },
    uOpacity: { value: 0.50 },
  };
  const clouds = new THREE.Mesh(
    new THREE.SphereGeometry(GLOBE_RADIUS * 1.0055, 96, 64),
    new THREE.ShaderMaterial({
      uniforms: cloudUniforms,
      vertexShader: CLOUD_VERTEX,
      fragmentShader: CLOUD_FRAGMENT,
      transparent: true,
      depthWrite: false,
      depthTest: true,
    }),
  );
  clouds.renderOrder = 3;
  scene.add(clouds);

  // A thin, pale atmospheric limb: enough to seat the planet in space,
  // nowhere near the thick neon halo of a stylised model globe.
  scene.add(makeAtmosphere(1.038, 4.5, 0.86, sunDirection, atmoColor));
  scene.add(makeAtmosphere(1.105, 2.9, 0.2, sunDirection, atmoColor));

  // Shared uniforms
  const pulseUniforms = {
    uPulseT: { value: 10 },
    uPulseInterval: { value: 0.1 },
    uPulseLife: { value: 0.36 },
    uPulseOn: { value: 1 },
  };
  const hoverCityUniform = { value: -1 };
  const selectedCityUniform = { value: -1 };
  const pixelRatioUniform = { value: screenPixelRatio() };

  // ── Node layer ────────────────────────────────────────────────
  const nodeCount = catalog.nodes.length;
  const nodePositions = new Float32Array(nodeCount * 3);
  const nodeCityAttr = new Float32Array(nodeCount);
  const nodeImportance = new Float32Array(nodeCount);
  const nodePhase = new Float32Array(nodeCount);
  const nodeRand = mulberry32(0x0cadda1a);
  // Screen-picking records: every public node keeps its identity so hover/click
  // can pin the exact node, not just its city cluster.
  const nodeEntries = [];

  catalog.nodes.forEach((node, i) => {
    const city = cityByKey.get(`${node.cc}|${node.city}`);
    const p = latLngToVector3(node.lat, node.lng, GLOBE_RADIUS * 1.0078);
    nodePositions[i * 3] = p.x;
    nodePositions[i * 3 + 1] = p.y;
    nodePositions[i * 3 + 2] = p.z;
    nodeCityAttr[i] = city ? city.index : -1;
    nodeImportance[i] = city ? Math.sqrt(city.count / maxCount) : 0.3;
    nodePhase[i] = nodeRand();
    nodeEntries.push({ node, city, vector: latLngToVector3(node.lat, node.lng, GLOBE_RADIUS) });
  });

  const nodeGeometry = new THREE.BufferGeometry();
  nodeGeometry.setAttribute('position', new THREE.BufferAttribute(nodePositions, 3));
  nodeGeometry.setAttribute('aCity', new THREE.BufferAttribute(nodeCityAttr, 1));
  nodeGeometry.setAttribute('aImportance', new THREE.BufferAttribute(nodeImportance, 1));
  nodeGeometry.setAttribute('aPhase', new THREE.BufferAttribute(nodePhase, 1));
  nodeGeometry.boundingSphere = new THREE.Sphere(new THREE.Vector3(), 1.2);

  const nodeMaterial = new THREE.ShaderMaterial({
    uniforms: {
      ...pulseUniforms,
      uColor: { value: tealColor },
      uCoreColor: { value: coreColor },
      uAccentColor: { value: accentColor },
      uHoverCity: hoverCityUniform,
      uSelectedCity: selectedCityUniform,
      uPixelRatio: pixelRatioUniform,
      uScale: { value: 84 },
      uCap: { value: 23 },
    },
    vertexShader: NODE_VERTEX,
    fragmentShader: NODE_FRAGMENT,
    transparent: true,
    depthWrite: false,
    depthTest: true,
    blending: THREE.AdditiveBlending,
  });

  const nodePoints = new THREE.Points(nodeGeometry, nodeMaterial);
  nodePoints.frustumCulled = false;
  nodePoints.renderOrder = 7;
  scene.add(nodePoints);

  // ── City glow layer ───────────────────────────────────────────
  const glowPositions = new Float32Array(cities.length * 3);
  const glowNormals = new Float32Array(cities.length * 3);
  const glowSpans = new Float32Array(cities.length);
  const glowIndices = new Float32Array(cities.length);

  cities.forEach((city, i) => {
    const p = latLngToVector3(city.lat, city.lng, GLOBE_RADIUS * 1.0035);
    const n = latLngToVector3(city.lat, city.lng, 1);
    glowPositions.set([p.x, p.y, p.z], i * 3);
    glowNormals.set([n.x, n.y, n.z], i * 3);
    glowSpans[i] = 1.25 + 1.35 * Math.sqrt(city.count / maxCount);
    glowIndices[i] = city.index;
  });

  const glowGeometry = new THREE.BufferGeometry();
  glowGeometry.setAttribute('position', new THREE.BufferAttribute(glowPositions, 3));
  glowGeometry.setAttribute('normal', new THREE.BufferAttribute(glowNormals, 3));
  glowGeometry.setAttribute('aSpan', new THREE.BufferAttribute(glowSpans, 1));
  glowGeometry.setAttribute('aIndex', new THREE.BufferAttribute(glowIndices, 1));
  glowGeometry.boundingSphere = new THREE.Sphere(new THREE.Vector3(), 1.2);

  const glowMaterial = new THREE.ShaderMaterial({
    uniforms: {
      uColor: { value: tealColor },
      uHoverCity: hoverCityUniform,
      uSelectedCity: selectedCityUniform,
      uPixelRatio: pixelRatioUniform,
      uGlowScale: { value: 31 },
    },
    vertexShader: GLOW_VERTEX,
    fragmentShader: GLOW_FRAGMENT,
    transparent: true,
    depthWrite: false,
    depthTest: true,
    blending: THREE.AdditiveBlending,
  });

  const cityGlow = new THREE.Points(glowGeometry, glowMaterial);
  cityGlow.frustumCulled = false;
  cityGlow.renderOrder = 5;
  scene.add(cityGlow);

  // ── City light pillars ────────────────────────────────────────
  const pillarPositions = [];
  const pillarColors = [];
  const baseColor = new THREE.Color('#4ee6d3');
  const hotColor = new THREE.Color('#c9fff8');
  cities.forEach((city) => {
    const weight = Math.pow(city.count / maxCount, 0.58);
    const height = 0.025 + 0.175 * weight;
    const base = latLngToVector3(city.lat, city.lng, GLOBE_RADIUS * 1.007);
    const a = base.clone();
    const b = latLngToVector3(city.lat, city.lng, GLOBE_RADIUS + height);
    pillarPositions.push(a.x, a.y, a.z, b.x, b.y, b.z);
    const bright = 0.45 + 0.55 * weight;
    pillarColors.push(
      baseColor.r * bright * 0.85,
      baseColor.g * bright * 0.85,
      baseColor.b * bright * 0.85,
      0,
      0,
      0,
    );
  });
  // Highlight the tips of the largest clusters with a faint top glow point.
  const pillarGeometry = new THREE.BufferGeometry();
  pillarGeometry.setAttribute('position', new THREE.Float32BufferAttribute(pillarPositions, 3));
  pillarGeometry.setAttribute('color', new THREE.Float32BufferAttribute(pillarColors, 3));
  const pillars = new THREE.LineSegments(
    pillarGeometry,
    new THREE.LineBasicMaterial({
      vertexColors: true,
      transparent: true,
      opacity: 0.66,
      blending: THREE.AdditiveBlending,
      depthWrite: false,
    }),
  );
  pillars.renderOrder = 6;
  scene.add(pillars);

  // Tiny beacon points at the top of major pillars: reads as a skyline at distance.
  const tipPositions = [];
  const tipSizes = [];
  cities
    .filter((city) => city.count / maxCount > 0.28)
    .forEach((city) => {
      const weight = Math.pow(city.count / maxCount, 0.58);
      const height = 0.025 + 0.175 * weight;
      const tip = latLngToVector3(city.lat, city.lng, GLOBE_RADIUS + height + 0.002);
      tipPositions.push(tip.x, tip.y, tip.z, tip.x, tip.y, tip.z);
      tipSizes.push(hotColor.r, hotColor.g, hotColor.b, 0, 0, 0);
    });
  if (tipPositions.length) {
    const tipGeometry = new THREE.BufferGeometry();
    tipGeometry.setAttribute('position', new THREE.Float32BufferAttribute(tipPositions, 3));
    tipGeometry.setAttribute('color', new THREE.Float32BufferAttribute(tipSizes, 3));
    const tips = new THREE.Points(
      tipGeometry,
      new THREE.PointsMaterial({
        size: 2.2,
        sizeAttenuation: false,
        vertexColors: true,
        transparent: true,
        opacity: 0.95,
        blending: THREE.AdditiveBlending,
        depthWrite: false,
      }),
    );
    tips.renderOrder = 7;
    scene.add(tips);
  }

  // ── Post-processing ───────────────────────────────────────────
  const composer = new EffectComposer(renderer);
  composer.addPass(new RenderPass(scene, camera));
  const bloom = new UnrealBloomPass(new THREE.Vector2(width, height), 0.18, 0.45, 0.96);
  composer.addPass(bloom);
  composer.addPass(new OutputPass());

  // ── State ─────────────────────────────────────────────────────
  let selectedCity = null;
  let selectedNode = null;
  let hoveredCity = null;
  let hoveredNode = null;
  let rowHoverCity = null;
  let relayOriginVector = null;
  let autoRotate = Boolean(initialOrbit);
  let flight = null;
  let lastPulseAtSec = -100;
  let pulsesEnabled = true;
  let pulseInterval = 0.1;
  let lastFrame = performance.now();
  let frameCount = 0;
  const pointer = { x: 0, y: 0, active: false, type: 'mouse', down: false };
  let pointerDown = null;
  let disposed = false;

  const tmpProject = new THREE.Vector3();
  const tmpNormal = new THREE.Vector3();
  const tmpToCam = new THREE.Vector3();
  const tmpCameraDir = new THREE.Vector3();
  const tmpSpherical = new THREE.Spherical();

  class Runtime {
    applySize() {
      width = container.clientWidth;
      height = container.clientHeight;
      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      camera.aspect = width / height;
      camera.updateProjectionMatrix();
      renderer.setPixelRatio(dpr);
      renderer.setSize(width, height, false);
      composer.setPixelRatio(dpr);
      composer.setSize(width, height);
      pixelRatioUniform.value = dpr;
      stars.material.uniforms.uPixelRatio.value = dpr;
    }

    isFrontFacingVector(vector) {
    tmpNormal.copy(vector).normalize();
    tmpToCam.copy(camera.position).sub(vector).normalize();
    return tmpNormal.dot(tmpToCam) > 0.015;
    }

    isFrontFacing(city) {
    return isFrontFacingVector(city.vector);
    }

    projectVector(vector) {
    tmpProject.copy(vector).project(camera);
    return {
      x: (tmpProject.x * 0.5 + 0.5) * width,
      y: (-tmpProject.y * 0.5 + 0.5) * height,
    };
    }

    projectCity(city) {
    return projectVector(city.vector);
    }

    setRelayOrigin(origin) {
      if (!origin) {
        relayOriginVector = null;
        relayMarkerEl.hidden = true;
        return;
      }
      relayOriginVector = latLngToVector3(Number(origin.lat), Number(origin.lng), GLOBE_RADIUS);
      const label = relayMarkerEl.querySelector('[data-relay-city]');
      label.textContent = String(origin.label || '—').toUpperCase();
    }

    setTargetContent(city) {
      if (!city) {
        targetEl.hidden = true;
        targetEl.classList.remove('is-tracking');
        return;
      }
      targetEl.querySelector('[data-target-name]').textContent = city.city.toUpperCase();
      targetEl.querySelector('[data-target-meta]').textContent = `${city.country.toUpperCase()} · ${nodeCountLabel(city.count)}`;
    }

    flyToPosition(target, distance, duration = 1350) {
    const from = new THREE.Spherical().setFromVector3(camera.position);
    const to = new THREE.Spherical().setFromVector3(target.clone().normalize().multiplyScalar(distance));
    let dTheta = to.theta - from.theta;
    dTheta = Math.atan2(Math.sin(dTheta), Math.cos(dTheta));
    flight = {
      start: performance.now(),
      duration,
      from: { radius: from.radius, phi: from.phi, theta: from.theta },
      to: { radius: to.radius, phi: to.phi, theta: from.theta + dTheta },
    };
    controls.enabled = false;
    controls.autoRotate = false;
    }

    flyToCity(city, duration = 1350) {
    flyToPosition(city.vector, focusDistance, duration);
    }

    finishFlight() {
    flight = null;
    controls.enabled = true;
    controls.autoRotate = autoRotate && !selectedCity;
    controls.update(0);
    }

    selectCity(city, { fly = true, notify = true, node = null } = {}) {
      const previous = selectedCity;
      selectedCity = city || null;
      selectedNode = selectNodeFor(selectedCity, node);
      selectedCityUniform.value = selectedCity ? selectedCity.index : -1;
      setTargetContent(selectedCity);
      targetEl.classList.remove('is-tracking');

      if (selectedCity) {
        if (fly) flyToCity(selectedCity);
      } else {
        restoreControlsAfterRelease(previous);
      }
      if (notify) notifySelection(selectedCity, selectedNode);
    }

    restoreControlsAfterRelease(previous) {
      if (previous) {
        flight = null;
        controls.enabled = true;
        controls.autoRotate = autoRotate;
        controls.update(0);
      } else if (!flight) {
        controls.autoRotate = autoRotate;
      }
    }

    notifySelection(city, node) {
      onSelect(city, node);
    }

    setHoveredCity(city, node = null) {
    hoveredCity = city || null;
    hoveredNode = hoveredCity ? node || null : null;
    const active = rowHoverCity || hoveredCity;
    hoverCityUniform.value = active ? active.index : -1;
    }

    pickAt(px, py) {
      const pickRadius = clamp(Math.min(width, height) * 0.03, 20, 34);
      const bestNode = nearestNodeAt(px, py, pickRadius * pickRadius * 0.65);
      if (bestNode) return { city: bestNode.city, node: bestNode.node };
      const bestCity = nearestCityAt(px, py, pickRadius * pickRadius);
      return bestCity ? { city: bestCity, node: null } : null;
    }

    nearestNodeAt(px, py, limit) {
      let bestNode = null;
      let bestDist = limit;
      for (const entry of nodeEntries) {
        if (!entry.city || !isFrontFacingVector(entry.vector)) continue;
        const p = projectVector(entry.vector);
        const dx = p.x - px;
        const dy = p.y - py;
        const d2 = dx * dx + dy * dy;
        if (d2 < bestDist) {
          bestDist = d2;
          bestNode = entry;
        }
      }
      return bestNode;
    }

    nearestCityAt(px, py, limit) {
      let bestCity = null;
      let bestDist = limit;
      for (const city of cities) {
        if (!isFrontFacing(city)) continue;
        const p = projectCity(city);
        const dx = p.x - px;
        const dy = p.y - py;
        const d2 = dx * dx + dy * dy;
        if (d2 < bestDist) {
          bestDist = d2;
          bestCity = city;
        }
      }
      return bestCity;
    }

    hoverTargetAt(clientX, clientY) {
      const rect = renderer.domElement.getBoundingClientRect();
      return pickAt(clientX - rect.left, clientY - rect.top) || { city: null, node: null };
    }

    updateHoverCursor(city) {
      renderer.domElement.style.cursor = pointer.down ? 'grabbing' : city ? 'pointer' : 'grab';
    }

    updateHoverAt(clientX, clientY, pointerType = 'mouse') {
      if (disposed) return;
      const target = hoverTargetAt(clientX, clientY);
      const best = target.city;
      const node = target.node;
      const changed = best !== hoveredCity || node !== hoveredNode;
      if (changed) setHoveredCity(best, node);
      updateHoverCursor(best);

      if (pointerType === 'touch') {
        if (changed) onHover(best, node, clientX, clientY, 'touch');
        return;
      }
      if (best) onHover(best, node, clientX, clientY, 'mouse');
      else if (changed) onHover(null, null, 0, 0, 'mouse');
    }

    onPointerEnter(e) {
    pointer.active = true;
    pointer.type = e.pointerType || 'mouse';
    pointer.x = e.clientX;
    pointer.y = e.clientY;
    }

    onPointerMove(e) {
    pointer.active = true;
    pointer.type = e.pointerType || 'mouse';
    pointer.x = e.clientX;
    pointer.y = e.clientY;
    if (e.pointerType === 'touch' || e.buttons !== 0) return;
    updateHoverAt(e.clientX, e.clientY, 'mouse');
    }

    onPointerLeave() {
      pointer.active = false;
      pointer.down = false;
      if (hoveredCity && !rowHoverCity) {
        setHoveredCity(null);
        onHover(null, null, 0, 0, 'mouse');
      } else if (!hoveredCity) {
        hoverCityUniform.value = rowHoverCity ? rowHoverCity.index : -1;
      }
      canvas.style.cursor = 'grab';
    }

    onPointerDown(e) {
    pointer.down = true;
    pointerDown = { x: e.clientX, y: e.clientY, t: performance.now(), type: e.pointerType || 'mouse' };
    canvas.style.cursor = 'grabbing';
    if (flight) {
      flight = null;
      controls.enabled = true;
      controls.update(0);
    }
    }

    onPointerUp(event) {
      pointer.down = false;
      if (!pointerDown) return;
      const down = pointerDown;
      pointerDown = null;
      const dx = event.clientX - down.x;
      const dy = event.clientY - down.y;
      // A tap that barely moved is a click, even if a slow frame stretched the press.
      if (dx * dx + dy * dy > 36) return;
      canvas.style.cursor = hoveredCity ? 'pointer' : 'grab';
      finishClick(event);
    }

    finishClick(event) {
      updateHoverAt(event.clientX, event.clientY, 'mouse');
      if (hoveredCity) {
        selectCity(hoveredCity, { fly: true, notify: true, node: hoveredNode });
        onHover(null, null, 0, 0, 'mouse');
      } else if (selectedCity) {
        selectCity(null, { fly: false, notify: true });
      }
    }

    labelInsideX(p, safe) {
      return p.x >= safe.left && p.x <= width - safe.right;
    }

    labelInsideY(p, safe) {
      return p.y >= safe.top && p.y <= height - safe.bottom;
    }

    labelExcluded(city) {
      return city === selectedCity || city === hoveredCity || city === rowHoverCity;
    }

    labelFits(p, tagWidth, safe) {
      return labelInsideX(p, safe) && labelInsideY(p, safe) && p.x + tagWidth <= width - safe.right;
    }

    relayLabelOverlap(p, relayPoint) {
      return Boolean(relayPoint) && Math.abs(relayPoint.x - p.x) < 96 && Math.abs(relayPoint.y - p.y) < 30;
    }

    labelOverlaps(p) {
      for (const other of shownLabels) {
        if (Math.abs(other.x - p.x) < 92 && Math.abs(other.y - p.y) < 26) return true;
      }
      return false;
    }

    labelCandidate(city, safe, relayPoint) {
      if (labelExcluded(city)) return null;
      if (!isFrontFacing(city)) return null;
      const p = projectCity(city);
      const tagWidth = city.city.length * 6.4 + 48;
      if (!labelFits(p, tagWidth, safe)) return null;
      if (relayLabelOverlap(p, relayPoint)) return null;
      return labelOverlaps(p) ? null : { city, x: p.x, y: p.y };
    }

    updateLabelSlot(slot, item) {
      if (slot.city !== item.city) {
        slot.city = item.city;
        slot.name.textContent = item.city.city;
        slot.count.textContent = String(item.city.count);
      }
      slot.el.style.transform = `translate3d(${item.x.toFixed(1)}px, ${item.y.toFixed(1)}px, 0)`;
      slot.el.classList.add('is-visible');
    }

    renderLabelSlots() {
      for (let i = 0; i < labelPool.length; i++) {
        const slot = labelPool[i];
        const item = shownLabels[i];
        if (!item) {
          slot.el.classList.remove('is-visible');
          continue;
        }
        updateLabelSlot(slot, item);
      }
    }

    updateLabels() {
      shownLabels.length = 0;
      const safe = { ...SAFE_DEFAULT, ...getSafeArea() };
      const limit = maxLabelCount(width);
      const relayPoint = relayMarkerPoint();
      if (labelsEl.dataset.hidden !== 'true') {
        for (const city of cities) {
          if (shownLabels.length >= limit) break;
          const item = labelCandidate(city, safe, relayPoint);
          if (item) shownLabels.push(item);
        }
      }
      renderLabelSlots();
    }

    updateTarget() {
      if (!selectedCity) {
        targetEl.hidden = true;
        return;
      }
      if (!isFrontFacing(selectedCity)) {
        targetEl.hidden = true;
        return;
      }
      const p = projectCity(selectedCity);
      targetEl.hidden = false;
      targetEl.style.transform = `translate3d(${p.x.toFixed(1)}px, ${p.y.toFixed(1)}px, 0)`;
      targetEl.classList.toggle('is-tracking', Boolean(flight));
      targetEl.classList.toggle('is-flipped', p.x > width - 260);
    }

    relayMarkerPoint() {
      if (!relayOriginVector) return null;
      if (!isFrontFacingVector(relayOriginVector)) return null;
      return projectVector(relayOriginVector);
    }

    markerInsideHorizontally(p, safe) {
      return p.x >= safe.left && p.x <= width - safe.right;
    }

    updateRelayMarker() {
      const p = relayMarkerPoint();
      const safe = getSafeArea();
      if (!p || !markerInsideHorizontally(p, safe)) {
        relayMarkerEl.hidden = true;
        return;
      }
      relayMarkerEl.hidden = false;
      relayMarkerEl.style.transform = `translate3d(${p.x.toFixed(1)}px, ${p.y.toFixed(1)}px, 0)`;
      relayMarkerEl.classList.toggle('is-flipped', p.x > width - safe.right - 170);
    }

    computeCameraInfo() {
    const radius = camera.position.length();
    const { lat, lng } = vector3ToLatLng(camera.position);
    camera.updateMatrixWorld();
    const e = camera.matrixWorld.elements;
    tmpUp.copy(camera.position).normalize();
    tmpNorth.set(0, 1, 0).addScaledVector(tmpUp, -tmpUp.y);
    let bearing = 0;
    if (tmpNorth.lengthSq() > 1e-5) {
      tmpNorth.normalize();
      tmpEast.crossVectors(tmpUp, tmpNorth).normalize();
      tmpScreenUp.set(e[4], e[5], e[6]);
      bearing = (Math.atan2(tmpScreenUp.dot(tmpEast), tmpScreenUp.dot(tmpNorth)) / DEG + 360) % 360;
    }
    return {
      lat,
      lng,
      altitude: radius - 1,
      distance: radius,
      bearing,
      tracking: Boolean(selectedCity),
    };
    }

    setAutoRotate(enabled) {
    autoRotate = Boolean(enabled);
    controls.autoRotate = autoRotate && !flight && !selectedCity;
    }

    resetView() {
    if (selectedCity) selectCity(null, { fly: false, notify: false });
    flyToPosition(initialVec, initialDistance, 1500);
    }

    setPulses(enabled) {
    pulsesEnabled = Boolean(enabled);
    pulseUniforms.uPulseOn.value = pulsesEnabled ? 1 : 0;
    if (!pulsesEnabled) pulseUniforms.uPulseT.value = 10;
    }

    setPulseInterval(seconds) {
    if (!Number.isFinite(seconds) || seconds <= 0) return;
    pulseInterval = clamp(seconds, 0.03, 2);
    pulseUniforms.uPulseInterval.value = pulseInterval;
    // Keep at most ~3 concurrent rings per node: enough to read as live, not a light show.
    pulseUniforms.uPulseLife.value = clamp(pulseInterval * 3.0, 0.36, 1.3);
    }

    pulse(nowMs = performance.now()) {
    lastPulseAtSec = nowMs / 1000;
    }

    updateSun(date = new Date()) {
    const point = subsolarPoint(date);
    sunDirection.value.copy(latLngToVector3(point.lat, point.lng, 1));
    }

    advanceCamera(now, dt) {
      if (!flight) {
        controls.update(dt);
        return;
      }
      const t = clamp((now - flight.start) / flight.duration, 0, 1);
      const e = t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
      tmpSpherical.set(
        lerp(flight.from.radius, flight.to.radius, e),
        lerp(flight.from.phi, flight.to.phi, e),
        lerp(flight.from.theta, flight.to.theta, e),
      );
      camera.position.setFromSpherical(tmpSpherical);
      camera.lookAt(controls.target);
      if (t >= 1) finishFlight();
    }

    updatePulseClock(time) {
      pulseUniforms.uPulseT.value = pulsesEnabled ? clamp(time - lastPulseAtSec, 0, 12) : 10;
    }

    refreshPointerHover() {
      if (pointer.active && pointer.type === 'mouse' && !pointer.down && !rowHoverCity) {
        updateHoverAt(pointer.x, pointer.y, 'mouse');
      }
    }

    reportCamera() {
      if (frameCount % 3 === 0 || flight) onCamera(computeCameraInfo());
    }

    frame() {
      if (disposed) return;
      const now = performance.now();
      const dt = Math.min(0.05, (now - lastFrame) / 1000);
      lastFrame = now;
      frameCount += 1;
      advanceCamera(now, dt);
      updatePulseClock(now / 1000);
      camera.updateMatrixWorld();
      refreshPointerHover();
      updateTarget();
      updateRelayMarker();
      updateLabels();
      reportCamera();
      composer.render();
    }

    onPointerCancel() {
      pointer.down = false;
      pointerDown = null;
    }

    onControlsStart() {
      if (flight) {
        flight = null;
        controls.enabled = true;
      }
    }

    setHoverCity(city) {
      rowHoverCity = city || null;
      hoverCityUniform.value = (rowHoverCity || hoveredCity)?.index ?? -1;
    }

    setLabelsVisible(visible) {
      labelsEl.dataset.hidden = visible ? 'false' : 'true';
    }

    dispose() {
      disposed = true;
      renderer.setAnimationLoop(null);
      window.removeEventListener('resize', applySize);
      renderer.dispose();
    }
  }

  const canvas = renderer.domElement;
  const labelPool = createLabelPool(labelsEl);
  const SAFE_DEFAULT = { left: 16, right: 16, top: 96, bottom: 108 };
  const shownLabels = [];
  const tmpUp = new THREE.Vector3();
  const tmpNorth = new THREE.Vector3();
  const tmpEast = new THREE.Vector3();
  const tmpScreenUp = new THREE.Vector3();

  const {
    applySize, isFrontFacingVector, isFrontFacing, projectVector, projectCity, setRelayOrigin, setTargetContent,
    flyToPosition, flyToCity, finishFlight, selectCity, restoreControlsAfterRelease, notifySelection, setHoveredCity,
    pickAt, nearestNodeAt, nearestCityAt, updateHoverAt, hoverTargetAt, updateHoverCursor, onPointerEnter, onPointerMove,
    onPointerLeave, onPointerDown, onPointerUp, finishClick, updateLabels, labelInsideX, labelInsideY, labelExcluded,
    labelFits, relayLabelOverlap, labelOverlaps, labelCandidate, updateLabelSlot, renderLabelSlots, updateTarget,
    updateRelayMarker, relayMarkerPoint, markerInsideHorizontally, computeCameraInfo, setAutoRotate, resetView,
    setPulses, setPulseInterval, pulse, updateSun, frame, advanceCamera, updatePulseClock, refreshPointerHover,
    reportCamera, onPointerCancel, onControlsStart, setHoverCity, setLabelsVisible, dispose,
  } = new Runtime();

  applySize();
  window.addEventListener('resize', applySize);

  canvas.addEventListener('pointerenter', onPointerEnter);
  canvas.addEventListener('pointermove', onPointerMove);
  canvas.addEventListener('pointerleave', onPointerLeave);
  canvas.addEventListener('pointerdown', onPointerDown);
  canvas.addEventListener('pointerup', onPointerUp);
  canvas.addEventListener('pointercancel', onPointerCancel);
  controls.addEventListener('start', onControlsStart);

  updateSun();
  renderer.setAnimationLoop(frame);

  return {
    cities,
    selectCity,
    setHoverCity,
    setRelayOrigin,
    setAutoRotate,
    resetView,
    setPulses,
    setPulseInterval,
    pulse,
    updateSun,
    getCameraInfo: computeCameraInfo,
    setLabelsVisible,
    dispose,
  };
}
