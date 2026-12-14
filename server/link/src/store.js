// Kalıcı kayıt: araçlar, eşleşmiş telefonlar, iptal edilen jeton kimlikleri, Web Push abonelikleri.
// Tek JSON dosyası (DATA_DIR/state.json), atomik yazım (geçici dosya + rename). Görüntü/ses/konum SAKLANMAZ.
import fs from 'node:fs';
import path from 'node:path';

const EMPTY = () => ({ v: 1, cars: {}, phones: {}, revoked: [] });
const MAX_REVOKED = 5000;
const MAX_PHONES_PER_CAR = 8;

export class Store {
  /** file = null → yalnız bellek (testler). */
  constructor(file = null) {
    this.file = file;
    this.data = EMPTY();
    this.timer = null;
    if (file) {
      try {
        const raw = JSON.parse(fs.readFileSync(file, 'utf8'));
        if (raw && raw.v === 1) this.data = { ...EMPTY(), ...raw };
      } catch (e) {
        if (e.code !== 'ENOENT') console.error('state.json okunamadı; boş kayıtla başlanıyor:', e.message);
      }
    }
    this.revokedSet = new Set(this.data.revoked);
  }

  save() {
    if (!this.file) return;
    clearTimeout(this.timer);
    this.timer = setTimeout(() => this.flush(), 250);
  }

  flush() {
    if (!this.file) return;
    clearTimeout(this.timer);
    this.timer = null;
    fs.mkdirSync(path.dirname(this.file), { recursive: true });
    const tmp = `${this.file}.tmp`;
    fs.writeFileSync(tmp, JSON.stringify(this.data), { mode: 0o600 });
    fs.renameSync(tmp, this.file);
  }

  carCount() { return Object.keys(this.data.cars).length; }
  getCar(id) { return this.data.cars[id] || null; }

  addCar(id, { name, jti, now = Date.now() }) {
    this.data.cars[id] = { name: clean(name, 40) || 'Aracım', jti, createdAt: now };
    this.save();
    return this.data.cars[id];
  }

  getPhone(id) { return this.data.phones[id] || null; }

  phonesOf(carId) {
    return Object.entries(this.data.phones)
      .filter(([, p]) => p.carId === carId)
      .map(([id, p]) => ({ id, name: p.name, createdAt: p.createdAt, lastSeen: p.lastSeen || null, push: !!p.push }));
  }

  canAddPhone(carId) { return this.phonesOf(carId).length < MAX_PHONES_PER_CAR; }

  addPhone(id, { carId, name, jti, now = Date.now() }) {
    this.data.phones[id] = { carId, name: clean(name, 40) || 'Telefon', jti, createdAt: now, lastSeen: null, push: null };
    this.save();
    return this.data.phones[id];
  }

  /** Eşleşmeyi siler ve jetonunu iptal listesine ekler. */
  removePhone(id) {
    const p = this.data.phones[id];
    if (!p) return false;
    this.revoke(p.jti);
    delete this.data.phones[id];
    this.save();
    return true;
  }

  touchPhone(id, now = Date.now()) {
    const p = this.data.phones[id];
    if (p) { p.lastSeen = now; this.save(); }
  }

  setPush(id, sub) {
    const p = this.data.phones[id];
    if (!p) return false;
    p.push = sub;
    this.save();
    return true;
  }

  revoke(jti) {
    if (!jti || this.revokedSet.has(jti)) return;
    this.revokedSet.add(jti);
    this.data.revoked.push(jti);
    while (this.data.revoked.length > MAX_REVOKED) this.revokedSet.delete(this.data.revoked.shift());
    this.save();
  }

  isRevoked(jti) { return this.revokedSet.has(jti); }
}

/** Denetim karakterlerini atar, kırpar, uzunluğu sınırlar. */
export function clean(s, max) {
  if (typeof s !== 'string') return '';
  // eslint-disable-next-line no-control-regex
  return s.replace(/[\u0000-\u001f\u007f<>]/g, '').trim().slice(0, max);
}
