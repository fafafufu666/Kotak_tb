package com.fallbracelet.ui.pasien

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fallbracelet.R
import com.fallbracelet.kotak.KeadaanKotak
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.ZoneId
import kotlin.math.cos
import kotlin.math.sin

/** The model's side section (exported by `hardware/dispenser/export_app.py`). */
class ModelSamping(val bagian: List<Pair<String, List<List<Titik>>>>, val ukuran: Map<String, Double>) {
    companion object {
        const val ASET = "dispenser_samping.json"

        fun baca(teks: String): ModelSamping {
            val o = JSONObject(teks)
            val parts = o.getJSONObject("parts")
            val bagian = parts.keys().asSequence().map { n ->
                val polis = parts.getJSONArray(n)
                n to (0 until polis.length()).map { i ->
                    val q = polis.getJSONArray(i)
                    (0 until q.length()).map { j -> q.getJSONArray(j).let { Titik(it.getDouble(0), it.getDouble(1)) } }
                }
            }.toList()
            val u = o.getJSONObject("ukuran")
            return ModelSamping(bagian, u.keys().asSequence().associateWith { u.getDouble(it) })
        }

        fun muat(context: Context) = baca(context.assets.open(ASET).bufferedReader().use { it.readText() })
    }
}

// View box in mm: the box, plus room in front for the hand.
private const val Y_MIN = -140.0
private const val Y_MAX = 78.0
private const val Z_MIN = -4.0
private const val Z_MAX = 224.0
private const val RASIO = ((Y_MAX - Y_MIN) / (Z_MAX - Z_MIN)).toFloat()

private val WarnaBagian = mapOf(
    "bottom" to Color(0xFF8A8F96), "base" to Color(0xFFDFE4EA), "middle" to Color(0xFFDFE4EA),
    "column" to Color(0xFFEEF1F4), "deck" to Color(0xFF9FB3C8), "lid" to Color(0xFFCFD6DD),
)
private val Garis = Color(0xFF4A525A)
private val Hijau = Color(0xFF33CC55)
private val Merah = Color(0xFFE53935)
private val Oranye = Color(0xFFFB8C00)
private val Padam = Color(0xFFC8D0C8)
private val Mati = Color(0xFF555555)
private val Kulit = Color(0xFFE3B48B)
private val Roller = Color(0xFFF2A541)
private val Pemberat = Color(0xFF6AA6D8)

/**
 * Demo-only page: the dispenser of `hardware/dispenser`, seen from the side, driven by the
 * buttons below it. It is linked to demo mode through [SimulasiViewModel]: dose time moves the
 * virtual clock and rings the box, taking the pouch records the dose, skipping it lets the app's
 * escalation run.
 */
