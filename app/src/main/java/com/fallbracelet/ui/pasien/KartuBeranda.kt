package com.fallbracelet.ui.pasien

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fallbracelet.KeadaanPasien
import com.fallbracelet.R
import com.fallbracelet.adherence.LogikaKepatuhan
import com.fallbracelet.data.PutusanIzin
import java.time.Instant
import java.time.ZoneId

/**
 * "Ada keluhan atau efek samping?" and, while a complaint is recent, the `ADA_KELUHAN` message from
 * the rules file: the app stops pressing and points to a health worker (the PMO is told too).
 */
@Composable
fun KartuKeluhan(vm: PasienViewModel, keadaan: KeadaanPasien) {
    var tanya by rememberSaveable { mutableStateOf(false) }
    val zona = ZoneId.systemDefault()
    val aktif = keadaan.keluhanAktif
    if (aktif != null) {
        val a = vm.aturan.aturan
        val pesan = LogikaKepatuhan.pilihPesan(a.pesan, keadaan.kapanPesan, keadaan.hariKe)
        KartuPasien(latar = WarnaPasien.WaspadaMuda, garis = WarnaPasien.Waspada) {
            Text(pesan?.judul ?: stringResource(R.string.keluhan_tanya_judul), style = MaterialTheme.typography.titleMedium)
            pesan?.let {
                Text(LogikaKepatuhan.isiPesan(it.isi, keadaan.pengaturan.namaPanggilan, keadaan.hariKe, a.pengobatan, keadaan.dosisTercatat))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.keluhan_tercatat, Format.waktu(Instant.ofEpochMilli(aktif.waktu), zona)),
                color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall,
            )
            teksPmoCatatan(aktif)?.let { Text(it, color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall) }
        }
    }
    OutlinedButton(
        onClick = { tanya = true },
        modifier = Modifier.fillMaxWidth().height(48.dp),
        shape = RoundedCornerShape(12.dp),
    ) { Text(stringResource(R.string.keluhan_tombol)) }
    if (tanya) {
        AlertDialog(
            onDismissRequest = { tanya = false },
            title = { Text(stringResource(R.string.keluhan_tanya_judul)) },
            text = { Text(stringResource(R.string.keluhan_tanya_isi)) },
            confirmButton = { TextButton(onClick = { tanya = false; vm.catatKeluhan() }) { Text(stringResource(R.string.keluhan_kirim)) } },
            dismissButton = { TextButton(onClick = { tanya = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

/**
 * The travel case (essay: filled by the machine, only after the PMO agreed): ask the PMO, wait for the
 * answer, then TRAVEL_FILL with the days of the trip. Shown while travel mode is on.
 */
@Composable
fun KartuWadahBepergian(vm: PasienViewModel, keadaan: KeadaanPasien, adaKotak: Boolean) {
    val hari = keadaan.hariWadahBepergian
    val izin = keadaan.izinBepergian
    val terisi = keadaan.wadahTerisi
    if (hari == null && izin == null) return
    KartuPasien {
        LabelBagian(stringResource(R.string.wadah_judul))
        val putusan = izin?.putusan
        when {
            terisi != null -> Text(stringResource(R.string.wadah_terisi, terisi.nilai ?: 0))
            izin == null || (putusan == PutusanIzin.TOLAK.name && hari != null) -> {
                if (izin != null) Text(stringResource(R.string.wadah_ditolak, izin.putusanOleh ?: ""), color = WarnaPasien.Buruk)
                Text(stringResource(R.string.wadah_minta_isi), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { vm.mintaIzinBepergian(hari ?: return@Button) },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) { Text(stringResource(if (izin == null) R.string.wadah_minta else R.string.wadah_minta_lagi, hari ?: 0)) }
            }
            putusan == null -> {
                Text(stringResource(R.string.wadah_menunggu, izin.nilai ?: 0))
                teksPmoCatatan(izin)?.let { Text(it, color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall) }
                if (keadaan.pengaturan.demo.aktif) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { vm.putuskanIzinDemo(izin.id, true) }) { Text(stringResource(R.string.wadah_setuju_demo)) }
                        TextButton(onClick = { vm.putuskanIzinDemo(izin.id, false) }) { Text(stringResource(R.string.wadah_tolak_demo)) }
                    }
                }
            }
            putusan == PutusanIzin.SETUJU.name -> {
                val n = izin.nilai ?: 1
                Text(stringResource(R.string.wadah_disetujui, izin.putusanOleh ?: ""))
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { vm.isiWadahBepergian(n) },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) { Text(stringResource(R.string.wadah_mulai, n)) }
                if (!adaKotak) {
                    TextButton(onClick = { vm.isiWadahSimulasi() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.wadah_simulasi))
                    }
                }
            }
            else -> Text(stringResource(R.string.wadah_ditolak, izin.putusanOleh ?: ""), color = WarnaPasien.Buruk)
        }
        vm.pesanKotak?.let { Text(stringResource(it), color = WarnaPasien.Waspada, style = MaterialTheme.typography.bodySmall) }
    }
}
