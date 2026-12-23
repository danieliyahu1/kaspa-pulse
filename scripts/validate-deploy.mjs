// Validates the committed delivery artifacts before CI publishes anything.
// Complements kubeconform (schema) with the semantic contract this application
// depends on: hardened pod, ClusterIP services, scrapable metrics endpoint, and
// a dashboard whose queries only reference metrics the app actually emits.
//
// usage: node scripts/validate-deploy.mjs

import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const read = (file) => readFileSync(join(root, 'deploy', file), 'utf8');

const errors = [];
const check = (condition, message) => {
  if (!condition) errors.push(message);
};

const EMITTED_METRICS = [
  'kaspa_pulse_blocks_total',
  'kaspa_pulse_blocks_per_second',
  'kaspa_pulse_transactions_total',
  'kaspa_pulse_sse_subscribers',
  'kaspa_pulse_wrpc_connected',
  'kaspa_pulse_wrpc_connects_total',
  'kaspa_pulse_wrpc_connect_failures_total',
  'http_server_requests_seconds_count',
  'http_server_requests_seconds_bucket',
  'jvm_memory_used_bytes',
  'jvm_memory_max_bytes',
  'process_cpu_usage',
  'up',
];

// --- Deployment ------------------------------------------------------------
const deployment = read('deployment.yaml');
check(/^kind:\s*Deployment$/m.test(deployment), 'deployment.yaml must define a Deployment');
check(/^  name:\s*kaspa-pulse$/m.test(deployment), 'Deployment must be named kaspa-pulse');
check(/^  replicas:\s*1$/m.test(deployment), 'Deployment must run exactly 1 replica');

