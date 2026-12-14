import { test } from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import { signToken, verifyToken, newId, assertSecret } from '../src/tokens.js';
import { PairingCodes, normalizeCode, isValidCodeFormat } from '../src/pairing.js';
import { parseClientMessage, MAX_MESSAGE_BYTES } from '../src/protocol.js';
import { RateLimiter } from '../src/ratelimit.js';
import { turnCredentials, iceServers } from '../src/turn.js';
import { encryptPayload, isAllowedEndpoint, validateSubscription, generateVapidKeys, vapidAuthorization } from '../src/webpush.js';
import { b64u, fromB64u } from '../src/b64.js';

const SECRET = 'x'.repeat(48);
const claims = { role: 'phone', sub: 'p_1', car: 'c_1', jti: 'j_1' };

// ------------------------------------------------------------------ jeton

test('jeton: imzala → doğrula', () => {
  const t = signToken(claims, SECRET, 1000);
  const p = verifyToken(t, SECRET, 1001);
  assert.equal(p.sub, 'p_1');
  assert.equal(p.role, 'phone');
  assert.equal(p.car, 'c_1');
});

test('jeton: yanlış gizli değer, kurcalanmış yük ve süre dolması reddedilir', () => {
  const t = signToken(claims, SECRET, 1000, 60);
  assert.equal(verifyToken(t, 'y'.repeat(48), 1001), null);
  const [h, , s] = t.split('.');
  const forged = b64u(JSON.stringify({ ...claims, role: 'car', iat: 1000, exp: 99999, v: 1 }));
  assert.equal(verifyToken(`${h}.${forged}.${s}`, SECRET, 1001), null);
  assert.equal(verifyToken(t, SECRET, 1061), null);
  assert.equal(verifyToken('a.b', SECRET), null);
  assert.equal(verifyToken(null, SECRET), null);
});

test('jeton: alg=none ve farklı başlık kabul edilmez', () => {
  const t = signToken(claims, SECRET, 1000);
  const [, p] = t.split('.');
  const none = b64u(JSON.stringify({ alg: 'none', typ: 'JWT' }));
  assert.equal(verifyToken(`${none}.${p}.`, SECRET, 1001), null);
});

test('jeton: kısa gizli değer ve geçersiz rol hata verir', () => {
  assert.throws(() => assertSecret('kisa'));
  assert.throws(() => signToken({ ...claims, role: 'admin' }, SECRET));
  assert.match(newId('p_'), /^p_[A-Za-z0-9_-]{16}$/);
});

// ------------------------------------------------------------------ eşleştirme kodu

test('eşleştirme: 6 hane, tek kullanım, araç başına tek kod', () => {
  let t = 0;
  const pc = new PairingCodes({ ttlMs: 1000, now: () => t });
  const a = pc.create('c_1');
  assert.ok(isValidCodeFormat(a.code));
  const b = pc.create('c_1'); // öncekini geçersiz kılar
  assert.deepEqual(pc.consume(a.code === b.code ? '000000x' : a.code).ok, false);
  assert.deepEqual(pc.consume(b.code), { ok: true, carId: 'c_1' });
  assert.equal(pc.consume(b.code).ok, false, 'ikinci kullanım reddedilir');
});

test('eşleştirme: süre dolunca geçersiz, biçim dışı ayrı neden', () => {
  let t = 0;
  const pc = new PairingCodes({ ttlMs: 1000, now: () => t });
  const { code } = pc.create('c_1');
  t = 1001;
  assert.deepEqual(pc.consume(code), { ok: false, reason: 'invalid' });
  assert.deepEqual(pc.consume('12345'), { ok: false, reason: 'format' });
  assert.deepEqual(pc.consume('abcdef'), { ok: false, reason: 'format' });
  assert.equal(normalizeCode('123 456'), '123456');
  assert.equal(normalizeCode('123-456'), '123456');
});

test('eşleştirme: çok sayıda başarısız deneme geçici kilit', () => {
  let t = 0;
  const pc = new PairingCodes({ now: () => t, maxGlobalFailures: 3, failureWindowMs: 1000 });
  const { code } = pc.create('c_1');
  const wrong = code === '000001' ? '000002' : '000001';
  pc.consume(wrong); pc.consume(wrong); pc.consume(wrong);
  assert.deepEqual(pc.consume(code), { ok: false, reason: 'locked' });
  t = 2000;
  // pencere geçti; kod da süresi dolmadıysa geçerli (ttl 5 dk)
  assert.deepEqual(pc.consume(code), { ok: true, carId: 'c_1' });
});

