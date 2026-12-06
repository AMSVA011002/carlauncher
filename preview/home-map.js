import { loadRoadSample } from './navigation.js';

const xmlns = 'http://www.w3.org/2000/svg';
const canvas = document.getElementById('home-map');
const project = ([lat, lon]) => [491 + (lon - 79_890_300) * .0346675, 231 - (lat - 6_804_400) * .035];
const node = (name, attributes) => {
  const out = document.createElementNS(xmlns, name);
  for (const [key, value] of Object.entries(attributes)) out.setAttribute(key, value);
  return out;
};

loadRoadSample().then(({ roads }) => {
  const drawing = document.createDocumentFragment();
  for (let kind = 6; kind >= 0; kind--) {
    const d = roads.filter(([category]) => category === kind).map(([, , points]) => 'M' + points.map(p => project(p).map(n => n.toFixed(1)).join(' ')).join('L')).join('');
    if (!d) continue;
    const style = kind <= 1 ? ['map-primary', 4.8] : kind <= 4 ? ['map-regional', 3] : kind === 5 ? ['map-local', 1.65] : ['map-lane', 1.15];
    drawing.append(node('path', { d, class: 'map-casing', 'stroke-width': style[1] + 1.8 }), node('path', { d, class: style[0], 'stroke-width': style[1] }));
  }
  const used = [], seen = new Set();
  for (const [, name, points] of [...roads].sort((a, b) => a[0] - b[0])) {
    if (!name || seen.has(name)) continue;
    const [x, y] = project(points[points.length >> 1]);
    // Keep names clear of the floating panels and the marked sample point.
    const halfLabel = name.length * 2.75 + 5;
    if (x - halfLabel < 248 || x + halfLabel > 747 || y < 93 || y > 378 || (Math.abs(x - 490) < 66 && Math.abs(y - 243) < 26)
        || used.some(([a, b]) => Math.abs(x - a) < 108 && Math.abs(y - b) < 28)) continue;
    const label = node('text', { x, y: y - 7 }); label.textContent = name;
    used.push([x, y]); seen.add(name); drawing.append(label);
    if (used.length >= 11) break;
  }
  const [cx, cy] = project([6_803_970, 79_890_270]);
  drawing.append(node('circle', { cx, cy, r: 21, class: 'map-halo' }),
    node('circle', { cx, cy, r: 9, class: 'map-pin' }), node('circle', { cx, cy, r: 2.8, class: 'map-core' }));
  canvas.replaceChildren(drawing);
}).catch(() => {
  canvas.setAttribute('aria-label', 'Local road sample unavailable');
  document.querySelector('.map-status b').textContent = 'Open Maps';
  document.querySelector('.map-status .eyebrow').textContent = 'SAMPLE UNAVAILABLE';
});
