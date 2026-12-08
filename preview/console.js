import "./home-map.js";
import { showMapDemo } from "./navigation.js";

const $ = (id) => document.getElementById(id);
const consoleView = $('console');
const panel = $('panel');
const body = $('panel-content');
// Resolve beside this module so runtime icons use the same preview revision as the HTML.
const sprite = new URL('./icons.svg', import.meta.url).pathname;
const icon = (name) => `<svg class="icon" aria-hidden="true"><use href="${sprite}#${name}"></use></svg>`;
const storageKey = 'vezel-simulator-v1';
const apkUrl = '/download/Vezel-Drive-Console.apk';
let apkAvailable = false;
function updateApkLinks() {
  document.querySelectorAll('[data-apk]').forEach(link => { link.hidden = !apkAvailable; });
  if ($('apk-missing')) $('apk-missing').hidden = apkAvailable;
}
async function checkApk() {
  try { apkAvailable = (await fetch(apkUrl, { method: 'HEAD', cache: 'no-store' })).ok; }
  catch { apkAvailable = false; }
  updateApkLinks();
}
const tracks = [
  { name: 'Night Drive', artist: 'Vezel Sessions', notes: [52, 59, 64, 67, 55, 62, 64, 71], hue: 0 },
  { name: 'Colombo After Dark', artist: 'Vezel Sessions', notes: [48, 55, 60, 64, 50, 57, 62, 65], hue: 287 },
  { name: 'Coastal Air', artist: 'Vezel Sessions', notes: [50, 57, 62, 66, 54, 61, 66, 69], hue: 145 },
];
const normalizeRegistration = value => {
  if (typeof value !== 'string' || value.length > 64) return '';
  const label = value.trim().toUpperCase().replace(/\s+/g, ' ');
  return /^(?:[A-Z]{2} )?[A-Z0-9]{1,6} [A-Z0-9]{1,6}$/.test(label) ? label : '';
};
// Both the app drawer and widget picker use the same sample apps, never a device app list.
const appCatalog = [
  ['phone', 'phone', 'Bluetooth phone', 'Hands-free calling', 'sage'],
  ['bt-audio', 'bluetooth', 'BT Audio', 'Bluetooth music', 'blue'],
  ['maps', 'navigation', 'Sri Lanka maps', 'Built-in · Offline navigation', 'sage'],
  ['google-maps', 'navigation', 'Google Maps', 'External map app', 'sage', 'https://www.google.com/maps/'],
  ['music', 'music', 'Music', 'Media player', 'plum'],
  ['radio', 'radio', 'Radio', 'FM tuner', 'copper'],
  ['settings', 'settings', 'Settings', 'Drive console', 'copper'],
  ['waze', 'compass', 'Waze', 'Map app', 'blue', 'https://www.waze.com/live-map/'],
  ['weather', 'weather', 'Weather', 'Current conditions', 'plum'],
];
const appWidgets = new Map(appCatalog.map(entry => [`app:${entry[0]}`, entry]));
const widgetCatalog = [
  ['music', 'Music', 'Now playing and playback controls', 'music'],
  ['weather', 'Weather', 'Current or saved conditions', 'weather'],
  ['compass', 'Compass', 'GPS direction of travel', 'compass'],
  ['trip', 'Trip Summary', 'Distance, drive time and moving average', 'trip'],
  ['gps', 'GPS Status', 'Location status and setup shortcut', 'navigation'],
];
const widgetLimit = 3;
const defaultWidgets = ['music', 'weather', 'compass'];
function normalizeWidgets(ids) {
  const shown = widgetCatalog.map(([id]) => id).filter(id => ids.includes(id)).slice(0, widgetLimit);
  for (const id of ids) {
    if (shown.length >= widgetLimit) break;
    if (appWidgets.has(id) && !shown.includes(id)) shown.push(id);
  }
  return shown;
}
const config = { theme: 'auto', lampMode: 'auto', gaugeStyle: 'dial', registration: '', limit: 60, alert: true, powerTones: true, track: 0, widgets: [...defaultWidgets] };
try {
  const saved = JSON.parse(localStorage.getItem(storageKey));
  if (saved && typeof saved === 'object') {
    if (['auto', 'day', 'night'].includes(saved.theme)) config.theme = saved.theme;
    if (['auto', 'on', 'off'].includes(saved.lampMode)) config.lampMode = saved.lampMode;
    else if (saved.lamps === true) config.lampMode = 'on';
    if (saved.gaugeStyle === 'large') config.gaugeStyle = 'large';
    config.registration = normalizeRegistration(saved.registration);
    if (typeof saved.alert === 'boolean') config.alert = saved.alert;
    if (typeof saved.powerTones === 'boolean') config.powerTones = saved.powerTones;
    if (Number.isInteger(saved.limit) && saved.limit >= 20 && saved.limit <= 140) config.limit = saved.limit;
    if (Number.isInteger(saved.track) && tracks[saved.track]) config.track = saved.track;
    if (Array.isArray(saved.widgets)) config.widgets = normalizeWidgets(saved.widgets);
  }
} catch { /* The preview also works with storage disabled. */ }
const save = () => { try { localStorage.setItem(storageKey, JSON.stringify(config)); } catch {} };
let demoHeadlights = false; // A browser sample, never a reading from the vehicle.
let demoSpeed = 50;
let trip = 0.4;
let drive = 21 * 60 + 51;
let exceeded = false;
let snackbarTimer;
let welcomeTimer;

