// bivaydi service worker: uygulama kabuğu önbelleği + Web Push bildirimleri.
// API (/api), WebSocket (/ws) ve harita döşemeleri önbelleğe alınmaz; araç verisi/görüntüsü cihazda da saklanmaz.
const VERSION = 'bivaydi-v1';
const SHELL = [
  '/', '/index.html', '/manifest.webmanifest', '/css/app.css',
  '/js/app.js', '/js/link.js', '/js/ui.js', '/js/map.js',
  '/icons/icon-192.png', '/icons/apple-touch-icon.png', '/icons/badge-96.png',
];

self.addEventListener('install', (e) => {
  e.waitUntil(caches.open(VERSION).then((c) => c.addAll(SHELL)).then(() => self.skipWaiting()));
});

self.addEventListener('activate', (e) => {
  e.waitUntil(
    caches.keys().then((keys) => Promise.all(keys.filter((k) => k !== VERSION).map((k) => caches.delete(k))))
      .then(() => self.clients.claim()),
  );
});

self.addEventListener('fetch', (e) => {
  const url = new URL(e.request.url);
  if (e.request.method !== 'GET' || url.origin !== self.location.origin) return;
  if (url.pathname.startsWith('/api/') || url.pathname === '/ws') return;
  // Ağ önce (güncel sürüm), çevrimdışıysa önbellek.
  e.respondWith(
    fetch(e.request)
      .then((res) => {
        if (res.ok && SHELL.includes(url.pathname)) {
          const copy = res.clone();
          caches.open(VERSION).then((c) => c.put(e.request, copy));
        }
        return res;
      })
      .catch(() => caches.match(e.request).then((r) => r || caches.match('/index.html'))),
  );
});

self.addEventListener('push', (e) => {
  let d = {};
  try { d = e.data ? e.data.json() : {}; } catch { d = { title: 'bivaydi', body: e.data ? e.data.text() : '' }; }
  const tab = d.kind === 'sentry' ? 'nobetci' : 'durum';
  // iOS: her push görünür bildirim göstermeli (userVisibleOnly).
  e.waitUntil(self.registration.showNotification(d.title || 'bivaydi', {
    body: d.body || '',
    tag: d.tag || d.kind || 'bivaydi',
    renotify: d.kind === 'sentry',
    icon: '/icons/icon-192.png',
    badge: '/icons/badge-96.png',
    timestamp: d.at || Date.now(),
    data: { url: `/#${tab}` },
  }));
});

self.addEventListener('notificationclick', (e) => {
  e.notification.close();
  const target = (e.notification.data && e.notification.data.url) || '/';
  e.waitUntil((async () => {
    const all = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
    for (const c of all) {
      if (new URL(c.url).origin === self.location.origin) {
        await c.focus();
        c.postMessage({ type: 'open', url: target });
        return;
      }
    }
    await self.clients.openWindow(target);
  })());
});