const imageMatch = deployment.match(/^[ \t]*image:[ \t]*(\S+)[ \t]*$/m);
const image = imageMatch?.[1] ?? '';
check(
  /^ghcr\.io\/danieliyahu1\/kaspa-pulse:(latest|sha-[0-9a-f]{40}@sha256:[0-9a-f]{64})$/.test(image),
  `deployment image must be ghcr.io/danieliyahu1/kaspa-pulse:latest or sha@digest (got ${image || '<empty>'})`,
);
check(/containerPort:\s*8080/.test(deployment), 'container must expose http on 8080');
check(/containerPort:\s*9090/.test(deployment), 'container must expose metrics on 9090');
check(/name:\s*http/.test(deployment) && /name:\s*metrics/.test(deployment), 'ports must be named http and metrics');
check(/readOnlyRootFilesystem:\s*true/.test(deployment), 'readOnlyRootFilesystem must be true');
check(/allowPrivilegeEscalation:\s*false/.test(deployment), 'allowPrivilegeEscalation must be false');
check(/capabilities:\s*\n\s*drop:\s*\["ALL"\]/.test(deployment), 'container must drop ALL capabilities');
check(/automountServiceAccountToken:\s*false/.test(deployment), 'automountServiceAccountToken must be false');
check(/mountPath:\s*\/tmp/.test(deployment) && /emptyDir:/.test(deployment), 'a writable /tmp emptyDir is required');
check(/startupProbe:\s*\n\s*httpGet:\s*\{\s*path:\s*\/actuator\/health\/readiness/.test(deployment), 'startupProbe must use readiness health');
check(/readinessProbe:\s*\n\s*httpGet:\s*\{\s*path:\s*\/actuator\/health\/readiness/.test(deployment), 'readinessProbe must use readiness health');
check(/livenessProbe:\s*\n\s*httpGet:\s*\{\s*path:\s*\/actuator\/health\/liveness/.test(deployment), 'livenessProbe must use liveness health');
for (const field of ['requests', 'limits']) {
  check(new RegExp(`${field}:\\s*\\n\\s*cpu:`).test(deployment), `${field}.cpu is required`);
  check(new RegExp(`${field}:\\s*\\n\\s*cpu:[^\\n]*\\n\\s*memory:`).test(deployment), `${field}.memory is required`);
}
for (const probe of ['startupProbe', 'readinessProbe', 'livenessProbe']) {
  check(new RegExp(`${probe}:[\\s\\S]*?port:\\s*metrics`).test(deployment), `${probe} must probe the internal metrics port`);
}

// --- Services --------------------------------------------------------------
const service = read('service.yaml');
check(/^kind:\s*Service$/m.test(service), 'service.yaml must define a Service');
check(/type:\s*ClusterIP/.test(service), 'public Service must be ClusterIP');
check(/port:\s*8080/.test(service), 'public Service must expose 8080');
check(!/9080|9090/.test(service.replace(/#.*$/gm, '')), 'public Service must not expose the metrics port');

const metricsService = read('metrics-service.yaml');
check(/component:\s*metrics/.test(metricsService), 'metrics Service must be labelled component: metrics');
check(/port:\s*9090/.test(metricsService) && /targetPort:\s*metrics/.test(metricsService), 'metrics Service must expose 9090 -> metrics');

// --- Scrape target ---------------------------------------------------------
const scrape = read('vmservicescrape.yaml');
check(/kind:\s*VMServiceScrape/m.test(scrape), 'vmservicescrape.yaml must define a VMServiceScrape');
check(/jobLabel:\s*app\.kubernetes\.io\/name/.test(scrape), 'VMServiceScrape must set jobLabel to app.kubernetes.io/name');
check(/port:\s*metrics/.test(scrape), 'VMServiceScrape must scrape the metrics port');
check(/path:\s*\/actuator\/prometheus/.test(scrape), 'VMServiceScrape must scrape /actuator/prometheus');
check(/app\.kubernetes\.io\/component:\s*metrics/.test(scrape), 'VMServiceScrape selector must require component: metrics');

// --- Network policy --------------------------------------------------------
const policy = read('network-policy.yaml');
check(/kind:\s*NetworkPolicy/m.test(policy), 'network-policy.yaml must define a NetworkPolicy');
check(/port:\s*8080/.test(policy), 'NetworkPolicy must allow the public app port');
check(/port:\s*9090/.test(policy), 'NetworkPolicy must allow observability to scrape 9090');

// --- Dashboard -------------------------------------------------------------
const dashboard = read('grafana-dashboard.yaml');
check(/namespace:\s*observability/.test(dashboard), 'dashboard ConfigMap must live in the observability namespace');
check(/grafana_dashboard:\s*"1"/.test(dashboard), 'dashboard ConfigMap must be labelled grafana_dashboard: "1"');
const jsonStart = dashboard.indexOf('{', dashboard.indexOf('kaspa-pulse-overview.json'));
let parsed = null;
try {
  parsed = JSON.parse(dashboard.slice(jsonStart).trimEnd());
} catch (e) {
  errors.push(`dashboard JSON does not parse: ${e.message}`);
}
if (parsed) {
  const panels = parsed.panels ?? [];
  const ids = panels.map((panel) => panel.id);
  check(new Set(ids).size === ids.length, 'dashboard panel ids must be unique');
  for (const panel of panels) {
    for (const target of panel.targets ?? []) {
      const expr = target.expr ?? '';
      check(expr.includes('job="kaspa-pulse"'), `panel ${panel.id} query must filter job="kaspa-pulse": ${expr}`);
      const referenced = [...expr.matchAll(/[a-z_][a-z0-9_]*\{/g)].map((m) => m[0].slice(0, -1));
      for (const metric of referenced) {
        check(EMITTED_METRICS.includes(metric), `panel ${panel.id} query references unknown metric ${metric}`);
      }
      check(referenced.length > 0, `panel ${panel.id} query references no metric: ${expr}`);
    }
  }
  const required = ['http_server_requests_seconds_count', 'http_server_requests_seconds_bucket', 'kaspa_pulse_blocks_total', 'kaspa_pulse_wrpc_connected'];
  const allExprs = panels.flatMap((panel) => (panel.targets ?? []).map((target) => target.expr ?? '')).join('\n');
  for (const metric of required) {
    check(allExprs.includes(metric), `dashboard must query ${metric}`);
  }
}

if (errors.length > 0) {
  for (const error of errors) console.error(`✗ ${error}`);
  process.exit(1);
}
console.log('delivery contract OK');