function sizeConsole() {
  const { clientWidth, clientHeight } = document.documentElement;
  consoleView.style.setProperty('--scale', String(Math.min(clientWidth / 1024, clientHeight / 600)));
}
window.addEventListener('resize', sizeConsole);
sizeConsole();

const clockFormat = new Intl.DateTimeFormat('en-LK', { hour: 'numeric', minute: '2-digit', hour12: true, timeZone: 'Asia/Colombo' });
const dateFormat = new Intl.DateTimeFormat('en-GB', { weekday: 'short', day: 'numeric', month: 'short', timeZone: 'Asia/Colombo' });
function clock() {
  const now = new Date();
  const parts = Object.fromEntries(clockFormat.formatToParts(now).map(({ type, value }) => [type, value]));
  $('time').textContent = `${parts.hour}:${parts.minute}`;
  $('time').dateTime = now.toISOString();
  $('period').textContent = parts.dayPeriod.toUpperCase();
  $('date').textContent = dateFormat.format(now).toUpperCase();
}
let lastTick = Date.now();
setInterval(() => {
  clock();
  const now = Date.now();
  if (!document.hidden && demoSpeed > 0 && now - lastTick < 2200) {
    drive += (now - lastTick) / 1000;
    trip += demoSpeed * (now - lastTick) / 3_600_000;
    renderTrip();
  }
  lastTick = now;
}, 1000);
clock();

