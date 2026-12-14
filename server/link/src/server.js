// bivaydi bağlantı sunucusu: HTTP API (araç kaydı, eşleştirme, Web Push aboneliği, ICE) + WebSocket sinyalleşme.
// Oda = araç kimliği. Sunucudan yalnız sinyal ve küçük olaylar geçer; medya ve telemetri P2P (WebRTC, DTLS-SRTP).
import http from 'node:http';
import { attachWebSocketServer } from './wsserver.js';
import { parseClientMessage } from './protocol.js';
import { PairingCodes } from './pairing.js';
import { RateLimiter } from './ratelimit.js';
import { Store, clean } from './store.js';
import { newId, signToken, verifyToken, assertSecret } from './tokens.js';
import { iceServers } from './turn.js';
import { sendPush, validateSubscription } from './webpush.js';

const MAX_BODY = 16 * 1024;
const MAX_SOCKETS_PER_PHONE = 3;

export function createLinkServer(cfg) {
  assertSecret(cfg.jwtSecret);
  const now = cfg.now || (() => Date.now());
  const nowSec = () => Math.floor(now() / 1000);
  const store = cfg.store || new Store(null);
  const pairing = new PairingCodes({ ttlMs: cfg.pairingTtlMs || 5 * 60_000, now });
  const limits = {
    register: new RateLimiter({ capacity: 3, refillPerSec: 3 / 3600, now }),
    pair: new RateLimiter({ capacity: 8, refillPerSec: 8 / 600, now }),
    api: new RateLimiter({ capacity: 60, refillPerSec: 1, now }),
    wsConnect: new RateLimiter({ capacity: 20, refillPerSec: 0.2, now }),
    pushTest: new RateLimiter({ capacity: 3, refillPerSec: 3 / 600, now }),
  };
  /** carId → { car: ws|null, phones: Map<phoneId, Set<ws>> } */
  const rooms = new Map();
  const room = (carId) => {
    let r = rooms.get(carId);
    if (!r) { r = { car: null, phones: new Map() }; rooms.set(carId, r); }
    return r;
  };
  const log = cfg.log || ((...a) => console.log(new Date(now()).toISOString(), ...a));

  // ------------------------------------------------------------------ kimlik

  /** Jeton → { role, id, carId } (imza + süre + iptal + kayıt eşleşmesi). */
  function authenticate(token) {
    const p = verifyToken(token, cfg.jwtSecret, nowSec());
    if (!p || store.isRevoked(p.jti)) return null;
    if (p.role === 'car') {
      const car = store.getCar(p.sub);
      if (!car || car.jti !== p.jti || p.car !== p.sub) return null;
      return { role: 'car', id: p.sub, carId: p.sub };
    }
    const ph = store.getPhone(p.sub);
    if (!ph || ph.jti !== p.jti || ph.carId !== p.car || !store.getCar(p.car)) return null;
    return { role: 'phone', id: p.sub, carId: p.car };
  }

  const ice = (id) => iceServers(cfg.turn, id, nowSec());

  function clientIp(req) {
    if (cfg.trustProxy) {
      const xff = req.headers['x-forwarded-for'];
      if (typeof xff === 'string' && xff) return xff.split(',').pop().trim();
    }
    return req.socket.remoteAddress || '?';
  }

  // ------------------------------------------------------------------ oda yardımcıları

  const sendJson = (ws, obj) => ws && ws.send(JSON.stringify(obj));
  const onlinePhones = (carId) => [...(rooms.get(carId)?.phones.keys() || [])];

  function phonesPayload(carId) {
    const online = new Set(onlinePhones(carId));
    return store.phonesOf(carId).map((p) => ({ ...p, online: online.has(p.id) }));
  }

  function notifyCarPhones(carId) {
    const r = rooms.get(carId);
    if (r?.car) sendJson(r.car, { t: 'phones', list: phonesPayload(carId) });
  }

  function broadcastPhones(carId, obj) {
    const r = rooms.get(carId);
    if (!r) return;
    for (const set of r.phones.values()) for (const ws of set) sendJson(ws, obj);
  }

  function dropPhone(phoneId, carId, code, reason) {
    const r = rooms.get(carId);
    const set = r?.phones.get(phoneId);
    if (set) for (const ws of [...set]) ws.close(code, reason);
  }

  async function pushToOfflinePhones(carId, payload) {
    const online = new Set(onlinePhones(carId));
    if (!cfg.vapid) return;
    for (const p of store.phonesOf(carId)) {
      if (online.has(p.id) || !p.push) continue;
      const sub = store.getPhone(p.id)?.push;
      if (!sub) continue;
      const r = await sendPush(sub, payload, { vapid: cfg.vapid, subject: cfg.vapidSubject, fetchImpl: cfg.fetchImpl || fetch });
      if (r.gone) store.setPush(p.id, null);
      else if (!r.ok) log('push başarısız', p.id, r.status);
    }
  }

  // ------------------------------------------------------------------ WebSocket

  function onConnection(ws, req) {
    const ip = clientIp(req);
    if (!limits.wsConnect.take(ip)) { ws.close(4429, 'rate'); return; }
    const st = { authed: false, role: null, id: null, carId: null, errors: 0 };
    const bucket = new RateLimiter({ capacity: 120, refillPerSec: 12, now });
    const authTimer = setTimeout(() => { if (!st.authed) ws.close(4401, 'auth timeout'); }, 5000);
    authTimer.unref?.();

    ws.on('message', (text) => {
      if (!bucket.take('m')) { ws.close(4429, 'rate'); return; }
      const parsed = parseClientMessage(text, st.role, st.authed);
      if (!parsed.ok) {
        if (!st.authed) { ws.close(4401, parsed.error); return; }
        sendJson(ws, { t: 'error', error: parsed.error });
        if (++st.errors > 20) ws.close(4400, 'too many errors');
        return;
      }
      const m = parsed.msg;
      if (m.t === 'auth') return onAuth(ws, st, m.token);
      handle(ws, st, m);
    });

    ws.on('close', () => {
      clearTimeout(authTimer);
      if (!st.authed) return;
      const r = rooms.get(st.carId);
      if (!r) return;
      if (st.role === 'car') {
        if (r.car === ws) {
          r.car = null;
          pairing.cancel(st.carId);
          broadcastPhones(st.carId, { t: 'presence', car: false });
        }
      } else {
        const set = r.phones.get(st.id);
        if (set) {
          set.delete(ws);
          if (set.size === 0) {
            r.phones.delete(st.id);
            if (r.car) sendJson(r.car, { t: 'presence', phones: onlinePhones(st.carId) });
            notifyCarPhones(st.carId);
          }
        }
      }
      if (!r.car && r.phones.size === 0) rooms.delete(st.carId);
    });
  }

  function onAuth(ws, st, token) {
    const who = authenticate(token);
    if (!who) { sendJson(ws, { t: 'auth.fail' }); ws.close(4401, 'invalid token'); return; }
    Object.assign(st, { authed: true, role: who.role, id: who.id, carId: who.carId });
    const r = room(who.carId);
    if (who.role === 'car') {
      if (r.car && r.car !== ws) r.car.close(4000, 'replaced');
      r.car = ws;
      sendJson(ws, { t: 'hello', role: 'car', id: who.id, carId: who.carId, iceServers: ice(who.id), phones: phonesPayload(who.carId) });
      broadcastPhones(who.carId, { t: 'presence', car: true });
    } else {
      let set = r.phones.get(who.id);
      if (!set) { set = new Set(); r.phones.set(who.id, set); }
      if (set.size >= MAX_SOCKETS_PER_PHONE) [...set][0].close(4000, 'replaced');
      set.add(ws);
      store.touchPhone(who.id, now());
      const car = store.getCar(who.carId);
      sendJson(ws, { t: 'hello', role: 'phone', id: who.id, carId: who.carId, carName: car?.name || '', carOnline: !!r.car, iceServers: ice(who.id) });
      if (r.car) sendJson(r.car, { t: 'presence', phones: onlinePhones(who.carId) });
      notifyCarPhones(who.carId);
    }
  }

  function handle(ws, st, m) {
    const r = room(st.carId);
    switch (m.t) {
      case 'ping':
        sendJson(ws, { t: 'pong', at: now() });
        return;
      case 'ice':
        sendJson(ws, { t: 'ice', iceServers: ice(st.id) });
        return;
      case 'signal':
        if (st.role === 'phone') {
          if (!r.car) { sendJson(ws, { t: 'error', error: 'car_offline' }); return; }
          sendJson(r.car, { t: 'signal', from: st.id, data: m.data });
        } else {
          const set = r.phones.get(m.to);
          if (!set) { sendJson(ws, { t: 'error', error: 'phone_offline', to: m.to }); return; }
          for (const p of set) sendJson(p, { t: 'signal', from: 'car', data: m.data });
        }
        return;
      case 'event': {
        const ev = { t: 'event', kind: m.kind, title: m.title, body: m.body, tag: m.tag, at: now() };
        broadcastPhones(st.carId, ev);
        pushToOfflinePhones(st.carId, { title: m.title, body: m.body, tag: m.tag, kind: m.kind, at: ev.at }).catch(() => {});
        return;
      }
      case 'pair.begin': {
        const { code, expiresAt } = pairing.create(st.carId);
        const base = cfg.publicOrigin || '';
        sendJson(ws, { t: 'pair.code', code, expiresAt, url: `${base}/#pair=${code}` });
        return;
      }
      case 'pair.cancel':
        pairing.cancel(st.carId);
        return;
      case 'phones.list':
        sendJson(ws, { t: 'phones', list: phonesPayload(st.carId) });
        return;
      case 'phone.revoke': {
        const ph = store.getPhone(m.id);
        if (!ph || ph.carId !== st.carId) { sendJson(ws, { t: 'error', error: 'unknown_phone' }); return; }
        store.removePhone(m.id);
        dropPhone(m.id, st.carId, 4403, 'revoked');
        log('eşleşme iptal edildi (araç)', m.id);
        sendJson(ws, { t: 'phones', list: phonesPayload(st.carId) });
        return;
      }
      default:
        sendJson(ws, { t: 'error', error: 'type_not_allowed' });
    }
  }

  // ------------------------------------------------------------------ HTTP

  function reply(res, status, obj, extra = {}) {
    const body = JSON.stringify(obj);
    res.writeHead(status, {
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store',
      'X-Content-Type-Options': 'nosniff',
      'Referrer-Policy': 'no-referrer',
      ...extra,
    });
    res.end(body);
  }

  function readJson(req) {
    return new Promise((resolve) => {
      let size = 0;
      const chunks = [];
      req.on('data', (c) => {
        size += c.length;
        if (size > MAX_BODY) { resolve({ error: 'too_large' }); req.destroy(); return; }
        chunks.push(c);
      });
      req.on('end', () => {
        if (size === 0) return resolve({ body: {} });
        try { resolve({ body: JSON.parse(Buffer.concat(chunks).toString('utf8')) }); } catch { resolve({ error: 'bad_json' }); }
      });
      req.on('error', () => resolve({ error: 'io' }));
    });
  }

  function bearer(req) {
    const h = req.headers.authorization;
    if (typeof h !== 'string' || !h.startsWith('Bearer ')) return null;
    return authenticate(h.slice(7).trim());
  }

  async function route(req, res) {
    const ip = clientIp(req);
    let url;
    try { url = new URL(req.url, 'http://x'); } catch { return reply(res, 400, { error: 'bad_url' }); }
    const p = url.pathname;
    const method = req.method;

    if (p === '/api/health') return reply(res, 200, { ok: true });
    if (p === '/.well-known/assetlinks.json' && method === 'GET') {
      if (!cfg.androidCertSha256) return reply(res, 404, { error: 'not_configured' });
      return reply(res, 200, [{
        relation: ['delegate_permission/common.handle_all_urls'],
        target: { namespace: 'android_app', package_name: cfg.androidPackage || 'com.bivaydi.companion', sha256_cert_fingerprints: [cfg.androidCertSha256] },
      }], { 'Cache-Control': 'public, max-age=3600' });
    }
    if (!p.startsWith('/api/')) return reply(res, 404, { error: 'not_found' });
    if (!limits.api.take(ip)) return reply(res, 429, { error: 'rate' }, { 'Retry-After': '10' });

    if (method === 'POST' && (req.headers['content-type'] || '').split(';')[0].trim() !== 'application/json') {
      return reply(res, 415, { error: 'json_required' });
    }

    if (p === '/api/car/register' && method === 'POST') {
      if (!cfg.allowCarRegistration) return reply(res, 403, { error: 'registration_closed' });
      if (!limits.register.take(ip)) return reply(res, 429, { error: 'rate' }, { 'Retry-After': '600' });
      if (store.carCount() >= (cfg.maxCars || 3)) return reply(res, 403, { error: 'max_cars' });
      const { body, error } = await readJson(req);
      if (error) return reply(res, 400, { error });
      const carId = newId('c_');
      const jti = newId('j_');
      const car = store.addCar(carId, { name: clean(body.name, 40), jti, now: now() });
      log('araç kaydedildi', carId);
      return reply(res, 201, { carId, name: car.name, token: signToken({ role: 'car', sub: carId, car: carId, jti }, cfg.jwtSecret, nowSec()) });
    }

    if (p === '/api/pair' && method === 'POST') {
      if (!limits.pair.take(ip)) return reply(res, 429, { error: 'rate' }, { 'Retry-After': '120' });
      const { body, error } = await readJson(req);
      if (error) return reply(res, 400, { error });
      const r = pairing.consume(body.code);
      if (!r.ok) return reply(res, r.reason === 'locked' ? 429 : 400, { error: r.reason });
      const car = store.getCar(r.carId);
      if (!car) return reply(res, 400, { error: 'invalid' });
      if (!store.canAddPhone(r.carId)) return reply(res, 403, { error: 'max_phones' });
      const phoneId = newId('p_');
      const jti = newId('j_');
      const ph = store.addPhone(phoneId, { carId: r.carId, name: clean(body.name, 40), jti, now: now() });
      const roomNow = rooms.get(r.carId);
      if (roomNow?.car) sendJson(roomNow.car, { t: 'pair.done', phone: { id: phoneId, name: ph.name } });
      notifyCarPhones(r.carId);
      log('telefon eşleşti', phoneId, '→', r.carId);
      return reply(res, 201, {
        token: signToken({ role: 'phone', sub: phoneId, car: r.carId, jti }, cfg.jwtSecret, nowSec()),
        phoneId, carId: r.carId, carName: car.name,
      });
    }

    if (p === '/api/push/key' && method === 'GET') {
      if (!cfg.vapid) return reply(res, 503, { error: 'push_disabled' });
      return reply(res, 200, { publicKey: cfg.vapid.publicKey });
    }

    // ---- kimlik isteyenler
    const who = bearer(req);
    if (!who) return reply(res, 401, { error: 'unauthorized' }, { 'WWW-Authenticate': 'Bearer' });

    if (p === '/api/me' && method === 'GET') {
      const car = store.getCar(who.carId);
      const ph = who.role === 'phone' ? store.getPhone(who.id) : null;
      return reply(res, 200, { role: who.role, id: who.id, carId: who.carId, carName: car?.name || '', push: !!ph?.push });
    }
    if (p === '/api/ice' && method === 'GET') return reply(res, 200, { iceServers: ice(who.id) });

    if (who.role !== 'phone') return reply(res, 403, { error: 'phone_only' });

    if (p === '/api/unpair' && method === 'POST') {
      store.removePhone(who.id);
      dropPhone(who.id, who.carId, 4403, 'unpaired');
      notifyCarPhones(who.carId);
      log('eşleşme iptal edildi (telefon)', who.id);
      return reply(res, 200, { ok: true });
    }
    if (p === '/api/push/subscribe' && method === 'POST') {
      if (!cfg.vapid) return reply(res, 503, { error: 'push_disabled' });
      const { body, error } = await readJson(req);
      if (error) return reply(res, 400, { error });
      const sub = validateSubscription(body);
      if (!sub) return reply(res, 400, { error: 'bad_subscription' });
      store.setPush(who.id, sub);
      return reply(res, 200, { ok: true });
    }
    if (p === '/api/push/unsubscribe' && method === 'POST') {
      store.setPush(who.id, null);
      return reply(res, 200, { ok: true });
    }
    if (p === '/api/push/test' && method === 'POST') {
      if (!cfg.vapid) return reply(res, 503, { error: 'push_disabled' });
      if (!limits.pushTest.take(who.id)) return reply(res, 429, { error: 'rate' });
      const sub = store.getPhone(who.id)?.push;
      if (!sub) return reply(res, 400, { error: 'not_subscribed' });
      const r = await sendPush(sub, { title: 'bivaydi', body: 'Bildirimler çalışıyor.', tag: 'test', kind: 'link', at: now() },
        { vapid: cfg.vapid, subject: cfg.vapidSubject, fetchImpl: cfg.fetchImpl || fetch });
      if (r.gone) store.setPush(who.id, null);
      return reply(res, r.ok ? 200 : 502, { ok: r.ok, status: r.status });
    }
    return reply(res, 404, { error: 'not_found' });
  }

  const server = http.createServer((req, res) => {
    route(req, res).catch((e) => { log('istek hatası', e.message); if (!res.headersSent) reply(res, 500, { error: 'internal' }); });
  });
  server.headersTimeout = 15_000;
  server.requestTimeout = 20_000;

  const verifyOrigin = (origin) => {
    if (!origin) return true; // araç (yerel istemci) Origin göndermez
    if (!cfg.publicOrigin) return true;
    return origin === cfg.publicOrigin || (cfg.extraOrigins || []).includes(origin);
  };
  const wss = attachWebSocketServer(server, { path: '/ws', maxPayload: 64 * 1024, verifyOrigin, onConnection });

  return {
    server,
    store,
    pairing,
    rooms,
    listen: (port, host) => new Promise((resolve) => server.listen(port, host, () => resolve(server.address()))),
    close: () => new Promise((resolve) => { wss.close(); store.flush(); server.close(() => resolve()); }),
  };
}
