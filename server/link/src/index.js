// Giriş noktası: ortam değişkenlerinden yapılandırma. Gizli değerler (JWT_SECRET, TURN_SECRET) yalnız sunucudaki
// secrets.env dosyasından gelir (deploy.sh ilk dağıtımda üretir); hiçbir zaman günlüğe yazılmaz.
import path from 'node:path';
import { createLinkServer } from './server.js';
import { Store } from './store.js';
import { loadOrCreateVapid } from './webpush.js';

const env = process.env;
const dataDir = env.DATA_DIR || '/data';
const domain = (env.LINK_DOMAIN || '').trim();
const publicOrigin = env.PUBLIC_ORIGIN || (domain ? `https://${domain}` : '');

if (!env.JWT_SECRET || env.JWT_SECRET.length < 32) {
  console.error('JWT_SECRET eksik ya da kısa. server/link/deploy.sh sunucuda üretir (depoya girmez).');
  process.exit(1);
}

let vapid = null;
try {
  vapid = loadOrCreateVapid(dataDir);
} catch (e) {
  console.error('VAPID anahtarı hazırlanamadı; Web Push kapalı:', e.message);
}

const turnEnabled = env.TURN_ENABLED === 'true' && !!env.TURN_SECRET;
const app = createLinkServer({
  jwtSecret: env.JWT_SECRET,
  store: new Store(path.join(dataDir, 'state.json')),
  turn: { host: env.TURN_HOST || domain, port: Number(env.TURN_PORT || 3478), secret: env.TURN_SECRET || '', enabled: turnEnabled, ttlSec: 6 * 3600 },
  vapid,
  vapidSubject: env.VAPID_SUBJECT || (publicOrigin || 'mailto:admin@localhost'),
  publicOrigin,
  allowCarRegistration: env.ALLOW_CAR_REGISTRATION !== 'false',
  maxCars: Number(env.MAX_CARS || 3),
  trustProxy: env.TRUST_PROXY !== 'false',
  androidCertSha256: (env.ANDROID_CERT_SHA256 || '').trim() || null,
  androidPackage: 'com.bivaydi.companion',
});

const port = Number(env.PORT || 8080);
const addr = await app.listen(port, '0.0.0.0');
console.log(`bivaydi link :${addr.port} · köken ${publicOrigin || '(ayarlanmadı)'} · TURN ${turnEnabled ? 'açık' : 'kapalı'} · Web Push ${vapid ? 'açık' : 'kapalı'}`);

const stop = async () => { await app.close(); process.exit(0); };
process.on('SIGTERM', stop);
process.on('SIGINT', stop);