// Keep the progress arc and needle on the same scale as the two static dial faces.
const gaugeMax = 180, start = 138, sweep = 264;
const polar = (r, degrees) => [114 + Math.cos(degrees * Math.PI / 180) * r, 114 + Math.sin(degrees * Math.PI / 180) * r];
const arc = end => `M${polar(98, start).join(' ')} A98 98 0 ${end - start > 180 ? 1 : 0} 1 ${polar(98, end).join(' ')}`;
const rail = Array.from({ length: 27 }, () => $('speed-rail').appendChild(document.createElement('i')));
function renderGauge(allowVoice = false) {
  const progress = Math.max(0, Math.min(demoSpeed / gaugeMax, 1));
  const angle = start + sweep * progress;
  $('dial-arc').setAttribute('d', progress ? arc(angle) : '');
  $('dial-needle').setAttribute('transform', `translate(114 114) rotate(${angle})`);
  rail.forEach((segment, i) => segment.classList.toggle('reached', i < Math.round(progress * rail.length)));
  $('speed').classList.toggle('three-digits', demoSpeed >= 100);
  $('speed').textContent = demoSpeed;
  $('limit-sign').textContent = config.alert ? config.limit : '–';
  const over = config.alert && demoSpeed >= config.limit;
  consoleView.classList.toggle('over-limit', over);
  $('limit-warning').hidden = !over;
  $('limit-normal').hidden = over;
  $('warning-detail').textContent = `${config.limit} km/h · Slow down`;
  if (allowVoice && over && !exceeded) {
    playCue('speed-warning.mp3', .82);
    toast(`Speed limit reached · ${config.limit} km/h`);
  }
  if (over) exceeded = true;
  else if (demoSpeed <= config.limit - 4 || !config.alert) exceeded = false;
}
function renderTrip() {
  const distance = trip.toFixed(1), average = drive > 0 ? Math.round(trip * 3600 / drive) : '—';
  const minutes = Math.floor(drive / 60);
  const time = minutes >= 60 ? `${Math.floor(minutes / 60)}h ${minutes % 60}m` : `${String(minutes).padStart(2, '0')}:${String(Math.floor(drive % 60)).padStart(2, '0')}`;
  $('trip').textContent = $('widget-distance').textContent = distance;
  $('drive').textContent = $('widget-drive').textContent = time;
  $('average').textContent = average;
  $('widget-average').textContent = average === '—' ? average : `${average} km/h`;
}
function appWidget(id) {
  const [destination, glyph, label, , hue, url] = appWidgets.get(id);
  const tag = url ? 'a' : 'button';
  const action = url ? `href="${url}" target="_blank" rel="noopener noreferrer"` : `type="button" data-panel="${destination}"`;
  return `<${tag} class="quick-widget app-widget widget" data-widget="${id}" aria-label="Open ${label}" ${action}>
    <span class="widget-kicker eyebrow">APP SHORTCUT ${icon('chevron')}</span>
    <span class="app-quick-info"><span class="apps-entry-icon ${hue}">${icon(glyph)}</span>
      <span class="app-quick-copy"><b>${label}</b><small>Tap to open</small></span></span></${tag}>`;
}
function renderWidgets() {
  const column = $('drive-widgets');
  column.querySelectorAll('.app-widget').forEach(card => card.remove());
  column.insertAdjacentHTML('beforeend', config.widgets.filter(id => appWidgets.has(id)).map(appWidget).join(''));
  column.hidden = config.widgets.length === 0;
  column.parentElement.classList.toggle('no-widgets', column.hidden);
  const compact = config.widgets.filter(id => id !== 'music');
  const wide = compact.length % 2 ? compact[compact.length - 1] : null;
  for (const card of column.querySelectorAll('[data-widget]')) {
    card.hidden = !config.widgets.includes(card.dataset.widget);
    card.classList.toggle('widget-wide', card.dataset.widget === wide);
  }
}
function renderWidgetOptions() {
  const count = $('widget-count');
  if (!count) return;
  const shown = config.widgets.length, full = shown >= widgetLimit;
  count.textContent = `${shown} / ${widgetLimit} on Home`;
  $('widget-hint').textContent = full ? 'Turn off a card, or replace one when adding an app.'
    : shown === 0 ? 'Add an app or turn on a built-in card.' : 'Add another app or turn on a built-in card.';
  const pinned = config.widgets.filter(id => appWidgets.has(id));
  $('widget-pinned').hidden = pinned.length === 0;
  $('widget-pinned-items').innerHTML = pinned.map(id => {
    const [, glyph, label] = appWidgets.get(id);
    return `<div class="widget-pinned-row"><span class="widget-option-icon">${icon(glyph)}</span>
      <span class="widget-option-copy"><b>${label}</b><small>App shortcut</small></span>
      <button type="button" class="action" aria-label="Remove ${label} widget" data-widget-remove="${id}">Remove</button></div>`;
  }).join('');
  body.querySelectorAll('[data-widget-choice]').forEach(button => {
    const selected = config.widgets.includes(button.dataset.widgetChoice);
    button.setAttribute('aria-checked', String(selected));
    button.disabled = !selected && full;
  });
  body.querySelectorAll('.widget-slots i').forEach((slot, i) => slot.classList.toggle('used', i < shown));
}
function setWidgets(ids) {
  config.widgets = normalizeWidgets(ids);
  save(); renderWidgets(); renderWidgetOptions();
}
function renderWidgetAppPicker() {
  const query = $('widget-app-search').value.trim().toLowerCase();
  const available = [...appWidgets].filter(([id, [, , label, detail]]) =>
    !config.widgets.includes(id) && `${label} ${detail}`.toLowerCase().includes(query));
  $('widget-app-results').innerHTML = available.map(([id, [, glyph, label, detail]]) => `
    <button class="widget-option widget-app-choice" type="button" aria-label="Add ${label}" data-widget-app="${id}">
      <span class="widget-option-icon">${icon(glyph)}</span><span class="widget-option-copy"><b>${label}</b><small>${detail}</small></span>${icon('chevron')}
    </button>`).join('');
  $('widget-app-empty').hidden = available.length !== 0;
  $('widget-app-results').scrollTop = 0;
}
function addWidgetApp(id, replaced) {
  const shown = config.widgets;
  if (!appWidgets.has(id) || shown.includes(id)) return;
  if (replaced) {
    if (!shown.includes(replaced)) return;
    setWidgets(appWidgets.has(replaced) ? shown.map(key => key === replaced ? id : key) : [...shown.filter(key => key !== replaced), id]);
  } else if (shown.length >= widgetLimit) {
    show('widget-replace', id);
    return;
  } else setWidgets([...shown, id]);
  show('widgets');
}
function syncThemeColor() {
  const background = getComputedStyle(document.documentElement).getPropertyValue('--bg').trim();
  document.querySelector('meta[name=theme-color]').content = background;
}
function renderAppearance() {
  const isNight = config.theme === 'night' || (config.theme === 'auto' && demoHeadlights);
  const lamps = config.lampMode === 'on' || (config.lampMode === 'auto' && demoHeadlights);
  document.documentElement.dataset.palette = isNight ? 'night' : 'day';
  syncThemeColor();
  $('vehicle-mode').textContent = isNight ? 'NIGHT MODE' : 'DAYLIGHT';
  consoleView.classList.toggle('lights-on', lamps);
  consoleView.classList.toggle('dial-gauge', config.gaugeStyle === 'dial');
  $('registration-label').textContent = config.registration;
  $('registration-badge').hidden = !config.registration;
  $('photo-edition').hidden = !!config.registration;
  $('night').setAttribute('aria-pressed', String(isNight));
  const nextDisplay = config.theme === 'auto' ? 'night' : config.theme === 'night' ? 'day' : 'auto';
  $('theme-mode').textContent = config.theme;
  $('night').title = `Display: ${config.theme}. Switch to ${nextDisplay}`;
  $('night').setAttribute('aria-label', $('night').title);
  $('night').querySelector('use').setAttribute('href', `${sprite}#${isNight ? 'sun' : 'moon'}`);
  $('lamps').setAttribute('aria-pressed', String(lamps));
  $('light-label').textContent = lamps ? 'ON' : 'OFF';
  $('demo-lights').setAttribute('aria-pressed', String(demoHeadlights));
  $('demo-lights-label').textContent = `DEMO · LIGHTS ${demoHeadlights ? 'ON' : 'OFF'}`;
  renderAppearanceButtons();
}
function renderAppearanceButtons() {
  body.querySelectorAll('[data-theme]').forEach(button => button.setAttribute('aria-pressed', String(button.dataset.theme === config.theme)));
  body.querySelectorAll('[data-lamp-mode]').forEach(button => button.setAttribute('aria-pressed', String(button.dataset.lampMode === config.lampMode)));
  body.querySelectorAll('[data-gauge]').forEach(button => button.setAttribute('aria-pressed', String(button.dataset.gauge === config.gaugeStyle)));
}
function toast(message) {
  const bar = $('snackbar');
  bar.textContent = message;
  bar.hidden = false;
  clearTimeout(snackbarTimer);
  snackbarTimer = setTimeout(() => { bar.hidden = true; }, 2600);
}
const dashboardNodes = [...consoleView.querySelectorAll('.topbar,.main-panels,.dock-row')];
function syncDashboardInput() {
  const blocked = !$('apps-page').hidden || !$('maps-page').hidden || !$('welcome').hidden;
  dashboardNodes.forEach(node => { node.inert = blocked; });
}
function greeting(goodbye = false) {
  if (panel.open) panel.close();
  clearTimeout(snackbarTimer);
  $('snackbar').hidden = true;
  const element = $('welcome');
  clearTimeout(welcomeTimer);
  element.classList.remove('active');
  element.classList.toggle('leaving', goodbye);
  $('greeting').textContent = goodbye ? 'GOOD BYE' : 'Welcome';
  element.hidden = false;
  void element.offsetWidth;
  element.classList.add('active');
  syncDashboardInput();
  $('apps-page').inert = $('maps-page').inert = true;
  if (config.powerTones) playCue(goodbye ? 'goodbye.wav' : 'welcome.wav', .80);
  welcomeTimer = setTimeout(() => {
    element.hidden = true;
    element.classList.remove('active');
    $('apps-page').inert = $('maps-page').inert = false;
    syncDashboardInput();
  }, goodbye ? 2880 : 2600);
}
$('brand').addEventListener('click', () => greeting());
$('night').addEventListener('click', () => {
  config.theme = config.theme === 'auto' ? 'night' : config.theme === 'night' ? 'day' : 'auto';
  save(); renderAppearance();
});
$('lamps').addEventListener('click', () => {
  config.lampMode = consoleView.classList.contains('lights-on') ? 'off' : 'on';
  save(); renderAppearance();
});
function simulateHeadlights(on) {
  demoHeadlights = on;
  renderAppearance();
}
$('demo-lights').addEventListener('click', () => simulateHeadlights(!demoHeadlights));

