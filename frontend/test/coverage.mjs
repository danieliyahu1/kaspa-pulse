/**
 * Frontend coverage for the quality gate.
 *
 * Builds an unminified, source-mapped bundle of the real app, serves it with
 * the real index.html/style.css/textures and mock copies of the backend JSON
 * snapshots, drives it in headless Chrome, and converts V8's precise coverage
 * into target/coverage/frontend/lcov.info for crapper.
 */
import { createServer } from 'node:http';
import { existsSync, mkdirSync, readFileSync, statSync } from 'node:fs';
import { dirname, extname, join, relative, resolve, sep } from 'node:path';
import { fileURLToPath } from 'node:url';
import { build } from 'esbuild';
import puppeteer from 'puppeteer-core';
import v8ToIstanbul from 'v8-to-istanbul';
import coverageLib from 'istanbul-lib-coverage';
import libReport from 'istanbul-lib-report';
import reports from 'istanbul-reports';

const { createCoverageMap } = coverageLib;

const here = dirname(fileURLToPath(import.meta.url));
const frontendDir = resolve(here, '..');
const root = resolve(frontendDir, '..');
const staticDir = join(root, 'src', 'main', 'resources', 'static');
const outDir = join(root, 'target', 'coverage', 'frontend');
const bundlePath = join(outDir, 'coverage-app.bundle.js');

const sleep = (ms) => new Promise((done) => setTimeout(done, ms));

function findChrome() {
  const candidates = [
    process.env.CHROME_PATH,
    'C:/Program Files/Google/Chrome/Application/chrome.exe',
    'C:/Program Files (x86)/Google/Chrome/Application/chrome.exe',
    'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
    '/usr/bin/google-chrome',
    '/usr/bin/google-chrome-stable',
    '/usr/bin/chromium',
    '/usr/bin/chromium-browser',
    '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
  ].filter(Boolean);
  const found = candidates.find((candidate) => existsSync(candidate));
  if (!found) throw new Error('No Chrome/Chromium found. Set CHROME_PATH to run frontend coverage.');
  return found;
}

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.jpg': 'image/jpeg',
  '.webp': 'image/webp',
  '.png': 'image/png',
  '.svg': 'image/svg+xml',
};

async function buildCoverageBundle() {
  mkdirSync(outDir, { recursive: true });
  await build({
    absWorkingDir: frontendDir,
    entryPoints: [join(frontendDir, 'src', 'app.js')],
    bundle: true,
    format: 'esm',
    minify: false,
    sourcemap: 'inline',
    sourcesContent: true,
    outfile: bundlePath,
    logLevel: 'silent',
  });
  return readFileSync(bundlePath, 'utf8');
}