// ------------------------------------------------------------------ protokol

test('protokol: kimlik doğrulanmadan yalnız auth', () => {
  assert.equal(parseClientMessage('{"t":"signal"}', null, false).ok, false);
  assert.equal(parseClientMessage('{"t":"auth","token":"abc"}', null, false).ok, true);
  assert.equal(parseClientMessage('not json', null, false).ok, false);
});

test('protokol: telefon araç komutlarını gönderemez', () => {
  for (const t of ['event', 'pair.begin', 'phones.list', 'phone.revoke']) {
    assert.equal(parseClientMessage(JSON.stringify({ t, id: 'x', kind: 'sentry', title: 'a' }), 'phone', true).ok, false, t);
  }
  assert.equal(parseClientMessage('{"t":"pair.begin"}', 'car', true).ok, true);
});

test('protokol: yalnız SDP/ICE sinyali geçer', () => {
  const offer = { t: 'signal', data: { type: 'offer', sdp: 'v=0\r\n', session: 's1' } };
  assert.equal(parseClientMessage(JSON.stringify(offer), 'phone', true).ok, true);
  const extra = { t: 'signal', data: { type: 'offer', sdp: 'v=0', video: 'base64...' } };
  assert.equal(parseClientMessage(JSON.stringify(extra), 'phone', true).ok, false, 'fazladan alan');
  const notSdp = { t: 'signal', data: { type: 'offer', sdp: 'merhaba' } };
  assert.equal(parseClientMessage(JSON.stringify(notSdp), 'phone', true).ok, false);
  const cand = { t: 'signal', to: 'p_1', data: { type: 'candidate', candidate: { candidate: 'candidate:1 1 udp 1 1.2.3.4 5 typ host', sdpMid: '0', sdpMLineIndex: 0 } } };
  assert.equal(parseClientMessage(JSON.stringify(cand), 'car', true).ok, true);
  const noTo = { ...cand, to: undefined };
  assert.equal(parseClientMessage(JSON.stringify(noTo), 'car', true).ok, false, 'araç alıcı belirtmeli');
  const unknown = { t: 'signal', data: { type: 'media', sdp: 'v=0' } };
  assert.equal(parseClientMessage(JSON.stringify(unknown), 'phone', true).ok, false);
});

test('protokol: olay türü ve uzunluk sınırları, büyük ileti', () => {
  assert.equal(parseClientMessage(JSON.stringify({ t: 'event', kind: 'sentry', title: 'Kişi algılandı' }), 'car', true).ok, true);
  assert.equal(parseClientMessage(JSON.stringify({ t: 'event', kind: 'video', title: 'x' }), 'car', true).ok, false);
  assert.equal(parseClientMessage(JSON.stringify({ t: 'event', kind: 'sentry', title: 'x'.repeat(81) }), 'car', true).ok, false);
  const big = JSON.stringify({ t: 'ping', pad: 'x'.repeat(MAX_MESSAGE_BYTES) });
  assert.equal(parseClientMessage(big, 'car', true).error, 'too_large');
});

// ------------------------------------------------------------------ oran sınırı, TURN

test('oran sınırı: kova boşalır ve dolar', () => {
  let t = 0;
  const rl = new RateLimiter({ capacity: 2, refillPerSec: 1, now: () => t });
  assert.ok(rl.take('a')); assert.ok(rl.take('a')); assert.ok(!rl.take('a'));
  assert.ok(rl.take('b'), 'anahtarlar ayrı');
  t = 1000; assert.ok(rl.take('a'));
});

test('TURN: REST kimlik bilgisi coturn biçiminde', () => {
  const c = turnCredentials('s3cret', 'p_1', 3600, 100);
  assert.equal(c.username, '3700:p_1');
  assert.equal(c.credential, crypto.createHmac('sha1', 's3cret').update('3700:p_1').digest('base64'));
  const list = iceServers({ host: 'h.example', port: 3478, secret: 's', enabled: true }, 'p_1', 0);
  assert.equal(list.length, 2);
  assert.ok(list[1].urls[0].startsWith('turn:h.example:3478'));
  assert.equal(iceServers({ host: 'h.example', enabled: false }, 'p', 0).length, 1, 'TURN kapalıysa yalnız STUN');
});