// Tiny original soft-synth loops, generated only if the visitor chooses to play.
let context;
let activeSource;
let musicGain;
let loopStart = 0;
let loopOffset = 0;
let playRequest = 0;
const musicBuffers = new Map();
function audio() {
  const Audio = window.AudioContext || window.webkitAudioContext;
  if (!Audio) return null;
  if (!context) context = new Audio();
  return context;
}
const cue = new Audio();
cue.preload = 'none';
let cueRequest = 0;
function duckMusic(target) {
  if (musicGain) musicGain.gain.setTargetAtTime(target, context.currentTime, .045);
}
function playCue(name, level) {
  const request = ++cueRequest;
  cue.pause();
  cue.src = `/shared/audio/${name}`;
  cue.volume = level;
  duckMusic(.25);
  cue.play().catch(() => { if (request === cueRequest) duckMusic(1); });
}
cue.addEventListener('ended', () => duckMusic(1));
cue.addEventListener('error', () => duckMusic(1));

function loop(ctx, index) {
  if (musicBuffers.has(index)) return musicBuffers.get(index);
  const sampleRate = 22050;
  const step = .48;
  const length = Math.round(sampleRate * step * tracks[index].notes.length);
  const buffer = ctx.createBuffer(1, length, sampleRate);
  const data = buffer.getChannelData(0);
  for (const [j, note] of tracks[index].notes.entries()) {
    const hz = 440 * 2 ** ((note - 69) / 12);
    for (let i = 0; i < sampleRate * 1.4; i++) {
      const t = i / sampleRate;
      const phase = 2 * Math.PI * hz * t;
      const env = Math.min(t * 70, 1) * Math.exp(-3.3 * t) * Math.min((1.4 - t) * 9, 1);
      const p = (Math.round(j * step * sampleRate) + i) % length;
      data[p] += env * (.085 * Math.sin(phase) + .032 * Math.sin(2 * phase) + .022 * Math.sin(phase / 2));
    }
  }
  musicBuffers.set(index, buffer);
  return buffer;
}
async function startMusic() {
  const request = ++playRequest;
  try {
    const ctx = audio();
    if (!ctx) throw new Error('Audio unavailable');
    await ctx.resume();
    if (request !== playRequest || activeSource) return;
    const source = ctx.createBufferSource();
    source.buffer = loop(ctx, config.track);
    source.loop = true;
    if (!musicGain) {
      musicGain = ctx.createGain();
      musicGain.gain.value = cue.paused ? 1 : .25;
      musicGain.connect(ctx.destination);
    }
    source.connect(musicGain);
    loopStart = ctx.currentTime;
    source.start(loopStart, loopOffset);
    activeSource = source;
    renderTrack();
  } catch { toast('Audio is not available in this browser.'); }
}
function stopMusic(rememberOffset = true) {
  ++playRequest;
  if (activeSource) {
    if (rememberOffset) loopOffset = (loopOffset + context.currentTime - loopStart) % activeSource.buffer.duration;
    activeSource.stop(); activeSource.disconnect(); activeSource = null;
  }
  if (!rememberOffset) loopOffset = 0;
  renderTrack();
}
function toggleMusic() { if (activeSource) stopMusic(); else startMusic(); }
function chooseTrack(index, forcePlay = !!activeSource) {
  stopMusic(false);
  config.track = (index + tracks.length) % tracks.length;
  save(); renderTrack();
  if (forcePlay) startMusic();
}
function renderTrack() {
  const track = tracks[config.track];
  $('track').textContent = track.name;
  $('artist').textContent = track.artist;
  $('art').style.filter = `hue-rotate(${track.hue}deg)`;
  $('play-icon').setAttribute('href', `${sprite}#${activeSource ? 'pause' : 'play'}`);
  $('play').setAttribute('aria-label', activeSource ? 'Pause' : 'Play');
  body.querySelectorAll('[data-track]').forEach(button => button.setAttribute('aria-current', String(Number(button.dataset.track) === config.track)));
  const playButton = body.querySelector('[data-action="play"]');
  if (playButton) playButton.textContent = activeSource ? 'Pause preview' : 'Play preview';
}
$('play').addEventListener('click', toggleMusic);
$('previous').addEventListener('click', () => chooseTrack(config.track - 1));
$('next').addEventListener('click', () => chooseTrack(config.track + 1));

