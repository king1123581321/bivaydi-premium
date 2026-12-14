// Jeton kovası oran sınırlayıcı (anahtar başına). Bellekte; eski anahtarlar ara ara temizlenir.
export class RateLimiter {
  constructor({ capacity, refillPerSec, now = () => Date.now(), maxKeys = 50_000 }) {
    this.capacity = capacity;
    this.refillPerSec = refillPerSec;
    this.now = now;
    this.maxKeys = maxKeys;
    this.buckets = new Map();
  }

  take(key, n = 1) {
    const t = this.now();
    let b = this.buckets.get(key);
    if (!b) {
      if (this.buckets.size >= this.maxKeys) this.prune(true);
      b = { tokens: this.capacity, at: t };
      this.buckets.set(key, b);
    } else {
      b.tokens = Math.min(this.capacity, b.tokens + ((t - b.at) / 1000) * this.refillPerSec);
      b.at = t;
    }
    if (b.tokens < n) return false;
    b.tokens -= n;
    return true;
  }

  /** Dolmuş kovaları siler (hiç kullanılmamış sayılır). */
  prune(force = false) {
    const t = this.now();
    for (const [k, b] of this.buckets) {
      const full = b.tokens + ((t - b.at) / 1000) * this.refillPerSec >= this.capacity;
      if (full || force) this.buckets.delete(k);
      if (force && this.buckets.size < this.maxKeys / 2) break;
    }
  }
}
