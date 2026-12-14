// WebSocket ileti doğrulaması (saf; birim testli). Sunucudan YALNIZ sinyal (SDP/ICE) ve küçük olaylar geçer;
// telemetri, görüntü, ses, komutlar araç ↔ telefon arasında doğrudan (WebRTC veri kanalı / SRTP) gider.

export const MAX_MESSAGE_BYTES = 64 * 1024;
export const MAX_SDP = 24 * 1024;
export const MAX_CANDIDATE = 2048;

const COMMON = new Set(['auth', 'ping', 'signal', 'ice']);
const CAR_ONLY = new Set(['event', 'pair.begin', 'pair.cancel', 'phones.list', 'phone.revoke']);
const SIGNAL_TYPES = new Set(['offer', 'answer', 'candidate', 'bye', 'restart']);
export const EVENT_KINDS = Object.freeze(['sentry', 'charge_done', 'link']);

export function allowedTypes(role) {
  return role === 'car' ? new Set([...COMMON, ...CAR_ONLY]) : new Set(COMMON);
}

const isStr = (v, max) => typeof v === 'string' && v.length <= max;

function validSignalData(d) {
  if (!d || typeof d !== 'object' || Array.isArray(d)) return false;
  if (!SIGNAL_TYPES.has(d.type)) return false;
  const keys = Object.keys(d);
  if (keys.some((k) => !['type', 'sdp', 'candidate', 'session'].includes(k))) return false;
  if (d.session !== undefined && !isStr(d.session, 64)) return false;
  switch (d.type) {
    case 'offer':
    case 'answer':
      return isStr(d.sdp, MAX_SDP) && d.sdp.startsWith('v=0');
    case 'candidate': {
      const c = d.candidate;
      if (c === null) return true; // ICE toplama bitti
      if (!c || typeof c !== 'object') return false;
      if (!isStr(c.candidate, MAX_CANDIDATE)) return false;
      if (c.sdpMid !== undefined && c.sdpMid !== null && !isStr(c.sdpMid, 64)) return false;
      if (c.sdpMLineIndex !== undefined && c.sdpMLineIndex !== null && !(Number.isInteger(c.sdpMLineIndex) && c.sdpMLineIndex >= 0 && c.sdpMLineIndex < 16)) return false;
      return true;
    }
    default:
      return true;
  }
}

/**
 * Ham metni ayrıştırır ve role göre doğrular. Dönen: { ok: true, msg } | { ok: false, error }.
 * [authed]=false iken yalnız "auth" kabul edilir.
 */
export function parseClientMessage(text, role, authed) {
  if (typeof text !== 'string' || Buffer.byteLength(text) > MAX_MESSAGE_BYTES) return { ok: false, error: 'too_large' };
  let m;
  try { m = JSON.parse(text); } catch { return { ok: false, error: 'bad_json' }; }
  if (!m || typeof m !== 'object' || Array.isArray(m) || typeof m.t !== 'string') return { ok: false, error: 'bad_shape' };
  if (!authed) {
    if (m.t !== 'auth' || !isStr(m.token, 2048)) return { ok: false, error: 'auth_required' };
    return { ok: true, msg: { t: 'auth', token: m.token } };
  }
  if (!allowedTypes(role).has(m.t) || m.t === 'auth') return { ok: false, error: 'type_not_allowed' };
  switch (m.t) {
    case 'ping':
    case 'ice':
    case 'pair.begin':
    case 'pair.cancel':
    case 'phones.list':
      return { ok: true, msg: { t: m.t } };
    case 'signal': {
      if (!validSignalData(m.data)) return { ok: false, error: 'bad_signal' };
      if (role === 'car' && !isStr(m.to, 64)) return { ok: false, error: 'missing_to' };
      return { ok: true, msg: { t: 'signal', to: role === 'car' ? m.to : 'car', data: m.data } };
    }
    case 'event': {
      if (!EVENT_KINDS.includes(m.kind)) return { ok: false, error: 'bad_kind' };
      if (!isStr(m.title, 80) || (m.body !== undefined && !isStr(m.body, 240))) return { ok: false, error: 'bad_event' };
      if (m.tag !== undefined && !isStr(m.tag, 64)) return { ok: false, error: 'bad_event' };
      return { ok: true, msg: { t: 'event', kind: m.kind, title: m.title, body: m.body || '', tag: m.tag || m.kind } };
    }
    case 'phone.revoke':
      if (!isStr(m.id, 64)) return { ok: false, error: 'bad_id' };
      return { ok: true, msg: { t: 'phone.revoke', id: m.id } };
    default:
      return { ok: false, error: 'type_not_allowed' };
  }
}
