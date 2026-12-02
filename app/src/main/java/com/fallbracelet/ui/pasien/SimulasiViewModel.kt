package com.fallbracelet.ui.pasien

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fallbracelet.adherence.StatusDosis
import com.fallbracelet.kotak
import com.fallbracelet.kotak.KeadaanKotak
import com.fallbracelet.manager
import com.fallbracelet.pasien
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.ZoneId

/**
 * The "Simulasi" tab (demo mode only): holds the [SimulasiKotak] across tab switches and carries
 * out what it asks of the app, through the same paths as the rest of demo mode:
 * - dose time: the virtual clock moves to today's dose time (or tomorrow's, once today is settled),
 *   so the app's own reminder and the box's buzzer go off (DEMO_ALARM if the window is already open,
 *   or if the box hasn't rung by itself);
 * - pouch taken: a box opening (LID_OPEN from the simulated box), or "Saya sudah minum obat" when a
 *   real box is paired, then the screen waits until the app shows the dose as taken;
 * - dose skipped: the virtual clock moves past the missed limit; the app's escalation decides
 *   whether the PMO is told, and the alert list says so once it has.
 */
class SimulasiViewModel(app: Application) : AndroidViewModel(app) {
    private val pasien = app.pasien
    private val kotak = app.kotak
    private val hp = app.manager
    private val zona = ZoneId.systemDefault()

    val sim = SimulasiKotak()

    /** What the screen shows: a fresh copy after every change ([sim] itself isn't Compose state). */
    var potret by mutableStateOf(sim.potret())
        private set

    private fun lalu(efek: List<EfekSim> = emptyList()) {
        efek.forEach { e -> viewModelScope.launch { jalankan(e) } }
        potret = sim.potret()
    }

    fun detak(dt: Double) = lalu(sim.detak(dt))
    fun jamMinum() = lalu(sim.jamMinum())
    fun sidikJari(benar: Boolean) { sim.sidikJari(benar); lalu() }
    fun setTangan(ada: Boolean) { sim.setTangan(ada); lalu() }
    fun ambil() { sim.ambil(); lalu() }
    fun lewati() = lalu(sim.lewati())
    fun setAkanMacet(ya: Boolean) { sim.setAkanMacet(ya); lalu() }
    fun atasiMacet() { sim.atasiMacet(); lalu() }
    fun isiUlang() { sim.isiUlang(); lalu() }
    fun keluhan() { sim.keluhan(); lalu() }
    fun setListrikPadam(ya: Boolean) { sim.setListrikPadam(ya); lalu() }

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
                if (hp.appSettings.value.deviceAddress != null) {
                    // A real box is paired: the simulated box's events aren't listened to.
                    pasien.konfirmasiManual()
                    kotak.hentikanAlarm()
                } else {
                    kotak.bukaTutup()        // LID_OPEN over protocol v2, stops the box alarm
                }
                val tercatat = withTimeoutOrNull(TUNGGU_MS) {
                    pasien.keadaan.first { it?.hariIni?.status in DIMINUM }
                }?.hariIni
                if (tercatat != null) {
                    sim.tambah(JenisPeringatan.TERCATAT, tercatat.waktuTercatat?.let(::jam) ?: "")
                } else {
                    sim.tambah(JenisPeringatan.BELUM_TERCATAT)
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
