// Web Push (RFC 8030) + VAPID (RFC 8292) + aes128gcm yük şifreleme (RFC 8291/8188), yalnız node:crypto.
// iOS 16.4+ (Ana Ekrana eklenmiş PWA), Android Chrome, masaüstü tarayıcılar. VAPID anahtarı sunucuda üretilir (DATA_DIR/vapid.json).
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { b64u, fromB64u } from './b64.js';

/** SSRF'e karşı yalnız bilinen push hizmetleri (uç nokta HTTPS ve bu son eklerden biri olmalı). */
export const PUSH_HOST_SUFFIXES = Object.freeze([
  'fcm.googleapis.com',
  'android.googleapis.com',
  'push.services.mozilla.com',
  'push.apple.com',
  'notify.windows.com',
]);

export function isAllowedEndpoint(endpoint) {
  let u;
  try { u = new URL(endpoint); } catch { return false; }
  if (u.protocol !== 'https:' || u.port && u.port !== '443' || u.username || u.password) return false;
  const h = u.hostname.toLowerCase();
  return PUSH_HOST_SUFFIXES.some((s) => h === s || h.endsWith(`.${s}`));
}

/** Tarayıcının PushSubscription.toJSON() çıktısını doğrular; geçerliyse sadeleştirilmiş kopya. */
export function validateSubscription(sub) {
  if (!sub || typeof sub !== 'object') return null;
  const { endpoint, keys } = sub;
  if (typeof endpoint !== 'string' || endpoint.length > 1024 || !isAllowedEndpoint(endpoint)) return null;
  if (!keys || typeof keys.p256dh !== 'string' || typeof keys.auth !== 'string') return null;
  const p = fromB64u(keys.p256dh);
  const a = fromB64u(keys.auth);
  if (!p || p.length !== 65 || p[0] !== 0x04 || !a || a.length !== 16) return null;
  return { endpoint, keys: { p256dh: keys.p256dh, auth: keys.auth } };
}

export function generateVapidKeys() {
  const { publicKey, privateKey } = crypto.generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
  const jwk = privateKey.export({ format: 'jwk' });
  const raw = Buffer.concat([Buffer.from([4]), fromB64u(jwk.x), fromB64u(jwk.y)]);
  void publicKey;
  return { publicKey: b64u(raw), privateJwk: jwk };
}

/** DATA_DIR/vapid.json'dan yükler; yoksa üretip 0600 kipinde yazar. */
export function loadOrCreateVapid(dir) {
  const file = path.join(dir, 'vapid.json');
  try {
    const v = JSON.parse(fs.readFileSync(file, 'utf8'));
    if (v.publicKey && v.privateJwk) return v;
  } catch { /* yok → üret */ }
  const v = generateVapidKeys();
  fs.mkdirSync(dir, { recursive: true });
  fs.writeFileSync(file, JSON.stringify(v), { mode: 0o600 });
  return v;
}

function hmac(key, data) { return crypto.createHmac('sha256', key).update(data).digest(); }

/**
 * aes128gcm gövdesi. Testte belirlenimci olsun diye [salt] ve [asKeys] (ECDH nesnesi) verilebilir.
 * Dönen: Buffer (başlık || şifreli metin).
 */
export function encryptPayload(plaintext, p256dhB64u, authB64u, { salt = crypto.randomBytes(16), ecdh = null } = {}) {
  const uaPublic = fromB64u(p256dhB64u);
  const authSecret = fromB64u(authB64u);
  const as = ecdh || crypto.createECDH('prime256v1');
  if (!ecdh) as.generateKeys();
  const asPublic = as.getPublicKey();
  const shared = as.computeSecret(uaPublic);
  // RFC 8291 §3.4
  const prkKey = hmac(authSecret, shared);
  const keyInfo = Buffer.concat([Buffer.from('WebPush: info\0'), uaPublic, asPublic, Buffer.from([1])]);
  const ikm = hmac(prkKey, keyInfo);
  const prk = hmac(salt, ikm);
  const cek = hmac(prk, Buffer.from('Content-Encoding: aes128gcm\0\x01')).subarray(0, 16);
  const nonce = hmac(prk, Buffer.from('Content-Encoding: nonce\0\x01')).subarray(0, 12);
  const data = Buffer.concat([Buffer.from(plaintext), Buffer.from([2])]); // son kayıt ayırıcı, dolgu yok
  const cipher = crypto.createCipheriv('aes-128-gcm', cek, nonce);
  const ct = Buffer.concat([cipher.update(data), cipher.final(), cipher.getAuthTag()]);
  const rs = Buffer.alloc(4);
  rs.writeUInt32BE(4096);
  return Buffer.concat([salt, rs, Buffer.from([asPublic.length]), asPublic, ct]);
}

/** VAPID Authorization başlığı (ES256 JWT, 12 saat). */
export function vapidAuthorization(endpoint, vapid, subject, nowSec = Math.floor(Date.now() / 1000)) {
  const aud = new URL(endpoint).origin;
  const header = b64u(JSON.stringify({ typ: 'JWT', alg: 'ES256' }));
  const claims = b64u(JSON.stringify({ aud, exp: nowSec + 12 * 3600, sub: subject }));
  const key = crypto.createPrivateKey({ key: vapid.privateJwk, format: 'jwk' });
  const sig = crypto.sign('sha256', Buffer.from(`${header}.${claims}`), { key, dsaEncoding: 'ieee-p1363' });
  return `vapid t=${header}.${claims}.${b64u(sig)}, k=${vapid.publicKey}`;
}

/**
 * Bildirimi gönderir. Dönen: { ok, status, gone } — gone=true ise abonelik silinmeli (404/410).
 * Yük küçük tutulur (başlık + metin + etiket); görüntü gönderilmez.
 */
export async function sendPush(sub, payload, { vapid, subject, ttl = 3600, urgency = 'high', fetchImpl = fetch } = {}) {
  const body = encryptPayload(Buffer.from(JSON.stringify(payload)), sub.keys.p256dh, sub.keys.auth);
  try {
    const res = await fetchImpl(sub.endpoint, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/octet-stream',
        'Content-Encoding': 'aes128gcm',
        TTL: String(ttl),
        Urgency: urgency,
        Authorization: vapidAuthorization(sub.endpoint, vapid, subject),
      },
      body,
    });
    return { ok: res.status >= 200 && res.status < 300, status: res.status, gone: res.status === 404 || res.status === 410 };
  } catch (e) {
    return { ok: false, status: 0, gone: false, error: e.message };
  }
}
