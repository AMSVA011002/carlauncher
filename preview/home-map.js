import { loadRoadSample } from './navigation.js';

const xmlns = 'http://www.w3.org/2000/svg';
const canvas = document.getElementById('home-map');
const [cx, cy] = [491, 231];
const [lat, lon] = [6_803_970, 79_890_270];
// Use the same 50 m follow scale and GPS course as the demo compass, never browser geolocation.
const zoom = .14, course = Number(document.querySelector('.heading').dataset.course);
const rotation = -course * Math.PI / 180, cos = Math.cos(rotation), sin = Math.sin(rotation);
const project = ([y, x]) => {
  const east = (x - lon) * .9905 * zoom, south = (lat - y) * zoom;
  return [cx + east * cos - south * sin, cy + east * sin + south * cos];
};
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
    // Keep labels upright, clear of the compass, controls and blue position marker.
    const half = name.length * 2.75 + 5;
    if (x - half < 248 || x + half > 747 || y < 93 || y > 363 || (Math.abs(x - cx) < half + 25 && Math.abs(y - cy) < 30)
        || used.some(([a, b, width]) => Math.abs(x - a) < half + width && Math.abs(y - b) < 26)) continue;
    const label = node('text', { x, y: y - 7 }); label.textContent = name;
    used.push([x, y, half]); seen.add(name); drawing.append(label);
    if (used.length >= 11) break;
  }
  drawing.append(node('circle', { cx, cy, r: 21, class: 'map-halo' }),
    node('path', { d: 'M0 -11L7 8 0 4 -7 8Z', transform: `translate(${cx} ${cy})`, class: 'map-pin' }));
  canvas.replaceChildren(drawing);
  document.querySelector('.map-north .north-pointer').setAttribute('transform', `rotate(${-course} 12 12)`);
}).catch(() => {
  canvas.setAttribute('aria-label', 'Local road sample unavailable');
  document.querySelector('.map-status b').textContent = 'Open Maps';
  document.querySelector('.map-status .eyebrow').textContent = 'SAMPLE UNAVAILABLE';
  document.querySelector('.home-scale').hidden = true;
});
