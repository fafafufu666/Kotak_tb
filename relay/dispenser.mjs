// Virtual dispenser ("Dispenser virtual / simulasi"): a web page on a second phone or tablet that
// plays the pouch dispenser's body (light bar, buzzer, display, fingerprint sensor, hand sensor,
// roller, IR beam, tray, complaint button, USB power) for a demo, while the dispenser's brain is the
// simulated firmware inside the patient app (kotak/KotakSimulasi.kt). The relay only passes
// messages between the two; it keeps nothing medical.
//
//   page --POST /v1/dispenser/sensor--> relay --SSE "sensor"--> patient app (KotakSimulasi)
//   page <--SSE "keadaan"/"bunyi"------ relay <--POST /v1/dispenser/keadaan-- patient app
//
// The sensor words are the firmware's serial bench commands (firmware/kotak_obat/kotak_obat.ino),
// plus "macet" (the roller's time limit, which the firmware measures itself), "jangkauan ya|tidak"
// (the phone in or out of Bluetooth range), "atur-ulang" (demo reset) and "alarm" (DEMO_ALARM).
//
// Pairing: the app asks for a 6-digit code (POST /v1/dispenser/kode, wearer token); the page sends
// it to POST /v1/dispenser/pasang and gets its own token. One page per patient: pairing again
// replaces the old page. The page's stream takes its token in the query string (?t=), because a
// browser's EventSource can't set headers; the relay stays home-network only.

import crypto from 'node:crypto';
import { readFileSync } from 'node:fs';

const PAGE = new URL('./web/dispenser.html', import.meta.url);
// Files the page loads, served from web/aset so the demo needs no internet: Three.js (r170) and the
// CAD model converted from hardware/dispenser/step/assembled.step (hardware/dispenser/export_web.mjs).
const ASET = {
  'three.module.min.js': 'text/javascript; charset=utf-8',
  'OrbitControls.js': 'text/javascript; charset=utf-8',
  'RoomEnvironment.js': 'text/javascript; charset=utf-8',
  'model.bin': 'application/octet-stream',
  'parts.json': 'application/json; charset=utf-8',
};
const CODE_TTL_MS = 10 * 60_000;
const KEEPALIVE_MS = 25_000;

export const SENSOR = /^(alarm|jari|jari lain|tangan|keluar|macet|kenop|ambil|bebas|keluhan|padam|listrik|daftar|jangkauan (ya|tidak)|atur-ulang|isi ([0-9]|[12][0-9]|30))$/;
const SOUNDS = new Set(['ALARM', 'CARI', 'OK', 'TOLAK']);

