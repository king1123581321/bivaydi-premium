// Küçük RFC 6455 WebSocket sunucusu (bağımlılıksız). Yalnız bu uygulamanın ihtiyacı: metin iletileri, parçalı
// çerçeveler, ping/pong, kapanış el sıkışması, en büyük yük sınırı. Sıkıştırma uzantısı (permessage-deflate) yok.
import crypto from 'node:crypto';
import { EventEmitter } from 'node:events';

const GUID = '258EAFA5-E914-47DA-95CA-C5AB0DC85B11';
const OPEN = 1;
const CLOSING = 2;
const CLOSED = 3;

export function acceptKey(key) {
  return crypto.createHash('sha1').update(key + GUID).digest('base64');
}

function frame(opcode, payload) {
  const len = payload.length;
  let header;
  if (len < 126) {
    header = Buffer.from([0x80 | opcode, len]);
  } else if (len < 65536) {
    header = Buffer.alloc(4);
    header[0] = 0x80 | opcode; header[1] = 126; header.writeUInt16BE(len, 2);
  } else {
    header = Buffer.alloc(10);
    header[0] = 0x80 | opcode; header[1] = 127; header.writeUInt32BE(0, 2); header.writeUInt32BE(len, 6);
  }
  return Buffer.concat([header, payload]);
}

export class WsConnection extends EventEmitter {
  constructor(socket, { maxPayload = 64 * 1024 } = {}) {
    super();
    this.socket = socket;
    this.maxPayload = maxPayload;
    this.readyState = OPEN;
    this.buf = Buffer.alloc(0);
    this.fragments = [];
    this.fragmentBytes = 0;
    this.fragmentOpcode = 0;
    this.isAlive = true;
    this.decoder = new TextDecoder('utf-8', { fatal: true });
    socket.setNoDelay(true);
    socket.on('data', (d) => this._onData(d));
    socket.on('close', () => this._finish(1006, ''));
    socket.on('error', () => this._finish(1006, ''));
  }

  send(text) {
    if (this.readyState !== OPEN) return false;
    this.socket.write(frame(0x1, Buffer.from(String(text), 'utf8')));
    return true;
  }

  ping() {
    if (this.readyState === OPEN) this.socket.write(frame(0x9, Buffer.alloc(0)));
  }

  close(code = 1000, reason = '') {
    if (this.readyState !== OPEN) return;
    this.readyState = CLOSING;
    const r = Buffer.from(String(reason).slice(0, 100), 'utf8');
    const p = Buffer.alloc(2 + r.length);
    p.writeUInt16BE(code, 0); r.copy(p, 2);
    try { this.socket.write(frame(0x8, p)); } catch { /* yok say */ }
    this.closeTimer = setTimeout(() => this.terminate(), 2000);
    this.closeTimer.unref?.();
  }

  terminate() {
    this.socket.destroy();
    this._finish(1006, '');
  }

  _finish(code, reason) {
    if (this.readyState === CLOSED) return;
    this.readyState = CLOSED;
    clearTimeout(this.closeTimer);
    this.emit('close', code, reason);
  }

  _fail(code) {
    this.close(code, '');
    this.buf = Buffer.alloc(0);
    return false;
  }

  _onData(chunk) {
    if (this.readyState === CLOSED) return;
    this.buf = this.buf.length ? Buffer.concat([this.buf, chunk]) : chunk;
    if (this.buf.length > this.maxPayload * 2 + 16) { this._fail(1009); return; }
    while (this._parseOne()) { /* sürdür */ }
  }

  _parseOne() {
    const b = this.buf;
    if (b.length < 2) return false;
    const fin = (b[0] & 0x80) !== 0;
    const rsv = b[0] & 0x70;
    const op = b[0] & 0x0f;
    const masked = (b[1] & 0x80) !== 0;
    let len = b[1] & 0x7f;
    let off = 2;
    if (rsv) return this._fail(1002);
    if (!masked) return this._fail(1002); // istemci çerçeveleri maskeli olmalı
    if (len === 126) {
      if (b.length < 4) return false;
      len = b.readUInt16BE(2); off = 4;
    } else if (len === 127) {
      if (b.length < 10) return false;
      if (b.readUInt32BE(2) !== 0) return this._fail(1009);
      len = b.readUInt32BE(6); off = 10;
    }
    const control = op >= 0x8;
    if (control && (len > 125 || !fin)) return this._fail(1002);
    if (len > this.maxPayload) return this._fail(1009);
    if (b.length < off + 4 + len) return false;
    const mask = b.subarray(off, off + 4);
    const payload = Buffer.from(b.subarray(off + 4, off + 4 + len));
    for (let i = 0; i < payload.length; i++) payload[i] ^= mask[i & 3];
    this.buf = b.subarray(off + 4 + len);
    this._handle(fin, op, payload);
    return this.readyState === OPEN && this.buf.length > 0;
  }