function startMockServer(bundleCode) {
  const nodes = readFileSync(join(root, 'src', 'main', 'resources', 'nodes-snapshot.json'), 'utf8');
  const relayData = JSON.parse(readFileSync(join(root, 'src', 'main', 'resources', 'relay-snapshot.json'), 'utf8'));
  // Extra edge-case waves exercise the relay fallbacks in the client without
  // changing the real snapshot the application ships with.
  relayData.waves.push(
    {
      originLat: 0,
      originLng: 0,
      originRegion: 'Test',
      sensorId: 'sensor-unknown',
      hops: [{ label: 'Fallback City, XX', deltaMs: 25 }],
    },
    { originLat: 0, originLng: 0, originRegion: 'Nowhere', sensorId: '', hops: null },
    { originLat: 0, originLng: 0, hops: [], p90Ms: 2000, sensorId: 'sensor-sin' },
  );
  const relay = JSON.stringify(relayData);
  const server = createServer((req, res) => {
    const pathname = decodeURIComponent(new URL(req.url, 'http://127.0.0.1').pathname);

    if (pathname === '/api/nodes') {
      res.writeHead(200, { 'content-type': MIME['.json'], 'cache-control': 'no-store' });
      return res.end(nodes);
    }
    if (pathname === '/api/relay') {
      res.writeHead(200, { 'content-type': MIME['.json'], 'cache-control': 'no-store' });
      return res.end(relay);
    }
    if (pathname === '/api/stats') {
      res.writeHead(200, { 'content-type': MIME['.json'], 'cache-control': 'no-store' });
      return res.end(JSON.stringify({ blocks: 0, txs: 0, blocksPerSecond: 0 }));
    }
    if (pathname === '/api/events') {
      res.writeHead(200, {
        'content-type': 'text/event-stream',
        'cache-control': 'no-cache',
        connection: 'keep-alive',
      });
      let blocks = 0;
      let txs = 0;
      res.write('event:status\ndata:{"state":"live"}\n\n');
      res.write(`event:stats\ndata:${JSON.stringify({ blocks, txs, blocksPerSecond: 9.8 })}\n\n`);
      const timer = setInterval(() => {
        blocks += 1;
        txs += 2;
        res.write(`event:block\ndata:${JSON.stringify({ hash: `test-${blocks}` })}\n\n`);
        res.write(`event:stats\ndata:${JSON.stringify({ blocks, txs, blocksPerSecond: 9.8 })}\n\n`);
      }, 90);
      req.on('close', () => clearInterval(timer));
      return undefined;
    }
    if (pathname === '/app.bundle.js') {
      res.writeHead(200, { 'content-type': MIME['.js'], 'cache-control': 'no-store' });
      return res.end(bundleCode);
    }

    const file = resolve(staticDir, `.${pathname === '/' ? '/index.html' : pathname}`);
    if (!file.startsWith(staticDir + sep) || !existsSync(file) || !statSync(file).isFile()) {
      res.writeHead(404, { 'content-type': 'text/plain' });
      return res.end('not found');
    }
    res.writeHead(200, {
      'content-type': MIME[extname(file)] || 'application/octet-stream',
      'cache-control': 'no-store',
    });
    return res.end(readFileSync(file));
  });

  return new Promise((resolveServer) => {
    server.listen(0, '127.0.0.1', () => {
      const { port } = server.address();
      resolveServer({ server, baseUrl: `http://127.0.0.1:${port}` });
    });
  });
}

function normalizeCoverage(data) {
  const out = {};
  for (const [file, entry] of Object.entries(data)) {
    const normalized = file.replace(/\\/g, '/');
    const match = normalized.match(/(?:^|\/)(frontend\/)?src\/(app|globe)\.js$/);
    if (!match) continue;
    out[`frontend/src/${match[2]}.js`] = entry;
  }
  return out;
}

async function withPageCoverage(browser, bundleCode, baseUrl, scenario) {
  const page = await browser.newPage();
  const client = await page.createCDPSession();
  await client.send('Profiler.enable');
  await client.send('Profiler.startPreciseCoverage', { callCount: true, detailed: true });
  try {
    await scenario(page);
  } finally {
    const { result } = await client.send('Profiler.takePreciseCoverage');
    await client.send('Profiler.stopPreciseCoverage').catch(() => {});
    await page.close();
    for (const script of result) {
      if (!script.url.endsWith('/app.bundle.js')) continue;
      const converter = v8ToIstanbul(bundlePath, 0, { source: bundleCode });
      await converter.load();
      converter.applyCoverage(script.functions);
      const data = normalizeCoverage(converter.toIstanbul());
      converter.destroy();
      return data;
    }
  }
  return {};
}

async function waitReady(page, baseUrl) {
  await page.goto(baseUrl, { waitUntil: 'domcontentloaded', timeout: 60000 });
  await page.waitForFunction(() => document.getElementById('app')?.dataset.ready === 'true', { timeout: 60000 });
  await sleep(650);
}

async function click(page, selector) {
  await page.waitForSelector(selector, { visible: true, timeout: 10000 });
  await page.click(selector);
  await sleep(180);
}

