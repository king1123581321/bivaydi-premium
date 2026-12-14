// bivaydi telefon uygulaması (PWA): eşleştirme, Durum, Kamera, Nöbetçi, Konfor, Ayarlar.
import { h, icon, toast, switchEl, clock, ago, fmt, isIOS, isStandalone } from './ui.js';
import { auth, api, CarLink, PAIR_ERRORS, enablePush, disablePush, pushSupported } from './link.js';
import { mapView, mapsLink } from './map.js';

const root = document.getElementById('app');
const TABS = [
  ['durum', 'Durum'],
  ['kamera', 'Kamera'],
  ['nobetci', 'Nöbetçi'],
  ['konfor', 'Konfor'],
  ['ayarlar', 'Ayarlar'],
];
const CAMERA_KEYS = [['front', 'Ön'], ['rear', 'Arka'], ['left', 'Sol'], ['right', 'Sağ']];

const S = {
  creds: auth.load(),
  link: null,
  conn: { ws: 'offline', car: false, peer: 'idle' },
  status: null,
  cameras: [],
  session: { camera: null, talk: false, listen: false, audioAllowed: false, audioReason: '' },
  events: null,
  trips: null,
  eventImage: null,
  snapshot: null,
  tab: 'durum',
  push: false,
  newEvents: 0,
};

// Kalıcı medya öğeleri: sekme değişince yeniden oluşturulmaz (görüntü kesilmez).
const videoEl = h('video', { autoplay: true, playsinline: true, muted: true });
videoEl.muted = true;
const audioEl = h('audio', { autoplay: true });

// ------------------------------------------------------------------ başlangıç

if ('serviceWorker' in navigator) {
  navigator.serviceWorker.register('/sw.js').catch(() => {});
  navigator.serviceWorker.addEventListener('message', (e) => {
    if (e.data && e.data.type === 'open' && typeof e.data.url === 'string') location.hash = new URL(e.data.url, location.origin).hash;
  });
}

window.addEventListener('hashchange', () => { const t = tabFromHash(); if (t && t !== S.tab) selectTab(t); });