const panels = {
  widgets: ['DASHBOARD / PERSONALIZE', 'Widgets'],
  'widget-apps': ['WIDGETS / SAMPLE APPS', 'Add app'],
  'widget-replace': ['WIDGETS / HOME IS FULL', 'Replace a widget'],
  gps: ['SIMULATED GPS', 'GPS Status'],
  settings: ['SIMULATOR CONTROLS', 'Drive settings'],
  lighting: ['FACTORY DIMMER / BROWSER DEMO', 'Headlight sync'],
  trips: ['DRIVE LOG / SAMPLE', 'This trip'],
  'bt-audio': ['ANDROID SHORTCUT', 'BT Audio'],
  music: ['VEZEL SESSIONS', 'Now playing'],
  phone: ['ANDROID SHORTCUT', 'Phone'],
  radio: ['ANDROID SHORTCUT', 'Radio'],
  weather: ['SIMULATED WEATHER', 'Colombo'],
};
function show(name, widgetApp) {
  if (name === 'home') { if (panel.open) panel.close(); return; }
  if (name === 'apps' || name === 'maps') { openPage(name); return; }
  if (!(name in panels)) return;
  panel.dataset.page = name;
  $('panel-kicker').textContent = panels[name][0];
  $('panel-title').textContent = panels[name][1];
  switch (name) {
    case 'settings':
      body.innerHTML = `<p class="panel-note">Try the console here with sample data. The Android app uses your head unit’s GPS, notifications and installed apps.</p>
        <div class="dashboard-settings-links">
          <button class="lighting-card" type="button" data-panel="widgets">${icon('apps')}<span><small class="eyebrow">HOME SCREEN · ${config.widgets.length} OF ${widgetLimit}</small><b>Widgets</b></span>${icon('chevron')}</button>
          <button class="lighting-card" type="button" data-panel="lighting">${icon('headlights')}<span><small class="eyebrow">FACTORY DIMMER</small><b>Headlight sync</b></span>${icon('chevron')}</button>
        </div>
        <section class="panel-section"><div class="setting-caption">Speed display</div><div class="segmented" aria-label="Speed display">${[['large', 'Large number'], ['dial', 'Metallic dial']].map(([value, label]) => `<button type="button" data-gauge="${value}" aria-pressed="${config.gaugeStyle === value}">${label}</button>`).join('')}</div></section>
        <form class="panel-section" id="registration-form"><label for="registration-input">Registration label (optional)</label><div class="registration-field"><input type="text" id="registration-input" maxlength="32" autocomplete="off" autocapitalize="characters" spellcheck="false" placeholder="e.g. WP ABC 0123"><button type="submit" class="action">Save</button></div></form>
        <section class="panel-section"><div class="setting-caption">Dashboard colors</div><div class="segmented" aria-label="Dashboard colors">${['auto', 'day', 'night'].map(mode => `<button type="button" data-theme="${mode}" aria-pressed="${config.theme === mode}">${mode.charAt(0).toUpperCase() + mode.slice(1)}</button>`).join('')}</div></section>
        <section class="panel-section"><div class="setting-caption">Lights on the car photo</div><div class="segmented" aria-label="Photo lights">${['auto', 'on', 'off'].map(mode => `<button type="button" data-lamp-mode="${mode}" aria-pressed="${config.lampMode === mode}">${mode.charAt(0).toUpperCase() + mode.slice(1)}</button>`).join('')}</div></section>
        <section class="panel-section"><label for="limit">Speed alert <output id="limit-value">${config.limit} km/h</output></label><input type="range" id="limit" min="20" max="140" value="${config.limit}"><label class="check-row" for="alert">Speak when the limit is reached<input type="checkbox" id="alert" ${config.alert ? 'checked' : ''}></label></section>
        <section class="panel-section"><label for="demo-speed">Simulated GPS speed <output id="speed-value">${demoSpeed} km/h</output></label><input type="range" id="demo-speed" min="0" max="${gaugeMax}" value="${demoSpeed}"></section>
        <div class="actions"><button type="button" class="action" data-action="warning">Preview warning voice</button><button type="button" class="action" data-action="reset">Reset trip</button><a id="apk" class="action primary" href="${apkUrl}" data-apk download hidden>${icon('download')} Android APK</a></div>
        <section class="panel-section">
          <div class="setting-caption">Startup voice</div>
          <p class="panel-note">On Android, the English and Sinhala recording plays once, 30 seconds after the launcher opens on reboot or detects deep sleep using Android's clocks. No ignition setup is needed. This browser preview plays the recording immediately; it does not simulate a reboot or change device volume.</p>
          <div class="actions"><button type="button" class="action" data-action="startup-voice">Preview startup announcement</button></div>
        </section>
        <section class="panel-section">
          <div class="setting-caption">Welcome &amp; Good Bye</div>
          <label class="check-row" for="power-tones">Welcome and Good Bye tones<input id="power-tones" type="checkbox" ${config.powerTones ? 'checked' : ''}></label>
          <div class="actions"><button type="button" class="action" data-action="startup">Preview Welcome</button><button type="button" class="action" data-action="goodbye">Preview Good Bye</button></div>
        </section><p id="apk-missing" class="panel-note" hidden>The APK is not available yet. Build it from the Android project to enable the download.</p>`;
      updateApkLinks();
      checkApk();
      const registration = $('registration-input');
      registration.value = config.registration;
      registration.addEventListener('input', () => registration.setCustomValidity(''));
      $('registration-form').addEventListener('submit', event => {
        event.preventDefault();
        const label = normalizeRegistration(registration.value);
        if (registration.value.trim() && !label) {
          registration.setCustomValidity('Use two blocks and an optional province, e.g. WP ABC 0123.');
          registration.reportValidity();
          return;
        }
        config.registration = label;
        registration.value = label;
        save(); renderAppearance(); toast(label ? 'Registration label saved.' : 'Registration label hidden.');
      });
      $('limit').addEventListener('input', e => { config.limit = Number(e.target.value); $('limit-value').textContent = `${config.limit} km/h`; save(); renderGauge(true); });
      $('alert').addEventListener('change', e => {
        config.alert = e.target.checked;
        if (!config.alert && cue.src.endsWith('speed-warning.mp3')) { cue.pause(); duckMusic(1); }
        save(); renderGauge(true);
      });
      $('power-tones').addEventListener('change', e => { config.powerTones = e.target.checked; save(); });
      $('demo-speed').addEventListener('input', e => { demoSpeed = Number(e.target.value); $('speed-value').textContent = `${demoSpeed} km/h`; renderGauge(true); });
      break;
    case 'trips':
      body.innerHTML = `<div class="trip-summary"><span><small class="eyebrow">DISTANCE</small>${$('trip').textContent} km</span><span><small class="eyebrow">DRIVE TIME</small>${$('drive').textContent}</span><span><small class="eyebrow">MOVING AVG</small>${$('average').textContent} km/h</span></div><p class="panel-note">Simulated totals. On Android, these figures come from the same GPS trip tracker used while other apps are open.</p><div class="actions"><button class="action" type="button" data-action="reset">Reset sample trip</button></div>`;
      break;
    case 'widgets':
      body.innerHTML = `<p class="panel-note">Show up to ${widgetLimit} cards on Home. Changes save automatically.</p>
        <div class="widget-capacity"><div><div class="widget-count-line"><b id="widget-count" aria-live="polite"></b><span class="widget-slots" aria-hidden="true">${'<i></i>'.repeat(widgetLimit)}</span></div><small id="widget-hint"></small></div>
          <button class="action primary widget-add" type="button" data-panel="widget-apps"><span aria-hidden="true">+</span> Add app</button></div>
        <section id="widget-pinned" hidden><h3 class="eyebrow">Pinned apps</h3><div id="widget-pinned-items"></div></section>
        <div class="widget-options" role="group" aria-label="Built-in dashboard widgets">${widgetCatalog.map(([id, label, detail, glyph]) => `
          <button class="widget-option" type="button" role="switch" aria-label="${label}" aria-describedby="widget-detail-${id}" aria-checked="false" data-widget-choice="${id}">
            <span class="widget-option-icon">${icon(glyph)}</span><span class="widget-option-copy"><b>${label}</b><small id="widget-detail-${id}">${detail}</small></span><span class="widget-switch" aria-hidden="true"></span>
          </button>`).join('')}</div>
        <div class="actions"><button class="action" type="button" data-panel="settings">Back to settings</button><button class="action" type="button" data-action="widgets-default">Restore default widgets</button></div>`;
      renderWidgetOptions();
      break;
    case 'widget-apps':
      body.innerHTML = `<p class="panel-note">Pick a sample app to pin a shortcut. On Android, this list shows apps installed on your head unit.</p>
        <label class="widget-app-search">${icon('search')}<input type="search" id="widget-app-search" autocomplete="off" aria-label="Find an app" placeholder="Find an app"></label>
        <div class="widget-options widget-app-results" role="group" aria-label="Apps you can add" id="widget-app-results"></div>
        <p class="panel-note" id="widget-app-empty" role="status" hidden>No other apps match your search.</p>
        <div class="actions"><button class="action" type="button" data-panel="widgets">Back to widgets</button></div>`;
      $('widget-app-search').addEventListener('input', renderWidgetAppPicker);
      renderWidgetAppPicker();
      break;
    case 'widget-replace': {
      const app = appWidgets.get(widgetApp);
      if (!app) { show('widgets'); return; }
      body.innerHTML = `<p class="panel-note">Home is full. Choose a card to replace with <strong>${app[2]}</strong>.</p>
        <div class="widget-options" role="group" aria-label="Widgets currently on Home">${config.widgets.map(id => {
          const pinned = appWidgets.get(id);
          const [, label, detail, glyph] = pinned ? [id, pinned[2], 'App shortcut', pinned[1]] : widgetCatalog.find(entry => entry[0] === id);
          return `<button class="widget-option widget-app-choice" type="button" aria-label="Replace ${label}" data-widget-app="${widgetApp}" data-widget-replace="${id}">
            <span class="widget-option-icon">${icon(glyph)}</span><span class="widget-option-copy"><b>${label}</b><small>${detail}</small></span>${icon('chevron')}
          </button>`;
        }).join('')}</div>
        <div class="actions"><button class="action" type="button" data-panel="widget-apps">Back to apps</button></div>`;
      break;
    }
    case 'gps':
      body.innerHTML = `<p class="panel-note">This preview does not read your device location. On the head unit, the GPS Status card shows whether location is enabled and a fix is ready. Tap it to check GPS or set up precise location.</p>
        <div class="actions"><button class="action" type="button" data-panel="settings">Open simulator settings</button></div>`;
      break;
    case 'lighting':
      body.innerHTML = `<p class="panel-note">In Auto, the simulated light switch changes both the photo and the day/night palette, without touching your screen brightness.</p>
        <div class="lighting-sample"><div class="lighting-sample-header">${icon('headlights')}<div><span class="eyebrow">SIMULATED CAR LIGHT SWITCH</span><b>${demoHeadlights ? 'Parking lights on' : 'Lights off'}</b></div></div>
          <div class="segmented" aria-label="Simulate vehicle lights"><button type="button" data-sim-lights="off" aria-pressed="${!demoHeadlights}">Lights off</button><button type="button" data-sim-lights="on" aria-pressed="${demoHeadlights}">Parking lights on</button></div></div>
        <section class="panel-section lighting-setup"><div class="setting-caption">On your head unit · While parked</div>
          <ol><li>Keep the factory dimmer enabled.</li><li>With the lights off, choose <b>Capture lights OFF</b>.</li><li>Turn the lights on, wait for the screen to dim, then choose <b>Capture lights ON &amp; save</b>.</li></ol>
          <small>If readings stay the same, the backlight can still dim, but the photo needs another signal.</small>
          ${config.theme !== 'auto' || config.lampMode !== 'auto' ? '<button type="button" class="action" data-action="restore-lighting">Restore Auto for colors and photo</button>' : ''}
        </section>`;
      break;
    case 'bt-audio':
      body.innerHTML = `<div class="panel-summary">${icon('bluetooth')}<span><b>Bluetooth music</b><small>HEAD UNIT APP SHORTCUT</small></span></div>
        <p class="panel-note">On Android, BT Audio opens the head unit’s Bluetooth music app. If it isn’t detected, select the app on the first tap or from Settings → App shortcuts → BT Audio.</p>
        <p class="panel-note">Pair your phone in the head unit’s Bluetooth app. The browser simulator can’t access your paired devices.</p>`;
      break;
    case 'music':
      body.innerHTML = `<p class="panel-note">Three short, original sample loops for the browser preview. The Android launcher displays your real player’s title, artist and album art.</p><div class="track-list">${tracks.map((track, i) => `<button class="track-row" type="button" data-track="${i}">${icon('music')}<span><b>${track.name}</b><small>${track.artist}</small></span></button>`).join('')}</div><div class="actions"><button class="action primary" type="button" data-action="play">Play preview</button></div>`;
      renderTrack();
      break;
    case 'phone':
    case 'radio':
      body.innerHTML = `<p class="panel-note">The browser can’t access your head unit’s ${name === 'radio' ? 'FM tuner' : 'Bluetooth dialer'}. In the Android launcher, you can assign an installed ${name === 'radio' ? 'Radio' : 'Phone'} app to this shortcut.</p><div class="actions"><button class="action" type="button" data-panel="apps">Browse shortcuts ${icon('chevron')}</button></div>`;
      break;
    case 'weather':
      body.innerHTML = `<div class="panel-summary">${icon('weather')}<span><b>27° · Partly cloudy</b><small>COLOMBO, SRI LANKA</small></span></div><p class="panel-note">Example conditions. On Android, the launcher checks Open-Meteo using your approximate location when you’re online.</p>`;
      break;
  }
  if (!panel.open) panel.showModal();
  $('panel-close').focus();
  panel.scrollTop = 0;
}
document.addEventListener('click', e => {
  const button = e.target.closest('[data-panel],[data-theme],[data-lamp-mode],[data-sim-lights],[data-gauge],[data-track],[data-widget-choice],[data-widget-app],[data-widget-remove],[data-action]');
  if (!button) return;
  const data = button.dataset;
  if (data.panel) show(data.panel);
  if (data.theme) { config.theme = data.theme; save(); renderAppearance(); }
  if (data.lampMode) { config.lampMode = data.lampMode; save(); renderAppearance(); }
  if (data.simLights) { simulateHeadlights(data.simLights === 'on'); panel.close(); }
  if (data.gauge) { config.gaugeStyle = data.gauge; save(); renderAppearance(); }
  if (data.track !== undefined) chooseTrack(Number(data.track), true);
  if (data.widgetChoice) {
    const id = data.widgetChoice;
    if (config.widgets.includes(id)) setWidgets(config.widgets.filter(widget => widget !== id));
    else if (config.widgets.length < widgetLimit) setWidgets([...config.widgets, id]);
  }
  if (data.widgetApp) addWidgetApp(data.widgetApp, data.widgetReplace);
  if (data.widgetRemove) {
    setWidgets(config.widgets.filter(id => id !== data.widgetRemove));
    body.querySelector('.widget-add')?.focus();
  }
  if (data.action === 'widgets-default') setWidgets(defaultWidgets);
  if (data.action === 'restore-lighting') {
    config.theme = config.lampMode = 'auto';
    save(); renderAppearance(); show('lighting');
  }
  if (data.action === 'startup-voice') playCue('startup-announcement.wav', .86);
  if (data.action === 'startup') greeting();
  if (data.action === 'goodbye') greeting(true);
  if (data.action === 'warning') playCue('speed-warning.mp3', .82);
  if (data.action === 'play') toggleMusic();
  if (data.action === 'reset') {
    trip = 0; drive = 0; lastTick = Date.now(); renderTrip(); panel.close(); toast('Trip distance and drive time reset.');
  }
});
function renderApps() {
  const query = $('apps-search').value.trim().toLowerCase();
  const matches = appCatalog.filter(([, , label, detail]) => `${label} ${detail}`.toLowerCase().includes(query));
  $('apps-grid').innerHTML = matches.map(([target, symbol, label, detail, hue, url]) => {
    const contents = `<span class="apps-entry-icon ${hue}">${icon(symbol)}</span><b>${label}</b><small>${detail}</small>`;
    return url ? `<a class="apps-entry" href="${url}" target="_blank" rel="noopener noreferrer">${contents}</a>`
      : `<button class="apps-entry" type="button" data-panel="${target}">${contents}</button>`;
  }).join('');
  $('apps-grid').scrollTop = 0;
  $('apps-count').textContent = `${matches.length} ${matches.length === 1 ? 'APP' : 'APPS'} / A–Z`;
  $('apps-empty').hidden = matches.length > 0;
}
function syncPages(focus = false) {
  const apps = location.hash === '#apps', maps = location.hash === '#maps';
  const switchedFrom = !$('maps-page').hidden ? 'maps' : !$('apps-page').hidden ? 'apps' : '';
  if (apps === !$('apps-page').hidden && maps === !$('maps-page').hidden) return;
  if (panel.open) panel.close();
  $('apps-page').hidden = !apps;
  $('maps-page').hidden = !maps;
  consoleView.classList.toggle('showing-apps', apps);
  consoleView.classList.toggle('showing-maps', maps);
  syncThemeColor();
  syncDashboardInput();
  if (apps) {
    $('apps-search').value = '';
    renderApps();
  }
  if (maps) showMapDemo();
  if (apps || maps) {
    window.scrollTo(0, 0);
    if (focus) $(maps ? 'maps-heading' : 'apps-heading').focus({ preventScroll: true });
  } else if (focus && switchedFrom) document.querySelector(`.dock-button[data-panel="${switchedFrom}"]`).focus({ preventScroll: true });
}
function openPage(name) {
  if (location.hash !== `#${name}`) {
    const method = /^#(maps|apps)$/.test(location.hash) ? 'replaceState' : 'pushState';
    history[method]({ vezelFromDashboard: method === 'pushState' || history.state?.vezelFromDashboard }, '', `#${name}`);
  }
  syncPages(true);
}
function closePage() {
  if (history.state?.vezelFromDashboard) history.back();
  else {
    history.replaceState(null, '', location.pathname + location.search);
    syncPages(true);
  }
}
$('apps-search').addEventListener('input', renderApps);
$('apps-back').addEventListener('click', closePage);
$('maps-back').addEventListener('click', closePage);
window.addEventListener('hashchange', () => syncPages(true));
window.addEventListener('popstate', () => syncPages(true));
document.addEventListener('keydown', event => {
  if (event.key === 'Escape' && (!$('apps-page').hidden || !$('maps-page').hidden) && !panel.open && $('welcome').hidden) closePage();
});
syncPages();
$('panel-close').addEventListener('click', () => panel.close());
panel.addEventListener('click', e => { if (e.target === panel) panel.close(); });
renderAppearance(); renderGauge(); renderTrip(); renderTrack(); renderWidgets();

checkApk();