async function hoverVisibleCity(page) {
  const label = await page.evaluate(() => {
    const el = document.querySelector('.city-label.is-visible');
    if (!el) return null;
    const m = el.style.transform.match(/translate3d\(([-\d.]+)px, ([-\d.]+)px/);
    return { x: Number(m[1]), y: Number(m[2]) };
  });
  if (!label) return;
  await page.mouse.move(label.x, label.y);
  await sleep(250);
  await page.mouse.click(label.x, label.y);
  await sleep(250);
}

async function mainScenario(page, baseUrl) {
  await waitReady(page, baseUrl);

  // Relay waves, including the edge-case fallback waves in the mock snapshot.
  for (let i = 0; i < 13; i++) await click(page, '#relayWave');

  // Directory tabs via click and keyboard.
  await click(page, '#tabCountries');
  await click(page, '#tabProviders');
  await page.focus('#tabProviders');
  await page.keyboard.press('ArrowRight');
  await sleep(120);
  await page.keyboard.press('ArrowLeft');
  await sleep(120);
  await page.keyboard.press('ArrowDown');
  await sleep(100);
  await click(page, '#tabClusters');

  // Search: filter, no-match empty state, Enter select, Escape clear.
  await click(page, '#clusterSearch');
  await page.type('#clusterSearch', 'zzzz');
  await page.keyboard.press('Enter');
  await sleep(150);
  await page.keyboard.press('Escape');
  await sleep(120);
  await page.type('#clusterSearch', '/');
  await sleep(100);
  await page.keyboard.press('Escape');
  await sleep(120);
  await page.type('#clusterSearch', 'falk');
  await page.keyboard.press('Enter');
  await sleep(400);
  // Orbit while locked releases the target lock and starts/stop auto-orbit.
  await click(page, '#toggleOrbit');
  await click(page, '#toggleOrbit');
  await page.keyboard.press('Escape');
  await sleep(150);

  // Row hover, focus, click and Escape release.
  await page.hover('.cluster-row');
  await sleep(120);
  await page.focus('.cluster-row');
  await sleep(120);
  await page.evaluate(() => document.activeElement?.blur());
  await sleep(100);
  await click(page, '.cluster-row');
  await sleep(350);
  await click(page, '#closeCity');
  await sleep(200);

  // Reset the view, hover and pin a public node on the canvas.
  await click(page, '#resetView');
  await sleep(1400);
  await hoverVisibleCity(page);
  await click(page, '#closeCity');
  await sleep(200);

  // Orbit and pulse toggles in both directions.
  await click(page, '#toggleOrbit');
  await click(page, '#toggleOrbit');
  await click(page, '#togglePulse');
  await click(page, '#togglePulse');
  await click(page, '#toggleOrbit');
  await click(page, '#resetView');
  await sleep(1500);

  // Slash shortcut, ignored modifier, typing guard and Escape while idle.
  await page.evaluate(() => document.activeElement?.blur());
  await page.evaluate(() => window.dispatchEvent(new KeyboardEvent('keydown', { key: '/', ctrlKey: true, bubbles: true })));
  await page.keyboard.press('/');
  await sleep(120);
  await page.keyboard.press('Escape');
  await sleep(120);
  await page.evaluate(() => window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })));
  await sleep(100);

  // Wait for at least one SSE batch and one sparkline tick.
  await sleep(1200);

  // Drag on the globe, then click empty space to release a target lock.
  await page.mouse.move(640, 420);
  await page.mouse.down();
  await page.mouse.move(700, 450, { steps: 4 });
  await page.mouse.up();
  await sleep(250);
  await click(page, '#resetView');
  await sleep(1300);
  await page.mouse.click(700, 200);
  await sleep(200);
  await click(page, '.cluster-row');
  await sleep(300);
  await page.mouse.click(700, 200);
  await sleep(200);
  // Reset while locked, then Escape while locked and idle.
  await click(page, '.cluster-row');
  await sleep(250);
  await click(page, '#resetView');
  await sleep(300);
  await click(page, '.cluster-row');
  await sleep(250);
  await page.evaluate(() => document.activeElement?.blur());
  await page.evaluate(() => window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })));
  await sleep(200);
  await page.evaluate(() => document.querySelector('#globe canvas')?.dispatchEvent(new PointerEvent('pointercancel', { bubbles: true })));
  await sleep(100);

  // Resize through desktop/tablet/mobile widths.
  await page.setViewport({ width: 1000, height: 700 });
  await sleep(250);
  await page.setViewport({ width: 390, height: 844 });
  await sleep(250);
  await page.setViewport({ width: 1280, height: 800 });
  await sleep(350);
}

