# Demo dengan dispenser virtual (simulasi)

Dispenser fisik belum dirakit. Untuk peragaan, sebuah **halaman web di HP atau tablet kedua**
menjadi badan dispenser: lampu strip, bunyi, layar, sidik jari, sensor tangan, roller, sinar IR,
baki, tombol keluhan, kenop, dan kotak bepergian. **Otaknya** tetap kotak simulasi di aplikasi
pasien (`kotak/KotakSimulasi.kt`), dan kejadiannya (mis. `DOSE_TAKEN`) masuk ke jalur pencatatan
yang sama dengan kotak asli lewat BLE. Halaman dan aplikasi menampilkan label
**DISPENSER VIRTUAL / SIMULASI** selama mode ini aktif. Ini bukan uji dispenser fisik.

```
halaman /dispenser (HP/tablet kedua) --sensor--> relay (laptop :8787) --> APK (tablet pasien, KotakSimulasi)
                                     <--keadaan, bunyi--               <--
```

## Yang dibutuhkan

- Laptop dengan Node 22 (relay), tablet pasien dengan APK dari cabang ini, satu HP atau tablet lain
  untuk halaman dispenser, dan satu WiFi (atau hotspot HP) untuk ketiganya. Tidak perlu internet.
- Port 8787 dibuka di firewall laptop.

## Langkah

1. Laptop: `cd relay && npm ci && npm start`. Catat alamat laptop di WiFi itu (mis. `192.168.43.20`).
2. Tablet pasien: Pengaturan → Relay → **Cari relay di WiFi ini** (atau ketik `http://<alamat>:8787`).
3. Tablet pasien: kotak harus **kotak simulasi** (bila ada kotak asli dipasangkan: "Lupakan kotak").
   Pengaturan → kartu **Dispenser virtual (simulasi)** → nyalakan **Pakai dispenser virtual** →
   **Buat kode pasangan**. Pita oranye "DISPENSER VIRTUAL / SIMULASI" muncul di atas layar.
4. Perangkat kedua: buka `http://<alamat>:8787/dispenser` di Chrome, ketuk **Mulai dispenser
   virtual** (agar bunyi diizinkan browser), ketik kode 6 angka. Chip Relay dan APK menjadi hijau.
5. Bila perlu, nyalakan Mode demo di tablet untuk melompat ke hari tertentu dan memajukan jam ke jam
   minum, atau tekan **Picu alarm kotak**.
6. Satu dosis: lampu strip berkedip dan berbunyi → **Pindai sidik jari** → **Ulurkan tangan** →
   roller berputar, kantong lewat sinar IR dan jatuh ke baki → **Ambil kantong** → tablet:
   "Sudah diminum (kotak)", kartrid berkurang satu.
7. Skenario lain di halaman:
   - **Sidik jari lain**: ditolak (`FP_REJECTED`).
   - **Kosongkan kartrid**, lalu sidik jari + tangan: kartrid kosong (`CARTRIDGE_EMPTY`), tidak ada kantong.
   - **Roller macet pada dosis berikutnya**: kantong tidak lewat sinar IR (`JAM`); **Atasi macet**, lalu ulurkan tangan lagi.
   - **HP di luar jangkauan**: ambil dosis, catatan menunggu di dispenser; matikan sakelar → catatan masuk ke tablet dengan **waktu asli**.
   - Kantong dibiarkan di baki: halaman menghitung detiknya. Firmware tidak punya batas waktu baki; aplikasi menghitung dosis terlambat/terlewat menurut jendela dosis.
   - **Tombol keluhan**: `COMPLAINT` sampai ke HP, Beranda menampilkan kartu keluhan, dan bila relay
     dan PMO terhubung keluhan diteruskan ke PMO sebagai kartu tenang (tanpa alarm).
   - **Listrik padam**: kotak pindah ke baterai cadangan (persen baterai di layar dan di Beranda,
     berkurang 1 %/menit, `LOW_BATTERY` di 20 %); **listrik** lagi → mengisi. Riwayat mencatat padam dan pulih.
   - **Kenop darurat**: saat roller macet, putar kenop → kantong jatuh ke baki (`MANUAL_RELEASE`), lalu ambil.
   - **Daftarkan jari**: Pengaturan → "Sidik jari pasien" → Daftarkan, lalu tekan **Daftar sidik jari** di
     halaman (`FP_ENROLLED`). Tanpa jari terdaftar kotak tidak memberi kantong.
   - **Wadah bepergian**: di Beranda minta izin (1–7 hari) → PMO menyetujui (atau "Setujui (demo)" bila
     tidak ada PMO) → **Mulai** → sidik jari, tangan, dan ▶/keluar sampai n kantong → angkat wadah
     (`TRAVEL_FILLED`). Dosis hari ini tidak ikut tercatat.
