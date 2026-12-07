package com.fallbracelet.ui.pasien

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fallbracelet.R
import com.fallbracelet.adherence.CatatanHari
import com.fallbracelet.adherence.StatusDosis
import com.fallbracelet.adherence.Tindakan
import com.fallbracelet.data.EskalasiEntity
import com.fallbracelet.data.KejadianPasien
import com.fallbracelet.data.LogPengingat
import java.time.Instant
import java.time.ZoneId

/** One row of the history: a treatment day, or a box opening outside every window. */
private sealed interface BarisRiwayat {
    val urut: Instant
    data class Hari(val c: CatatanHari) : BarisRiwayat { override val urut: Instant get() = c.jadwal.jamMinum }
    data class DiLuar(val waktu: Instant) : BarisRiwayat { override val urut: Instant get() = waktu }
    /** A box event that isn't a dose, a complaint or a travel request. */
    data class Lain(val k: KejadianPasien) : BarisRiwayat { override val urut: Instant get() = Instant.ofEpochMilli(k.waktu) }
}

/** P6 Riwayat (design example A): summary tiles, then status per day with source (box / manual) and time, newest first. */
@Composable
fun RiwayatScreen(vm: PasienViewModel) {
    val k by vm.keadaan.collectAsState()
    val keadaan = k ?: return
    val zona = ZoneId.systemDefault()
    val pesanPerTanggal = keadaan.logPengingat
        .filter { it.hasil == Tindakan.PESAN_KHUSUS.name }
        .groupBy { it.tanggal }
    val kabarPerTanggal = keadaan.eskalasi.filter { it.kirim }.associateBy { it.tanggal }
    val baris = (keadaan.semuaHari.map { BarisRiwayat.Hari(it) } + keadaan.diLuarJadwal.map { BarisRiwayat.DiLuar(it) } +
        keadaan.catatanLain.map { BarisRiwayat.Lain(it) })
        .sortedByDescending { it.urut }

    Column(Modifier.fillMaxSize()) {
        JudulLayar(stringResource(R.string.riwayat_judul), stringResource(R.string.riwayat_sub))
        // Summary tiles (design example A): counted from the same day records as the list
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            UbinRingkas(keadaan.semuaHari.count { it.status.tercatat }, stringResource(R.string.riwayat_ringkas_diminum), WarnaPasien.Baik, Modifier.weight(1f))
            UbinRingkas(keadaan.semuaHari.count { it.status == StatusDosis.TERLEWAT }, stringResource(R.string.riwayat_ringkas_terlewat), WarnaPasien.Buruk, Modifier.weight(1f))
            UbinRingkas(keadaan.semuaHari.count { it.status == StatusDosis.DIMINUM_KOTAK }, stringResource(R.string.riwayat_ringkas_kotak), WarnaPasien.Teal, Modifier.weight(1f))
        }
        if (baris.isEmpty()) {
            Text(stringResource(R.string.riwayat_kosong), Modifier.padding(16.dp), color = WarnaPasien.Redup)
        } else LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(baris) { b ->
                when (b) {
                    is BarisRiwayat.Hari -> KartuPasien {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val (fgIkon, bgIkon) = if (b.c.status.tercatat) Color.White to WarnaPasien.Hijau else warnaStatus(b.c.status)
                            Box(Modifier.size(38.dp).background(bgIkon, CircleShape), contentAlignment = Alignment.Center) {
                                Text(
                                    when {
                                        b.c.status.tercatat -> "✓"
                                        b.c.status == StatusDosis.TERLEWAT -> "✕"
                                        b.c.status == StatusDosis.TERLAMBAT -> "!"
                                        else -> "–"
                                    },
                                    color = fgIkon, fontWeight = FontWeight.Bold,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.riwayat_hari_ke, b.c.hariKe, Format.tanggalPendek(b.c.tanggal)),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                val waktu = b.c.waktuTercatat?.let { Format.jam(it, zona) }
                                when {
                                    waktu != null && b.c.status == StatusDosis.DIMINUM_KOTAK ->
                                        Text(stringResource(R.string.riwayat_sumber_kotak, waktu), color = WarnaPasien.Redup)
                                    waktu != null ->
                                        Text(stringResource(R.string.riwayat_sumber_manual, waktu), color = WarnaPasien.Redup)
                                    else -> Text(stringResource(R.string.dosis_jam, Format.jam(b.c.jamMinum)), color = WarnaPasien.Redup)
                                }
                            }
                            val (fg, bg) = warnaStatus(b.c.status)
                            Lencana(teksStatus(b.c.status), fg, bg)
                        }
                        // P5: when the special reminder showed and what was pressed
                        pesanPerTanggal[b.c.tanggal.toString()].orEmpty().forEach { l ->
                            val jam = Format.jam(Instant.ofEpochMilli(l.ditanganiPada ?: l.waktuPemicu), zona)
                            Text(
                                stringResource(R.string.riwayat_pesan, jam, teksAksi(l.aksi)),
                                color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        // ESKALASI: sent to the PMO, and who saw it
                        kabarPerTanggal[b.c.tanggal.toString()]?.let { e -> Text(teksKabar(e), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall) }
                    }
                    is BarisRiwayat.DiLuar -> KartuPasien(latar = WarnaPasien.TealMuda) {
                        Text(stringResource(R.string.riwayat_di_luar), style = MaterialTheme.typography.bodyMedium)
                        Text(Format.waktu(b.waktu, zona), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
                    }
                    is BarisRiwayat.Lain -> KartuPasien(latar = if (catatanPenting(b.k)) WarnaPasien.WaspadaMuda else WarnaPasien.TealMuda) {
                        Text(teksCatatan(b.k), style = MaterialTheme.typography.bodyMedium)
                        Text(Format.waktu(b.urut, zona), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
                        teksPmoCatatan(b.k)?.let { Text(it, color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }
}

/** One summary tile at the top of Riwayat: a big number and its label. */
@Composable
private fun UbinRingkas(angka: Int, label: String, warna: Color, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(16.dp), color = WarnaPasien.Kartu, shadowElevation = 1.dp) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text("$angka", color = warna, style = MaterialTheme.typography.headlineSmall)
            Text(label, color = WarnaPasien.Redup, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** "Kabar ke PMO: …" for one ESKALASI (Riwayat and the PMO tab). */
@Composable
fun teksKabar(e: EskalasiEntity): String {
    val zona = ZoneId.systemDefault()
    return when {
        e.dilihatOleh != null && e.dilihatPada != null ->
            stringResource(R.string.kabar_dilihat, e.dilihatOleh, Format.waktu(Instant.ofEpochMilli(e.dilihatPada), zona))
        e.terkirimPada != null -> stringResource(R.string.kabar_terkirim, Format.waktu(Instant.ofEpochMilli(e.terkirimPada), zona))
        else -> stringResource(R.string.kabar_menunggu)
    }
}

@Composable
private fun teksAksi(aksi: String?): String = stringResource(
    when (aksi) {
        LogPengingat.AKSI_SUDAH_MINUM -> R.string.aksi_sudah_minum
        LogPengingat.AKSI_TUNDA -> R.string.aksi_tunda
        LogPengingat.AKSI_DITUTUP -> R.string.aksi_ditutup
        else -> R.string.aksi_belum
    }
)
