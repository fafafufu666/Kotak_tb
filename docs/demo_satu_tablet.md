# Demo dispenser virtual di satu tablet

Cabang `dispenser-satu-tablet`. Tampilan 3D dispenser (halaman yang sama dengan `/dispenser` di relay)
berjalan **di dalam aplikasi**, tersambung langsung ke kotak simulasi (`KotakSimulasi`). Tidak perlu
laptop, relay, atau WiFi. Label "DISPENSER VIRTUAL / SIMULASI" tetap tampil; ini bukan dispenser fisik.

## Aplikasi terpisah

- Nama paket `id.esgas.kotakobat.satutablet`, nama aplikasi **Tuntas Satu Tablet**. Terpasang di samping
  aplikasi asli (`id.esgas.kotakobat`) tanpa menimpanya. Datanya terpisah.
- Saat demo, jalankan **hanya satu** aplikasi: keduanya bisa sama-sama membunyikan pengingat, tersambung
  ke kotak, dan melapor ke relay sebagai HP pasien. Bila perlu, tutup paksa yang lain (Info aplikasi → Paksa berhenti).
- APK versi ori disimpan permanen di Releases: `ori-main-fce0fcb` dan `ori-dispenser3d-9dd13bc`.

## Cara pakai

1. Unduh APK dari Actions (run "Build APK debug" cabang ini → Artifacts → `apk-debug`), pasang di tablet.
2. Buka **Tuntas Satu Tablet**, jalankan pengaturan awal pasien. Lewati pemasangan kotak asli (kotak simulasi).
3. Pengaturan → kartu **Dispenser virtual** → **Buka dispenser 3D di tablet ini**.
4. Tombol Kembali menutup tampilan 3D; bunyi kotak kembali ke speaker tablet.

Saklar "Pakai dispenser virtual" dan kode pasangan tetap ada untuk versi dua perangkat lewat relay.

## Cara kerja

- `app/build.gradle.kts` menyalin `relay/web/dispenser.html` dan `relay/web/aset/` (±2,1 MB) ke
  `assets/dispenser/` saat build. Satu sumber halaman untuk relay dan APK.
- `DispenserLokalActivity`: WebView + `WebViewAssetLoader` (`https://appassets.androidplatform.net/dispenser/…`),
  objek JavaScript `TuntasApk` (`siap()`, `sensor(kata)`), dan `window.dariApk('keadaan'|'bunyi', …)` dari aplikasi.
- `DispenserVirtual.pasangLokal/sensorLokal`: kata sensor ke `JembatanVirtual`, keadaan ke halaman tiap
  perubahan dan tiap detik.
- Uji halaman mode aplikasi: `relay/uji/uji_dalam_apk.py` (tiruan `apk_tiruan_dalam.js`, tanpa relay).

## Yang perlu dicek di tablet Xiaomi (belum diuji di perangkat nyata)

- Model 3D tampil dan bisa diputar; gerakan cukup lancar.
- Bunyi alarm terdengar tanpa mengetuk layar.
- Satu dosis penuh (▶) di dalam jendela minum menaikkan "Dosis tercatat" di aplikasi dan di Riwayat.
  Di luar jendela minum, ▶ memutar peragaan dengan alarm demo: kantong keluar, tetapi aplikasi tidak
  menghitungnya sebagai dosis (halaman mengatakannya). Untuk dosis yang dihitung, pakai "Jam minum" di tab Simulasi dulu.
- Rotasi layar tidak memulai ulang halaman.
- Bila WebView sistem terlalu lama (Android System WebView), perbarui dari Play Store.

## Fitur protokol v4 untuk diperagakan (07-12-2026, diuji di tablet)

- **Kenop darurat** saat macet, **listrik padam** dengan baterai cadangan, **Daftar sidik jari**, dan
  **wadah bepergian** (izin PMO, lalu kotak mengisi n kantong): tombolnya ada di halaman 3D dan di
  Beranda/Pengaturan; langkahnya sama dengan `docs/demo_dispenser_virtual.md` langkah 7.
- **Ada keluhan** di Beranda: kartu keluhan, pengingat khusus berganti ke pesan `ADA_KELUHAN` selama
  `keluhan.jeda_pesan_hari`, dan keluhan diteruskan ke PMO bila relay terhubung.
- Semua kejadian kotak tampil di Riwayat ("Catatan kotak").

## Simulasi PMO (09-12-2026)

Untuk demo satu tablet tanpa relay dan tanpa HP kedua. Hanya tersedia saat mode demo aktif.

- Tombol **Lihat sebagai PMO (simulasi)** ada di Pengaturan → Mode demo, di tab PMO, dan di tab Simulasi.
  Tombol itu membuka dasbor PMO (kartu yang sama dengan mode PMO) yang diisi dari data tablet ini:
  hari ke-, deret 7 hari ✓/✗, kabar dosis terlewat (ESKALASI), keluhan, dan izin wadah bepergian.
- Bila ada ESKALASI yang belum dilihat, pita merah muncul di atas tab pasien; ketuk untuk melihat sebagai PMO.
  Di layar PMO muncul kotak kabar seperti di HP PMO ("Tandai dilihat" / "Nanti").
- "Tandai dilihat" dicatat atas nama **PMO (demo)**, jadi Riwayat dan tab PMO pasien menampilkan
  "Kabar ke PMO: dilihat oleh PMO (demo)". Keluhan yang ditandai di sini tidak dikirim lagi ke relay.
- Layar diberi pita **SIMULASI PMO**: datanya dari tablet pasien, bukan dari PMO sungguhan.

Langkah cepat: Atur ulang demo → Lompat ke hari 58 → Isi riwayat contoh (2 hari terakhir terlewat →
eskalasi) → pita merah → Lihat sebagai PMO → Tandai dilihat → kembali, cek Riwayat.
