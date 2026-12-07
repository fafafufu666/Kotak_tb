# relay — relay for the patient's phone and the PMO

Runs on a laptop (the plan for the demo) or a Raspberry Pi. Forked from the FallBracelet relay; the
medicine-box additions (stage 3) are ESKALASI with the app's own re-send timing, the daily dose
summary (STATUS_HARIAN) and the PMO web page in Indonesian.

## Purpose

The server between the patient's phone and the PMO. The patient's phone sends ESKALASI, the daily
summary (STATUS_HARIAN) and a heartbeat every 5 minutes. PMO phones get each ESKALASI over a live
Server-Sent Events stream while the app or web page is open, and by Firebase Cloud Messaging push
(`push.mjs`), which wakes a locked phone, once a Firebase project is set up. Node 22 with its built-in SQLite; the
one package is `firebase-admin`. Without it, or without the key, the relay runs stream-only.

## Contents

| File | What it does |
|---|---|
| `server.mjs` | The relay: HTTP routes, SQLite schema (wearers, caregivers, links, invites, events, days, push tokens, meta), SSE fan-out, offline and re-send timers. `PORT` (default 8787), `DB_PATH`, `LAN_ONLY` (default on) and `TICK_MS` (timer period, default 30 000; the test uses 200) env vars |
| `push.mjs` | FCM push: high-priority data messages for ESKALASI and re-sends (and the legacy FALL/SOS), normal for the rest; drops tokens FCM rejects for good |
| `web/index.html` | The PMO page in a browser (Indonesian), served at `/` and `/caregiver` (see below); a single self-contained page |
| `dispenser.mjs` | Virtual dispenser for demos: pairing code, the page's and the app's SSE streams, sensor words page → app, state and sounds app → page (see below) |
| `web/dispenser.html` | The virtual dispenser page at `/dispenser`: the dispenser's body in 3D from the CAD model (Three.js/WebGL, loaded from `web/aset/`, no CDN), in the style of an inspection viewer (camera presets, cutaway, hotspots, follow-cam, technical data, dose-cycle strip, slow-mo), labelled DISPENSER VIRTUAL / SIMULASI, with the demo guide |
| `web/aset/` | Files that page can load from `/dispenser/aset/<file>`: Three.js r170 (`three.module.min.js`, `OrbitControls.js`, `RoomEnvironment.js`, MIT, see `three.LICENSE`) and the CAD model as meshes (`model.bin` + `parts.json`, made from `hardware/dispenser/step/assembled.step` by `hardware/dispenser/export_web.mjs`). Only the listed names are served |
| `test.mjs` | End-to-end test: starts `server.mjs` on port 18787 with a throwaway database and drives the API |
| `package.json` / `package-lock.json` | Node ≥ 22, `npm start` / `npm test`, the `firebase-admin` dependency |
| `fall-bracelet-relay.service` | systemd unit for the Pi (replace `YOUR_PI_USER`); the name is left over from the fork |

Not in git: `relay.db*` (the database) and `firebase-service-account.json` (the push key).

## Dependencies

- Node 22 (`node:sqlite`, `node:http`), optional `firebase-admin` for push.
- Clients: the Android app's [`relay/`](../app/src/main/java/com/fallbracelet/relay/README.md)
  (wearer) and [`caregiver/`](../app/src/main/java/com/fallbracelet/caregiver/README.md)
  packages, and `web/index.html`.

## Usage notes

```bash
npm ci && npm test
```

## Run on a laptop (demo)

```bash
cd relay && npm ci && npm start          # listens on :8787, database relay/relay.db
```

