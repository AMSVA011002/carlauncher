// Browser sample only. The Android screen downloads and routes against the real Sri Lanka extract.
const $ = id => document.getElementById(id);
const canvas = $('maps-canvas');
const ctx = canvas.getContext('2d');
const destination = $('maps-destination');
const isNight = () => document.documentElement.dataset.palette === 'night';
const LON = .9905;
const METERS_PER_UNIT = .111195;
const BAR_WIDTH = 74, FINEST_SCALE = 50;
const MAX_ZOOM = BAR_WIDTH * METERS_PER_UNIT / FINEST_SCALE;
const islandCenter = [7_868_000, 80_680_000];
const sampleCenter = [6_801_000, 79_891_000];
const towns = [
  ['Jaffna', 9_668_000, 80_008_000], ['Anuradhapura', 8_314_000, 80_404_000], ['Trincomalee', 8_582_000, 81_234_000],
  ['Kandy', 7_294_000, 80_635_000], ['Colombo', 6_933_000, 79_848_000], ['Galle', 6_032_000, 80_215_000],
];
let island = [], dataset, pending, route, step = 0, pointer;
let center = [...islandCenter], zoom = 0, mode = 'island';
let width = 0, height = 0;
let colors, sampleStyle = false;

function palette(text) {
  return Object.fromEntries(text.split(/\r?\n/).filter(line => /^(day|night)\.[a-z_]+=#[a-f0-9]{6}$/.test(line)).map(line => line.split('=')));
}

function local(url) {
  return fetch(url).then(response => {
    if (!response.ok) throw new Error('Sample file unavailable');
    return response;
  });
}

let roadSample;
export function loadRoadSample() {
  if (!roadSample) roadSample = local('/shared/navigation/katubedda-demo.json').then(r => r.json())
    .catch(error => { roadSample = null; throw error; });
  return roadSample;
}

export function showMapDemo() {
  draw();
  if (dataset || pending) return;
  $('maps-error').hidden = true;
  pending = Promise.all([
    local('/shared/navigation/sri-lanka-outline.txt').then(r => r.text()),
    loadRoadSample(),
    local('/shared/navigation/openfreemap-style.properties').then(r => r.text()).then(palette).catch(() => null),
  ]).then(([outline, sample, styles]) => {
    island = outline.trim().split(/\n\s*\n/).map(ring => ring.split('\n').filter(line => !line.startsWith('#')).map(line => line.split(',').map(n => Number(n) * 1e6)));
    dataset = sample;
    colors = styles;
    $('maps-style').hidden = !colors?.['day.ground'] || !colors?.['night.ground'];
    destination.replaceChildren(...sample.routes.map((r, i) => new Option(r.name, i)));
    destination.disabled = $('maps-preview').disabled = false;
    draw();
  }).catch(() => { $('maps-error').hidden = false; }).finally(() => { pending = null; });
}

function project([lat, lon]) { return [width / 2 + (lon - center[1]) * LON * zoom, height / 2 - (lat - center[0]) * zoom]; }
function line(points, close = false) {
  if (!points.length) return;
  ctx.moveTo(...project(points[0]));
  for (let i = 1; i < points.length; i++) ctx.lineTo(...project(points[i]));
  if (close) ctx.closePath();
}
function text(label, x, y, style, color, halo) {
  ctx.font = style; ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
  if (halo) { ctx.lineWidth = 3.2; ctx.strokeStyle = halo; ctx.strokeText(label, x, y); }
  ctx.fillStyle = color; ctx.fillText(label, x, y);
}
function circle(x, y, radius, fill, border) {
  ctx.beginPath(); ctx.arc(x, y, radius, 0, Math.PI * 2); ctx.fillStyle = fill; ctx.fill();
  if (border) { ctx.lineWidth = 2; ctx.strokeStyle = border; ctx.stroke(); }
}
function rampDistance(a, b) { return Math.hypot(a[0] - b[0], (a[1] - b[1]) * LON) * METERS_PER_UNIT; }
function routePoint(at) {
  for (let i = 1; i < route.path.length; i++) {
    const a = route.path[i - 1], b = route.path[i], length = rampDistance(a, b);
    if (at <= length && length > 0) return a.map((n, k) => n + (b[k] - n) * at / length);
    at -= length;
  }
  return route.path.at(-1);
}
function availableScreen() {
  return [canvas.clientWidth, canvas.clientHeight];
}
function islandZoom() { return Math.min(width / 3_400_000, height / 4_550_000); }
function fit(points, margin) {
  const ys = points.map(p => p[0]), xs = points.map(p => p[1]);
  const minY = Math.min(...ys), maxY = Math.max(...ys), minX = Math.min(...xs), maxX = Math.max(...xs);
  center = [(minY + maxY) / 2, (minX + maxX) / 2];
  zoom = Math.min(MAX_ZOOM, width * margin / Math.max(100, (maxX - minX) * LON), height * margin / Math.max(100, maxY - minY));
}
function draw() {
  if (!ctx || $('maps-page').hidden) return;
  [width, height] = availableScreen();
  if (!width || !height) return;
  const dpr = Math.min(2, devicePixelRatio || 1);
  const w = Math.round(width * dpr), h = Math.round(height * dpr);
  if (canvas.width !== w || canvas.height !== h) { canvas.width = w; canvas.height = h; }
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  if (mode === 'island') { center = [...islandCenter]; zoom = islandZoom(); }
  if (mode === 'fit' && route) fit(route.path, .66);
  zoom = zoom <= 0 ? islandZoom() : Math.min(MAX_ZOOM, zoom);
  const night = isNight(), mapClose = zoom > .0012;
  const shade = key => sampleStyle && colors?.[`${night ? 'night' : 'day'}.${key}`];
  const ink = night ? '#d9e7e8' : '#334e55', ground = shade('ground') || (night ? '#283734' : '#e5ecdf');
  const water = shade('water') || (night ? '#182a38' : '#d5e7ef'), halo = night ? '#263633' : '#f1f5eb';
  $('maps-extent').textContent = mapClose ? 'MORATUWA / ROAD SAMPLE' : 'SRI LANKA / OVERVIEW';
  ctx.lineJoin = 'round'; ctx.lineCap = 'round';
  ctx.fillStyle = water; ctx.fillRect(0, 0, width, height);
  ctx.strokeStyle = night ? '#314858' : '#c0d9e2'; ctx.lineWidth = .8;
  ctx.beginPath();
  for (let x = (width / 2) % 48; x < width; x += 48) { ctx.moveTo(x, 0); ctx.lineTo(x, height); }
  for (let y = (height / 2) % 48; y < height; y += 48) { ctx.moveTo(0, y); ctx.lineTo(width, y); }
  ctx.stroke();
  ctx.beginPath(); island.forEach(ring => line(ring, true));
  ctx.fillStyle = ground; ctx.fill(); ctx.strokeStyle = night ? '#557270' : '#a2bec0'; ctx.lineWidth = 1.25; ctx.stroke();
  if (!mapClose) {
    for (const [name, lat, lon] of towns) {
      const [x, y] = project([lat, lon]);
      circle(x, y, 2.4, ink);
      text(name, x + (name === 'Colombo' ? -27 : 0), y + (name === 'Colombo' ? -9 : 11), '600 10px Manrope, sans-serif', ink, halo);
    }
    const [x, y] = project(sampleCenter);
    circle(x, y, 9, '#3e73d133'); circle(x, y, 4, '#4274cd', night ? '#c5d8fe' : '#fff');
    text('I N D I A N   O C E A N', width * .23, height * .65, '9px Plex, monospace', night ? '#89a8ae' : '#59818d');
  }
  if (mapClose && dataset) {
    const streets = dataset.roads;
    for (let type = 6; type >= 0; type--) {
      ctx.beginPath();
      for (const [category, , points] of streets) if (category === type) line(points);
      ctx.lineWidth = type < 3 ? 7 : 3.6;
      ctx.strokeStyle = shade(type < 3 ? 'major_casing' : 'casing') || (night ? '#253133' : '#c3ccc1'); ctx.stroke();
      ctx.lineWidth = type < 3 ? 5.3 : 2.4;
      ctx.strokeStyle = shade(type <= 1 ? 'motorway' : type === 2 ? 'primary' : type <= 4 ? 'regional' : 'local')
        || (type < 3 ? (night ? '#bd8b57' : '#e0b374') : (night ? '#597273' : '#fff')); ctx.stroke();
    }
    const seen = new Set(), labels = [];
    for (const [, name, points] of streets) {
      if (!name || seen.has(name) || /^(Galle Road|Thelawala Road)$/.test(name) && route) continue;
      const [x, y] = project(points[Math.floor(points.length / 2)]);
      if (x < 50 || y < 58 || x > width - 57 || y > height - 30 || labels.some(([a, b]) => Math.abs(a - x) < 105 && Math.abs(b - y) < 24)) continue;
      seen.add(name); labels.push([x, y]);
      text(name, x, y - 7, '600 9px Manrope, sans-serif', ink, halo);
      if (labels.length === 15) break;
    }
  }
  if (route) {
    ctx.beginPath(); line(route.path);
    ctx.strokeStyle = night ? '#101d32' : '#fcfdff'; ctx.lineWidth = 9; ctx.stroke();
    ctx.strokeStyle = night ? '#84affd' : '#3869d4'; ctx.lineWidth = 5; ctx.stroke();
    const [ex, ey] = project(route.path.at(-1));
    circle(ex, ey, 7.5, '#9b4b68', '#fff'); circle(ex, ey, 2.2, '#fff');
    const [sx, sy] = project(routePoint(route.steps[step][0]));
    circle(sx, sy, 13, '#407dce32'); circle(sx, sy, 5.7, '#2b76ce', '#fff');
  }
  // Fixed north and dynamically scaled distance; no projected geography leaves the country sample.
  text('N', width - 24, height - 48, '11px Plex, monospace', ink, halo);
  ctx.fillStyle = ink; ctx.beginPath(); ctx.moveTo(width - 24, height - 38); ctx.lineTo(width - 28, height - 26); ctx.lineTo(width - 20, height - 26); ctx.closePath(); ctx.fill();
  const max = Math.max(FINEST_SCALE, BAR_WIDTH * METERS_PER_UNIT / zoom);
  const order = 10 ** Math.floor(Math.log10(max)), meters = (max >= 5 * order ? 5 : max >= 2 * order ? 2 : 1) * order;
  const lx = 15, ly = height - 17, rx = lx + meters * zoom / METERS_PER_UNIT;
  ctx.strokeStyle = ink; ctx.lineWidth = 1.3; ctx.beginPath(); ctx.moveTo(lx, ly - 5); ctx.lineTo(lx, ly); ctx.lineTo(rx, ly); ctx.lineTo(rx, ly - 5); ctx.stroke();
  text(meters >= 1000 ? `${meters / 1000} km` : `${meters} m`, (lx + rx) / 2, ly - 11, '9px Plex, monospace', ink, halo);
}
function distance(m) { return m >= 1000 ? `${(m / 1000).toFixed(1)} km` : `${Math.round(m / 10) * 10} m`; }
function describe() {
  const [meters, arrow, label] = route.steps[step];
  $('maps-route').hidden = false;
  $('maps-maneuver').textContent = arrow;
  $('maps-instruction').textContent = label;
  $('maps-summary').textContent = step === 0 ? `${distance(route.meters)} · est. ${Math.max(1, Math.round(route.seconds / 60))} min · sample`
    : `${distance(Math.max(0, route.meters - meters))} remaining · step ${step + 1} of ${route.steps.length}`;
  $('maps-next').hidden = false;
  $('maps-next').textContent = step === route.steps.length - 1 ? 'Restart guidance sample' : 'Next guidance step';
}
function showRoute() {
  if (!dataset) return;
  route = dataset.routes[destination.selectedIndex]; step = 0; mode = 'fit';
  describe(); draw();
}
function constrain() {
  center[0] = Math.max(5_600_000, Math.min(10_100_000, center[0]));
  center[1] = Math.max(79_100_000, Math.min(82_700_000, center[1]));
}
function changeZoom(factor) {
  const next = Math.min(MAX_ZOOM, Math.max(islandZoom(), zoom * factor));
  if (next === zoom) return;
  mode = 'manual'; zoom = next; draw();
}
$('maps-preview').addEventListener('click', showRoute);
$('maps-style').addEventListener('click', () => {
  sampleStyle = !sampleStyle;
  $('maps-style').setAttribute('aria-pressed', String(sampleStyle));
  $('maps-style-credit').hidden = !sampleStyle;
  draw();
});
$('maps-next').addEventListener('click', () => { if (route) { step = (step + 1) % route.steps.length; describe(); draw(); } });
destination.addEventListener('change', () => { if (route) showRoute(); });
$('maps-fit').addEventListener('click', showRoute);
$('maps-island').addEventListener('click', () => { mode = 'island'; draw(); });
$('maps-zoom-in').addEventListener('click', () => changeZoom(1.7));
$('maps-zoom-out').addEventListener('click', () => changeZoom(1 / 1.7));
canvas.addEventListener('pointerdown', e => { pointer = [e.pointerId, e.clientX, e.clientY]; canvas.setPointerCapture(e.pointerId); });
canvas.addEventListener('pointermove', e => {
  if (!pointer || pointer[0] !== e.pointerId || zoom <= 0) return;
  const box = canvas.getBoundingClientRect();
  mode = 'manual';
  center[0] += (e.clientY - pointer[2]) * height / (zoom * box.height);
  center[1] -= (e.clientX - pointer[1]) * width / (zoom * box.width * LON);
  pointer = [e.pointerId, e.clientX, e.clientY]; constrain(); draw();
});
canvas.addEventListener('lostpointercapture', () => { pointer = null; });
canvas.addEventListener('wheel', e => { e.preventDefault(); changeZoom(e.deltaY < 0 ? 1.24 : 1 / 1.24); }, { passive: false });
canvas.addEventListener('keydown', e => {
  const delta = { ArrowUp: [1, 0], ArrowDown: [-1, 0], ArrowLeft: [0, -1], ArrowRight: [0, 1] }[e.key];
  if (!delta) return;
  e.preventDefault(); mode = 'manual'; center = center.map((n, i) => n + delta[i] * 36 / zoom); constrain(); draw();
});
new ResizeObserver(draw).observe(canvas);
new MutationObserver(draw).observe(document.documentElement, { attributes: true, attributeFilter: ['data-palette'] });
