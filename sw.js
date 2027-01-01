/* Familienplaner · Offline-Speicher & Mitteilungen · Version 2.32.0 · Stand 02.01.2027 00:52 */
const V = '2.32.0', C = 'fp-' + V, POST = 'post-1';
const SHELL = ['./index.html', './manifest.webmanifest', './icon-192.png', './icon-512.png', './apple-touch-icon.png'];
self.addEventListener('install', e => { e.waitUntil(caches.open(C).then(c => c.addAll(SHELL.map(u => new Request(u, { cache: 'no-cache' })))).then(() => self.skipWaiting())); });
self.addEventListener('activate', e => { e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => (k.startsWith('fp-') && k !== C) || k === 'tierfotos-1').map(k => caches.delete(k)))).then(() => self.clients.claim())); });
/* Fremde, unveränderliche Dateien: einmal laden, dann aus dem Gerät – auch wenn die fremde Seite gerade nicht erreichbar ist.
   Geht dabei irgendetwas schief (Speicher gesperrt oder voll, Abruf abgelehnt), läuft die Anfrage wie ohne diesen Speicher. */
const keep = (name, r) => caches.open(name).then(c => c.match(r.url).then(x => x || fetch(r.url, { mode: 'cors', credentials: 'omit' }).then(res => {
  if (res.ok) { try { c.put(r.url, res.clone()).catch(() => { }); } catch (x) { } } return res; }))).catch(() => fetch(r));
/* Letzte Anruf-Mitteilung auf diesem Gerät: { id, t: Text, at } – oder { zu: 1 }, wenn der Anruf vorbei ist. Die App liest das selbst nach (Ruf.post), denn das iPhone meldet der laufenden App weder,
   dass eine Mitteilung kam, noch dass sie angetippt wurde (WebKit 268797). */
const merk = o => caches.open(POST).then(c => c.put('./ruf-post', new Response(JSON.stringify(o), { headers: { 'Content-Type': 'application/json' } }))).catch(() => { });
const klingelt = () => caches.open(POST).then(c => c.match('./ruf-post')).then(r => r ? r.json() : null).then(o => !!o && !o.zu && Math.abs(Date.now() - o.at) < 60000).catch(() => false);
/* Die Seite selbst: sonst immer frisch aus dem Netz. Ist das Netz lahm oder antwortet der Server mit einem Fehler, startet nach 4 Sekunden die gemerkte Fassung – die neue lädt im Hintergrund zu Ende
   und gilt ab dem nächsten Start. Ruft gerade jemand an, zählt jede Sekunde: dann sofort die gemerkte. */
async function seite(e, u) {
  const r = e.request, da = await caches.match('./index.html', { ignoreSearch: true }).then(x => x || caches.match('./', { ignoreSearch: true })).catch(() => null);
  const netz = () => fetch(r, { cache: 'no-cache' }).then(async res => { if (res.ok && /html/.test(res.headers.get('content-type') || '')) { const cp = res.clone(); try { const c = await caches.open(C); await c.put('./index.html', cp); } catch (x) { } } return res; });
  if (!da) return netz();
  if (u.searchParams.has('ruf') || await klingelt()) return da;
  const n = netz().then(res => { if (!res.ok && res.type !== 'opaqueredirect') throw new Error('HTTP ' + res.status); return res; });
  try { e.waitUntil(n.catch(() => { })); } catch (x) { }
  return Promise.race([n, new Promise(z => setTimeout(() => z(da), 4000))]).catch(() => da);
}
self.addEventListener('fetch', e => {
  const r = e.request, u = new URL(r.url);
  /* Bilder der Fabelwesen und Welten (eigene Zeichnungen, Prüfzahl im Namen – ändert sich ein Bild, heißt es anders): bleiben im Gerät, auch über neue Fassungen der App hinweg */
  if (r.method === 'GET' && u.origin === location.origin && /\/(fw|sz|szt|zn|ks|fest|kh)-[a-z0-9-]+\.[0-9a-f]{8}\.(svg|json|jpg|bin|woff)$/.test(u.pathname)) { e.respondWith(keep('tierwelt-1', r)); return; }
  /* Abspieler für die Kameras (feste Version, zwei Quellen): bleibt im Gerät, damit die Kameras auch laufen, wenn die Quelle ausfällt */
  if (r.method === 'GET' && (u.hostname === 'cdn.jsdelivr.net' || u.hostname === 'unpkg.com') && /\/ezuikit-js@\d/.test(u.pathname)) { e.respondWith(keep('kamera-1', r)); return; }
  if (r.method !== 'GET' || u.origin !== location.origin) return;
  if (/version\.json$|\.apk$/.test(u.pathname)) return;      // die App fürs Tablet lädt der Browser selbst herunter – sie darf nie als „die Seite“ gemerkt werden
  if (r.mode === 'navigate' || u.pathname.endsWith('/') || u.pathname.endsWith('/index.html')) {
    e.respondWith(seite(e, u));
    return;
  }
  e.respondWith(caches.match(r, { ignoreSearch: true }).then(x => x || fetch(r).then(res => { if (res.ok) { const cp = res.clone(); caches.open(C).then(c => c.put(r, cp)); } return res; })));
});
/* Android und Rechner: Nach einer Anruf-Mitteilung klingelt das Gerät selbst noch ein paarmal nach. So braucht ein Anruf nur halb so viele Mitteilungen, und es klingelt weiter, wenn Android die
   folgenden zurückhält (für Apps, die selten offen sind, lässt es am Tag nur wenige eilige durch). Die Zeiten liegen so, dass eine pünktliche nächste Mitteilung (alle 8 Sekunden) die Runde ablöst.
   Schluss ist, wenn der Anruf vorbei ist, die Mitteilung angetippt oder weggewischt wurde, die App sichtbar ist oder selbst mit einer Mitteilung klingelt, oder das Gerät zwischendurch geschlafen hat.
   Die lange Runde gibt es nur, wenn der Anrufer sagt, dass dies das einzige Gerät der Person ist (&e=1): Sonst klingelte ein zweites Gerät noch lange weiter, nachdem am ersten angenommen wurde. */
