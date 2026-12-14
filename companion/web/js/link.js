// Araç bağlantısı: HTTP API (eşleştirme, bildirim aboneliği), WebSocket sinyalleşme ve WebRTC (P2P).
// Sunucudan yalnız SDP/ICE geçer; durum, komutlar, görüntü ve ses araçla telefon arasında doğrudan (DTLS-SRTP) akar.

const KEY = 'bivaydi.link.v1';

export const auth = {
  load() {
    try { const v = JSON.parse(localStorage.getItem(KEY) || 'null'); return v && v.token ? v : null; } catch { return null; }
  },
  save(v) { localStorage.setItem(KEY, JSON.stringify(v)); },
  clear() { localStorage.removeItem(KEY); },
};

export async function api(path, { method = 'GET', body, token } = {}) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (token) headers.Authorization = `Bearer ${token}`;
  let res;
  try {
    res = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body), cache: 'no-store', credentials: 'omit' });
  } catch {
    return { status: 0, json: { error: 'network' } };
  }
  let json = {};
  try { json = await res.json(); } catch { /* boş gövde */ }
  return { status: res.status, json };
}

export const PAIR_ERRORS = {
  format: 'Kod 6 rakamdan oluşmalı.',
  invalid: 'Kod geçersiz ya da süresi dolmuş. Araçta yeni kod alın.',
  locked: 'Çok fazla hatalı deneme. Birkaç dakika sonra tekrar deneyin.',
  rate: 'Çok sık denendi. Biraz bekleyin.',
  max_phones: 'Bu araca en fazla 8 telefon eşleşebilir. Araçtan birini kaldırın.',
  network: 'Sunucuya ulaşılamadı. İnternet bağlantınızı kontrol edin.',
};

const rnd = () => Math.random().toString(36).slice(2, 10) + Date.now().toString(36);

/**
 * Olaylar (EventTarget): 'state' (bağlantı durumu), 'status', 'cameras', 'session', 'event', 'events', 'trips',
 * 'stream' (uzak MediaStream), 'revoked'.
 */
export class CarLink extends EventTarget {
  constructor(creds) {
    super();
    this.creds = creds;
    this.ws = null;
    this.wsState = 'offline';
    this.carOnline = false;
    this.peerState = 'idle';
    this.iceServers = [];
    this.pc = null;
    this.dc = null;
    this.session = null;
    this.pending = new Map();
    this.blobs = new Map();
    this.pendingCandidates = [];
    this.remoteStream = new MediaStream();
    this.audioTx = null;
    this.micTrack = null;
    this.retry = 0;
    this.stopped = false;
    this.seq = 0;
    this._onVisible = () => { if (document.visibilityState === 'visible') this.wake(); };
  }

  /** Komut gönderilebilir mi: veri kanalı açık (ICE "connected" olayı bazen kanaldan sonra gelir). */
  get connected() { return !!this.dc && this.dc.readyState === 'open'; }

  start() {
    this.stopped = false;
    document.addEventListener('visibilitychange', this._onVisible);
    this._connect();
  }

  stop() {
    this.stopped = true;
    document.removeEventListener('visibilitychange', this._onVisible);
    clearTimeout(this.retryTimer);
    this._closePeer('stop');
    this.releaseMic();
    if (this.ws) { try { this.ws.close(1000); } catch { /* yok say */ } }
    this.ws = null;
  }

  /** Uygulama öne gelince: kopmuş bağlantıyı hemen yeniden kur. */
  wake() {
    if (this.stopped) return;
    if (!this.ws || this.ws.readyState > 1) { clearTimeout(this.retryTimer); this.retry = 0; this._connect(); return; }
    if (this.carOnline && this.peerState !== 'connected' && this.peerState !== 'connecting') this._startPeer();
  }

  _emit(type, detail) { this.dispatchEvent(new CustomEvent(type, { detail })); }
  _setState() { this._emit('state', { ws: this.wsState, car: this.carOnline, peer: this.peerState }); }

  // ------------------------------------------------------------------ WebSocket

  _connect() {
    if (this.stopped) return;
    this.wsState = 'connecting';
    this._setState();
    const proto = location.protocol === 'https:' ? 'wss:' : 'ws:';
    const ws = new WebSocket(`${proto}//${location.host}/ws`);
    this.ws = ws;
    ws.onopen = () => ws.send(JSON.stringify({ t: 'auth', token: this.creds.token }));
    ws.onmessage = (e) => { let m; try { m = JSON.parse(e.data); } catch { return; } this._onServer(m); };
    ws.onclose = (e) => {
      if (this.ws !== ws) return;
      this.wsState = 'offline';
      this.carOnline = false;
      this._setState();
      if (e.code === 4401 || e.code === 4403) { this._emit('revoked', { code: e.code }); return; }
      if (this.stopped) return;
      const wait = Math.min(30_000, 1000 * 2 ** this.retry++) + Math.random() * 500;
      this.retryTimer = setTimeout(() => this._connect(), wait);
    };
    ws.onerror = () => {};
  }

