/**
 * bivaydi premium — Uzaktan Tanılama Bağlantısı (CarLink) için Google Apps Script web uygulaması.
 *
 * Araçtaki uygulama yalnız DIŞARI HTTPS isteği yapar; bu betik dosyaları sahibinin Drive'ındaki
 * "bivaydi car-link" klasörüne yazar. Apps Script HTTP durum kodu döndüremez ve başlık okuyamaz: anahtar `k`
 * sorgu parametresidir, sonuç her zaman JSON zarftır: {"ok":bool,"status":200|304|401|403|404|413|429|500,...}
 *
 * KURULUM
 *  1. script.google.com → Yeni proje → bu dosyayı Code.gs olarak yapıştır.
 *  2. Proje Ayarları → Betik özellikleri:
 *       CARLINK_KEY        = en az 24 karakter rastgele değer (araçtaki APK'ya CI secret CARLINK_KEY ile girer)
 *       CARLINK_ADMIN_KEY  = AYRI, en az 24 karakter rastgele değer (yalnız geliştirici; APK'ya GİRMEZ)
 *  3. Dağıt → Yeni dağıtım → Web uygulaması: "Şu kullanıcı olarak çalıştır: Ben", "Erişim: Herkes".
 *     Çıkan /exec adresi CI secret/variable CARLINK_URL olur.
 *
 * YETKİLER
 *  - Araç anahtarı (CARLINK_KEY): yalnız car/<id>/{status.json, logcat.txt, acks.json, chat/outbox.json, screens/*.webp,
 *    camera/*.jpg} YAZAR, yalnız car/<id>/commands.json ve car/<id>/chat/replies.json OKUR. Yani APK'dan anahtar sızsa bile kamera/ekran görüntüleri buradan
 *    okunamaz ve araca komut yazılamaz.
 *  - Geliştirici anahtarı (CARLINK_ADMIN_KEY): commands.json ve chat/replies.json YAZAR; car/ altındaki her dosyayı OKUR; op=list.
 *
 * İSTEKLER
 *  POST ?op=put&path=car/<id>/status.json&k=..            gövde: ham metin (json/txt)
 *  POST ?op=put&path=car/<id>/camera/x.jpg&k=..&enc=b64&ct=image/jpeg   gövde: base64
 *  GET  ?op=get&path=car/<id>/commands.json&k=..[&etag=..] → {"status":200,"content":"...","etag":".."} | 304 | 404
 *  GET  ?op=list&path=car/<id>/screens&k=<admin>          → {"status":200,"files":[{name,size,updated}]}
 *  GET  ?op=get&path=car/<id>/camera/x.jpg&k=<admin>      → ikili dosyalar base64 olarak "content", "enc":"b64"
 *
 * SINIRLAR: araç yazmaları için günde en çok 50 MB (aşılınca 429 + retryAfterS gece yarısına kadar);
 * tek dosya en çok 10 MB; screens/ ve camera/ klasörlerinde 500'den fazla dosya olunca en eskiler çöpe atılır.
 */

var ROOT_FOLDER = 'bivaydi car-link';
var DAILY_LIMIT_BYTES = 50 * 1024 * 1024;
var MAX_FILE_BYTES = 10 * 1024 * 1024;
var PRUNE_KEEP = 500;

var DEVICE_PUT = /^car\/[a-z0-9]{6,16}\/(status\.json|logcat\.txt|acks\.json|chat\/outbox\.json|screens\/[a-z0-9_-]{1,64}\.webp|camera\/[a-z0-9_-]{1,64}\.jpg)$/;
var DEVICE_GET = /^car\/[a-z0-9]{6,16}\/(commands\.json|chat\/replies\.json)$/;
var ADMIN_PUT = /^car\/[a-z0-9]{6,16}\/(commands\.json|chat\/replies\.json)$/;
var ADMIN_PATH = /^car(\/[a-z0-9]{6,16}(\/(screens|camera|chat)|\/[A-Za-z0-9_.-]{1,80}|\/(screens|camera|chat)\/[A-Za-z0-9_.-]{1,80})?)?$/;

