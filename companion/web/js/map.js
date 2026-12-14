// Kütüphanesiz küçük harita: CARTO koyu döşemelerinden 3×3 mozaik + konum işareti (Web Mercator).
import { h } from './ui.js';

const TILE = 256;

function project(lat, lon, z) {
  const n = 2 ** z;
  const x = ((lon + 180) / 360) * n;
  const r = (lat * Math.PI) / 180;
  const y = ((1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2) * n;
  return { x, y };
}

/** Konumu ortalayan harita öğesi. width piksel cinsinden kapsayıcı genişliği (yoksa 360). */
export function mapView(lat, lon, { zoom = 16, height = 220 } = {}) {
  const wrap = h('div', { class: 'map', role: 'img', 'aria-label': 'Aracın konumu haritada' });
  const draw = () => {
    wrap.replaceChildren();
    const w = wrap.clientWidth || 360;
    const p = project(lat, lon, zoom);
    const tx = Math.floor(p.x);
    const ty = Math.floor(p.y);
    const ox = w / 2 - (p.x - tx) * TILE;
    const oy = height / 2 - (p.y - ty) * TILE;
    const n = 2 ** zoom;
    const span = Math.ceil(w / TILE / 2) + 1;
    for (let dx = -span; dx <= span; dx++) {
      for (let dy = -1; dy <= 1; dy++) {
        const x = (((tx + dx) % n) + n) % n;
        const y = ty + dy;
        if (y < 0 || y >= n) continue;
        const sub = 'abcd'[(x + y) % 4];
        const img = h('img', { src: `https://${sub}.basemaps.cartocdn.com/dark_all/${zoom}/${x}/${y}.png`, alt: '', loading: 'lazy', decoding: 'async' });
        img.style.left = `${ox + dx * TILE}px`;
        img.style.top = `${oy + dy * TILE}px`;
        wrap.append(img);
      }
    }
    const pin = h('div', { class: 'pin' });
    pin.style.left = `${w / 2}px`;
    pin.style.top = `${height / 2}px`;
    wrap.append(pin, h('div', { class: 'attr', text: '© OpenStreetMap · © CARTO' }));
  };
  wrap.style.height = `${height}px`;
  requestAnimationFrame(draw);
  return wrap;
}

/** Telefonun harita uygulamasında aç (iOS: Apple Haritalar; Android: tarayıcı/Google Haritalar). */
export function mapsLink(lat, lon) {
  return `https://maps.apple.com/?ll=${lat.toFixed(6)},${lon.toFixed(6)}&q=Ara%C3%A7`;
}