The patient's phone and the PMO's browser must reach the laptop: put all of them on one WiFi
(e.g. the laptop's or a phone's hotspot). The app finds the relay by itself ("Cari relay di WiFi
ini" in Pengaturan, or automatically when the old address stops answering); the PMO opens
`http://<laptop address>:8787/`. A firewall on the laptop must allow port 8787.

For testing over USB instead of WiFi: `adb reverse tcp:8787 tcp:8787`, then the relay address in
the app is `http://127.0.0.1:8787`, and the PMO page opens at the same address in the phone's
browser.

## Virtual dispenser (demo)

`/dispenser` is a page for a second phone or tablet that plays the pouch dispenser's body; its brain
is the simulated box in the patient app. Steps: [`docs/demo_dispenser_virtual.md`](../docs/demo_dispenser_virtual.md).

| Route | Auth | What |
|---|---|---|
| `POST /v1/dispenser/kode` | patient | 6-digit pairing code, 10 minutes |
| `POST /v1/dispenser/pasang` `{code}` | none | the page pairs; returns its token (replaces any earlier page) |
| `GET /v1/dispenser/saya` | page | checks the page token |
| `GET /v1/dispenser/stream?t=` | page (query, EventSource can't set headers) | SSE: `hello`, `keadaan`, `bunyi`, `apk` |
| `POST /v1/dispenser/sensor` `{perintah}` | page | a sensor word (pattern `SENSOR` in `dispenser.mjs`, same as `PesanVirtual.POLA_SENSOR`) to the app |
| `GET /v1/dispenser/apk-stream` | patient | SSE: `hello`, `sensor`, `halaman` |
| `POST /v1/dispenser/keadaan` `{keadaan, bunyi?}` | patient | the box's state (and a sound) to the page |
| `DELETE /v1/dispenser` | patient | forget the page |

The relay keeps only the page's token hash (table `virtual_dispensers`); codes and the last state live in memory.

## Run on the Pi

```bash
mkdir -p ~/fall-bracelet-relay/web && cp server.mjs push.mjs test.mjs package*.json ~/fall-bracelet-relay/ && cp web/index.html ~/fall-bracelet-relay/web/
(cd ~/fall-bracelet-relay && npm ci --omit=dev)
node --disable-warning=ExperimentalWarning ~/fall-bracelet-relay/test.mjs
sed "s/YOUR_PI_USER/$USER/g" fall-bracelet-relay.service | sudo tee /etc/systemd/system/fall-bracelet-relay.service >/dev/null
sudo systemctl daemon-reload && sudo systemctl enable --now fall-bracelet-relay
```

For now the relay only answers phones on the home network: requests from public addresses get
`403`. Set `LAN_ONLY=0` once it sits behind HTTPS.

**Changing WiFi (e.g. a phone hotspot at a demo):** join the Pi to the new network. The app finds
the relay by itself: when its address stops answering, each phone asks every address on its own
WiFi for `/v1/health` and switches to the one that replies with this relay's `relayId`, keeping its
links. Settings and the caregiver link screen also have "Find relay on this WiFi".

Debug builds of the app point at `http://192.168.0.104:8787` (`app/src/debug/res/values/relay.xml`)
and allow plain HTTP. Anything outside the home network needs HTTPS, e.g. a Cloudflare Tunnel.

## The PMO page in a browser (PRD 6.2 M1–M3)

Open `http://<relay address>:8787/` on any phone or laptop on the same WiFi. Link with the 6-digit
code from the patient's PMO tab and a name (shown to the patient as "Dilihat oleh …"). Per patient:
"Pendamping untuk [nama]", the day number, a DEMO badge in demo mode, an alert card for each unseen
ESKALASI ("2 dosis terlewat berturut-turut", "Dosis terakhir dari kotak: …") with **Tandai dilihat**, the
7-day row (✓ diminum, ✗ terlewat, ! terlambat, • belum, – belum dipantau) and the list of past
ESKALASI. A new or re-sent ESKALASI opens an overlay with a short chime and vibration; "Nanti"
puts it aside until it is re-sent. The token stays in that browser's storage, so a reload keeps
the link. Texts are neutral: no diagnosis, no medicine names.

A browser can't wake a locked phone. The page chimes (after one tap, which browsers require before
playing sound) and keeps the screen on only while it is open in the foreground. A browser may also
freeze a hidden tab's connection; the page reconnects when it is shown again, or after 60 s
without a keepalive, and catches up on what it missed. Notifications and the screen wake lock need
HTTPS, so on plain `http://` on the LAN they're off; the page says what's missing. The page is
read on every request, so copying a new `web/index.html` needs no restart. The PMO's "Hubungi"
button (PRD M2) is not there yet: the app has no field for the patient's phone number.

## Push (Firebase Cloud Messaging)

Put the Firebase service-account key on the Pi as `firebase-service-account.json` next to
`server.mjs` (`chmod 600`, never committed; `FIREBASE_KEY` overrides the path). The log says
`push: Firebase Cloud Messaging on` at start. The app needs `app/google-services.json` (also kept
out of git) to build.

The caregiver app sends its FCM token to `PUT /v1/push-token` after linking and whenever Firebase
rotates it. Every message the relay fans out also goes by push: ESKALASI (and its re-sends) as a
high-priority data message, which opens the alert screen over the lock screen; offline/online as
normal priority. Tokens FCM rejects for good are deleted. Once its token is
registered the app drops the background live connection and its foreground service, and keeps the
stream only while the dashboard is open. A phone without push keeps the stream running in the
background as before.

## API

Every phone gets a random bearer token; only its SHA-256 is stored. The API and database still use
the fork's names: "wearer" is the patient's phone, "caregiver" is the PMO.

| Call | Who | What |
|---|---|---|
| `GET /v1/health` | anyone | `{ok, service, relayId, time}`; the app's relay discovery looks for this |
| `POST /v1/wearers` | wearer phone | Register, returns `token` |
| `PUT /v1/wearers/me` | wearer | Rename (the wearer name caregivers see) |
| `POST /v1/invites` | wearer | 6-digit code, single use, 15 min |
| `POST /v1/link` | caregiver | `{code, name}`; returns a caregiver token (send an existing one to follow another wearer) |
| `GET /v1/caregivers`, `DELETE /v1/caregivers/:id` | wearer | List / remove linked caregivers |
| `POST /v1/events` | wearer | Idempotent on (wearer, deviceAddress, seq). An `ESKALASI` also carries `detail` (tanggal, hariKe, terlewatBerturut, terakhirDibuka = the last dose taken from the box, hariRawan), `demo`, and the app's `ulangKirimMenit` / `maksUlang` (from `eskalasi.ulang_kirim_menit` / `eskalasi.maks_ulang`). The app sends deviceAddress `kotakobat` (or `demo-<run id>`) and seq = the missed date's epoch day, so one per date |
| `POST /v1/status-harian` | wearer | The daily summary (STATUS_HARIAN): `{tanggal, demo, hariKe, totalHari, terakhirDibuka, hariRawan, terlewatBerturut, hari: [{tanggal, hariKe, status, waktu}]}`, the last 7 days. Idempotent; the reply lists recent ESKALASI with `ackedBy` / `ackedAt` |
| `POST /v1/heartbeat` | wearer | Latest status; reply carries acknowledgements and the caregiver count |
| `GET /v1/dashboard` | caregiver | Each followed wearer with status, `ringkasan` (latest summary), `days` (the 7-day row in the current mode) and the last 100 events (`?limit=` up to 1000) |
| `POST /v1/events/:id/ack` | caregiver | "Seen by …" |
| `PUT /v1/push-token` | caregiver | `{token}`: this phone's FCM token |
| `GET /v1/stream` | caregiver | SSE: `hello`, `event`, `days`, `status`, `ack`, `offline`, `online`, `unlinked`. `Last-Event-ID` replays the last 24 h |

Timers: a wearer with no heartbeat for 15 min is pushed to caregivers as `offline`. An ESKALASI
nobody marked seen is sent again every `ulangKirimMenit`, up to `maksUlang` times (at least 1 s
apart, at most 20 times), as the app's rules file says. A FALL or SOS nobody acknowledged is
pushed again every 2 min, up to 5 times. Older `relay.db` files get the new columns
(`events.detail`, `demo`, `resend_every_ms`, `max_resends`, `wearers.ringkasan`) and the `days`
table on start. The FALL / SOS / TEST / LOW_BATTERY / OFF event types and the FALL/SOS re-push
timer are left over from the bracelet; the app no longer sends them.
