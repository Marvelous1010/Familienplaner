/* Familienplaner · Offline-Speicher & Mitteilungen · Version 1.44.0 · Stand 25.12.2026 14:15 */
const V = '1.44.0', C = 'fp-' + V;
const SHELL = ['./', './index.html', './manifest.webmanifest', './icon-192.png', './icon-512.png', './apple-touch-icon.png'];
self.addEventListener('install', e => { e.waitUntil(caches.open(C).then(c => c.addAll(SHELL)).then(() => self.skipWaiting())); });
self.addEventListener('activate', e => { e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => (k.startsWith('fp-') && k !== C) || k === 'tierfotos-1').map(k => caches.delete(k)))).then(() => self.clients.claim())); });
/* Fremde, unveränderliche Dateien: einmal laden, dann aus dem Gerät – auch wenn die fremde Seite gerade nicht erreichbar ist.
   Geht dabei irgendetwas schief (Speicher gesperrt oder voll, Abruf abgelehnt), läuft die Anfrage wie ohne diesen Speicher. */
const keep = (name, r) => caches.open(name).then(c => c.match(r.url).then(x => x || fetch(r.url, { mode: 'cors', credentials: 'omit' }).then(res => {
  if (res.ok) { try { c.put(r.url, res.clone()).catch(() => { }); } catch (x) { } } return res; }))).catch(() => fetch(r));
self.addEventListener('fetch', e => {
  const r = e.request, u = new URL(r.url);
  /* Bilder der Fabelwesen und Welten (eigene Zeichnungen, Prüfzahl im Namen – ändert sich ein Bild, heißt es anders): bleiben im Gerät, auch über neue Fassungen der App hinweg */
  if (r.method === 'GET' && u.origin === location.origin && /\/(fw|sz|szt)-[a-z0-9-]+\.[0-9a-f]{8}\.(svg|json|jpg)$/.test(u.pathname)) { e.respondWith(keep('tierwelt-1', r)); return; }
  /* Abspieler für die Kameras (feste Version, zwei Quellen): bleibt im Gerät, damit die Kameras auch laufen, wenn die Quelle ausfällt */
  if (r.method === 'GET' && (u.hostname === 'cdn.jsdelivr.net' || u.hostname === 'unpkg.com') && /\/ezuikit-js@\d/.test(u.pathname)) { e.respondWith(keep('kamera-1', r)); return; }
  if (r.method !== 'GET' || u.origin !== location.origin) return;
  if (u.pathname.endsWith('version.json')) return;
  if (r.mode === 'navigate' || u.pathname.endsWith('/') || u.pathname.endsWith('/index.html')) {
    e.respondWith(fetch(r, { cache: 'no-cache' }).then(res => { if (res.ok) { const cp = res.clone(); caches.open(C).then(c => c.put('./index.html', cp)); } return res; })
      .catch(() => caches.match('./index.html', { ignoreSearch: true }).then(x => x || caches.match('./', { ignoreSearch: true }))));
    return;
  }
  e.respondWith(caches.match(r, { ignoreSearch: true }).then(x => x || fetch(r).then(res => { if (res.ok) { const cp = res.clone(); caches.open(C).then(c => c.put(r, cp)); } return res; })));
});
self.addEventListener('push', e => {
  let d = {}; try { d = e.data ? e.data.json() : {}; } catch (x) { d = { t: 'Familienplaner', b: e.data ? e.data.text() : '' }; }
  /* anzeigen und der offenen App Bescheid geben (für „Test senden“: kam die Mitteilung auf dem Gerät an?) */
  e.waitUntil(Promise.all([
    self.registration.showNotification(d.t || 'Familienplaner', { body: d.b || '', tag: d.tag || undefined, renotify: !!d.tag, icon: 'icon-192.png', badge: 'icon-192.png', data: { url: d.url || './' } }),
    self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then(l => l.forEach(c => { try { c.postMessage({ fp: 'push', t: d.t || '', tag: d.tag || '' }); } catch (x) { } })).catch(() => { })
  ]));
});
self.addEventListener('notificationclick', e => {
  e.notification.close();
  const tag = e.notification.tag || '', url = (e.notification.data && e.notification.data.url) || './';
  /* offene App nach vorn holen und ihr sagen, welche Mitteilung angetippt wurde (Haustür → Kamera zeigen); sonst mit der Adresse der Mitteilung öffnen */
  e.waitUntil(self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then(l => { for (const c of l) if ('focus' in c) { try { c.postMessage({ fp: 'nclick', tag, url }); } catch (x) { } return c.focus(); } return self.clients.openWindow(url); }));
});