let runde = 0;
const NACH = [4000, 9000, 13000, 17000];
const rufStand = () => caches.open(POST).then(c => c.match('./ruf-post')).then(r => r ? r.json() : null).catch(() => null);
const nachklingeln = async (id, t, o, lang) => {
  const my = ++runde, t0 = Date.now(); let war = 0, p = await rufStand(); if (!p || p.zu || p.id !== id) return;
  for (const ms of lang ? NACH : NACH.slice(0, 1)) {
    await new Promise(z => setTimeout(z, ms - war)); war = ms;
    if (my !== runde || Date.now() - t0 > ms + 2500) return;
    p = await rufStand(); if (!p || p.zu || p.id !== id) return;
    const l = await self.registration.getNotifications({ tag: 'ruf' }).catch(() => []); if (!l.length || l.some(n => n.data && n.data.hier)) return;
    const w = await self.clients.matchAll({ type: 'window', includeUncontrolled: true }).catch(() => []); if (w.some(c => c.visibilityState === 'visible')) return;
    try { await self.registration.showNotification(t, o); } catch (x) { return; }
  }
};
self.addEventListener('push', e => {
  let d = {}; try { d = e.data ? e.data.json() : {}; } catch (x) { d = { t: 'Familienplaner', b: e.data ? e.data.text() : '' }; }
  /* anzeigen und der offenen App Bescheid geben (für „Test senden“: kam die Mitteilung auf dem Gerät an?) */
  const bild = /[?&]o=1\b/.test(d.url || '') ? 'i-oma-192.png' : 'icon-192.png';      // auf Omas Handy trägt die Mitteilung das Zeichen von ihrem Startbildschirm
  const o = { body: d.b || '', tag: d.tag || undefined, renotify: !!d.tag, icon: bild, badge: bild, data: { url: d.url || './', tag: d.tag || '', at: Date.now() } };
  /* Anruf: Die Mitteilung kommt ein paarmal wieder, damit es wie Klingeln ist. Android wiederholt Ton und Vibration von selbst (renotify). Das iPhone nicht: Dort bekommt jede
     ein eigenes Etikett – und die vorige verschwindet, sobald die neue da ist. */
  let weg = null, gemerkt = null, nach = null;
  if (d.tag === 'ruf') {
    const id = (/[?]ruf=(\w+)/.exec(d.url || '') || [])[1]; gemerkt = merk(id ? { id, t: d.t || '', at: Date.now() } : { zu: 1, at: Date.now() });
    if (/[?]ruf=/.test(d.url || '')) { o.requireInteraction = true; o.vibrate = [500, 250, 500, 250, 500]; }
    if (/iPhone|iPad|iPod/.test(navigator.userAgent) || (/Macintosh/.test(navigator.userAgent) && !/Chrome|Firefox/.test(navigator.userAgent))) {
      o.tag = 'ruf-' + Date.now();
      weg = () => self.registration.getNotifications().then(l => l.forEach(n => { if (/^ruf/.test(n.tag || '') && n.tag !== o.tag) n.close(); })).catch(() => { });
    } else if (id && /[?]ruf=/.test(d.url || '')) nach = () => nachklingeln(id, d.t || 'Familienplaner', o, /[?&]e=1\b/.test(d.url)); else runde++;
  }
  const zeig = self.registration.showNotification(d.t || 'Familienplaner', o);
  e.waitUntil(Promise.all([
    weg ? zeig.then(weg) : nach ? Promise.all([zeig, gemerkt]).then(nach) : zeig, gemerkt,
    self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then(l => l.forEach(c => { try { c.postMessage({ fp: 'push', t: d.t || '', tag: d.tag || '', url: d.url || '' }); } catch (x) { } })).catch(() => { })
  ]));
});
self.addEventListener('notificationclick', e => {
  e.notification.close();
  const d = e.notification.data || {}, tag = d.tag || e.notification.tag || '', t = e.notification.title || '', url = new URL(d.url || './', self.registration.scope || location.href).href;
  /* offene App nach vorn holen und ihr sagen, welche Mitteilung angetippt wurde (Haustür → Kamera zeigen). Lässt sie sich nicht holen (am iPhone schlägt das manchmal fehl) oder ist keine offen:
     mit der Adresse der Mitteilung öffnen */
  e.waitUntil(self.clients.matchAll({ type: 'window', includeUncontrolled: true }).catch(() => []).then(async l => {
    const vorn = c => (c.focused ? 0 : c.visibilityState === 'visible' ? 1 : 2);
    for (const c of [...l].sort((a, b) => vorn(a) - vorn(b))) if ('focus' in c) { const sag = () => { try { c.postMessage({ fp: 'nclick', tag, url, t }); } catch (x) { } }; sag(); try { if (await Promise.race([c.focus().then(() => 1), new Promise(z => setTimeout(z, 1500))])) return; } catch (x) { } }
    return self.clients.openWindow(url);
  }));
});