async function mobileFallbackScenario(page, baseUrl) {
  // Relay endpoint unavailable + reduced motion + portrait viewport.
  await page.emulateMediaFeatures([{ name: 'prefers-reduced-motion', value: 'reduce' }]);
  await page.setViewport({ width: 390, height: 844, isMobile: true, hasTouch: true });
  await page.setRequestInterception(true);
  page.on('request', (request) => {
    if (request.url().endsWith('/api/relay')) request.respond({ status: 404, contentType: 'application/json', body: '{}' });
    else request.continue();
  });
  await waitReady(page, baseUrl);
  await page.evaluate(() => document.getElementById('toggleOrbit').click());
  await sleep(150);
  await hoverVisibleCity(page);
  await sleep(300);
  await page.evaluate(() => document.getElementById('closeCity').click());
  await sleep(200);
  await page.evaluate(() => document.getElementById('resetView').click());
  await sleep(700);
}

async function failureScenario(page, baseUrl) {
  await page.setRequestInterception(true);
  page.on('request', (request) => {
    if (request.url().endsWith('/api/nodes')) request.respond({ status: 500, contentType: 'application/json', body: '{}' });
    else request.continue();
  });
  await page.goto(baseUrl, { waitUntil: 'domcontentloaded', timeout: 60000 });
  await page.waitForFunction(() => document.getElementById('boot')?.classList.contains('is-error'), { timeout: 20000 });
  await sleep(150);
}

async function run() {
  const bundleCode = await buildCoverageBundle();
  const { server, baseUrl } = await startMockServer(bundleCode);
  const browser = await puppeteer.launch({
    executablePath: findChrome(),
    headless: 'new',
    args: [
      '--no-sandbox',
      '--disable-dev-shm-usage',
      '--enable-webgl',
      '--use-angle=swiftshader',
      '--enable-unsafe-swiftshader',
      '--ignore-gpu-blocklist',
      '--hide-scrollbars',
      '--window-size=1280,800',
    ],
    defaultViewport: { width: 1280, height: 800, deviceScaleFactor: 1 },
  });

  const combined = createCoverageMap({});
  try {
    const scenarios = [
      [mainScenario, '1280x800'],
      [mobileFallbackScenario, '390x844'],
      [failureScenario, 'failure'],
    ];
    for (const [scenario, name] of scenarios) {
      const data = await withPageCoverage(browser, bundleCode, baseUrl, (page) => scenario(page, baseUrl));
      combined.merge(createCoverageMap(data));
      console.log(`covered ${name}`);
    }
  } finally {
    await browser.close();
    server.close();
  }

  const context = libReport.createContext({ dir: outDir, coverageMap: combined });
  reports.create('lcovonly', { file: 'lcov.info' }).execute(context);
  reports.create('text', { maxCols: 100 }).execute(context);
  const summary = combined.getCoverageSummary();
  console.log('frontend coverage:', summary.toJSON());
  console.log('lcov:', relative(root, join(outDir, 'lcov.info')));
}

run().catch((error) => {
  console.error(error);
  process.exit(1);
});