  _sendServer(obj) { if (this.ws && this.ws.readyState === 1) this.ws.send(JSON.stringify(obj)); }

  _onServer(m) {
    switch (m.t) {
      case 'hello':
        this.retry = 0;
        this.wsState = 'online';
        this.iceServers = Array.isArray(m.iceServers) ? m.iceServers : [];
        this.carOnline = !!m.carOnline;
        if (m.carName) this.creds.carName = m.carName;
        this._setState();
        if (this.carOnline) this._startPeer();
        break;
      case 'presence':
        if (typeof m.car === 'boolean') {
          this.carOnline = m.car;
          this._setState();
          if (m.car) setTimeout(() => this._startPeer(), 400); else this._closePeer('car offline');
        }
        break;
      case 'signal':
        this._onSignal(m.data);
        break;
      case 'ice':
        if (Array.isArray(m.iceServers)) this.iceServers = m.iceServers;
        break;
      case 'event':
        this._emit('event', m);
        break;
      case 'error':
        if (m.error === 'car_offline') { this.carOnline = false; this._closePeer('car offline'); this._setState(); }
        break;
      default:
        break;
    }
  }

  // ------------------------------------------------------------------ WebRTC

  _startPeer() {
    if (this.stopped || !this.carOnline) return;
    this._closePeer('restart');
    this.session = rnd();
    this.peerState = 'connecting';
    this._setState();
    const pc = new RTCPeerConnection({ iceServers: this.iceServers, bundlePolicy: 'max-bundle' });
    this.pc = pc;
    this.remoteStream = new MediaStream();
    this._emit('stream', this.remoteStream);
    const dc = pc.createDataChannel('ctl', { ordered: true });
    this.dc = dc;
    pc.addTransceiver('video', { direction: 'recvonly' });
    this.audioTx = pc.addTransceiver('audio', { direction: 'sendrecv' });
    if (this.micTrack) this.audioTx.sender.replaceTrack(this.micTrack).catch(() => {});

    pc.ontrack = (e) => {
      if (!this.remoteStream.getTracks().includes(e.track)) this.remoteStream.addTrack(e.track);
      this._emit('stream', this.remoteStream);
    };
    pc.onicecandidate = (e) => {
      this._sendServer({ t: 'signal', data: { type: 'candidate', session: this.session, candidate: e.candidate ? e.candidate.toJSON() : null } });
    };
    pc.onconnectionstatechange = () => {
      if (this.pc !== pc) return;
      const s = pc.connectionState;
      if (s === 'connected') { this.peerState = 'connected'; this._setState(); }
      if (s === 'failed') { this.peerState = 'failed'; this._setState(); this._restartSoon(2000); }
      if (s === 'disconnected') { this.peerState = 'connecting'; this._setState(); this._restartSoon(8000); }
    };
    dc.onopen = () => {
      if (this.dc !== dc) return;
      this.peerState = 'connected';
      this._setState();
      this.request('status');
      this.request('cameras');
    };
    dc.onclose = () => { if (this.dc === dc) { this.peerState = this.pc ? 'connecting' : 'idle'; this._setState(); } };
    dc.onmessage = (e) => { let m; try { m = JSON.parse(e.data); } catch { return; } this._onCar(m); };

    (async () => {
      const offer = await pc.createOffer();
      await pc.setLocalDescription(offer);
      this._sendServer({ t: 'signal', data: { type: 'offer', sdp: pc.localDescription.sdp, session: this.session } });
    })().catch(() => this._restartSoon(3000));
  }

  _restartSoon(ms) {
    clearTimeout(this.restartTimer);
    const pc = this.pc;
    this.restartTimer = setTimeout(() => {
      if (this.pc === pc && pc && pc.connectionState !== 'connected') this._startPeer();
    }, ms);
  }

  async _onSignal(d) {
    if (!d || !this.pc || (d.session && d.session !== this.session)) return;
    try {
      if (d.type === 'answer') {
        await this.pc.setRemoteDescription({ type: 'answer', sdp: d.sdp });
        for (const c of this.pendingCandidates.splice(0)) await this.pc.addIceCandidate(c).catch(() => {});
      } else if (d.type === 'candidate') {
        if (!d.candidate) return;
        if (!this.pc.remoteDescription) this.pendingCandidates.push(d.candidate);
        else await this.pc.addIceCandidate(d.candidate).catch(() => {});
      } else if (d.type === 'bye') {
        this._closePeer('bye');
        this._restartSoon(1500);
      } else if (d.type === 'restart') {
        this._startPeer();
      }
    } catch {
      this._restartSoon(3000);
    }
  }

  _closePeer(reason) {
    clearTimeout(this.restartTimer);
    for (const [, p] of this.pending) { clearTimeout(p.timer); p.resolve({ ok: false, msg: 'Bağlantı kapandı' }); }
    this.pending.clear();
    this.blobs.clear();
    this.pendingCandidates = [];
    if (this.pc) {
      if (reason !== 'car offline') this._sendServer({ t: 'signal', data: { type: 'bye', session: this.session } });
      try { this.pc.close(); } catch { /* yok say */ }
    }
    this.pc = null;
    this.dc = null;
    this.audioTx = null;
    this.peerState = 'idle';
    this._setState();
  }