function doGet(e) { return handle_(e, 'GET'); }
function doPost(e) { return handle_(e, 'POST'); }

function handle_(e, method) {
  try {
    var p = (e && e.parameter) || {};
    var role = roleFor_(p.k);
    if (!role) return out_({ ok: false, status: 401, error: 'anahtar' });
    var op = String(p.op || '');
    var path = String(p.path || '');
    if (path.indexOf('..') >= 0) return out_({ ok: false, status: 403, error: 'yol' });

    if (op === 'put' && method === 'POST') return put_(role, path, e, p);
    if (op === 'get') return get_(role, path, p);
    if (op === 'list' && role === 'admin') return list_(path);
    return out_({ ok: false, status: 400, error: 'islem' });
  } catch (err) {
    return out_({ ok: false, status: 500, error: String(err && err.message || err).slice(0, 120) });
  }
}

function roleFor_(k) {
  if (!k) return null;
  var props = PropertiesService.getScriptProperties();
  var dev = props.getProperty('CARLINK_KEY');
  var admin = props.getProperty('CARLINK_ADMIN_KEY');
  if (admin && admin.length >= 24 && safeEq_(k, admin)) return 'admin';
  if (dev && dev.length >= 24 && safeEq_(k, dev)) return 'device';
  return null;
}

/** Uzunluk dışında zamanlamadan bilgi sızdırmayan karşılaştırma. */
function safeEq_(a, b) {
  a = String(a); b = String(b);
  if (a.length !== b.length) return false;
  var r = 0;
  for (var i = 0; i < a.length; i++) r |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return r === 0;
}

function put_(role, path, e, p) {
  var allowed = role === 'device' ? DEVICE_PUT.test(path) : (ADMIN_PUT.test(path) || DEVICE_PUT.test(path));
  if (!allowed) return out_({ ok: false, status: 403, error: 'yazma izni yok' });
  var body = (e.postData && e.postData.contents) || '';
  var isB64 = p.enc === 'b64';
  var bytes = isB64 ? Utilities.base64Decode(body) : null;
  var size = isB64 ? bytes.length : Utilities.newBlob(body).getBytes().length;
  if (size > MAX_FILE_BYTES) return out_({ ok: false, status: 413, error: 'dosya çok büyük' });

  var lock = LockService.getScriptLock();
  if (!lock.tryLock(20000)) return out_({ ok: false, status: 429, retryAfterS: 30, error: 'meşgul' });
  try {
    if (role === 'device') {
      var q = quota_(size);
      if (!q.ok) return out_({ ok: false, status: 429, retryAfterS: q.retryAfterS, error: 'günlük kota (50 MB) doldu' });
    }
    var parts = path.split('/');
    var name = parts.pop();
    var folder = folderFor_(parts, true);
    var mime = isB64 ? String(p.ct || 'application/octet-stream') : mimeFor_(name);
    var existing = folder.getFilesByName(name);
    var file = existing.hasNext() ? existing.next() : null;
    while (existing.hasNext()) existing.next().setTrashed(true); // yinelenenleri temizle
    if (file && !isB64) {
      file.setContent(body); // metin dosyası yerinde güncellenir (çöp birikmez)
    } else {
      if (file) file.setTrashed(true);
      var blob = isB64 ? Utilities.newBlob(bytes, mime, name) : Utilities.newBlob(body, mime, name);
      file = folder.createFile(blob);
    }
    var sub = parts[parts.length - 1];
    if (sub === 'screens' || sub === 'camera') prune_(folder);
    return out_({ ok: true, status: 200, etag: etagOf_(file) });
  } finally {
    lock.releaseLock();
  }
}

