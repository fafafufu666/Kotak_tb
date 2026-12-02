# Persetujuan penggunaan Tuntas

Tuntas membantu kamu minum obat setiap hari sampai pengobatan selesai. Aplikasi ini bekerja bersama kotak obat yang memberi satu kantong obat setelah sidik jarimu dikenali dan mencatat saat kantong itu kamu ambil, dan dapat memberi kabar kepada pendamping minum obat (PMO) yang kamu pilih sendiri. Bacalah dulu penjelasan di bawah sebelum menyetujui.

## Ini masih prototipe

- Tuntas adalah prototipe yang sedang dikembangkan dan diuji, belum layanan resmi fasilitas kesehatan.
- Tuntas tidak menggantikan dokter, petugas kesehatan, atau PMO. Tetap ikuti petunjuk petugas yang merawatmu dan datang ke jadwal kontrol.
- Tuntas tidak memberi saran pengobatan. Bila ada keluhan, efek samping, atau pertanyaan tentang obat, hubungi petugas kesehatan.
- Pengingat bisa terlambat atau tidak muncul, misalnya bila HP mati, baterai habis, atau aplikasi dihentikan oleh penghemat baterai. Jangan hanya mengandalkan aplikasi ini untuk ingat minum obat.

## Data yang disimpan di HP ini

- Nama panggilan, tanggal mulai pengobatan, dan jam minum obat.
- Waktu setiap kali kamu mengambil kantong obat dari kotak dan setiap kali kamu menekan "Saya sudah minum obat".
- Pengingat yang sudah tampil dan kabar yang sudah dikirim ke PMO.

Sidik jarimu didaftarkan langsung di kotak dan hanya disimpan di sensor sidik jari di dalam kotak. Kotak hanya memberi tahu HP bahwa sidik jari cocok atau tidak. Sidik jari tidak disimpan di HP dan tidak dikirim ke relay.

## Data yang dikirim ke relay dan PMO

Selama alamat relay terisi di Pengaturan, data berikut dikirim ke relay, yaitu komputer penghubung yang dikelola pembuat prototipe. PMO yang kamu tautkan lewat kode undangan dapat melihatnya. Selain PMO, hanya pengelola relay yang dapat membukanya.

- nama panggilanmu, hari ke berapa pengobatanmu, dan status minum obat 7 hari terakhir beserta jam tercatatnya;
- waktu terakhir kamu mengambil kantong obat dari kotak;
- kabar bila dosis terlewat beberapa kali berturut-turut, dan apakah hari itu termasuk hari yang perlu perhatian lebih;
- apakah mode bepergian sedang aktif;
- apakah HP-mu masih tersambung ke relay.

Nama obat, nama penyakit, dan lokasimu tidak dikirim. Bila notifikasi push dipakai, kabar ke HP PMO juga melewati layanan Firebase Cloud Messaging milik Google.

## Hak kamu

- Kamu bebas memilih PMO dan dapat menghapus PMO kapan saja di tab PMO. PMO yang dihapus tidak menerima kabar lagi.
- Kamu dapat berhenti kapan saja lewat Pengaturan, "Berhenti ikut program". Semua data di HP ini dihapus.
- Berhenti tidak menghapus data yang sudah terkirim ke relay. Mintalah penghapusannya kepada petugas yang memberikan aplikasi ini.
- Tuntas tidak tersambung ke puskesmas atau rumah sakit, jadi menolak atau berhenti memakainya tidak memengaruhi pengobatan yang kamu terima.

Dengan mencentang kotak di bawah, kamu menyatakan sudah membaca dan memahami penjelasan ini dan setuju memakai Tuntas.
