// Aplikasi tiruan untuk uji halaman /dispenser: meniru mesin keadaan KotakSimulasi lewat relay.
// Pemakaian: node apk_tiruan.mjs <base> ; mencetak "KODE <6 angka>" lalu melayani sensor.
const base = process.argv[2] || 'http://127.0.0.1:18890';
const j = async (m, p, tok, b) => { const r = await fetch(base + p, { method: m, headers: { 'Content-Type': 'application/json', ...(tok ? { Authorization: 'Bearer ' + tok } : {}) }, body: b ? JSON.stringify(b) : undefined }); return r.json(); };
const w = await j('POST', '/v1/wearers', null, { name: 'Uji' });
const tok = w.token;
const st = { keadaan: 'ALARM', sisa: 12, bolehMemberi: true, antrean: 0, pakaiBaterai: false, terakhirDiambilMs: null, diBakiSejakMs: null, dosis: 14, status: 'BELUM', jangkau: true };
let hasil = null, hid = 0;
function keadaan() {
  return {
    v: 1, label: 'DISPENSER VIRTUAL / SIMULASI', dalamJangkauan: st.jangkau,
    kotak: { keadaan: st.keadaan, sisa: st.sisa, pakaiBaterai: st.pakaiBaterai, antrean: st.antrean, jamDisetel: true, nama: 'Tuntas-SIM', jamMinum: '07.00', durasiAlarmMenit: 30, jendelaAwalMenit: 60, jamKotakMs: Date.now(), selisihUtcMenit: 420, terakhirDiambilMs: st.terakhirDiambilMs, diBakiSejakMs: st.diBakiSejakMs, bolehMemberi: st.bolehMemberi, tersambungHp: st.jangkau },
    aplikasi: { hariKe: 15, totalHari: 168, dosisTercatat: st.dosis, statusHariIni: st.status, waktuTercatatMs: null, demo: true, statusNilai: 'nilai contoh', jamAplikasiMs: Date.now() },
    ...(hasil ? { hasil } : {}),
    belumDibuat: { kenop_darurat: 'Kenop darurat: hanya sakelar baterai', keluhan_ke_pmo: 'Keluhan belum diteruskan ke PMO' },
  };
}
const kirim = (bunyi) => j('POST', '/v1/dispenser/keadaan', tok, { keadaan: keadaan(), ...(bunyi ? { bunyi } : {}) });
function jalankan(p) {
  const k = st.keadaan;
  if (p === 'jari') { if ((k === 'ALARM' || k === 'SIAGA') && st.bolehMemberi) { st.keadaan = 'SIAP'; return 'OK'; } return 'DITOLAK'; }
  if (p === 'jari lain') return 'DITOLAK';
  if (p === 'alarm') { st.bolehMemberi = true; if (k === 'SIAGA') { st.keadaan = 'ALARM'; return 'OK'; } return 'TIDAK_BERLAKU'; }
  if (p === 'tangan') { if (k !== 'SIAP') return 'TIDAK_BERLAKU'; if (!st.sisa) { st.keadaan = 'SIAGA'; return 'KOSONG'; } st.keadaan = 'MENGELUARKAN'; return 'OK'; }
  if (p === 'keluar') { if (k !== 'MENGELUARKAN') return 'TIDAK_BERLAKU'; st.sisa--; st.keadaan = 'DI_BAKI'; st.diBakiSejakMs = Date.now(); return 'OK'; }
  if (p === 'macet') { if (k !== 'MENGELUARKAN') return 'TIDAK_BERLAKU'; st.keadaan = 'MACET'; return 'OK'; }
  if (p === 'bebas') { if (k !== 'MACET') return 'TIDAK_BERLAKU'; st.keadaan = 'SIAP'; return 'OK'; }
  if (p === 'ambil') { if (k !== 'DI_BAKI') return 'TIDAK_BERLAKU'; st.keadaan = 'SIAGA'; st.diBakiSejakMs = null; st.terakhirDiambilMs = Date.now(); st.bolehMemberi = false; if (st.jangkau) { if (st.status !== 'DIMINUM') st.dosis++; } else st.antrean++; /* aplikasi: satu dosis per hari */ st.status = 'DIMINUM'; return 'OK'; }
  if (p === 'padam') { st.pakaiBaterai = true; return 'OK'; }
  if (p === 'listrik') { st.pakaiBaterai = false; return 'OK'; }
  if (p === 'jangkauan tidak') { st.jangkau = false; return 'OK'; }
  if (p === 'jangkauan ya') { st.jangkau = true; st.dosis += st.antrean; st.antrean = 0; return 'OK'; }
  if (p === 'atur-ulang') { Object.assign(st, { keadaan: 'ALARM', sisa: 12, bolehMemberi: true, diBakiSejakMs: null, status: 'BELUM' }); return 'OK'; }
  if (p.startsWith('isi ')) { st.sisa = +p.slice(4); return 'OK'; }
  if (p === 'keluhan') return 'OK';
  return 'TIDAK_DIKENAL';
}
const kode = await j('POST', '/v1/dispenser/kode', tok);
console.log('KODE ' + kode.code);
// aliran sensor (SSE) dengan fetch
const r = await fetch(base + '/v1/dispenser/apk-stream', { headers: { Authorization: 'Bearer ' + tok } });
const dec = new TextDecoder(); let buf = '';
setInterval(() => kirim(), 3000);
kirim('ALARM');
for await (const chunk of r.body) {
  buf += dec.decode(chunk, { stream: true });
  let i;
  while ((i = buf.indexOf('\n\n')) >= 0) {
    const blok = buf.slice(0, i); buf = buf.slice(i + 2);
    const ev = /event: (.*)/.exec(blok)?.[1], data = /data: (.*)/.exec(blok)?.[1];
    if (ev === 'sensor') {
      const s = JSON.parse(data);
      const h = jalankan(s.perintah);
      hasil = { id: ++hid, perintah: s.perintah, hasil: h };
      console.log('sensor', s.perintah, '->', h, st.keadaan);
      kirim(h === 'DITOLAK' ? 'TOLAK' : undefined);
    }
  }
}
