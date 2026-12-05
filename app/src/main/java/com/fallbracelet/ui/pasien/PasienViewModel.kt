package com.fallbracelet.ui.pasien

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fallbracelet.R
import com.fallbracelet.kotak
import com.fallbracelet.manager
import com.fallbracelet.pasien
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

/** Patient-mode screens (PRD 6.1). Actions go to [com.fallbracelet.PasienManager]. */
class PasienViewModel(app: Application) : AndroidViewModel(app) {
    private val p = app.pasien
    private val m = app.manager
    private val k = app.kotak

    val keadaan = p.keadaan
    val pengaturan = p.pengaturan
    val aturan = p.aturan

    // The pouch dispenser in use (the real one or the simulated ESP32), protocol v3
    val linkKotak = k.tautan.link
    val statusKotak = k.tautan.status
    val configKotak = k.tautan.config
    val kotakDalamJangkauan = k.dalamJangkauan
    val ujiKotakDiterima = k.ujiDiterima

    // The virtual dispenser (a web page as the simulated box's body, through the relay)
    val virtualAktif = k.virtual.aktif
    val virtualKeadaan = k.virtual.keadaan
    val virtualKode = k.virtual.kode
    fun setVirtualAktif(ya: Boolean) = k.virtual.setAktif(ya)
    fun mintaKodeVirtual() = viewModelScope.launch { k.virtual.mintaKode() }
    fun lepasVirtual() = viewModelScope.launch { k.virtual.lepas() }
    fun aturUlangDispenser() = k.aturUlangDemoKotak()

    fun setuju() = viewModelScope.launch { p.setuju() }
    fun mulai(nama: String, tanggalMulai: LocalDate, jam: LocalTime) = viewModelScope.launch { p.mulai(nama, tanggalMulai, jam) }
    fun ubahNama(nama: String) = viewModelScope.launch { p.repo.setNama(nama) }
    fun ubahJamMinum(jam: LocalTime) = viewModelScope.launch { p.ubahJamMinum(jam) }
    fun konfirmasiManual() = viewModelScope.launch { p.konfirmasiManual() }
    /** Why the last "Ambil dosis (simulasi)" gave nothing (a string id), or null. */
    var pesanAmbil by mutableStateOf<Int?>(null)
        private set

    /** Takes today's dose from the simulated box; DOSE_TAKEN comes back over protocol v3. */
    fun ambilDosisSimulasi() = viewModelScope.launch {
        pesanAmbil = null
        pesanAmbil = when (k.ambilDosisSimulasi()) {
            null -> null
            com.fallbracelet.kotak.KotakManager.HasilAmbilSimulasi.KOSONG -> R.string.kotak_ambil_kosong
            com.fallbracelet.kotak.KotakManager.HasilAmbilSimulasi.BELUM_WAKTUNYA ->
                if (keadaan.value?.hariIni?.status?.tercatat == true) R.string.kotak_ambil_sudah else R.string.kotak_ambil_belum_waktunya
        }
        // An answer to this press only: gone before it can describe another day.
        if (pesanAmbil != null) {
            kotlinx.coroutines.delay(PESAN_AMBIL_MS)
            pesanAmbil = null
        }
    }

    private companion object {
        const val PESAN_AMBIL_MS = 6_000L
    }
    fun setKotakDalamJangkauan(ya: Boolean) = k.setDalamJangkauan(ya)
    fun cariKotak() { k.cari() }
    fun ujiKotak() { k.uji() }
    fun picuAlarmKotak() { k.picuAlarm() }
    fun hentikanAlarmKotak() { k.hentikanAlarm() }

    /** Go on without a box (the simulated box is used), or come back to pairing. */
    fun lewatiKotak(lewati: Boolean) = viewModelScope.launch { p.repo.setKotakDilewati(lewati) }

    /** Forget the paired box and show the pairing screen again. */
    fun pasangkanUlang() = viewModelScope.launch {
        m.forget()
        p.repo.setKotakDilewati(false)
    }

    fun nyalakanBepergian(lamaHari: Int) = viewModelScope.launch { p.nyalakanBepergian(lamaHari) }
    fun matikanBepergian() = viewModelScope.launch { p.matikanBepergian() }

    fun setDemoAktif(aktif: Boolean) = viewModelScope.launch { p.setDemoAktif(aktif) }
    fun lompatKeHari(hariKe: Int) = viewModelScope.launch { p.lompatKeHari(hariKe) }
    fun majukanJam(menit: Long) = viewModelScope.launch { p.majukanJam(Duration.ofMinutes(menit)) }
    fun majukanKeBatasTerlewat() = viewModelScope.launch { p.majukanKeBatasTerlewat() }
    fun isiRiwayatContoh() = viewModelScope.launch { p.isiRiwayatContoh() }
    fun aturUlangDemo() = viewModelScope.launch {
        p.aturUlangDemo()
        k.aturUlangDemoKotak() // the simulated dispenser too: idle, refilled, today's pouch forgotten
    }

    /** "Berhenti ikut program": delete local data, forget the box, back to the mode choice. */
    fun berhentiIkut() = viewModelScope.launch {
        p.hapusSemuaData()
        m.forget()
        m.settings.clearMode()
    }
}
