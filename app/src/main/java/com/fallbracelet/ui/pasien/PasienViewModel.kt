package com.fallbracelet.ui.pasien

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fallbracelet.R
import com.fallbracelet.caregiver.PasienPmo
import com.fallbracelet.caregiver.SimulasiPmo
import com.fallbracelet.kotak
import com.fallbracelet.manager
import com.fallbracelet.pasien
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Patient-mode screens (PRD 6.1). Actions go to [com.fallbracelet.PasienManager]. */
class PasienViewModel(app: Application) : AndroidViewModel(app) {
    private val p = app.pasien
    private val m = app.manager
    private val k = app.kotak

    val keadaan = p.keadaan
    val pengaturan = p.pengaturan
    val aturan = p.aturan

    // The pouch dispenser in use (the real one or the simulated ESP32), protocol v4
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

    /** Takes today's dose from the simulated box; DOSE_TAKEN comes back over protocol v4. */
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

    // --- Complaint, travel case, fingerprint (protocol v4) ---------------------------------------

    fun catatKeluhan() = viewModelScope.launch { p.catatKeluhan() }
    fun mintaIzinBepergian(hari: Int) = viewModelScope.launch { p.mintaIzinBepergian(hari) }
    fun putuskanIzinDemo(id: Long, setuju: Boolean) = viewModelScope.launch { p.putuskanIzinDemo(id, setuju) }

    // --- "Simulasi PMO": the PMO's dashboard on this tablet, from local records (demo mode) --------

    /** Whether the simulated PMO view is open over the patient tabs. */
    var simulasiPmoTerbuka by mutableStateOf(false)
        private set
    fun bukaSimulasiPmo() { simulasiPmoTerbuka = true }
    fun tutupSimulasiPmo() { simulasiPmoTerbuka = false }

    /** What the PMO would see now; null outside demo mode or before the treatment is set up. */
    val pasienPmoSimulasi: StateFlow<PasienPmo?> = keadaan.map { k ->
        if (k == null || !k.pengaturan.demo.aktif) return@map null
        val n = aturan.aturan.notifikasi
        SimulasiPmo.pasien(
            nama = k.pengaturan.namaPanggilan,
            sekarang = System.currentTimeMillis(),
            hariIni = k.hariIniTanggal,
            hariKe = k.hariKe,
            totalHari = k.totalHari,
            bepergianSampai = k.bepergian?.sampai,
            semuaHari = k.semuaHari,
            eskalasi = k.eskalasi,
            kejadian = k.catatanLain,
            adaKeluhan = k.keluhanAktif != null,
            pesanEskalasi = n.pmoEskalasi,
            pesanKeluhan = n.pmoKeluhan,
            zona = ZoneId.systemDefault(),
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** ESKALASI ids put aside with "Nanti" in the simulated PMO's alert box. */
    var nantiSimulasi by mutableStateOf(emptySet<Long>())
        private set
    fun tundaSimulasi(id: Long) { nantiSimulasi = nantiSimulasi + id }
    fun tandaiDilihatSimulasi(id: Long) = viewModelScope.launch { p.tandaiDilihatSimulasi(id) }

    /** The answer to the last travel-case or fingerprint button (a string id), or null. */
    var pesanKotak by mutableStateOf<Int?>(null)
        private set
    private var hapusPesanKotak: kotlinx.coroutines.Job? = null

    /** Shows [id] for a few seconds only, so it never describes a later state of the box. */
    private fun tampilkanPesanKotak(id: Int?) {
        hapusPesanKotak?.cancel()
        pesanKotak = id
        if (id != null) hapusPesanKotak = viewModelScope.launch {
            kotlinx.coroutines.delay(PESAN_AMBIL_MS)
            pesanKotak = null
        }
    }

    /** After the PMO approved: TRAVEL_FILL to the box. */
    fun isiWadahBepergian(hari: Int) = viewModelScope.launch {
        tampilkanPesanKotak(if (k.isiWadahBepergian(hari)) R.string.wadah_dimulai else R.string.wadah_mulai_gagal)
    }

    /** The simulated box fills the travel case (finger, hand, pouches, case lifted). */
    fun isiWadahSimulasi() = viewModelScope.launch {
        tampilkanPesanKotak(if (k.isiWadahSimulasi()) null else R.string.wadah_mulai_gagal)
    }

    fun daftarSidikJari() = viewModelScope.launch {
        // The box's ENROLL state says "Tempelkan jari pasien…" itself.
        tampilkanPesanKotak(if (k.daftarSidikJari()) null else R.string.sidik_gagal)
    }

    fun hapusSidikJari() = viewModelScope.launch {
        tampilkanPesanKotak(if (k.hapusSidikJari()) null else R.string.sidik_gagal)
    }

    fun tempelJariSimulasi() {
        k.tempelJariSimulasi()
        tampilkanPesanKotak(null)
    }

    fun kenopDaruratSimulasi() { k.kenopDaruratSimulasi() }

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
        // The patient's finger leaves the box with them (only possible while it is connected).
        if (linkKotak.value == com.fallbracelet.ble.LinkState.CONNECTED) k.hapusSidikJari()
        p.hapusSemuaData()
        m.forget()
        m.settings.clearMode()
    }
}
