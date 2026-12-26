// obd2dash service worker
// Keeps the dashboard working offline (in the car there's usually no internet) and fetches new
// versions in the background whenever there is: the cached page is shown at once, the network copy
// replaces it in the cache, and pages showing an older version are offered a reload.
const CACHE = 'obd2dash-v1';                 // change only when FILES changes
const FILES = ['./', './index.html', './manifest.webmanifest', './icon-192.png', './icon-512.png', './icon-maskable-512.png'];
const META = './__meta.json';                // {checked, updated, hash}
const served = new Map();                    // page (client id) -> hash of the version it was given

self.addEventListener('install', e => {
  e.waitUntil(caches.open(CACHE).then(c => c.addAll(FILES)).then(() => self.skipWaiting()));
});

self.addEventListener('activate', e => {
  e.waitUntil((async () => {
    for (const k of await caches.keys()) if (k !== CACHE) await caches.delete(k);
    await self.clients.claim();
  })());
});

function hashOf(text) {                      // FNV-1a, enough to tell versions apart
  let h = 0x811c9dc5;
  for (let i = 0; i < text.length; i++) { h ^= text.charCodeAt(i); h = Math.imul(h, 0x01000193); }
  return (h >>> 0).toString(16);
}

self.addEventListener('fetch', e => {
  const req = e.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (url.origin !== location.origin) return;          // anything else goes straight to the network
  const isPage = req.mode === 'navigate' || url.pathname.endsWith('/') || url.pathname.endsWith('/index.html');
  if (isPage) { e.respondWith(pageResponse(e)); return; }
  e.respondWith(caches.match(req, {ignoreSearch: true}).then(r => r || fetch(req)));
});

const htmlResponse = text => new Response(text, {headers: {'Content-Type': 'text/html; charset=utf-8'}});

async function pageResponse(e) {
  const cache = await caches.open(CACHE);
  const cached = await cache.match('./index.html');
  if (cached) {                                        // offline-first: instant, works without internet
    const text = await cached.text();
    if (e.resultingClientId) served.set(e.resultingClientId, hashOf(text));
    e.waitUntil(refreshPage(cache).catch(() => {}));
    return htmlResponse(text);
  }
  const res = await refreshPage(cache).catch(() => null);
  const now = await cache.match('./index.html');
  if (now) {
    const text = await now.text();
    if (e.resultingClientId) served.set(e.resultingClientId, hashOf(text));
    return htmlResponse(text);
  }
  return fetch(e.request);
}

let running = null;                                    // one refresh at a time
function refreshPage(cache) {
  if (!running) running = doRefresh(cache).finally(() => { running = null; });
  return running;
}

async function readMeta(cache) {
  let meta = {};
  try { const r = await cache.match(META); if (r) meta = await r.json(); } catch (e) { }
  if (!meta.hash) { const p = await cache.match('./index.html'); if (p) meta.hash = hashOf(await p.text()); }
  return meta;
}

/** Fetches index.html; stores it if it's a complete dashboard. Resolves to {changed, ...meta}, or null. */
async function doRefresh(cache) {
  cache = cache || await caches.open(CACHE);
  const r = await fetch('./index.html', {cache: 'no-store'});
  if (!r.ok) return null;
  const text = await r.text();
  if (!text.includes('wifiTransport') || !text.includes('</html>')) return null;   // never cache a broken page
  const meta = await readMeta(cache), hash = hashOf(text);
  const changed = !!meta.hash && meta.hash !== hash;
  meta.checked = Date.now();
  if (changed || !meta.hash) {
    await cache.put('./index.html', htmlResponse(text));
    await cache.put('./', htmlResponse(text));
    if (changed || !meta.updated) meta.updated = Date.now();
    meta.hash = hash;
  }
  await cache.put(META, new Response(JSON.stringify(meta), {headers: {'Content-Type': 'application/json'}}));
  if (changed) {
    for (const c of await self.clients.matchAll({type: 'window'}))
      if (served.get(c.id) !== hash) c.postMessage({type: 'dashboard-updated', ...meta});
  }
  return {changed, ...meta};
}

// Messages from the page: {type:'status'} → versions, and whether this page shows an older one; {type:'check'} → check now
self.addEventListener('message', e => {
  const m = e.data || {}, src = e.source, reply = msg => src && src.postMessage(msg);
  const stale = meta => !!(src && served.has(src.id) && meta.hash && served.get(src.id) !== meta.hash);
  if (m.type === 'status') e.waitUntil(caches.open(CACHE).then(readMeta).then(meta => reply({type: 'status', stale: stale(meta), ...meta})));
  if (m.type === 'check') e.waitUntil(refreshPage().then(
    res => reply(res ? {type: 'check-result', ok: true, stale: stale(res), ...res} : {type: 'check-result', ok: false}),
    () => reply({type: 'check-result', ok: false, offline: true})));
});