8. Sesudah latihan: **Atur ulang demo** di halaman (dispenser siaga, kartrid 12, kantong hari ini
   dilupakan bila mode demo aktif) dan **Atur ulang demo** di tablet.

## Tampilan 3D (model CAD)

Badan dispenser di halaman adalah model CAD `hardware/dispenser/step/assembled.step` (pilihan pemilik
proyek 05-12-2026: CAD apa adanya). Fitur poster yang tidak ada di CAD diberi label "belum dibuat".
Three.js dan model disajikan relay dari `/dispenser/aset/`, jadi tetap tanpa internet. Halaman ini
butuh WebGL; di HP lama gerakannya bisa patah-patah, jadi coba dulu di perangkat yang akan dipakai.

- **Kamera** (kiri atas, atau tombol 1–6): 3/4 depan, samping kanan, atas, belakang (USB-C), ceruk dan
  baki, potongan A–A. AZ/EL menunjukkan sudut kamera. Seret untuk orbit, dua jari/klik kanan untuk
  geser, cubit/gulir untuk zoom, klik ganda untuk fokus.
- **Inspect**: *Potongan A–A* memotong badan di x = 0 sehingga tumpukan kantong, roller, sinar IR, dan
  ESP32 terlihat dari kanan (gambar poster juga berupa potongan); *Tampilan urai* (exploded view)
  memisahkan bagian-bagian: cangkang ditumpuk ke atas, isi dikeluarkan ke samping per kelompok
  (penggerak, sensor ceruk, layar dan sidik jari, ESP32 dan dek, baterai dan pengisian, kartrid), dan
  kamera mundur agar semuanya terlihat; potongan dan urai tidak bisa menyala bersamaan. *Hotspots*,
  *Label* (nama bagian), dan *Ukuran* (dari kotak batas CAD, mm) dinyalakan terpisah; *Follow-cam*
  memindahkan kamera ke potongan samping saat kantong keluar (tidak saat tampilan urai).
- **Penjelasan bagian**: klik atau ketuk satu bagian di model, titik hotspot, atau labelnya → kartu
  berisi nama, jenis (cetak, elektronik, baut, kantong), ukuran, kegunaan, dan catatan bila bagian itu
  belum dibuat atau hanya disimulasikan. Bagian itu disorot hijau (garis samar bila tertutup badan);
  **Fokuskan kamera** mendekat ke bagian itu dan membuat bagian lain tembus pandang, jadi bagian
  dalam pun terlihat utuh; **Tampilkan semua bagian** (atau menutup kartu) mengembalikannya. Selama
  fokus, memilih bagian lain langsung memindahkan sorotannya. Ketuk ruang kosong untuk menutup.