export function dispenserRoutes({ db, HttpError, body, wearerAuth, sha, newToken, str, now }) {
  db.exec(`CREATE TABLE IF NOT EXISTS virtual_dispensers (
    wearer_id INTEGER PRIMARY KEY REFERENCES wearers(id) ON DELETE CASCADE,
    token_hash TEXT NOT NULL UNIQUE, created_at INTEGER NOT NULL)`);
  const q = {
    pair: db.prepare(`INSERT INTO virtual_dispensers (wearer_id, token_hash, created_at) VALUES (?, ?, ?)
      ON CONFLICT (wearer_id) DO UPDATE SET token_hash = excluded.token_hash, created_at = excluded.created_at`),
    byToken: db.prepare(`SELECT v.wearer_id, w.name FROM virtual_dispensers v JOIN wearers w ON w.id = v.wearer_id
      WHERE v.token_hash = ?`),
    paired: db.prepare('SELECT 1 FROM virtual_dispensers WHERE wearer_id = ?'),
    unpair: db.prepare('DELETE FROM virtual_dispensers WHERE wearer_id = ?'),
  };

  /** code -> { wearerId, expiresAt } */
  const codes = new Map();
  /** wearerId -> { pages: Set<res>, apps: Set<res>, keadaan, sensorId } */
  const live = new Map();
  const of = (id) => {
    if (!live.has(id)) live.set(id, { pages: new Set(), apps: new Set(), keadaan: null, sensorId: 0 });
    return live.get(id);
  };
  const send = (res, type, data) => res.write(`event: ${type}\ndata: ${JSON.stringify(data)}\n\n`);
  const toPages = (id, type, data) => { for (const r of of(id).pages) send(r, type, data); };
  const toApps = (id, type, data) => { for (const r of of(id).apps) send(r, type, data); };

  function pageAuth(req) {
    const url = new URL(req.url, 'http://x');
    const m = /^Bearer (.+)$/.exec(req.headers.authorization ?? '');
    const token = m?.[1] ?? url.searchParams.get('t');
    const row = token && q.byToken.get(sha(token));
    if (!row) throw new HttpError(401, 'dispenser not paired');
    return row;
  }

  function stream(req, res, set, hello, onClose) {
    res.writeHead(200, {
      'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache', Connection: 'keep-alive', 'X-Accel-Buffering': 'no',
    });
    res.write('retry: 2000\n\n');
    set.add(res);
    send(res, 'hello', hello);
    const keepalive = setInterval(() => res.write(': keepalive\n\n'), KEEPALIVE_MS);
    req.on('close', () => { clearInterval(keepalive); set.delete(res); onClose(); });
  }

  function page(req, p, res) {
    res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-cache' });
    res.end(readFileSync(PAGE));
  }

  function aset(req, p, res) {
    const type = Object.hasOwn(ASET, p.file) ? ASET[p.file] : null;
    if (!type) throw new HttpError(404, 'not found');
    res.writeHead(200, { 'Content-Type': type, 'Cache-Control': 'public, max-age=3600' });
    res.end(readFileSync(new URL(`./web/aset/${p.file}`, import.meta.url)));
  }

  return {
    'GET /dispenser': page,
    'GET /dispenser/aset/:file': aset,

    /** The app asks for a pairing code to show on its screen. */
    'POST /v1/dispenser/kode': (req) => {
      const w = wearerAuth(req);
      for (const [c, v] of codes) if (v.expiresAt <= now() || v.wearerId === w.id) codes.delete(c);
      let code;
      do code = String(crypto.randomInt(0, 1_000_000)).padStart(6, '0'); while (codes.has(code));
      const expiresAt = now() + CODE_TTL_MS;
      codes.set(code, { wearerId: w.id, expiresAt });
      return { code, expiresAt };
    },

    /** The page pairs with the code; any earlier page of this patient is dropped. */
    'POST /v1/dispenser/pasang': async (req) => {
      const code = str((await body(req)).code, 12);
      const c = codes.get(code);
      if (!c || c.expiresAt <= now()) throw new HttpError(404, 'kode tidak ditemukan atau kedaluwarsa');
      codes.delete(code);
      const token = newToken();
      q.pair.run(c.wearerId, sha(token), now());
      for (const r of of(c.wearerId).pages) r.end();
      toApps(c.wearerId, 'halaman', { dipasangkan: true, tersambung: false });
      const name = db.prepare('SELECT name FROM wearers WHERE id = ?').get(c.wearerId)?.name ?? '';
      return { token, nama: name };
    },

    /** The app forgets the page (Pengaturan "Lepas dispenser virtual"). */
    'DELETE /v1/dispenser': (req) => {
      const w = wearerAuth(req);
      q.unpair.run(w.id);
      for (const r of of(w.id).pages) r.end();
      toApps(w.id, 'halaman', { dipasangkan: false, tersambung: false });
      return { ok: true };
    },

    /** The page checks its saved token on load. */
    'GET /v1/dispenser/saya': (req) => {
      const d = pageAuth(req);
      return { nama: d.name, apkTersambung: of(d.wearer_id).apps.size > 0 };
    },

    /** The page's live stream: the dispenser's state from the app, and its buzzer. */
    'GET /v1/dispenser/stream': (req, p, res) => {
      const d = pageAuth(req);
      const s = of(d.wearer_id);
      stream(req, res, s.pages, { nama: d.name, apkTersambung: s.apps.size > 0, keadaan: s.keadaan },
        () => toApps(d.wearer_id, 'halaman', { dipasangkan: !!q.paired.get(d.wearer_id), tersambung: s.pages.size > 0 }));
      toApps(d.wearer_id, 'halaman', { dipasangkan: true, tersambung: true });
      return undefined;
    },

    /** A sensor on the page fired; it goes to the app's simulated firmware. */
    'POST /v1/dispenser/sensor': async (req) => {
      const d = pageAuth(req);
      const perintah = str((await body(req)).perintah, 20);
      if (!SENSOR.test(perintah)) throw new HttpError(400, 'perintah tidak dikenal');
      const s = of(d.wearer_id);
      const id = ++s.sensorId;
      toApps(d.wearer_id, 'sensor', { id, perintah, at: now() });
      return { ok: true, id, apkTersambung: s.apps.size > 0 };
    },

    /** The app's live stream: sensors from the page, and whether the page is there. */
    'GET /v1/dispenser/apk-stream': (req, p, res) => {
      const w = wearerAuth(req);
      const s = of(w.id);
      stream(req, res, s.apps, { dipasangkan: !!q.paired.get(w.id), halamanTersambung: s.pages.size > 0 },
        () => { if (s.apps.size === 0) toPages(w.id, 'apk', { tersambung: false }); });
      toPages(w.id, 'apk', { tersambung: true });
      return undefined;
    },

    /** The app sends the dispenser's state (on change, and every few seconds) and buzzer sounds. */
    'POST /v1/dispenser/keadaan': async (req) => {
      const w = wearerAuth(req);
      const b = await body(req);
      const s = of(w.id);
      if (b.keadaan && typeof b.keadaan === 'object') {
        s.keadaan = { ...b.keadaan, diterimaRelay: now() };
        toPages(w.id, 'keadaan', s.keadaan);
      }
      if (SOUNDS.has(b.bunyi)) toPages(w.id, 'bunyi', { pola: b.bunyi, at: now() });
      return { ok: true, halamanTersambung: s.pages.size > 0, dipasangkan: !!q.paired.get(w.id) };
    },
  };
}