function tabFromHash() {
  const k = location.hash.replace(/^#/, '');
  return TABS.some(([id]) => id === k) ? k : null;
}

function pairCodeFromHash() {
  const m = /pair=(\d{6})/.exec(location.hash);
  return m ? m[1] : '';
}

if (S.creds) startLink(); else renderPair();

// ------------------------------------------------------------------ eşleştirme

function deviceName() {
  const ua = navigator.userAgent;
  if (/iPhone/.test(ua)) return 'iPhone';
  if (/iPad/.test(ua) || isIOS()) return 'iPad';
  if (/Android/.test(ua)) return 'Android telefon';
  return 'Tarayıcı';
}

/** replaceChildren, null/false öğeleri atlayarak (iç içe diziler düzleşir). */
function setChildren(el, ...kids) {
  el.replaceChildren(...kids.flat(Infinity).filter((k) => k !== null && k !== undefined && k !== false));
}

function renderPair(error = '') {
  root.className = 'app bare';
  const code = h('input', {
    class: 'code num', inputmode: 'numeric', autocomplete: 'one-time-code', maxlength: '7', placeholder: '••••••',
    'aria-label': '6 haneli eşleştirme kodu', value: pairCodeFromHash(),
  });
  const name = h('input', { class: 'field', maxlength: '40', value: deviceName(), 'aria-label': 'Bu telefonun adı' });
  const btn = h('button', { class: 'btn primary block', text: 'Eşleştir' });
  const err = h('p', { class: 'muted small', role: 'alert', text: error });
  const iosNeedsInstall = isIOS() && !isStandalone();

  btn.addEventListener('click', async () => {
    const c = code.value.replace(/\D/g, '');
    if (c.length !== 6) { err.textContent = PAIR_ERRORS.format; return; }
    btn.disabled = true; btn.textContent = 'Eşleştiriliyor…';
    const r = await api('/api/pair', { method: 'POST', body: { code: c, name: name.value } });
    btn.disabled = false; btn.textContent = 'Eşleştir';
    if (r.status !== 201) { err.textContent = PAIR_ERRORS[r.json.error] || 'Eşleştirilemedi.'; return; }
    S.creds = { token: r.json.token, phoneId: r.json.phoneId, carId: r.json.carId, carName: r.json.carName };
    auth.save(S.creds);
    history.replaceState(null, '', '/#durum');
    toast(`${r.json.carName || 'Araç'} ile eşleşildi`);
    startLink();
  });
  code.addEventListener('input', () => { code.value = code.value.replace(/[^\d]/g, '').slice(0, 6); err.textContent = ''; });

  setChildren(root,
    h('div', { class: 'hero' },
      h('img', { src: '/icons/icon-192.png', alt: '' }),
      h('h1', { text: 'Aracınıza bağlanın' }),
      h('p', { class: 'muted', text: 'Durum, canlı kameralar, nöbetçi ve klima — doğrudan araçtan telefonunuza.' })),
    iosNeedsInstall ? h('div', { class: 'banner' },
      'iPhone\'da bildirimler ve kalıcı oturum için önce Ana Ekrana ekleyin: ',
      h('b', { text: 'Paylaş → Ana Ekrana Ekle' }),
      ', sonra uygulamayı ana ekrandan açıp kodu orada girin.',
      pairCodeFromHash() ? h('div', { style: { marginTop: '8px' } }, 'Kodunuz: ', h('b', { class: 'num', text: pairCodeFromHash() })) : null) : null,
    h('div', { class: 'card' },
      h('p', { class: 'eyebrow', text: 'Eşleştirme' }),
      h('ol', { class: 'steps' },
        h('li', { text: 'Araçta: Ayarlar → Telefon uygulaması → "Telefon ekle".' }),
        h('li', { text: 'Ekrandaki 6 haneli kodu girin (ya da QR\'ı telefon kamerasıyla okutun).' })),
      h('div', { class: 'stack', style: { marginTop: '16px' } }, code, name, btn, err)),
    h('p', { class: 'muted small', style: { textAlign: 'center' }, text: 'Görüntü ve ses sunucudan geçmez; araçla telefon arasında uçtan uca şifreli akar.' }),
  );
  if (!iosNeedsInstall) setTimeout(() => code.focus(), 300);
}

// ------------------------------------------------------------------ bağlantı

function startLink() {
  if (S.link) S.link.stop();
  const link = new CarLink(S.creds);
  S.link = link;
  link.addEventListener('state', (e) => { S.conn = e.detail; renderHeader(); if (S.conn.peer === 'connected') onConnected(); });
  link.addEventListener('status', (e) => { S.status = e.detail.data || null; if (['durum', 'konfor', 'nobetci'].includes(S.tab)) renderTab(); renderHeader(); });
  link.addEventListener('cameras', (e) => { S.cameras = e.detail.list || []; if (S.tab === 'kamera') renderTab(); });
  link.addEventListener('session', (e) => { S.session = { ...S.session, ...e.detail }; if (['kamera', 'nobetci'].includes(S.tab)) renderTab(); });
  link.addEventListener('events', (e) => { S.events = e.detail.list || []; if (S.tab === 'nobetci') renderTab(); });
  link.addEventListener('trips', (e) => { S.trips = e.detail.list || []; if (S.tab === 'durum') renderTab(); });
  link.addEventListener('event', (e) => {
    const m = e.detail;
    toast(m.title + (m.body ? ` · ${m.body}` : ''), 5000);
    // Android WebView kabuğu (Chrome yoksa): Web Push yok; uygulama arka plandayken yerel bildirim köprüsü.
    if (window.BivaydiAndroid && document.visibilityState !== 'visible') {
      try { window.BivaydiAndroid.notify(String(m.title || ''), String(m.body || '')); } catch { /* yok say */ }
    }
    if (m.kind === 'sentry') {
      if (S.tab === 'nobetci') link.request('sentry.events'); else { S.newEvents++; renderTabs(); }
    }
  });
  link.addEventListener('stream', (e) => { videoEl.srcObject = e.detail; audioEl.srcObject = e.detail; });
  link.addEventListener('revoked', () => {
    link.stop();
    auth.clear();
    S.creds = null; S.link = null;
    renderPair('Bu telefonun eşleşmesi kaldırıldı. Yeniden eşleştirmek için araçta yeni kod alın.');
  });
  link.start();
  S.tab = tabFromHash() || 'durum';
  renderMain();
  api('/api/me', { token: S.creds.token }).then((r) => {
    if (r.status === 401) { link.dispatchEvent(new CustomEvent('revoked')); return; }
    if (r.status === 200) { S.push = !!r.json.push; S.creds.carName = r.json.carName; auth.save(S.creds); renderHeader(); if (S.tab === 'ayarlar') renderTab(); }
  });
}

function onConnected() {
  if (S.tab === 'durum' && !S.trips) S.link.request('trips');
  if (S.tab === 'nobetci') S.link.request('sentry.events');
}

// Durum her 15 sn tazelenir (uygulama öndeyken; araç kendisi de değişiklikte gönderir).
setInterval(() => {
  if (S.link && S.link.connected && document.visibilityState === 'visible') S.link.request('status');
}, 15_000);

// ------------------------------------------------------------------ iskelet

let headerEl, contentEl, tabsEl;

function renderMain() {
  root.className = 'app';
  headerEl = h('header', { class: 'top' });
  contentEl = h('main');
  tabsEl = h('nav', { class: 'tabs', 'aria-label': 'Bölümler' });
  root.replaceChildren(headerEl, contentEl);
  document.body.querySelector('.tabs')?.remove();
  document.body.append(tabsEl);
  renderHeader(); renderTabs(); renderTab();
}

function connLabel() {
  const c = S.conn;
  if (c.ws === 'connecting') return ['wait', 'Bağlanıyor'];
  if (c.ws !== 'online') return ['off', 'Sunucu yok'];
  if (!c.car) return ['off', 'Araç çevrimdışı'];
  if (c.peer === 'connected') return ['on', 'Doğrudan bağlı'];
  if (c.peer === 'failed') return ['off', 'Doğrudan bağlantı kurulamadı'];
  return ['wait', 'Araca bağlanıyor'];
}

function renderHeader() {
  if (!headerEl) return;
  const [cls, text] = connLabel();
  const title = TABS.find(([id]) => id === S.tab)?.[1] || '';
  headerEl.replaceChildren(
    h('div', { style: { flex: '1' } },
      h('h1', { text: title }),
      h('div', { class: 'sub', text: S.creds?.carName || 'Aracım' })),
    h('span', { class: 'pill' }, h('span', { class: `dot ${cls}` }), text),
  );
}

function renderTabs() {
  if (!tabsEl) return;
  tabsEl.replaceChildren(...TABS.map(([id, label]) => {
    const b = h('button', { class: S.tab === id ? 'on' : '', 'aria-current': S.tab === id ? 'page' : null, 'aria-label': label },
      icon(id), h('span', { text: label }),
      id === 'nobetci' && S.newEvents > 0 ? h('i', { class: 'badge' }) : null);
    b.addEventListener('click', () => selectTab(id));
    return b;
  }));
}

function selectTab(id) {
  const prev = S.tab;
  if (prev === id) return;
  // Kameradan çıkınca akış durur (araçta kamera boşa çıkar); nöbetçiden çıkınca mikrofon bırakılır.
  if (prev === 'kamera' && S.session.camera && S.link) S.link.request('camera.stop');
  if (prev === 'nobetci' && S.link) {
    if (S.session.talk) S.link.talk(false);
    if (S.session.listen) S.link.request('listen', { on: false });
    S.link.releaseMic();
  }
  S.tab = id;
  history.replaceState(null, '', `#${id}`);
  if (id === 'nobetci') { S.newEvents = 0; S.link?.request('sentry.events'); }
  if (id === 'durum') S.link?.request('trips');
  renderHeader(); renderTabs(); renderTab();
  window.scrollTo({ top: 0 });
}

function renderTab() {
  if (!contentEl) return;
  const view = { durum: viewStatus, kamera: viewCamera, nobetci: viewSentry, konfor: viewComfort, ayarlar: viewSettings }[S.tab];
  setChildren(contentEl, view());
}

function needPeer() {
  if (S.conn.peer === 'connected') return null;
  const [, text] = connLabel();
  return h('div', { class: 'banner blue' },
    `${text}. `, S.conn.car ? 'Araçla doğrudan bağlantı kuruluyor…' : 'Araçta bivaydi açık ve "Telefon bağlantısı" etkin olmalı.');
}

function noData(text = 'Araç verisi yok') {
  return h('span', { class: 'nodata' }, h('span', { class: 'tag gray', text: 'VERİ YOK' }), text);
}

// ------------------------------------------------------------------ Durum

function viewStatus() {
  const st = S.status;
  const out = [needPeer()];
  if (!st) { out.push(h('div', { class: 'card muted', text: 'Durum bekleniyor…' })); return out; }

  const b = st.battery;
  out.push(h('div', { class: 'card' },
    h('div', { class: 'row between' },
      h('p', { class: 'eyebrow', text: 'Pil ve menzil' }),
      st.demo ? h('span', { class: 'tag orange', text: 'DOĞRULANMADI' }) : null),
    b && typeof b.soc === 'number'
      ? [h('div', { class: 'row between' },
          h('div', { class: 'big num' }, fmt.num(b.soc), h('small', { text: '%' })),
          h('div', { style: { textAlign: 'right' } },
            h('div', { class: 'title num', text: typeof b.rangeKm === 'number' ? `${fmt.num(b.rangeKm)} km` : '—' }),
            h('div', { class: 'muted small', text: 'tahmini menzil' }))),
        h('div', { class: 'bar' }, h('i', { style: { width: `${Math.max(2, Math.min(100, b.soc))}%` } }))]
      : noData(st.demo ? 'Araç verisi doğrulanmadı (OEM verisi okunamıyor)' : 'Pil bilgisi okunamıyor'),
    st.updatedAt ? h('p', { class: 'muted small', style: { marginTop: '12px' }, text: `Güncellendi ${ago(st.updatedAt)}` }) : null,
  ));

  const loc = st.location;
  out.push(h('div', { class: 'card' },
    h('div', { class: 'row between' }, h('p', { class: 'eyebrow', text: 'Konum' }),
      loc ? h('a', { class: 'small', href: mapsLink(loc.lat, loc.lon), target: '_blank', rel: 'noopener', style: { color: 'var(--blue)' }, text: 'Haritada aç' }) : null),
    loc ? [mapView(loc.lat, loc.lon), h('p', { class: 'muted small', style: { marginTop: '10px' }, text: `±${fmt.num(loc.accuracyM)} m · ${ago(loc.at)}` })]
      : noData('Konum alınamadı (GPS kapalı ya da izin yok)'),
  ));

  const d = st.doors;
  const lockText = st.locked === true ? 'Kilitli' : st.locked === false ? 'Kilit açık' : 'Kilit durumu bilinmiyor';
  const doorCls = (v) => (v === true ? ' open' : '');
  out.push(h('div', { class: 'card' },
    h('div', { class: 'row between' }, h('p', { class: 'eyebrow', text: 'Kapılar ve kilit' }),
      h('span', { class: `tag ${st.locked === true ? 'green' : st.locked === false ? 'orange' : 'gray'}`, text: lockText })),
    d ? h('div', { class: 'car', 'aria-label': 'Kapı durumu' },
      h('div', { class: 'glass' }),
      h('i', { class: `door fl${doorCls(d.fl)}` }), h('i', { class: `door fr${doorCls(d.fr)}` }),
      h('i', { class: `door rl${doorCls(d.rl)}` }), h('i', { class: `door rr${doorCls(d.rr)}` }),
      h('i', { class: `trunk${doorCls(d.trunk)}` })) : noData('Kapı bilgisi okunamıyor'),
    d ? h('p', { class: 'muted small', style: { textAlign: 'center' }, text: d.anyOpen === true ? 'Açık kapı/bagaj var' : d.anyOpen === false ? 'Tüm kapılar kapalı' : '' }) : null,
  ));

  const t = st.tires;
  const tire = (label, v) => h('div', { class: `tire${v && v.low ? ' low' : ''}` },
    h('b', { class: 'num', text: v ? fmt.num(v.bar, 1) : '—' }), h('span', { class: 'muted small', text: `${label}${v && typeof v.c === 'number' ? ` · ${fmt.num(v.c)}°` : ''}` }));
  out.push(h('div', { class: 'card' },
    h('p', { class: 'eyebrow', text: 'Lastik basıncı (bar)' }),
    t ? h('div', { class: 'grid2' }, tire('Sol ön', t.fl), tire('Sağ ön', t.fr), tire('Sol arka', t.rl), tire('Sağ arka', t.rr)) : noData('Lastik verisi yok'),
  ));

  const temps = st.temps || {};
  out.push(h('div', { class: 'grid2' },
    h('div', { class: 'card tight' }, h('p', { class: 'eyebrow', text: 'İç' }), h('div', { class: 'title num', text: typeof temps.inside === 'number' ? `${fmt.num(temps.inside)}°` : '—' })),
    h('div', { class: 'card tight' }, h('p', { class: 'eyebrow', text: 'Dış' }), h('div', { class: 'title num', text: typeof temps.outside === 'number' ? `${fmt.num(temps.outside)}°` : '—' })),
  ));

  out.push(h('div', { class: 'card' },
    h('p', { class: 'eyebrow', text: 'Son yolculuklar' }),
    S.trips === null ? h('p', { class: 'muted small', text: 'Yükleniyor…' })
      : S.trips.length === 0 ? h('p', { class: 'muted small', text: 'Kayıtlı yolculuk yok.' })
        : S.trips.slice(0, 8).map((tr) => h('div', { class: 'event' },
          h('div', { class: 'meta' },
            h('b', { text: `${fmt.num(tr.distanceKm, 1)} km · ${fmt.dur(tr.durationMs)}` }),
            h('span', { class: 'muted small', text: `${clock(tr.startMs)}${typeof tr.kwhPer100 === 'number' ? ` · ${fmt.num(tr.kwhPer100, 1)} kWh/100 km` : ''}` })),
          typeof tr.score === 'number' ? h('span', { class: 'tag green num', text: `${tr.score}` }) : null)),
  ));
  return out;
}

// ------------------------------------------------------------------ Kamera

function viewCamera() {
  const out = [needPeer()];
  const sess = S.session;
  const avail = new Map(S.cameras.map((c) => [c.key, c]));
  const seg = h('div', { class: 'seg', role: 'tablist' }, CAMERA_KEYS.map(([key, label]) => {
    const c = avail.get(key);
    const b = h('button', { class: sess.camera === key ? 'on' : '', disabled: !c || !c.available || !S.link?.connected, text: label });
    b.addEventListener('click', async () => {
      const r = await S.link.request('camera.start', { camera: key }, 15_000);
      if (!r.ok) toast(r.msg || 'Kamera açılamadı');
    });
    return b;
  }));
  const extra = S.cameras.filter((c) => !CAMERA_KEYS.some(([k]) => k === c.key));

  const live = sess.camera && S.conn.peer === 'connected';
  const box = h('div', { class: 'video' }, videoEl,
    live ? h('span', { class: 'live tag red', text: '● CANLI' }) : null,
    live ? null : h('div', { class: 'overlay', text: S.cameras.length ? 'Bir kamera seçin' : 'Aracın erişebildiği kamera bulunamadı ya da liste bekleniyor' }));
  if (live) videoEl.play().catch(() => {});

  const stop = h('button', { class: 'btn', disabled: !sess.camera, text: 'Durdur' });
  stop.addEventListener('click', () => S.link.request('camera.stop'));
  const snap = h('button', { class: 'btn', disabled: !S.link?.connected, text: 'Anlık görüntü' });
  snap.addEventListener('click', async () => {
    snap.disabled = true;
    const r = await S.link.request('snapshot', {}, 20_000);
    snap.disabled = false;
    if (!r.ok || !r.blob) { toast(r.msg || 'Görüntü alınamadı'); return; }
    if (S.snapshot) URL.revokeObjectURL(S.snapshot);
    S.snapshot = URL.createObjectURL(r.blob);
    renderTab();
  });

  out.push(h('div', { class: 'card' },
    h('p', { class: 'eyebrow', text: 'Canlı kamera' }), seg,
    extra.length ? h('div', { class: 'btns', style: { marginTop: '10px' } }, extra.map((c) => {
      const b = h('button', { class: `btn${sess.camera === c.key ? ' primary' : ''}`, disabled: !c.available, text: c.label });
      b.addEventListener('click', () => S.link.request('camera.start', { camera: c.key }, 15_000).then((r) => { if (!r.ok) toast(r.msg); }));
      return b;
    })) : null,
    h('div', { style: { marginTop: '14px' } }, box),
    h('div', { class: 'btns', style: { marginTop: '14px' } }, stop, snap),
    sess.cameraNote ? h('p', { class: 'muted small', style: { marginTop: '10px' }, text: sess.cameraNote } ) : null,
    S.snapshot ? [h('img', { class: 'sheet-img', src: S.snapshot, alt: 'Anlık görüntü' }),
      h('a', { class: 'btn block', href: S.snapshot, download: `bivaydi-${Date.now()}.jpg`, style: { marginTop: '10px' }, text: 'Kaydet' })] : null,
  ));
  out.push(h('p', { class: 'muted small', style: { padding: '0 8px' },
    text: 'İzlerken araç ekranında "Telefon bağlı · kamera izleniyor" rozeti görünür. Görüntü sunucuya uğramaz; araçla telefon arasında şifreli akar.' }));
  return out;
}

// ------------------------------------------------------------------ Nöbetçi

function viewSentry() {
  const out = [needPeer()];
  const st = S.status || {};
  const sentry = st.sentry || {};
  const sess = S.session;
  out.push(h('div', { class: 'card' },
    h('div', { class: 'row between' },
      h('div', {}, h('div', { class: 'title', text: 'Nöbetçi' }), h('div', { class: 'muted small', text: sentry.text || (sentry.armed ? 'Açık' : 'Kapalı') })),
      switchEl(!!sentry.armed, async (on) => {
        const r = await S.link.request('sentry.set', { on });
        toast(r.msg || (r.ok ? (on ? 'Nöbetçi açıldı' : 'Nöbetçi kapatıldı') : 'Yapılamadı'));
        S.link.request('status');
      }, !S.link?.connected)),
  ));

  // İki yönlü ses
  const ptt = h('button', { class: `btn ptt${sess.talk ? ' on' : ''}`, disabled: !S.link?.connected || !sess.audioAllowed, 'aria-label': 'Bas konuş' },
    sess.talk ? 'Konuşuyorsunuz…' : 'Bas · konuş', h('span', { text: 'Sesiniz aracın hoparlöründen duyulur' }));
  let holding = false;
  const down = async (e) => {
    e.preventDefault();
    if (holding) return;
    holding = true;
    ptt.classList.add('on');
    try {
      const r = await S.link.talk(true);
      if (!r.ok) { toast(r.msg || 'Ses açılamadı'); ptt.classList.remove('on'); holding = false; }
    } catch { toast('Mikrofon izni verilmedi'); ptt.classList.remove('on'); holding = false; }
  };
  const up = () => { if (!holding) return; holding = false; ptt.classList.remove('on'); S.link.talk(false); };
  ptt.addEventListener('pointerdown', down);
  ptt.addEventListener('pointerup', up);
  ptt.addEventListener('pointercancel', up);
  ptt.addEventListener('pointerleave', up);
  ptt.addEventListener('contextmenu', (e) => e.preventDefault());

  out.push(h('div', { class: 'card' },
    h('p', { class: 'eyebrow', text: 'İki yönlü ses' }),
    sess.audioAllowed ? null : h('div', { class: 'banner', text: sess.audioReason || 'Ses yalnız araç P\'deyken kullanılabilir.' }),
    ptt,
    h('div', { class: 'row between', style: { marginTop: '16px' } },
      h('div', {}, h('b', { text: 'Aracı dinle' }), h('div', { class: 'muted small', text: 'Araç mikrofonu → telefon' })),
      switchEl(!!sess.listen, async (on) => {
        if (on) audioEl.play().catch(() => {});
        const r = await S.link.request('listen', { on });
        if (!r.ok) toast(r.msg || 'Açılamadı');
      }, !S.link?.connected || !sess.audioAllowed)),
  ));

  const list = S.events;
  out.push(h('div', { class: 'card' },
    h('div', { class: 'row between' }, h('p', { class: 'eyebrow', text: 'Olaylar' }),
      h('button', { class: 'pill', text: 'Yenile', onclick: () => S.link?.request('sentry.events') })),
    list === null ? h('p', { class: 'muted small', text: 'Yükleniyor…' })
      : list.length === 0 ? h('p', { class: 'muted small', text: 'Olay yok.' })
        : list.slice(0, 30).map((ev) => {
          const row = h('div', { class: 'event' },
            h('div', { class: 'thumb' }),
            h('div', { class: 'meta' }, h('b', { text: ev.title || ev.note || 'Olay' }), h('span', { class: 'muted small', text: `${clock(ev.time)} · ${ev.camera ? `kamera ${ev.camera}` : ''}` })),
            ev.hasImage ? h('span', { class: 'tag gray', text: 'GÖRÜNTÜ' }) : null);
          if (ev.hasImage) {
            row.addEventListener('click', async () => {
              const r = await S.link.request('sentry.image', { event: ev.id }, 20_000);
              if (!r.ok || !r.blob) { toast(r.msg || 'Görüntü alınamadı'); return; }
              if (S.eventImage) URL.revokeObjectURL(S.eventImage.url);
              S.eventImage = { id: ev.id, url: URL.createObjectURL(r.blob) };
              renderTab();
            });
          }
          const img = S.eventImage && S.eventImage.id === ev.id ? h('img', { class: 'sheet-img', src: S.eventImage.url, alt: 'Olay görüntüsü' }) : null;
          return [row, img];
        }),
  ));
  return out;
}

// ------------------------------------------------------------------ Konfor

function viewComfort() {
  const out = [needPeer()];
  const cl = S.status && S.status.climate;
  if (!cl || !cl.enabled) {
    out.push(h('div', { class: 'card' },
      h('div', { class: 'title', text: 'Klima uzaktan kullanılamıyor' }),
      h('p', { class: 'muted', text: cl && cl.reason ? cl.reason : 'Araçta Ayarlar → "Araç konfor kontrolleri (deneysel)" açık olmalı ve araç klima komutlarını desteklemeli.' })));
    return out;
  }
  const send = async (command, args) => {
    const r = await S.link.request('comfort', { command, ...args });
    toast(r.msg || (r.ok ? 'Gönderildi' : 'Reddedildi'));
    setTimeout(() => S.link.request('status'), 1200);
  };
  const t = typeof cl.setTempC === 'number' ? cl.setTempC : null;
  const minus = h('button', { class: 'btn round', 'aria-label': 'Sıcaklığı düşür', disabled: !cl.canTemp, text: '−' });
  const plus = h('button', { class: 'btn round', 'aria-label': 'Sıcaklığı artır', disabled: !cl.canTemp, text: '+' });
  minus.addEventListener('click', () => (t !== null ? send('climate_temp', { celsius: Math.max(15, t - 0.5) }) : send('climate_temp_step', { up: false })));
  plus.addEventListener('click', () => (t !== null ? send('climate_temp', { celsius: Math.min(33, t + 0.5) }) : send('climate_temp_step', { up: true })));

  out.push(h('div', { class: 'card' },
    h('div', { class: 'row between' },
      h('div', {}, h('div', { class: 'title', text: 'Klima' }), h('div', { class: 'muted small', text: cl.power === true ? 'Açık' : cl.power === false ? 'Kapalı' : 'Durum okunamıyor' })),
      switchEl(cl.power === true, (on) => send('climate_power', { on }), !cl.canPower)),
    h('div', { class: 'sep' }),
    h('div', { class: 'temp' }, minus, h('div', { class: 'val num', text: t !== null ? `${fmt.num(t, 1)}°` : '—' }), plus),
    h('div', { class: 'sep' }),
    h('div', { class: 'row between' },
      h('div', {}, h('b', { text: 'A/C (soğutma)' })),
      switchEl(cl.ac === true, (on) => send('ac', { on }), !cl.canAc)),
    typeof cl.cabinC === 'number' ? h('p', { class: 'muted small', style: { marginTop: '12px' }, text: `Kabin ${fmt.num(cl.cabinC)}°` }) : null,
  ));
  out.push(h('p', { class: 'muted small', style: { padding: '0 8px' }, text: 'Her komut araçta yeniden denetlenir ve aracın komut günlüğüne yazılır. Uzaktan yalnız klima komutları kabul edilir.' }));
  return out;
}

// ------------------------------------------------------------------ Ayarlar

function viewSettings() {
  const out = [];
  if (isIOS() && !isStandalone()) {
    out.push(h('div', { class: 'banner', text: 'Bildirimler için Safari\'de Paylaş → Ana Ekrana Ekle, sonra uygulamayı ana ekrandan açın (iOS 16.4+). Ana ekrandaki uygulama ayrı oturumdur; orada yeniden eşleştirmeniz gerekir.' }));
  }
  out.push(h('div', { class: 'card' },
    h('p', { class: 'eyebrow', text: 'Araç' }),
    h('div', { class: 'row between' }, h('b', { text: S.creds.carName || 'Aracım' }), h('span', { class: 'pill' }, h('span', { class: `dot ${connLabel()[0]}` }), connLabel()[1])),
    h('p', { class: 'muted small', style: { marginTop: '8px' }, text: `Sunucu: ${location.host}` }),
  ));

  const pushRow = h('div', { class: 'row between' },
    h('div', {}, h('b', { text: 'Bildirimler' }), h('div', { class: 'muted small', text: 'Nöbetçi olayı, şarj bitti' })),
    switchEl(S.push, async (on) => {
      if (on) {
        const r = await enablePush(S.creds.token);
        toast(r.msg);
        S.push = r.ok;
      } else {
        await disablePush(S.creds.token);
        S.push = false;
        toast('Bildirimler kapatıldı');
      }
      renderTab();
    }, !pushSupported()));
  const test = h('button', { class: 'btn block', disabled: !S.push, text: 'Deneme bildirimi gönder', style: { marginTop: '14px' } });
  test.addEventListener('click', async () => {
    const r = await api('/api/push/test', { method: 'POST', body: {}, token: S.creds.token });
    toast(r.status === 200 ? 'Gönderildi' : 'Gönderilemedi');
  });
  out.push(h('div', { class: 'card' }, pushRow, test));

  out.push(h('div', { class: 'card' },
    h('p', { class: 'eyebrow', text: 'Gizlilik' }),
    h('p', { class: 'muted small', text: 'Görüntü, ses, konum ve araç verisi sunucuda saklanmaz; araçla telefon arasında uçtan uca şifreli (DTLS-SRTP) akar. Sunucu yalnız bağlantı kurulumunu ve kısa bildirim metinlerini iletir. Telefonunuz izlerken araç ekranında görünür bir rozet çıkar.' }),
  ));

  const unpair = h('button', { class: 'btn danger block', text: 'Bu telefonun eşleşmesini kaldır' });
  unpair.addEventListener('click', async () => {
    if (!confirm('Eşleşme kaldırılsın mı? Yeniden bağlanmak için araçta yeni kod gerekir.')) return;
    await disablePush(S.creds.token).catch(() => {});
    await api('/api/unpair', { method: 'POST', body: {}, token: S.creds.token });
    S.link?.stop();
    auth.clear();
    S.creds = null; S.link = null;
    document.body.querySelector('.tabs')?.remove();
    renderPair();
  });
  out.push(unpair);
  out.push(h('p', { class: 'muted small', style: { textAlign: 'center', marginTop: '16px' }, text: 'bivaydi · telefon uygulaması' }));
  return out;
}

// Sürekli ekran: kamera açıkken ekran kararmasın (destekleyen tarayıcılarda).
let wakeLock = null;
setInterval(async () => {
  const want = S.tab === 'kamera' && S.session.camera && document.visibilityState === 'visible';
  try {
    if (want && !wakeLock && 'wakeLock' in navigator) wakeLock = await navigator.wakeLock.request('screen');
    if (!want && wakeLock) { await wakeLock.release(); wakeLock = null; }
  } catch { wakeLock = null; }
}, 3000);