@Composable
fun SimulasiScreen(pvm: PasienViewModel, vm: SimulasiViewModel = viewModel()) {
    val context = LocalContext.current
    val model by produceState<Result<ModelSamping>?>(null) {
        value = withContext(Dispatchers.IO) { runCatching { ModelSamping.muat(context) } }
    }
    LaunchedEffect(Unit) {
        var lalu = withFrameNanos { it }
        while (true) {
            val kini = withFrameNanos { it }
            vm.detak(((kini - lalu) / 1e9).coerceAtMost(0.1))   // no big jump after a pause
            lalu = kini
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tinggiGambar = min(maxWidth / RASIO, maxHeight * 0.48f)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            JudulLayar(stringResource(R.string.simulasi_judul), stringResource(R.string.simulasi_sub))
            val m = model
            when {
                m == null -> Text(stringResource(R.string.simulasi_memuat), Modifier.padding(16.dp), color = WarnaPasien.Redup)
                m.isFailure -> Text(stringResource(R.string.simulasi_gagal), Modifier.padding(16.dp), color = WarnaPasien.Buruk)
                else -> IsiSimulasi(m.getOrThrow(), pvm, vm, tinggiGambar)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IsiSimulasi(model: ModelSamping, pvm: PasienViewModel, vm: SimulasiViewModel, tinggiGambar: Dp) {
    val anim = remember(model) { AnimasiDispenser(model.ukuran) }
    val jalur = remember(model) { model.bagian.map { (n, polis) -> (WarnaBagian[n] ?: Color.LightGray) to jalurDari(polis) } }
    val keadaan by pvm.keadaan.collectAsState()
    val statusKotak by pvm.statusKotak.collectAsState()
    val s = vm.potret
    val keterangan = stringResource(keteranganFase(s))

    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        KartuPasien {
            Text(keterangan, style = MaterialTheme.typography.titleMedium)
            keadaan?.let { k ->
                val bagian = buildList {
                    add(stringResource(R.string.simulasi_app_hari, k.hariKe, k.totalHari))
                    k.hariIni?.let { add(teksStatus(it.status)) }
                    add(Format.waktu(k.sekarang, ZoneId.systemDefault()))
                    if (statusKotak?.keadaan == KeadaanKotak.ALARM) add(stringResource(R.string.simulasi_app_kotak_bunyi))
                }
                Text(
                    stringResource(R.string.simulasi_app, bagian.joinToString(" · ")),
                    color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        KartuPasien {
            Box(Modifier.fillMaxWidth().height(tinggiGambar), contentAlignment = Alignment.Center) {
                Box(Modifier.size(width = tinggiGambar * RASIO, height = tinggiGambar)) {
                    Canvas(Modifier.fillMaxSize().semantics { contentDescription = keterangan }) {
                        gambar(model, anim, jalur, s)
                    }
                    LayarKotak(s, keadaan?.hariKe, keadaan?.totalHari, Modifier.align(Alignment.TopStart))
                }
            }
        }

        // Controls, in the order of a dose
        LabelBagian(stringResource(R.string.simulasi_kendali))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Tombol(R.string.simulasi_jam_minum, s.bisaJamMinum, utama = s.bisaJamMinum) { vm.jamMinum() }
            Tombol(R.string.simulasi_sidik_jari, s.bisaSidikJari, utama = s.bisaSidikJari) { vm.sidikJari(true) }
            Tombol(R.string.simulasi_sidik_jari_lain, s.bisaSidikJari) { vm.sidikJari(false) }
            Tombol(
                if (s.tangan) R.string.simulasi_tarik_tangan else R.string.simulasi_ulurkan_tangan,
                s.fase != FaseSim.MENGAMBIL, utama = s.fase == FaseSim.SIAP && !s.tangan,
            ) { vm.setTangan(!s.tangan) }
            Tombol(R.string.simulasi_ambil, s.bisaAmbil, utama = s.bisaAmbil) { vm.ambil() }
            Tombol(R.string.simulasi_lewati, s.bisaLewati) { vm.lewati() }
        }
        LabelBagian(stringResource(R.string.simulasi_gangguan))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(selected = s.akanMacet, onClick = { vm.setAkanMacet(!s.akanMacet) },
                label = { Text(stringResource(R.string.simulasi_macetkan)) })
            Tombol(R.string.simulasi_atasi_macet, s.bisaAtasiMacet, utama = s.bisaAtasiMacet) { vm.atasiMacet() }
            Tombol(R.string.simulasi_isi_ulang, s.bisaIsiUlang) { vm.isiUlang() }
            Tombol(R.string.simulasi_keluhan, true) { vm.keluhan() }
            FilterChip(selected = s.listrikPadam, onClick = { vm.setListrikPadam(!s.listrikPadam) },
                label = { Text(stringResource(R.string.simulasi_listrik_padam)) })
        }

        // Alerts, newest first
        KartuPasien {
            LabelBagian(stringResource(R.string.simulasi_peringatan))
            val daftar = s.peringatan.take(6)
            if (daftar.isEmpty()) {
                Text(stringResource(R.string.simulasi_peringatan_kosong), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
            }
            daftar.forEach { p ->
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(if (p.jenis.penting) WarnaPasien.Buruk else WarnaPasien.Baik, CircleShape))
                    Text(teksPeringatan(p), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = pvm::bukaSimulasiPmo, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.spmo_buka))
            }
        }
        Text(
            stringResource(R.string.simulasi_sensor_isi) + " " + stringResource(R.string.simulasi_catatan),
            color = WarnaPasien.Redup,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun Tombol(teks: Int, aktif: Boolean, utama: Boolean = false, onClick: () -> Unit) {
    val pad = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
    if (utama) Button(onClick = onClick, enabled = aktif, contentPadding = pad) { Text(stringResource(teks)) }
    else OutlinedButton(onClick = onClick, enabled = aktif, contentPadding = pad) { Text(stringResource(teks)) }
}

/** The box's own screen, as the patient sees it. */
@Composable
private fun LayarKotak(s: PotretSim, hariKe: Int?, total: Int?, modifier: Modifier) {
    val kosong = s.fase == FaseSim.SIAP && s.sisa == 0
    val pesan = when {
        s.fase == FaseSim.ALARM -> R.string.simulasi_layar_alarm
        s.fase == FaseSim.DITOLAK -> R.string.simulasi_layar_ditolak
        kosong -> R.string.simulasi_layar_kosong
        s.fase == FaseSim.SIAP -> R.string.simulasi_layar_siap
        s.fase == FaseSim.MACET -> R.string.simulasi_layar_macet
        s.fase == FaseSim.DI_BAKI -> R.string.simulasi_layar_baki
        s.fase == FaseSim.TERLEWAT -> R.string.simulasi_layar_terlewat
        else -> null
    }
    val buruk = kosong || s.fase == FaseSim.DITOLAK || s.fase == FaseSim.MACET || s.fase == FaseSim.TERLEWAT
    Column(
        modifier.padding(6.dp).width(150.dp)
            .background(Color(0xFFF4FFF4), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        if (hariKe != null && total != null) {
            Text(stringResource(R.string.simulasi_layar, hariKe, total), style = MaterialTheme.typography.labelLarge, color = WarnaPasien.Baik)
        }
        if (pesan != null) {
            Text(stringResource(pesan), style = MaterialTheme.typography.labelMedium, color = if (buruk) WarnaPasien.Buruk else WarnaPasien.Teks)
        }
        Text(stringResource(R.string.simulasi_layar_kartrid, s.sisa), style = MaterialTheme.typography.labelSmall, color = WarnaPasien.Redup)
        if (s.listrikPadam) {
            Text(stringResource(R.string.simulasi_layar_baterai), style = MaterialTheme.typography.labelSmall, color = WarnaPasien.Waspada)
        }
    }
}

private fun keteranganFase(s: PotretSim) = when (s.fase) {
    FaseSim.SIAGA -> R.string.simulasi_fase_siaga
    FaseSim.ALARM -> R.string.simulasi_fase_alarm
    FaseSim.DITOLAK -> R.string.simulasi_fase_ditolak
    FaseSim.SIAP -> if (s.sisa == 0) R.string.simulasi_fase_kosong else R.string.simulasi_fase_siap
    FaseSim.MENGELUARKAN -> R.string.simulasi_fase_mengeluarkan
    FaseSim.MACET -> R.string.simulasi_fase_macet
    FaseSim.DI_BAKI -> R.string.simulasi_fase_di_baki
    FaseSim.MENGAMBIL -> R.string.simulasi_fase_mengambil
    FaseSim.TERLEWAT -> R.string.simulasi_fase_terlewat
}

@Composable
private fun teksPeringatan(p: Peringatan): String {
    val id = when (p.jenis) {
        JenisPeringatan.JAM_MINUM -> R.string.simulasi_p_jam_minum
        JenisPeringatan.SIDIK_JARI_DITOLAK -> R.string.simulasi_p_ditolak
        JenisPeringatan.TERVERIFIKASI -> R.string.simulasi_p_terverifikasi
        JenisPeringatan.KANTONG_KELUAR -> R.string.simulasi_p_keluar
        JenisPeringatan.KARTRID_MENIPIS -> R.string.simulasi_p_menipis
        JenisPeringatan.KARTRID_KOSONG -> R.string.simulasi_p_kosong
        JenisPeringatan.MACET -> R.string.simulasi_p_macet
        JenisPeringatan.MACET_DIATASI -> R.string.simulasi_p_macet_diatasi
        JenisPeringatan.BELUM_DIAMBIL -> R.string.simulasi_p_belum_diambil
        JenisPeringatan.DIAMBIL -> R.string.simulasi_p_diambil
        JenisPeringatan.TERCATAT -> R.string.simulasi_p_tercatat
        JenisPeringatan.BELUM_TERCATAT -> R.string.simulasi_p_belum_tercatat
        JenisPeringatan.DOSIS_TERLEWAT -> R.string.simulasi_p_terlewat
        JenisPeringatan.KABAR_PMO -> R.string.simulasi_p_kabar_pmo
        JenisPeringatan.KABAR_PMO_MENUNGGU -> R.string.simulasi_p_kabar_pmo_menunggu
        JenisPeringatan.TIDAK_DIBERI -> R.string.simulasi_p_tidak_diberi
        JenisPeringatan.KOTAK_ASLI -> R.string.simulasi_p_kotak_asli
        JenisPeringatan.KARTRID_DIISI -> R.string.simulasi_p_diisi
        JenisPeringatan.KELUHAN -> R.string.simulasi_p_keluhan
        JenisPeringatan.LISTRIK_PADAM -> R.string.simulasi_p_listrik_padam
        JenisPeringatan.LISTRIK_KEMBALI -> R.string.simulasi_p_listrik_kembali
        JenisPeringatan.DI_LUAR_PENGOBATAN -> R.string.simulasi_p_di_luar
    }
    return stringResource(id, p.nilai ?: "")
}

private fun jalurDari(polis: List<List<Titik>>) = Path().apply {
    fillType = PathFillType.EvenOdd
    polis.forEach { q -> poligon(q) }
}

private fun Path.poligon(q: List<Titik>) {
    q.forEachIndexed { i, p -> if (i == 0) moveTo(p.y.toFloat(), p.z.toFloat()) else lineTo(p.y.toFloat(), p.z.toFloat()) }
    close()
}

/** The moment on [AnimasiDispenser]'s timeline that shows the pouch in this phase; null = no pouch out. */
private fun momenKantong(s: PotretSim): Double? = when (s.fase) {
    FaseSim.MENGELUARKAN -> AnimasiDispenser.GESER.first + s.lamaFase
    FaseSim.MACET -> AnimasiDispenser.GESER.first + SimulasiKotak.MACET_PADA
    FaseSim.DI_BAKI -> AnimasiDispenser.JATUH.second + 0.5
    FaseSim.MENGAMBIL -> AnimasiDispenser.AMBIL.first + s.lamaFase
    else -> null
}

/** Draws in model millimetres: y to the right, z up. */
private fun DrawScope.gambar(model: ModelSamping, a: AnimasiDispenser, jalur: List<Pair<Color, Path>>, s: PotretSim) {
    val skala = (size.width / (Y_MAX - Y_MIN)).toFloat()
    val u = model.ukuran
    fun f(k: String) = u.getValue(k).toFloat()
    val garis = Stroke(width = 1.2f / skala)
    val kedip = (s.waktu * 4).toInt() % 2 == 0
    val t = momenKantong(s)
    val kantong = t?.let { a.kantong(it) }
    clipRect {
        withTransform({
            translate(left = (-Y_MIN * skala).toFloat(), top = (Z_MAX * skala).toFloat())
            scale(scaleX = skala, scaleY = -skala, pivot = Offset.Zero)
        }) {
            jalur.forEach { (warna, p) ->
                drawPath(p, warna)
                drawPath(p, Garis, style = garis)
            }

            // feed roller: turns while it feeds, stops where a jam stopped it
            val rc = Offset(f("ROLLER_Y"), f("ROLLER_Z"))
            val rr = f("ROLLER_R") + 0.75f
            drawCircle(Roller, rr, rc)
            drawCircle(Color(0xFF7A4C0C), rr, rc, style = garis)
            val putar = t?.let { a.sudutRoller(it) } ?: 0.0
            for (k in 0 until 3) {
                val ang = putar + k * 2 * Math.PI / 3
                drawLine(Color(0xFF7A4C0C), rc, rc + Offset((9 * cos(ang)).toFloat(), (9 * sin(ang)).toFloat()), strokeWidth = 2f / skala)
            }

            // stack: while a pouch is on its way out the rest sits one place up until it drops
            val keluar = s.fase == FaseSim.MENGELUARKAN || s.fase == FaseSim.MACET
            val mulai = if (keluar) 1.0 - a.turun(t!!) / a.jarak else 0.0
            val yb = (a.yBelakang0 - a.pouchD).toFloat()
            for (k in 0 until s.sisa) {
                val z = (a.z0 + (mulai + k) * a.jarak).toFloat()
                drawRect(Color.White, Offset(yb, z), Size(a.pouchD.toFloat(), a.tebal.toFloat()))
                drawRect(Color(0xFF777777), Offset(yb, z), Size(a.pouchD.toFloat(), a.tebal.toFloat()), style = garis)
            }
            val zAtas = (a.z0 + (mulai + s.sisa) * a.jarak).toFloat()
            drawRect(Pemberat, Offset(f("SHAFT_Y0") + 2, zAtas), Size(a.pouchD.toFloat(), 12f))

            // hand: held under the sensor, or reaching for the pouch and leaving with it
            val tangan = when {
                s.fase == FaseSim.MENGAMBIL -> a.tangan(t!!)
                s.posisiTangan > 0 -> a.tanganDiam(s.posisiTangan)
                else -> null
            }
            val dilihat = s.posisiTangan >= 1.0 && s.fase != FaseSim.SIAGA && s.fase != FaseSim.TERLEWAT
            if (dilihat && tangan != null) {
                val hz = f("Z_SHELF") - f("PLATE_T")
                val hy = f("HAND_Y")
                val ujungZ = (tangan.z + 9).toFloat()
                drawPath(Path().apply {
                    moveTo(hy - 2, hz); lineTo(hy + 2, hz); lineTo(hy + 9, ujungZ); lineTo(hy - 9, ujungZ); close()
                }, Hijau.copy(alpha = 0.25f))
            }

            kantong?.let {
                val p = Path().apply { poligon(it) }
                drawPath(p, Color.White)
                drawPath(p, if (s.fase == FaseSim.MACET) Merah else Color(0xFF333333), style = garis)
            }
            tangan?.let { ujung ->
                val p = Path().apply { poligon(a.bentukTangan(ujung)) }
                drawPath(p, Kulit)
                drawPath(p, Color(0xFF8A5A35), style = garis)
            }

            // indicators: light bar, fingerprint, IR beam, tray sensor
            val depan = f("FRONT_Y")
            val kosong = s.fase == FaseSim.SIAP && s.sisa == 0
            val lampu = when {
                s.fase == FaseSim.DITOLAK -> Merah
                s.fase == FaseSim.MACET || kosong -> if (kedip) Oranye else Padam
                s.fase == FaseSim.ALARM -> if (kedip) Hijau else Padam
                s.fase == FaseSim.SIAP || s.fase == FaseSim.MENGELUARKAN || s.fase == FaseSim.DI_BAKI -> Hijau
                else -> Padam
            }
            drawRect(lampu, Offset(depan - 2.5f, f("LIGHT_Z0")), Size(3f, f("LIGHT_Z1") - f("LIGHT_Z0")))
            val sidik = when (s.fase) {
                FaseSim.DITOLAK -> Merah
                FaseSim.SIAP, FaseSim.MENGELUARKAN, FaseSim.MACET, FaseSim.DI_BAKI -> Hijau
                else -> Mati
            }
            drawRect(sidik, Offset(depan - 2.5f, f("FP_Z") - f("FP_D") / 2), Size(3f, f("FP_D")))
            val putus = kantong != null && a.sinarTerputus(kantong)
            drawCircle(if (putus) Color(0xFFFF2A2A) else Color(0xFFF3B0B0), 2.6f, Offset(f("BEAM_Y"), f("BEAM_Z")))
            val diBaki = s.fase == FaseSim.DI_BAKI || (s.fase == FaseSim.MENGAMBIL && t!! < AnimasiDispenser.AMBIL.second + 0.2)
            drawRect(if (diBaki) Hijau else Mati, Offset(f("TRAY_SENSOR_Y") - 5, f("Z_TRAY") - 4), Size(10f, 2.5f))
        }
    }
}
