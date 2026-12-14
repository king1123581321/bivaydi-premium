// Eşleştirme kodları: araç ekranında 6 haneli kod (+ QR). Kısa ömürlü, tek kullanımlık, araç başına tek etkin kod.
// Kaba kuvvete karşı: IP başına oran sınırı (server.js) + tüm sunucuda başarısız deneme penceresi (burada).
import crypto from 'node:crypto';

export const CODE_RE = /^\d{6}$/;

export function isValidCodeFormat(code) {
  return typeof code === 'string' && CODE_RE.test(code);
}

/** Boşluk/tire temizler ("123 456" → "123456"); biçim dışıysa null. */
export function normalizeCode(raw) {
  if (typeof raw !== 'string') return null;
  const c = raw.replace(/[\s-]/g, '');
  return isValidCodeFormat(c) ? c : null;
}

export class PairingCodes {
  constructor({ ttlMs = 5 * 60_000, now = () => Date.now(), maxGlobalFailures = 60, failureWindowMs = 10 * 60_000 } = {}) {
    this.ttlMs = ttlMs;
    this.now = now;
    this.maxGlobalFailures = maxGlobalFailures;
    this.failureWindowMs = failureWindowMs;
    /** kod → { carId, expiresAt } */
    this.codes = new Map();
    /** carId → kod */
    this.byCar = new Map();
    this.failures = [];
  }

  sweep() {
    const t = this.now();
    for (const [code, v] of this.codes) {
      if (v.expiresAt <= t) {
        this.codes.delete(code);
        if (this.byCar.get(v.carId) === code) this.byCar.delete(v.carId);
      }
    }
    while (this.failures.length && t - this.failures[0] > this.failureWindowMs) this.failures.shift();
  }

  /** Araç için yeni kod (öncekini geçersiz kılar). */
  create(carId) {
    this.sweep();
    this.cancel(carId);
    let code;
    do {
      code = String(crypto.randomInt(0, 1_000_000)).padStart(6, '0');
    } while (this.codes.has(code));
    const expiresAt = this.now() + this.ttlMs;
    this.codes.set(code, { carId, expiresAt });
    this.byCar.set(carId, code);
    return { code, expiresAt };
  }

  cancel(carId) {
    const old = this.byCar.get(carId);
    if (old) this.codes.delete(old);
    this.byCar.delete(carId);
  }

  /** Çok sayıda başarısız deneme varsa eşleştirme geçici kilitlidir. */
  locked() {
    this.sweep();
    return this.failures.length >= this.maxGlobalFailures;
  }

  /**
   * Kodu tüketir. Dönen: { ok: true, carId } | { ok: false, reason: 'format'|'locked'|'invalid' }.
   * Başarılı kod hemen silinir (tek kullanım).
   */
  consume(raw) {
    const code = normalizeCode(raw);
    if (!code) return { ok: false, reason: 'format' };
    if (this.locked()) return { ok: false, reason: 'locked' };
    const v = this.codes.get(code);
    if (!v || v.expiresAt <= this.now()) {
      this.failures.push(this.now());
      return { ok: false, reason: 'invalid' };
    }
    this.codes.delete(code);
    if (this.byCar.get(v.carId) === code) this.byCar.delete(v.carId);
    return { ok: true, carId: v.carId };
  }
}
