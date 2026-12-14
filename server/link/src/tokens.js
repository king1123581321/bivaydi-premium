// İmzalı jetonlar: JWT (HS256), yalnız node:crypto. Sunucu her iki tarafa (araç / telefon) AYRI jeton verir.
// Jeton cihazda saklanır; sunucu tarafında kimlik (jti) kayıtlıdır, iptal edilen jti listesi tutulur.
import crypto from 'node:crypto';
import { b64u, fromB64u } from './b64.js';

const HEADER = b64u(JSON.stringify({ alg: 'HS256', typ: 'JWT' }));
export const ROLES = Object.freeze(['car', 'phone']);
/** Uzun ömürlü: 2 yıl. Ele geçirilirse eşleşme iptaliyle (jti) geçersiz kılınır. */
export const TOKEN_TTL_SEC = 2 * 365 * 24 * 3600;

export function assertSecret(secret) {
  if (typeof secret !== 'string' || secret.length < 32) {
    throw new Error('JWT_SECRET en az 32 karakter olmalı (sunucuda üretilir, depoya girmez)');
  }
}

function hmac(secret, data) {
  return crypto.createHmac('sha256', secret).update(data).digest();
}

/** Rastgele, URL'de güvenli kimlik (ör. "c_…" araç, "p_…" telefon, jti). */
export function newId(prefix = '', bytes = 12) {
  return prefix + b64u(crypto.randomBytes(bytes));
}

/**
 * claims: { role: 'car'|'phone', sub, car, jti }. iat/exp eklenir.
 */
export function signToken(claims, secret, nowSec = Math.floor(Date.now() / 1000), ttlSec = TOKEN_TTL_SEC) {
  assertSecret(secret);
  if (!ROLES.includes(claims.role)) throw new Error('geçersiz rol');
  if (!claims.sub || !claims.car || !claims.jti) throw new Error('eksik alan');
  const body = b64u(JSON.stringify({ ...claims, iat: nowSec, exp: nowSec + ttlSec, v: 1 }));
  const data = `${HEADER}.${body}`;
  return `${data}.${b64u(hmac(secret, data))}`;
}

/** Geçerliyse yük (payload), değilse null. Algoritma sabit (HS256), süre denetlenir, karşılaştırma sabit zamanlı. */
export function verifyToken(token, secret, nowSec = Math.floor(Date.now() / 1000)) {
  if (typeof token !== 'string' || token.length > 2048) return null;
  const parts = token.split('.');
  if (parts.length !== 3) return null;
  const [h, p, s] = parts;
  if (h !== HEADER) return null;
  const sig = fromB64u(s);
  if (!sig) return null;
  const expected = hmac(secret, `${h}.${p}`);
  if (sig.length !== expected.length || !crypto.timingSafeEqual(sig, expected)) return null;
  let payload;
  try {
    const raw = fromB64u(p);
    if (!raw) return null;
    payload = JSON.parse(raw.toString('utf8'));
  } catch {
    return null;
  }
  if (!payload || typeof payload !== 'object') return null;
  if (!ROLES.includes(payload.role)) return null;
  if (typeof payload.sub !== 'string' || typeof payload.car !== 'string' || typeof payload.jti !== 'string') return null;
  if (typeof payload.exp !== 'number' || payload.exp <= nowSec) return null;
  return payload;
}