function get_(role, path, p) {
  var allowed = role === 'device' ? DEVICE_GET.test(path) : ADMIN_PATH.test(path);
  if (!allowed) return out_({ ok: false, status: 403, error: 'okuma izni yok' });
  var parts = path.split('/');
  var name = parts.pop();
  var folder = folderFor_(parts, false);
  if (!folder) return out_({ ok: false, status: 404 });
  var it = folder.getFilesByName(name);
  if (!it.hasNext()) return out_({ ok: false, status: 404 });
  var file = it.next();
  var etag = etagOf_(file);
  if (p.etag && p.etag === etag) return out_({ ok: true, status: 304, etag: etag });
  var mime = file.getMimeType();
  var text = /^(text\/|application\/json)/.test(mime) || /\.(json|txt)$/.test(name);
  if (text) return out_({ ok: true, status: 200, etag: etag, content: file.getBlob().getDataAsString('UTF-8') });
  return out_({ ok: true, status: 200, etag: etag, enc: 'b64', contentType: mime, content: Utilities.base64Encode(file.getBlob().getBytes()) });
}

function list_(path) {
  if (!ADMIN_PATH.test(path)) return out_({ ok: false, status: 403 });
  var folder = folderFor_(path.split('/'), false);
  if (!folder) return out_({ ok: false, status: 404 });
  var files = [];
  var it = folder.getFiles();
  while (it.hasNext()) {
    var f = it.next();
    files.push({ name: f.getName(), size: f.getSize(), updated: f.getLastUpdated().toISOString() });
  }
  var folders = [];
  var fi = folder.getFolders();
  while (fi.hasNext()) folders.push(fi.next().getName());
  files.sort(function (a, b) { return a.name < b.name ? 1 : -1; });
  return out_({ ok: true, status: 200, files: files.slice(0, 1000), folders: folders });
}

/** Kök klasör + alt klasör yolu; [create] false ise yoksa null. */
function folderFor_(parts, create) {
  var roots = DriveApp.getFoldersByName(ROOT_FOLDER);
  var folder = roots.hasNext() ? roots.next() : (create ? DriveApp.createFolder(ROOT_FOLDER) : null);
  if (!folder) return null;
  for (var i = 0; i < parts.length; i++) {
    if (!parts[i]) continue;
    var it = folder.getFoldersByName(parts[i]);
    if (it.hasNext()) folder = it.next();
    else if (create) folder = folder.createFolder(parts[i]);
    else return null;
  }
  return folder;
}

/** Günlük kota (betik saat dilimine göre gün). Kilit altında çağrılır. */
function quota_(size) {
  var props = PropertiesService.getScriptProperties();
  var tz = Session.getScriptTimeZone();
  var now = new Date();
  var day = Utilities.formatDate(now, tz, 'yyyyMMdd');
  var key = 'quota_' + day;
  var used = Number(props.getProperty(key) || '0');
  if (used + size > DAILY_LIMIT_BYTES) {
    var secsToday = Number(Utilities.formatDate(now, tz, 'H')) * 3600 + Number(Utilities.formatDate(now, tz, 'm')) * 60;
    return { ok: false, retryAfterS: Math.max(60, 86400 - secsToday) };
  }
  props.setProperty(key, String(used + size));
  // Eski gün sayaçlarını temizle.
  var all = props.getKeys();
  for (var i = 0; i < all.length; i++) if (all[i].indexOf('quota_') === 0 && all[i] !== key) props.deleteProperty(all[i]);
  return { ok: true };
}

/** Klasörde PRUNE_KEEP'ten fazla dosya varsa en eskileri çöpe atar. */
function prune_(folder) {
  var files = [];
  var it = folder.getFiles();
  while (it.hasNext()) files.push(it.next());
  if (files.length <= PRUNE_KEEP) return;
  files.sort(function (a, b) { return a.getDateCreated().getTime() - b.getDateCreated().getTime(); });
  for (var i = 0; i < files.length - PRUNE_KEEP; i++) files[i].setTrashed(true);
}

function etagOf_(file) { return String(file.getLastUpdated().getTime()) + '-' + file.getSize(); }

function mimeFor_(name) {
  if (/\.json$/.test(name)) return 'application/json';
  if (/\.txt$/.test(name)) return 'text/plain';
  if (/\.webp$/.test(name)) return 'image/webp';
  if (/\.jpg$/.test(name)) return 'image/jpeg';
  return 'application/octet-stream';
}

function out_(o) {
  return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);
}