  _onCar(m) {
    switch (m.type) {
      case 'ack': {
        const p = this.pending.get(m.id);
        if (!p) return;
        this.pending.delete(m.id);
        clearTimeout(p.timer);
        const chunks = this.blobs.get(m.id);
        this.blobs.delete(m.id);
        let blob = null;
        if (chunks && chunks.done) {
          const bin = atob(chunks.parts.join(''));
          const bytes = new Uint8Array(bin.length);
          for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
          blob = new Blob([bytes], { type: chunks.mime || 'image/jpeg' });
        }
        p.resolve({ ok: !!m.ok, msg: m.msg || '', data: m.data, blob });
        return;
      }
      case 'blob': {
        if (!this.pending.has(m.id)) return;
        let b = this.blobs.get(m.id);
        if (!b) { b = { parts: [], mime: m.mime, done: false, size: 0 }; this.blobs.set(m.id, b); }
        if (typeof m.data !== 'string' || m.seq !== b.parts.length) return;
        b.size += m.data.length;
        if (b.size > 4_000_000) { this.blobs.delete(m.id); return; }
        b.parts.push(m.data);
        if (m.last) b.done = true;
        return;
      }
      case 'status':
      case 'cameras':
      case 'session':
      case 'events':
      case 'trips':
      case 'event':
        this._emit(m.type, m);
        return;
      default:
    }
  }

  /** Araca beyaz listedeki bir komut gönderir; araç yanıtı (ack) ile çözülür. */
  request(cmd, args = {}, timeoutMs = 12_000) {
    return new Promise((resolve) => {
      if (!this.connected) { resolve({ ok: false, msg: 'Araçla doğrudan bağlantı yok' }); return; }
      const id = `${++this.seq}`;
      const timer = setTimeout(() => { this.pending.delete(id); this.blobs.delete(id); resolve({ ok: false, msg: 'Araç yanıt vermedi' }); }, timeoutMs);
      this.pending.set(id, { resolve, timer });
      try { this.dc.send(JSON.stringify({ id, cmd, ...args })); } catch { clearTimeout(timer); this.pending.delete(id); resolve({ ok: false, msg: 'Gönderilemedi' }); }
    });
  }

  // ------------------------------------------------------------------ iki yönlü ses

  /** Bas-konuş: telefon mikrofonu → araç hoparlörü. Mikrofon izni ilk basışta istenir. */
  async talk(on) {
    if (on) {
      if (!this.micTrack) {
        const stream = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true }, video: false });
        this.micTrack = stream.getAudioTracks()[0];
      }
      this.micTrack.enabled = true;
      if (this.audioTx) await this.audioTx.sender.replaceTrack(this.micTrack);
    } else if (this.micTrack) {
      this.micTrack.enabled = false;
    }
    return this.request('talk', { on });
  }

  /** Mikrofonu tamamen bırakır (sekme değişince; iOS turuncu nokta söner). */
  releaseMic() {
    if (this.audioTx) this.audioTx.sender.replaceTrack(null).catch(() => {});
    if (this.micTrack) { this.micTrack.stop(); this.micTrack = null; }
  }
}

// ------------------------------------------------------------------ Web Push

function urlB64ToUint8Array(s) {
  const pad = '='.repeat((4 - (s.length % 4)) % 4);
  const raw = atob((s + pad).replace(/-/g, '+').replace(/_/g, '/'));
  return Uint8Array.from(raw, (c) => c.charCodeAt(0));
}

export function pushSupported() {
  return 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window;
}

/** Kullanıcı dokunuşuyla çağrılmalı (iOS izin penceresi). */
export async function enablePush(token) {
  if (!pushSupported()) return { ok: false, msg: 'Bu tarayıcı bildirimleri desteklemiyor. iPhone\'da önce Ana Ekrana Ekleyin (iOS 16.4+).' };
  const perm = await Notification.requestPermission();
  if (perm !== 'granted') return { ok: false, msg: 'Bildirim izni verilmedi (Ayarlar → Bildirimler → bivaydi).' };
  const key = await api('/api/push/key');
  if (key.status !== 200) return { ok: false, msg: 'Sunucuda bildirim kapalı.' };
  const reg = await navigator.serviceWorker.ready;
  let sub = await reg.pushManager.getSubscription();
  if (!sub) sub = await reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: urlB64ToUint8Array(key.json.publicKey) });
  const r = await api('/api/push/subscribe', { method: 'POST', body: sub.toJSON(), token });
  return r.status === 200 ? { ok: true, msg: 'Bildirimler açık.' } : { ok: false, msg: 'Abonelik kaydedilemedi.' };
}

export async function disablePush(token) {
  if (pushSupported()) {
    const reg = await navigator.serviceWorker.getRegistration();
    const sub = reg && (await reg.pushManager.getSubscription());
    if (sub) await sub.unsubscribe().catch(() => {});
  }
  await api('/api/push/unsubscribe', { method: 'POST', body: {}, token });
}
