package com.fallbracelet.ui.pasien

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fallbracelet.adherence.StatusDosis
import com.fallbracelet.kotak
import com.fallbracelet.kotak.HasilSidikJari
import com.fallbracelet.kotak.KeadaanKotak
import com.fallbracelet.kotak.KotakSimulasi
import com.fallbracelet.manager
import com.fallbracelet.pasien
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.ZoneId

/**
 * The "Simulasi" tab (demo mode only): holds the [SimulasiKotak] (the mechanism on screen) across
 * tab switches, and wires it to the app the way the real dispenser is:
 * - its controls are the simulated box's sensors ([KotakSimulasi]): fingerprint, hand, IR beam
 *   (pouch counted or jammed), tray (pouch lifted), lid lock (refill), complaint button, USB power.
 *   The box decides, as its firmware does, and its events reach the app over protocol v4; taking
 *   the pouch is DOSE_TAKEN, which the app records as "Sudah diminum (kotak)";
 * - dose time: the virtual clock moves to today's dose time (or tomorrow's, once today is settled),
 *   so the app's own reminder and the box's buzzer go off (DEMO_ALARM if the window is already open,
 *   or if the box hasn't rung by itself);
 * - dose skipped: the virtual clock moves past the missed limit; the app's escalation decides
 *   whether the PMO is told, and the alert list says so.
 * With a real box paired, the simulated box isn't connected: the tab only animates, and says so.
 */
class SimulasiViewModel(app: Application) : AndroidViewModel(app) {
    private val pasien = app.pasien
    private val kotak = app.kotak
    private val hp = app.manager
    private val zona = ZoneId.systemDefault()

    val sim = SimulasiKotak(kotak.simulasi.sisa ?: SimulasiKotak.SISA_AWAL)

    /** What the screen shows: a fresh copy after every change ([sim] itself isn't Compose state). */
    var potret by mutableStateOf(sim.potret())
        private set

    /** The dose-time effect: the fingerprint waits for it, so the box's clock has moved first. */
    private var jamMinumJob: Job? = null

    /** The simulated box, unless a real one is paired (then the simulation records nothing). */
    private val kotakSim: KotakSimulasi? get() = if (hp.appSettings.value.deviceAddress == null) kotak.simulasi else null

    private fun now() = System.currentTimeMillis()

    /** After every change: tell the box what its sensors saw, carry out effects, redraw. */
    private fun lalu(sebelum: FaseSim, efek: List<EfekSim> = emptyList()) {
        sensor(sebelum, sim.fase)
        efek.forEach { e ->
            val job = viewModelScope.launch { jalankan(e) }
            if (e == EfekSim.JAM_MINUM) jamMinumJob = job
        }
        kotakSim?.sisa?.let(sim::setSisa)
        potret = sim.potret()
    }

    /** The mechanism moved from [dari] to [ke]: the matching sensor signal to the box. */
    private fun sensor(dari: FaseSim, ke: FaseSim) {
        if (dari == ke) return
        val k = kotakSim ?: return
        val t = now()
        when {
            ke == FaseSim.MENGELUARKAN -> {
                if (dari == FaseSim.MACET) k.macetDiatasi(t)
                // An accepted finger waits 60 s for a hand; after a longer pause on screen, the
                // person at the demo puts the patient's finger on again.
                if (!k.tangan(t) && k.sidikJari(true, t) == HasilSidikJari.DITERIMA) k.tangan(t)
            }
            dari == FaseSim.MENGELUARKAN && ke == FaseSim.DI_BAKI -> k.kantongTerhitung(t)
            dari == FaseSim.MENGELUARKAN && ke == FaseSim.MACET -> k.macet(t)
            dari == FaseSim.MACET && ke == FaseSim.SIAP -> k.macetDiatasi(t)
            dari == FaseSim.MENGAMBIL && ke == FaseSim.SIAGA -> k.kantongDiambil(t)
        }
    }

    private inline fun ubah(blok: () -> List<EfekSim>) {
        val sebelum = sim.fase
        lalu(sebelum, blok())
    }

    fun detak(dt: Double) = ubah { sim.detak(dt) }
    fun jamMinum() = ubah { sim.jamMinum() }
    fun setTangan(ada: Boolean) = ubah { sim.setTangan(ada); emptyList() }
    fun ambil() = ubah { sim.ambil(); emptyList() }
    fun lewati() = ubah { sim.lewati() }
    fun setAkanMacet(ya: Boolean) = ubah { sim.setAkanMacet(ya); emptyList() }
    fun atasiMacet() = ubah { sim.atasiMacet(); emptyList() }

    /** The box checks the finger (and whether today's pouch is due) before the mechanism moves. */
    fun sidikJari(cocok: Boolean) {
        viewModelScope.launch {
            jamMinumJob?.join()
            val k = kotakSim
            ubah {
                when (k?.sidikJari(cocok, now())) {
                    null, HasilSidikJari.DITERIMA, HasilSidikJari.DITOLAK -> sim.sidikJari(cocok)
                    HasilSidikJari.BELUM_WAKTUNYA, HasilSidikJari.BELUM_TERDAFTAR, HasilSidikJari.TERDAFTAR -> sim.tidakDiberi()
                }
                emptyList()
            }
        }
    }