- **Pengambilan manual per langkah** (panel kanan, di bawah "Langkah pasien berikutnya"): **Mulai**,
  lalu tekan tombol di baris yang aktif: jam minum (alarm demo bila belum waktunya) → pindai sidik
  jari → ulurkan tangan → **Lewatkan kantong** (kantong menunggu di depan sinar IR sampai tombol ini
  ditekan) → ambil kantong → aplikasi mencatat dosis. Tiap baris langsung diberi ✓ atau ✗ dengan apa
  yang benar-benar terjadi: keadaan dispenser, isi kartrid sebelum dan sesudah, DOSE_TAKEN terkirim
  atau tertahan, dosis tercatat sebelum dan sesudah, atau alasan dosis tidak dihitung (di luar
  jendela minum, sudah tercatat). Bila *Roller macet pada dosis berikutnya* dinyalakan, baris sinar IR
  menjadi ✗ dan tombolnya berganti **Putar kenop darurat**. "lihat bagian" menyorot bagian itu di
  model. ▶ dinonaktifkan selama mode manual berjalan.
- **Data teknis** (kanan): isi kartrid, dosis tercatat (dari aplikasi), detik kantong di baki, keadaan
  dispenser, dan spesifikasi dari CAD. Massa PLA dan waktu cetak belum dihitung.
- **Siklus satu dosis** (bawah): strip fase (jam minum → sidik jari → tangan → roller → sinar IR →
  baki → diambil) dan penanda posisi kantong. Tombol ▶ menjalankan satu dosis berurutan; **Slow-Mo**
  memperlambat gerakan di halaman (jeda sinar IR ikut diperpanjang).
- Tumpukan di poros menampilkan isi kartrid dari aplikasi (paling banyak 15). Model CAD menggambar 10
  kantong, README hardware menyebut ±15, demo memakai 12: kapasitas belum diputuskan.

## Agar tablet tetap bekerja saat layar dimatikan

Selama dispenser virtual aktif, aplikasi menjalankan layanan latar ("Dispenser virtual (simulasi)
aktif" di notifikasi) dengan wake lock parsial dan WiFi lock. Android dan HyperOS tetap bisa
menghentikan aplikasi, jadi di tablet Xiaomi atur sekali:

1. Info aplikasi Tuntas → **Penghemat baterai → Tanpa batasan**.
2. **Mulai otomatis (Autostart)** dinyalakan.
3. Di daftar aplikasi terbaru, **kunci** Tuntas (tekan lama → ikon gembok).
4. Jangan pakai mode hemat daya atau mode ultra.

Belum diuji di tablet: berapa lama sambungan bertahan dengan layar mati. Coba dulu sebelum hari
ujian (matikan layar 5–10 menit, lalu tekan Pindai sidik jari di halaman). Bila chip **APK** di
halaman merah, buka aplikasi di tablet; sambungan pulih sendiri.

## Risiko yang sudah diketahui

- Izin layar penuh Xiaomi mati lagi sesudah setiap pembaruan APK (kartu peringatan di aplikasi).
- Alamat relay berubah bila WiFi atau hotspot berganti; ulangi langkah 2.
- Ketiga perangkat harus satu WiFi; jaringan kampus sering memblokir antarperangkat (pakai hotspot HP).
- Halaman dispenser dan halaman PMO masih `http` di jaringan lokal.
- Isi layar dispenser "x/168 dosis" diambil dari aplikasi (diberi tanda "dari aplikasi"):
  protokol v3 tidak mengirim angka itu ke dispenser asli.
- Nilai aturan (168 hari, hari rawan, eskalasi) masih contoh (`status_nilai` "USULAN"); halaman menandainya.

## Bentuk dan ukuran

Bentuk mengikuti poster pemilik proyek (04-12-2026): badan putih, aksen hijau, lampu strip atas,
layar depan, sidik jari di bawah layar, kartrid kantong tegak di sisi kanan berjendela dengan tutup
berkunci, sinar IR di jalur keluar, ceruk dengan sensor tangan dan sensor baki, tombol keluhan
merah dan kenop di sisi kanan, USB-C dan indikator baterai di belakang, kotak bepergian Sen–Min.
Ukuran dan letak teknis (130 × 130 × 212 mm, tinggi baki, layar, sidik jari, lampu) dari
`hardware/dispenser/dispenser.py`. Perbedaan dengan model repo: kartrid di model repo ada di poros
belakang tanpa jendela, dan "kenop darurat" di repo hanya sakelar baterai.