  _handle(fin, op, payload) {
    switch (op) {
      case 0x8: { // kapanış
        const code = payload.length >= 2 ? payload.readUInt16BE(0) : 1005;
        if (this.readyState === OPEN) {
          this.readyState = CLOSING;
          try { this.socket.write(frame(0x8, payload.subarray(0, 2))); } catch { /* yok say */ }
        }
        this.socket.end();
        this._finish(code, '');
        return;
      }
      case 0x9: // ping → pong
        if (this.readyState === OPEN) this.socket.write(frame(0xA, payload));
        return;
      case 0xA:
        this.isAlive = true;
        return;
      case 0x0: // devam
        if (!this.fragmentOpcode) { this._fail(1002); return; }
        this._collect(payload, fin);
        return;
      case 0x1:
      case 0x2:
        if (this.fragmentOpcode) { this._fail(1002); return; }
        this.fragmentOpcode = op;
        this._collect(payload, fin);
        return;
      default:
        this._fail(1002);
    }
  }

  _collect(payload, fin) {
    this.fragmentBytes += payload.length;
    if (this.fragmentBytes > this.maxPayload) { this._fail(1009); return; }
    this.fragments.push(payload);
    if (!fin) return;
    const data = this.fragments.length === 1 ? this.fragments[0] : Buffer.concat(this.fragments);
    const op = this.fragmentOpcode;
    this.fragments = []; this.fragmentBytes = 0; this.fragmentOpcode = 0;
    if (op === 0x2) { this._fail(1003); return; } // yalnız metin
    let text;
    try { text = this.decoder.decode(data); } catch { this._fail(1007); return; }
    this.isAlive = true;
    this.emit('message', text);
  }
}

/**
 * HTTP sunucusuna yükseltme işleyicisi bağlar. [verifyOrigin](origin) false dönerse 403.
 * [onConnection](ws, req) her bağlantıda.
 */
export function attachWebSocketServer(server, { path = '/ws', maxPayload = 64 * 1024, verifyOrigin = () => true, onConnection }) {
  const clients = new Set();
  server.on('upgrade', (req, socket, head) => {
    let pathname = '';
    try { pathname = new URL(req.url, 'http://x').pathname; } catch { /* yok say */ }
    const key = req.headers['sec-websocket-key'];
    const reject = (status, text) => {
      socket.write(`HTTP/1.1 ${status} ${text}\r\nConnection: close\r\nContent-Length: 0\r\n\r\n`);
      socket.destroy();
    };
    if (pathname !== path) return reject(404, 'Not Found');
    if ((req.headers.upgrade || '').toLowerCase() !== 'websocket' || typeof key !== 'string' || !/^[A-Za-z0-9+/]{22}==$/.test(key)) {
      return reject(400, 'Bad Request');
    }
    if (req.headers['sec-websocket-version'] !== '13') return reject(426, 'Upgrade Required');
    if (!verifyOrigin(req.headers.origin)) return reject(403, 'Forbidden');
    socket.write([
      'HTTP/1.1 101 Switching Protocols',
      'Upgrade: websocket',
      'Connection: Upgrade',
      `Sec-WebSocket-Accept: ${acceptKey(key)}`,
      '', '',
    ].join('\r\n'));
    const ws = new WsConnection(socket, { maxPayload });
    clients.add(ws);
    ws.on('close', () => clients.delete(ws));
    onConnection(ws, req);
    if (head && head.length) ws._onData(head);
  });
  // Canlılık: 25 sn'de bir ping; yanıt yoksa sonraki turda kopar.
  const timer = setInterval(() => {
    for (const ws of clients) {
      if (!ws.isAlive) { ws.terminate(); continue; }
      ws.isAlive = false;
      ws.ping();
    }
  }, 25_000);
  timer.unref?.();
  return { clients, close: () => { clearInterval(timer); for (const ws of clients) ws.terminate(); } };
}
