package com.fallbracelet.ui.pasien

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.fallbracelet.R
import com.fallbracelet.ui.AppViewModel
import java.time.LocalTime
import java.time.ZoneId

/** P8 Pengaturan: rules status, profile and dose time, box, demo mode, leaving the program. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PengaturanScreen(vm: PasienViewModel, app: AppViewModel) {
    val k by vm.keadaan.collectAsState()
    val settings by app.settings.collectAsState()
    val keadaan = k ?: return
    val aturan = vm.aturan
    val demo = keadaan.pengaturan.demo
    val zona = ZoneId.systemDefault()
    var ubahJam by rememberSaveable { mutableStateOf(false) }
    var ubahNama by rememberSaveable { mutableStateOf(false) }
    var berhenti by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        JudulLayar(stringResource(R.string.atur_judul))
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Rules file: placeholder ribbon and warnings (PRD section 8)
            if (aturan.aturan.nilaiContoh) {
                KartuPasien(latar = WarnaPasien.WaspadaMuda, garis = WarnaPasien.Waspada) {
                    Lencana(stringResource(R.string.atur_nilai_contoh), WarnaPasien.Waspada, WarnaPasien.Kartu)
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.atur_nilai_contoh_isi))
                }
            }
            if (aturan.peringatan.isNotEmpty()) {
                KartuPasien(latar = WarnaPasien.BurukMuda, garis = WarnaPasien.Buruk) {
                    Text(stringResource(R.string.atur_peringatan_judul), color = WarnaPasien.Buruk, style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.atur_peringatan_isi))
                    aturan.peringatan.forEach {
                        Text(stringResource(R.string.atur_peringatan_baris, it.bagian, it.alasan), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            // Profile and dose time
            KartuPasien {
                LabelBagian(stringResource(R.string.atur_profil))
                Text(keadaan.pengaturan.namaPanggilan, style = MaterialTheme.typography.titleMedium)
                keadaan.pengaturan.tanggalMulai?.let { Text(stringResource(R.string.atur_tanggal_mulai, Format.tanggal(it)), color = WarnaPasien.Redup) }
                keadaan.jamMinum?.let { Text(stringResource(R.string.atur_jam_minum, Format.jam(it)), color = WarnaPasien.Redup) }
                keadaan.pengaturan.persetujuanPada?.let {
                    Text(stringResource(R.string.atur_disetujui, Format.waktu(java.time.Instant.ofEpochMilli(it), zona)), color = WarnaPasien.Redup)
                }
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { ubahJam = true }) { Text(stringResource(R.string.atur_ubah_jam)) }
                    OutlinedButton(onClick = { ubahNama = true }) { Text(stringResource(R.string.atur_ubah_nama)) }
                }
            }

            // Box
            KartuPasien {
                LabelBagian(stringResource(R.string.atur_kotak))
                // The real box over BLE, or the simulated ESP32: both speak protocol v4
                val asli = settings.deviceAddress != null
                val cfg by vm.configKotak.collectAsState()
                val uji by vm.ujiKotakDiterima.collectAsState()
                val versi = cfg?.versi ?: com.fallbracelet.kotak.KotakProtokol.VERSI
                if (asli) {
                    Text(stringResource(R.string.atur_kotak_asli, cfg?.nama ?: settings.deviceName ?: settings.deviceAddress!!, versi))
                } else {
                    Text(stringResource(R.string.atur_kotak_simulasi, cfg?.nama ?: "", versi))
                }
                Text(
                    cfg?.jam?.let { j -> stringResource(R.string.atur_kotak_jam, "%02d.%02d".format(j, cfg!!.menit), cfg!!.durasiAlarmMenit) }
                        ?: stringResource(R.string.atur_kotak_jam_belum),
                    color = WarnaPasien.Redup,
                )
                if (!asli) {
                    val jangkau by vm.kotakDalamJangkauan.collectAsState()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.atur_kotak_jangkauan), Modifier.weight(1f))
                        Switch(checked = jangkau, onCheckedChange = vm::setKotakDalamJangkauan)
                    }
                    Text(stringResource(R.string.atur_kotak_jangkauan_isi), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::cariKotak) { Text(stringResource(R.string.atur_kotak_cari)) }
                    OutlinedButton(onClick = vm::ujiKotak) { Text(stringResource(R.string.atur_kotak_uji)) }
                    OutlinedButton(onClick = vm::pasangkanUlang) {
                        Text(stringResource(if (asli) R.string.atur_lupakan else R.string.atur_pasangkan))
                    }
                }
                uji?.let { Text(stringResource(R.string.atur_kotak_uji_diterima, Format.waktu(it, java.time.ZoneId.systemDefault())), color = WarnaPasien.Baik) }
            }

            // Patient fingerprint (protocol v4 ENROLL / FP_DELETE): the template stays in the box's sensor
            KartuPasien {
                LabelBagian(stringResource(R.string.sidik_judul))
                val st by vm.statusKotak.collectAsState()
                val link by vm.linkKotak.collectAsState()
                val tersambung = link == com.fallbracelet.ble.LinkState.CONNECTED
                val status = st
                Text(
                    when {
                        status == null || !tersambung -> stringResource(R.string.sidik_tidak_tersambung)
                        status.sidikJariTerdaftar -> stringResource(R.string.sidik_terdaftar)
                        else -> stringResource(R.string.sidik_belum)
                    },
                    color = if (status != null && tersambung && !status.sidikJariTerdaftar) WarnaPasien.Buruk else WarnaPasien.Teks,
                )
                if (status?.keadaan == com.fallbracelet.kotak.KeadaanKotak.PENDAFTARAN) {
                    Text(stringResource(R.string.sidik_menunggu), color = WarnaPasien.Waspada)
                }
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::daftarSidikJari, enabled = tersambung) { Text(stringResource(R.string.sidik_daftar)) }
                    if (status?.sidikJariTerdaftar == true) {
                        OutlinedButton(onClick = vm::hapusSidikJari, enabled = tersambung) { Text(stringResource(R.string.sidik_hapus)) }
                    }
                    if (settings.deviceAddress == null && status?.keadaan == com.fallbracelet.kotak.KeadaanKotak.PENDAFTARAN) {
                        Button(onClick = vm::tempelJariSimulasi) { Text(stringResource(R.string.sidik_tempel_simulasi)) }
                    }
                }
                vm.pesanKotak?.let { Text(stringResource(it), color = WarnaPasien.Waspada, style = MaterialTheme.typography.bodySmall) }
            }

            // Virtual dispenser (design example A): orange band, "this tablet / another device" switch
            KartuPasien(garis = WarnaPasien.Virtual) {
                val asliDipasang = settings.deviceAddress != null
                val maya by vm.virtualAktif.collectAsState()
                val kv by vm.virtualKeadaan.collectAsState()
                val kode by vm.virtualKode.collectAsState()
                Box(
                    Modifier.fillMaxWidth().background(WarnaPasien.Virtual, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(stringResource(R.string.virtual_penanda), color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.virtual_judul), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.virtual_isi), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
                if (asliDipasang) {
                    Text(stringResource(R.string.virtual_kotak_asli), color = WarnaPasien.Waspada)
                } else {
                    // This APK is the one-tablet build: "Di tablet ini" first, even with the relay switch on
                    // (that switch is for the two-device setup and has its own tab).
                    var diPerangkatLain by rememberSaveable { mutableStateOf(false) }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth().background(WarnaPasien.Latar, RoundedCornerShape(12.dp)).padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(false to R.string.lokal_tab_tablet, true to R.string.lokal_tab_lain).forEach { (lain, teks) ->
                            val dipilih = diPerangkatLain == lain
                            Box(
                                Modifier.weight(1f)
                                    .background(if (dipilih) WarnaPasien.Kartu else Color.Transparent, RoundedCornerShape(10.dp))
                                    .clickable { diPerangkatLain = lain }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    stringResource(teks),
                                    color = if (dipilih) WarnaPasien.Teks else WarnaPasien.Redup,
                                    fontWeight = if (dipilih) FontWeight.Bold else null,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (!diPerangkatLain) {
                        // Same tablet, no relay: the 3D page inside this app
                        val konteks = LocalContext.current
                        Button(
                            onClick = { konteks.startActivity(Intent(konteks, DispenserLokalActivity::class.java)) },
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) { Text(stringResource(R.string.lokal_buka), fontWeight = FontWeight.Bold) }
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(R.string.lokal_isi), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.virtual_aktif), Modifier.weight(1f))
                            Switch(checked = maya, onCheckedChange = vm::setVirtualAktif)
                        }
                        if (maya) {
                            val pesan = when {
                                settings.relayUrl.isBlank() || settings.wearerToken == null -> R.string.virtual_relay_belum
                                !kv.relayTersambung -> R.string.virtual_relay_putus
                                kv.halamanTersambung -> R.string.virtual_halaman_tersambung
                                kv.dipasangkan -> R.string.virtual_halaman_tutup
                                else -> R.string.virtual_belum_dipasang
                            }
                            Text(stringResource(pesan), color = if (kv.halamanTersambung) WarnaPasien.Baik else WarnaPasien.Waspada)
                            if (settings.relayUrl.isNotBlank()) {
                                Text(stringResource(R.string.virtual_buka_di, settings.relayUrl.trimEnd('/') + "/dispenser"), style = MaterialTheme.typography.bodySmall)
                            }
                            kode?.let { Text(stringResource(R.string.virtual_kode, it.kode), style = MaterialTheme.typography.titleLarge) }
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = vm::mintaKodeVirtual, enabled = kv.relayTersambung) { Text(stringResource(R.string.virtual_minta_kode)) }
                                OutlinedButton(onClick = vm::aturUlangDispenser) { Text(stringResource(R.string.virtual_atur_ulang)) }
                                if (kv.dipasangkan) OutlinedButton(onClick = vm::lepasVirtual) { Text(stringResource(R.string.virtual_lepas)) }
                            }
                            Text(stringResource(R.string.virtual_layar_mati), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            // Relay (P8: address / find relay); PMOs are on the PMO tab
            KartuPasien {
                LabelBagian(stringResource(R.string.atur_relay))
                Text(stringResource(R.string.atur_relay_isi), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                var url by remember(settings.relayUrl) { mutableStateOf(settings.relayUrl) }
                val mencari by app.finding.collectAsState()
                val pesanRelay by app.relayMessage.collectAsState()
                OutlinedTextField(
                    value = url, onValueChange = { url = it },
                    label = { Text(stringResource(R.string.atur_relay_alamat)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = app::findRelay, enabled = !mencari) {
                        Text(stringResource(if (mencari) R.string.atur_relay_mencari else R.string.atur_relay_cari))
                    }
                    if (url.trim() != settings.relayUrl) {
                        OutlinedButton(onClick = { app.setRelayUrl(url) }) { Text(stringResource(R.string.simpan)) }
                    }
                }
                pesanRelay?.let { Text(it, color = WarnaPasien.Buruk) }
            }

            // Travel mode (P9)
            KartuPasien {
                LabelBagian(stringResource(R.string.bepergian_judul))
                val bp = keadaan.bepergian
                if (bp != null) {
                    Text(
                        stringResource(R.string.bepergian_aktif_sampai, Format.tanggal(bp.sampai), keadaan.let {
                            com.fallbracelet.adherence.ModeBepergian.sisaHari(it.hariIniTanggal, it.periodeBepergian)
                        }),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = vm::matikanBepergian) { Text(stringResource(R.string.bepergian_matikan)) }
                } else {
                    val maks = vm.aturan.aturan.modeBepergian.maksHari
                    var lama by rememberSaveable { mutableIntStateOf(minOf(3, maks)) }
                    Text(stringResource(R.string.bepergian_isi), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { lama = (lama - 1).coerceAtLeast(1) }, enabled = lama > 1) { Text("−") }
                        Text(stringResource(R.string.bepergian_lama, lama), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(onClick = { lama = (lama + 1).coerceAtMost(maks) }, enabled = lama < maks) { Text("+") }
                        Spacer(Modifier.width(16.dp))
                        Button(onClick = { vm.nyalakanBepergian(lama) }) { Text(stringResource(R.string.bepergian_nyalakan)) }
                    }
                    Text(stringResource(R.string.bepergian_maks, maks), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
                }
            }

            // Demo mode (PRD section 9)
            KartuPasien(garis = if (demo.aktif) WarnaPasien.Demo else WarnaPasien.Garis) {
                LabelBagian(stringResource(R.string.atur_demo))
                Text(stringResource(R.string.atur_demo_isi), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.atur_demo_aktif), Modifier.weight(1f))
                    Switch(checked = demo.aktif, onCheckedChange = vm::setDemoAktif)
                }
                if (demo.aktif) {
                    Text(stringResource(R.string.atur_demo_jam, Format.waktu(keadaan.sekarang, zona)), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    var hariKe by remember { mutableStateOf("") }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = hariKe, onValueChange = { v -> hariKe = v.filter { it.isDigit() }.take(4) },
                            label = { Text(stringResource(R.string.atur_demo_lompat)) }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { hariKe.toIntOrNull()?.let { vm.lompatKeHari(it) } },
                            enabled = (hariKe.toIntOrNull() ?: 0) >= 1,
                        ) { Text(stringResource(R.string.atur_demo_lompat_tombol)) }
                    }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.majukanJam(15) }) { Text(stringResource(R.string.atur_demo_15m)) }
                        OutlinedButton(onClick = { vm.majukanJam(60) }) { Text(stringResource(R.string.atur_demo_1j)) }
                        OutlinedButton(onClick = { vm.majukanJam(24 * 60) }) { Text(stringResource(R.string.atur_demo_1h)) }
                        OutlinedButton(onClick = vm::majukanKeBatasTerlewat) { Text(stringResource(R.string.atur_demo_ke_terlewat)) }
                        OutlinedButton(onClick = vm::isiRiwayatContoh) { Text(stringResource(R.string.atur_demo_riwayat)) }
                        OutlinedButton(onClick = vm::bukaSimulasiPmo) { Text(stringResource(R.string.spmo_buka)) }
                        OutlinedButton(onClick = { vm.ambilDosisSimulasi() }) { Text(stringResource(R.string.kotak_buka_simulasi)) }
                    }
                    vm.pesanAmbil?.let { Text(stringResource(it), color = WarnaPasien.Waspada, style = MaterialTheme.typography.bodySmall) }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = vm::picuAlarmKotak) { Text(stringResource(R.string.atur_demo_alarm_kotak)) }
                        OutlinedButton(onClick = vm::hentikanAlarmKotak) { Text(stringResource(R.string.atur_demo_alarm_henti)) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = vm::aturUlangDemo, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.atur_demo_reset))
                }
            }

            // Leave the program
            TextButton(onClick = { berhenti = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.atur_berhenti), color = WarnaPasien.Buruk)
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (ubahJam) PilihJamDialog(keadaan.jamMinum ?: LocalTime.of(7, 0), vm::ubahJamMinum) { ubahJam = false }
    if (ubahNama) {
        var nama by remember { mutableStateOf(keadaan.pengaturan.namaPanggilan) }
        AlertDialog(
            onDismissRequest = { ubahNama = false },
            title = { Text(stringResource(R.string.atur_ubah_nama)) },
            text = {
                OutlinedTextField(value = nama, onValueChange = { nama = it.take(20) }, singleLine = true,
                    label = { Text(stringResource(R.string.mulai_nama)) })
            },
            confirmButton = {
                TextButton(onClick = { vm.ubahNama(nama); ubahNama = false }, enabled = nama.isNotBlank()) {
                    Text(stringResource(R.string.simpan))
                }
            },
            dismissButton = { TextButton(onClick = { ubahNama = false }) { Text(stringResource(R.string.batal)) } },
        )
    }
    if (berhenti) {
        AlertDialog(
            onDismissRequest = { berhenti = false },
            title = { Text(stringResource(R.string.atur_berhenti)) },
            text = { Text(stringResource(R.string.atur_berhenti_isi)) },
            confirmButton = {
                TextButton(onClick = { berhenti = false; vm.berhentiIkut() }) {
                    Text(stringResource(R.string.atur_berhenti_ya), color = WarnaPasien.Buruk)
                }
            },
            dismissButton = { TextButton(onClick = { berhenti = false }) { Text(stringResource(R.string.batal)) } },
        )
    }
}
