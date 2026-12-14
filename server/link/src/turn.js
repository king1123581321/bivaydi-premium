// TURN kısa ömürlü REST kimlik bilgisi (coturn "use-auth-secret"): kullanıcı = "<bitiş>:<kimlik>",
// parola = base64(HMAC-SHA1(TURN_SECRET, kullanıcı)). Gizli değer yalnız sunucuda; istemciye yalnız türetilmiş parola gider.
import crypto from 'node:crypto';

export function turnCredentials(secret, id, ttlSec = 6 * 3600, nowSec = Math.floor(Date.now() / 1000)) {
  const username = `${nowSec + ttlSec}:${id}`;
  const credential = crypto.createHmac('sha1', secret).update(username).digest('base64');
  return { username, credential, ttl: ttlSec };
}

/**
 * RTCPeerConnection iceServers listesi. TURN yoksa yalnız STUN (aynı sunucudaki coturn ya da açık STUN).
 * cfg: { host, port, secret, ttlSec, enabled }
 */
export function iceServers(cfg, id, nowSec) {
  if (!cfg || !cfg.host) return [{ urls: ['stun:stun.l.google.com:19302'] }];
  const port = cfg.port || 3478;
  const stun = { urls: [`stun:${cfg.host}:${port}`] };
  if (!cfg.enabled || !cfg.secret) return [stun];
  const c = turnCredentials(cfg.secret, id, cfg.ttlSec, nowSec);
  return [stun, { urls: [`turn:${cfg.host}:${port}?transport=udp`, `turn:${cfg.host}:${port}?transport=tcp`], username: c.username, credential: c.credential }];
}