// ------------------------------------------------------------------ Web Push

function decryptAes128gcm(body, uaEcdh, authSecret) {
  const salt = body.subarray(0, 16);
  const idlen = body[20];
  const asPublic = body.subarray(21, 21 + idlen);
  const ct = body.subarray(21 + idlen);
  const h = (k, d) => crypto.createHmac('sha256', k).update(d).digest();
  const shared = uaEcdh.computeSecret(asPublic);
  const ikm = h(h(authSecret, shared), Buffer.concat([Buffer.from('WebPush: info\0'), uaEcdh.getPublicKey(), asPublic, Buffer.from([1])]));
  const prk = h(salt, ikm);
  const cek = h(prk, Buffer.from('Content-Encoding: aes128gcm\0\x01')).subarray(0, 16);
  const nonce = h(prk, Buffer.from('Content-Encoding: nonce\0\x01')).subarray(0, 12);
  const d = crypto.createDecipheriv('aes-128-gcm', cek, nonce);
  d.setAuthTag(ct.subarray(ct.length - 16));
  const pt = Buffer.concat([d.update(ct.subarray(0, ct.length - 16)), d.final()]);
  assert.equal(pt[pt.length - 1], 2, 'son kayıt ayırıcı');
  return pt.subarray(0, pt.length - 1).toString('utf8');
}

test('Web Push: aes128gcm şifreleme alıcı anahtarıyla çözülür', () => {
  const ua = crypto.createECDH('prime256v1'); ua.generateKeys();
  const auth = crypto.randomBytes(16);
  const body = encryptPayload('{"title":"Nöbetçi"}', b64u(ua.getPublicKey()), b64u(auth));
  assert.equal(body.readUInt32BE(16), 4096);
  assert.equal(decryptAes128gcm(body, ua, auth), '{"title":"Nöbetçi"}');
});

test('Web Push: yalnız bilinen push hizmetleri (SSRF koruması)', () => {
  assert.ok(isAllowedEndpoint('https://web.push.apple.com/QGabc'));
  assert.ok(isAllowedEndpoint('https://fcm.googleapis.com/fcm/send/abc'));
  assert.ok(!isAllowedEndpoint('http://fcm.googleapis.com/x'));
  assert.ok(!isAllowedEndpoint('https://169.254.169.254/latest'));
  assert.ok(!isAllowedEndpoint('https://evilfcm.googleapis.com.attacker.io/x'));
  assert.ok(!isAllowedEndpoint('https://fcm.googleapis.com:8443/x'));
  const ua = crypto.createECDH('prime256v1'); ua.generateKeys();
  const good = { endpoint: 'https://web.push.apple.com/x', keys: { p256dh: b64u(ua.getPublicKey()), auth: b64u(crypto.randomBytes(16)) } };
  assert.ok(validateSubscription(good));
  assert.equal(validateSubscription({ ...good, keys: { ...good.keys, auth: 'kısa' } }), null);
});

test('VAPID: ES256 imzası açık anahtarla doğrulanır', () => {
  const v = generateVapidKeys();
  const h = vapidAuthorization('https://web.push.apple.com/abc', v, 'https://ornek.sslip.io', 1000);
  const m = /^vapid t=([^.]+)\.([^.]+)\.([^,]+), k=(.+)$/.exec(h);
  assert.ok(m);
  const claimsObj = JSON.parse(fromB64u(m[2]).toString());
  assert.equal(claimsObj.aud, 'https://web.push.apple.com');
  const raw = fromB64u(m[4]);
  const pub = crypto.createPublicKey({ key: { kty: 'EC', crv: 'P-256', x: b64u(raw.subarray(1, 33)), y: b64u(raw.subarray(33)) }, format: 'jwk' });
  assert.ok(crypto.verify('sha256', Buffer.from(`${m[1]}.${m[2]}`), { key: pub, dsaEncoding: 'ieee-p1363' }, fromB64u(m[3])));
});
