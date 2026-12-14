// Uçtan uca: araç kaydı → araç WS → kod → telefon eşleşmesi → sinyal iletimi → iptal. Node 22'nin yerleşik
// WebSocket istemcisiyle (Node 20'de yoksa bu dosya atlanır).
import { test, before, after } from 'node:test';
import assert from 'node:assert/strict';
import { createLinkServer } from '../src/server.js';
import { Store } from '../src/store.js';

const HAS_WS = typeof globalThis.WebSocket === 'function';
const SECRET = 'k'.repeat(40);
let app;
let base;

before(async () => {
  app = createLinkServer({
    jwtSecret: SECRET,
    store: new Store(null),
    turn: { host: 'turn.example', port: 3478, secret: 'turnsecret', enabled: true },
    vapid: null,
    allowCarRegistration: true,
    maxCars: 2,
    trustProxy: false,
    log: () => {},
  });
  const addr = await app.listen(0, '127.0.0.1');
  base = `127.0.0.1:${addr.port}`;
});

after(async () => { await app.close(); });

async function api(path, { method = 'GET', body, token } = {}) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (token) headers.Authorization = `Bearer ${token}`;
  const res = await fetch(`http://${base}${path}`, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  return { status: res.status, json: await res.json() };
}

/** Bağlanır, kimlik doğrular, gelen iletileri kuyrukta toplar. */
function client(token) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(`ws://${base}/ws`);
    const inbox = [];
    const waiters = [];
    ws.closed = new Promise((r) => ws.addEventListener('close', (e) => r(e.code)));
    ws.addEventListener('message', (e) => {
      const m = JSON.parse(e.data);
      const i = waiters.findIndex((w) => w.pred(m));
      if (i >= 0) waiters.splice(i, 1)[0].resolve(m); else inbox.push(m);
    });
    ws.next = (pred, ms = 2000) => {
      const i = inbox.findIndex(pred);
      if (i >= 0) return Promise.resolve(inbox.splice(i, 1)[0]);
      return new Promise((res, rej) => {
        const w = { pred, resolve: res };
        waiters.push(w);
        setTimeout(() => { const k = waiters.indexOf(w); if (k >= 0) { waiters.splice(k, 1); rej(new Error('zaman aşımı')); } }, ms);
      });
    };
    ws.json = (o) => ws.send(JSON.stringify(o));
    ws.addEventListener('open', () => { ws.json({ t: 'auth', token }); resolve(ws); });
    ws.addEventListener('error', reject);
  });
}

test('uçtan uca eşleştirme, sinyal iletimi ve iptal', { skip: !HAS_WS }, async () => {
  const reg = await api('/api/car/register', { method: 'POST', body: { name: 'Seal U' } });
  assert.equal(reg.status, 201);
  const car = await client(reg.json.token);
  const hello = await car.next((m) => m.t === 'hello');
  assert.equal(hello.role, 'car');
  assert.equal(hello.iceServers.length, 2, 'STUN + TURN');

  car.json({ t: 'pair.begin' });
  const pc = await car.next((m) => m.t === 'pair.code');
  assert.match(pc.code, /^\d{6}$/);

  const wrong = await api('/api/pair', { method: 'POST', body: { code: pc.code === '000000' ? '111111' : '000000' } });
  assert.equal(wrong.status, 400);

  const pair = await api('/api/pair', { method: 'POST', body: { code: pc.code, name: 'iPhone' } });
  assert.equal(pair.status, 201);
  assert.equal(pair.json.carName, 'Seal U');
  const done = await car.next((m) => m.t === 'pair.done');
  assert.equal(done.phone.name, 'iPhone');

  const again = await api('/api/pair', { method: 'POST', body: { code: pc.code } });
  assert.equal(again.status, 400, 'kod tek kullanımlık');

  const me = await api('/api/me', { token: pair.json.token });
  assert.equal(me.json.role, 'phone');

  const phone = await client(pair.json.token);
  const ph = await phone.next((m) => m.t === 'hello');
  assert.equal(ph.carOnline, true);
  const presence = await car.next((m) => m.t === 'presence' && Array.isArray(m.phones) && m.phones.length === 1);
  const phoneId = presence.phones[0];

  phone.json({ t: 'signal', data: { type: 'offer', sdp: 'v=0\r\no=- 1 1 IN IP4 0.0.0.0\r\n', session: 's1' } });
  const offer = await car.next((m) => m.t === 'signal');
  assert.equal(offer.from, phoneId);
  assert.equal(offer.data.type, 'offer');

  car.json({ t: 'signal', to: phoneId, data: { type: 'answer', sdp: 'v=0\r\n', session: 's1' } });
  const answer = await phone.next((m) => m.t === 'signal');
  assert.equal(answer.data.type, 'answer');

  // Telefon olay/eşleştirme gönderemez; yalnız hata döner.
  phone.json({ t: 'event', kind: 'sentry', title: 'sahte' });
  assert.equal((await phone.next((m) => m.t === 'error')).error, 'type_not_allowed');

  car.json({ t: 'event', kind: 'sentry', title: 'Nöbetçi: kişi', body: 'Ön kamera' });
  const ev = await phone.next((m) => m.t === 'event');
  assert.equal(ev.title, 'Nöbetçi: kişi');

  // Araç eşleşmeyi iptal eder → telefon bağlantısı kapanır, jeton artık geçmez.
  car.json({ t: 'phone.revoke', id: phoneId });
  assert.equal(await phone.closed, 4403);
  const after = await api('/api/me', { token: pair.json.token });
  assert.equal(after.status, 401);
  const reconnect = await client(pair.json.token);
  assert.equal(await reconnect.closed, 4401);
  car.close();
});

test('geçersiz jeton ve kimliksiz ileti bağlantıyı kapatır', { skip: !HAS_WS }, async () => {
  const bad = await client('a.b.c');
  assert.equal(await bad.closed, 4401);
  const fakeCar = await api('/api/me', { token: 'x' });
  assert.equal(fakeCar.status, 401);
});

test('araç kaydı sınırı ve JSON zorunluluğu', async () => {
  const r = await fetch(`http://${base}/api/pair`, { method: 'POST', body: 'code=1' });
  assert.equal(r.status, 415);
  await api('/api/car/register', { method: 'POST', body: {} });
  const third = await api('/api/car/register', { method: 'POST', body: {} });
  assert.ok([403, 429].includes(third.status), 'maxCars ya da oran sınırı');
});

test('eşleştirme denemeleri IP başına sınırlı', async () => {
  let limited = false;
  for (let i = 0; i < 12; i++) {
    const r = await api('/api/pair', { method: 'POST', body: { code: '999999' } });
    if (r.status === 429) { limited = true; break; }
  }
  assert.ok(limited);
});
