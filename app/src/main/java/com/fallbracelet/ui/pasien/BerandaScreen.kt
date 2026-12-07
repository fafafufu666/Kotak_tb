package com.fallbracelet.ui.pasien

import android.content.Intent
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.fallbracelet.R
import com.fallbracelet.adherence.Fase
import com.fallbracelet.ble.LinkState
import com.fallbracelet.kotak.KeadaanKotak
import com.fallbracelet.ui.AppViewModel
import java.time.ZoneId
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

/** P4 Beranda (design example A): greeting and day, today's dose with the doses-recorded ring, box card, this week. */
@Composable
fun BerandaScreen(vm: PasienViewModel, app: AppViewModel) {
    val k by vm.keadaan.collectAsState()
    val settings by app.settings.collectAsState()
    val keadaan = k ?: return
    val zona = ZoneId.systemDefault()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // Header: date, greeting, day of treatment, phase (design example A)
        Column(Modifier.statusBarsPadding().padding(start = 18.dp, end = 18.dp, top = 20.dp, bottom = 12.dp)) {
            Text(Format.tanggal(keadaan.hariIniTanggal), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
            Text(
                stringResource(R.string.beranda_halo, keadaan.pengaturan.namaPanggilan),
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                when (keadaan.fase) {
                    Fase.BELUM_MULAI -> stringResource(R.string.beranda_belum_mulai, Format.tanggal(keadaan.tanggalMulai))
                    Fase.SELESAI -> stringResource(R.string.beranda_selesai)
                    else -> stringResource(R.string.beranda_hari_dari, keadaan.hariKe, keadaan.totalHari) +
                        " · " + stringResource(R.string.beranda_sisa, keadaan.sisaHari)
                },
                color = WarnaPasien.Redup, style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Lencana(teksFase(keadaan.fase), WarnaPasien.Teal, WarnaPasien.TealMuda)
                if (keadaan.pengaturan.demo.aktif) Lencana(stringResource(R.string.demo_penanda), Color.White, WarnaPasien.Demo)
            }
        }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            PeringatanIzin(adaKotak = settings.deviceAddress != null)

            // Today's dose, with the doses recorded so far as a ring
            KartuPasien {
                val hari = keadaan.hariIni
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                        val total = keadaan.totalHari.coerceAtLeast(1)
                        CircularProgressIndicator(
                            progress = { keadaan.dosisTercatat.coerceIn(0, total).toFloat() / total },
                            modifier = Modifier.size(104.dp),
                            strokeWidth = 10.dp,
                            color = WarnaPasien.Hijau,
                            trackColor = WarnaPasien.TealMuda,
                        )
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${keadaan.dosisTercatat}", style = MaterialTheme.typography.headlineSmall)
                            Text(
                                stringResource(R.string.beranda_dari_dosis, keadaan.totalHari),
                                color = WarnaPasien.Redup, style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LabelBagian(stringResource(R.string.dosis_judul), Modifier.padding(0.dp))
                        if (hari == null) {
                            Text(stringResource(R.string.dosis_tidak_ada), color = WarnaPasien.Redup)
                        } else {
                            Text(stringResource(R.string.dosis_jam, Format.jam(hari.jamMinum)), style = MaterialTheme.typography.titleMedium)
                            val (fg, bg) = warnaStatus(hari.status)
                            Lencana(teksStatus(hari.status), fg, bg)
                        }
                    }
                }
                if (hari != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(
                            R.string.dosis_jendela,
                            Format.jam(hari.jadwal.mulaiJendela, zona),
                            Format.jam(hari.jadwal.terlewatMulai, zona),
                        ),
                        color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall,
                    )
                    hari.waktuTercatat?.let {
                        Text(stringResource(R.string.dosis_tercatat_pada, Format.jam(it, zona)), color = WarnaPasien.Redup)
                    }
                    if (hari.status == com.fallbracelet.adherence.StatusDosis.TANPA_DATA) {
                        Text(stringResource(R.string.dosis_tanpa_data), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
                    }
                    if (hari.status.masihBerjalan) {
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = vm::konfirmasiManual,
                            modifier = Modifier.fillMaxWidth().height(58.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(stringResource(R.string.dosis_sudah_minum), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Box: the real one over BLE, or the simulated ESP32
            KartuPasien {
                val adaKotak = settings.deviceAddress != null
                val l by vm.linkKotak.collectAsState()
                val status by vm.statusKotak.collectAsState()
                val (teksLink, warna, latarLink) = when (l) {
                    LinkState.CONNECTED -> Triple(stringResource(R.string.kotak_terhubung), WarnaPasien.Baik, WarnaPasien.BaikMuda)
                    LinkState.CONNECTING -> Triple(stringResource(R.string.kotak_menghubungkan), WarnaPasien.Waspada, WarnaPasien.WaspadaMuda)
                    else -> Triple(stringResource(R.string.kotak_terputus), WarnaPasien.Buruk, WarnaPasien.BurukMuda)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(40.dp).background(WarnaPasien.TealMuda, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Notifications, contentDescription = null, tint = WarnaPasien.Teal) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.kotak_judul), style = MaterialTheme.typography.titleMedium)
                        Text(
                            keadaan.terakhirDiambil?.let { stringResource(R.string.kotak_terakhir_dibuka, Format.waktu(it, zona)) }
                                ?: stringResource(R.string.kotak_belum_dibuka),
                            color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Lencana(teksLink, warna, latarLink)
                }
                if (!adaKotak) {
                    Spacer(Modifier.height(6.dp))
                    Lencana(stringResource(R.string.kotak_simulasi), WarnaPasien.Redup, WarnaPasien.Latar)
                }
                status?.let { st ->
                    when (st.keadaan) {
                        KeadaanKotak.ALARM ->
                            Text(stringResource(R.string.kotak_berbunyi), color = WarnaPasien.Waspada, style = MaterialTheme.typography.titleMedium)
                        KeadaanKotak.MACET -> {
                            Text(stringResource(R.string.kotak_macet), color = WarnaPasien.Buruk, style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.kotak_kenop_petunjuk), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
                            if (!adaKotak) {
                                TextButton(onClick = { vm.kenopDaruratSimulasi() }) { Text(stringResource(R.string.kotak_kenop_simulasi)) }
                            }
                        }
                        KeadaanKotak.PENDAFTARAN ->
                            Text(stringResource(R.string.kotak_pendaftaran), color = WarnaPasien.Waspada, style = MaterialTheme.typography.titleMedium)
                        KeadaanKotak.ISI_BEPERGIAN ->
                            Text(stringResource(R.string.kotak_isi_wadah), color = WarnaPasien.Waspada, style = MaterialTheme.typography.titleMedium)
                        KeadaanKotak.DI_BAKI ->
                            Text(stringResource(R.string.kotak_di_baki), color = WarnaPasien.Waspada, style = MaterialTheme.typography.titleMedium)
                        else -> Unit
                    }
                    st.sisaKantong?.let { n ->
                        val (teks, warnaSisa) = when {
                            n == 0 -> stringResource(R.string.kotak_sisa_habis) to WarnaPasien.Buruk
                            n <= BATAS_MENIPIS -> stringResource(R.string.kotak_sisa_menipis, n) to WarnaPasien.Waspada
                            else -> stringResource(R.string.kotak_sisa, n) to WarnaPasien.Redup
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(teks, color = warnaSisa, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { (n.toFloat() / KAPASITAS_KARTRID).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                            color = if (n <= BATAS_MENIPIS) WarnaPasien.Waspada else WarnaPasien.Hijau,
                            trackColor = WarnaPasien.TealMuda,
                            strokeCap = StrokeCap.Round,
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                        )
                    }
                    if (st.pakaiBaterai) {
                        Text(stringResource(R.string.kotak_pakai_baterai), color = WarnaPasien.Waspada)
                        st.bateraiPersen?.let { Text(stringResource(R.string.kotak_baterai_persen, it), color = WarnaPasien.Waspada, style = MaterialTheme.typography.bodySmall) }
                    }
                    if (!st.sidikJariTerdaftar) {
                        Text(stringResource(R.string.kotak_sidik_belum), color = WarnaPasien.Buruk, style = MaterialTheme.typography.bodySmall)
                    }
                    if (st.antrean > 0) {
                        Text(stringResource(R.string.kotak_antrean, st.antrean), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (!adaKotak) {
                    val konteks = LocalContext.current
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = { konteks.startActivity(Intent(konteks, DispenserLokalActivity::class.java)) },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) { Text(stringResource(R.string.lokal_buka)) }
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = { vm.ambilDosisSimulasi() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.kotak_buka_simulasi))
                    }
                    vm.pesanAmbil?.let { Text(stringResource(it), color = WarnaPasien.Waspada, style = MaterialTheme.typography.bodySmall) }
                }
            }

            // Travel mode on (P9): manual confirmation is the proof these days
            keadaan.bepergian?.let { bp ->
                KartuPasien(latar = WarnaPasien.TealMuda, garis = WarnaPasien.Teal) {
                    Text(stringResource(R.string.bepergian_beranda, Format.tanggal(bp.sampai)), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.bepergian_beranda_isi), color = WarnaPasien.Redup)
                }
            }
            KartuWadahBepergian(vm, keadaan, adaKotak = settings.deviceAddress != null)

            // This week, Mon–Sun
            KartuPasien {
                LabelBagian(stringResource(R.string.minggu_judul))
                val namaHari = stringArrayResource(R.array.hari_singkat)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    keadaan.minggu.forEachIndexed { i, (tanggal, catatan) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                namaHari[i],
                                color = if (tanggal == keadaan.hariIniTanggal) WarnaPasien.Teks else WarnaPasien.Redup,
                                fontWeight = if (tanggal == keadaan.hariIniTanggal) FontWeight.Bold else null,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Spacer(Modifier.height(4.dp))
                            val (fg, bg) = when {
                                catatan == null -> WarnaPasien.Garis to WarnaPasien.Latar
                                catatan.status.tercatat -> Color.White to WarnaPasien.Hijau
                                else -> warnaStatus(catatan.status)
                            }
                            Box(Modifier.size(34.dp).background(bg, CircleShape), contentAlignment = Alignment.Center) {
                                Text(
                                    when {
                                        catatan == null -> ""
                                        catatan.status.tercatat -> "✓"
                                        catatan.status == com.fallbracelet.adherence.StatusDosis.TERLEWAT -> "✗"
                                        catatan.status == com.fallbracelet.adherence.StatusDosis.TANPA_DATA -> "–"
                                        else -> "•"
                                    },
                                    color = fg, style = MaterialTheme.typography.titleMedium,
                                )
                            }
                            Text("${tanggal.dayOfMonth}", color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            KartuKeluhan(vm, keadaan)
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** Pouches left at or below this: the box card warns (as the box's own screen does). */
private const val BATAS_MENIPIS = 3

/** The cartridge holds about 15 pouches (hardware/dispenser/README.md), as on the dispenser page. */
private const val KAPASITAS_KARTRID = 15