    fun isiUlang() = ubah {
        if (sim.bisaIsiUlang) {
            sim.isiUlang()
            kotakSim?.isiUlang(SimulasiKotak.KAPASITAS, now())
        }
        emptyList()
    }

    fun keluhan() = ubah {
        sim.keluhan()
        kotakSim?.keluhan(now())
        emptyList()
    }

    fun setListrikPadam(ya: Boolean) = ubah {
        sim.setListrikPadam(ya)
        kotakSim?.listrikPadam(ya, now())
        emptyList()
    }

    private fun jam(waktu: java.time.Instant) = Format.jam(waktu, zona)

    /**
     * DEMO_ALARM, once the box keeps the app's clock: an alarm started on its power-on clock (just
     * after the app starts) would end the moment TIME arrives, and the box would stay quiet that day.
     */
    private suspend fun bunyikanKotak() {
        withTimeoutOrNull(TUNGGU_BUNYI_MS) { kotak.tautan.status.first { it?.jamDisetel == true } }
        kotak.picuAlarm()
    }

    private suspend fun jalankan(e: EfekSim) {
        when (e) {
            EfekSim.JAM_MINUM -> {
                val k = pasien.keadaan.value
                val hari = k?.hariIni
                if (k == null || hari == null) {
                    sim.tambah(JenisPeringatan.DI_LUAR_PENGOBATAN)
                } else {
                    val jadwal = hari.jadwal
                    val target = when {
                        hari.status == StatusDosis.BELUM && k.sekarang.isBefore(jadwal.jamMinum) -> jadwal.jamMinum
                        hari.status == StatusDosis.BELUM || hari.status == StatusDosis.TERLAMBAT -> null   // window is open now
                        else -> jadwal.jamMinum.plus(Duration.ofDays(1))                                  // today is settled
                    }
                    if (target != null) {
                        // The box follows the virtual clock (TIME) and rings by itself at the dose
                        // time (F4). DEMO_ALARM before its clock has moved would end at the old
                        // time + alarm length, and the jump would silence it at once.
                        pasien.majukanKe(target)
                        val berbunyi = withTimeoutOrNull(TUNGGU_BUNYI_MS) {
                            kotak.tautan.status.first { it?.keadaan == KeadaanKotak.ALARM }
                        }
                        if (berbunyi == null) bunyikanKotak()
                    } else {
                        bunyikanKotak()
                    }
                    sim.tambah(JenisPeringatan.JAM_MINUM, jam(target ?: k.sekarang))
                }
            }
            EfekSim.CATAT_DIMINUM -> {
                if (kotakSim == null) {
                    sim.tambah(JenisPeringatan.KOTAK_ASLI)
                } else {
                    // The box already queued DOSE_TAKEN (pouch lifted); wait until the app has stored it.
                    val tercatat = withTimeoutOrNull(TUNGGU_MS) {
                        pasien.keadaan.first { it?.hariIni?.status in DIMINUM }
                    }?.hariIni
                    if (tercatat != null) {
                        sim.tambah(JenisPeringatan.TERCATAT, tercatat.waktuTercatat?.let(::jam) ?: "")
                    } else {
                        sim.tambah(JenisPeringatan.BELUM_TERCATAT)
                    }
                }
            }
            EfekSim.LEWATI_DOSIS -> {
                val tanggal = pasien.keadaan.value?.hariIni?.tanggal?.toString()
                pasien.majukanKeBatasTerlewat()
                kotak.hentikanAlarm()
                if (tanggal != null) {
                    // The app decides on its own (rules: eskalasi.min_terlewat_berturut); wait for it.
                    val k = withTimeoutOrNull(TUNGGU_ESKALASI_MS) {
                        pasien.keadaan.first { k -> k?.eskalasi?.any { it.tanggal == tanggal && it.kirim } == true }
                    }
                    if (k != null) {
                        // Decided; "sent" only once the relay has taken it.
                        val terkirim = withTimeoutOrNull(TUNGGU_RELAY_MS) {
                            pasien.keadaan.first { k2 -> k2?.eskalasi?.any { it.tanggal == tanggal && it.terkirimPada != null } == true }
                        }
                        sim.tambah(
                            if (terkirim != null) JenisPeringatan.KABAR_PMO else JenisPeringatan.KABAR_PMO_MENUNGGU,
                            k.terlewatBerturut.toString(),
                        )
                    }
                }
            }
        }
        potret = sim.potret()
    }

    companion object {
        private val DIMINUM = setOf(StatusDosis.DIMINUM_KOTAK, StatusDosis.DIKONFIRMASI_MANUAL, StatusDosis.BEPERGIAN)
        private const val TUNGGU_MS = 8_000L
        private const val TUNGGU_BUNYI_MS = 4_000L
        /** The app checks for escalation every 15 s or so. */
        private const val TUNGGU_ESKALASI_MS = 40_000L
        private const val TUNGGU_RELAY_MS = 20_000L
    }
}
