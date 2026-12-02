package com.fallbracelet.ui.pasien

/** Where the simulated dispenser is in one dose. */
enum class FaseSim {
    /** Between doses. */
    SIAGA,
    /** Dose time: light bar and buzzer, waiting for the fingerprint. */
    ALARM,
    /** A fingerprint that isn't the patient's; back to [ALARM] after [SimulasiKotak.LAMA_DITOLAK]. */
    DITOLAK,
    /** Fingerprint accepted, waiting for a hand under the sensor. */
    SIAP,
    /** The roller feeds a pouch out; it tips and falls to the tray. */
    MENGELUARKAN,
    /** The pouch stuck under the gate: the beam was never broken. */
    MACET,
    /** One pouch on the tray. */
    DI_BAKI,
    /** The hand takes the pouch and leaves. */
    MENGAMBIL,
    /** The dose was skipped; the app moves past the missed limit. */
    TERLEWAT,
}

/** What happened, for the alert list. [penting] ones are shown in red. */
enum class JenisPeringatan(val penting: Boolean) {
    JAM_MINUM(false),
    SIDIK_JARI_DITOLAK(true),
    TERVERIFIKASI(false),
    KANTONG_KELUAR(false),
    KARTRID_MENIPIS(true),
    KARTRID_KOSONG(true),
    MACET(true),
    MACET_DIATASI(false),
    BELUM_DIAMBIL(true),
    DIAMBIL(false),
    TERCATAT(false),
    BELUM_TERCATAT(true),
    DOSIS_TERLEWAT(true),
    KABAR_PMO(true),
    KABAR_PMO_MENUNGGU(true),
    KARTRID_DIISI(false),
    KELUHAN(true),
    LISTRIK_PADAM(true),
    LISTRIK_KEMBALI(false),
    DI_LUAR_PENGOBATAN(true),
    /** The box answered the fingerprint with nothing: today's pouch already taken, or too early. */
    TIDAK_DIBERI(true),
    /** A real box is paired: the simulation can't record a dose. */
    KOTAK_ASLI(true),
}

/** One alert: what, when (seconds of simulation time) and a value for the text (count, time, …). */
data class Peringatan(val jenis: JenisPeringatan, val pada: Double, val nilai: String? = null)

/** An immutable copy of the simulation's state, for the screen (Compose sees every change). */
data class PotretSim(
    val fase: FaseSim,
    val lamaFase: Double,
    val waktu: Double,
    val sisa: Int,
    val tangan: Boolean,
    val posisiTangan: Double,
    val akanMacet: Boolean,
    val listrikPadam: Boolean,
    /** Newest first. */
    val peringatan: List<Peringatan>,
    val bisaJamMinum: Boolean,
    val bisaSidikJari: Boolean,
    val bisaAmbil: Boolean,
    val bisaLewati: Boolean,
    val bisaAtasiMacet: Boolean,
    val bisaIsiUlang: Boolean,
)

/** What the simulation asks the app to do (demo mode): the [SimulasiViewModel] carries these out. */
enum class EfekSim {
    /** Move the virtual clock to the dose time and ring the box. */
    JAM_MINUM,
    /** The pouch was lifted off the tray: the box sends DOSE_TAKEN; wait until the app has it. */
    CATAT_DIMINUM,
    /** Move the virtual clock past the missed limit, stop the buzzer. */
    LEWATI_DOSIS,
}

/**
 * The dispenser of `hardware/dispenser`, as the person at the demo drives it: dose time,
 * fingerprint, hand, take the pouch, or skip; plus a jam, refill, the complaint button and a
 * power cut. Plain Kotlin, no Android: events and [detak] change the state and return the
 * [EfekSim] the app has to carry out. Times are seconds of simulation time.
 */
class SimulasiKotak(sisaAwal: Int = SISA_AWAL) {
    var fase = FaseSim.SIAGA
        private set
    /** Seconds since [fase] began. */
    var lamaFase = 0.0
        private set
    var waktu = 0.0
        private set
    var sisa = sisaAwal
        private set
    /** Hand under the sensor (wanted); [posisiTangan] follows it smoothly. */
    var tangan = false
        private set
    /** 0 = out of view, 1 = held under the sensor. */
    var posisiTangan = 0.0
        private set
    /** The next pouch will stick (set from the controls). */
    var akanMacet = false
        private set
    var listrikPadam = false
        private set
    private val _peringatan = ArrayList<Peringatan>()
    /** Newest first. */
    val peringatan: List<Peringatan> get() = _peringatan.asReversed().toList()
    private var sudahDiingatkan = false

    /** Whether each control makes sense now (for enabling the buttons). */
    val bisaJamMinum get() = fase == FaseSim.SIAGA || fase == FaseSim.TERLEWAT
    val bisaSidikJari get() = fase == FaseSim.ALARM
    val bisaAmbil get() = fase == FaseSim.DI_BAKI
    val bisaLewati get() = fase == FaseSim.ALARM || fase == FaseSim.SIAP
    val bisaAtasiMacet get() = fase == FaseSim.MACET
    val bisaIsiUlang get() = fase != FaseSim.MENGELUARKAN && fase != FaseSim.MENGAMBIL && sisa < KAPASITAS

    fun potret() = PotretSim(
        fase, lamaFase, waktu, sisa, tangan, posisiTangan, akanMacet, listrikPadam, peringatan,
        bisaJamMinum, bisaSidikJari, bisaAmbil, bisaLewati, bisaAtasiMacet, bisaIsiUlang,
    )

    fun tambah(jenis: JenisPeringatan, nilai: String? = null) {
        _peringatan.add(Peringatan(jenis, waktu, nilai))
        while (_peringatan.size > MAKS_PERINGATAN) _peringatan.removeAt(0)
    }

    private fun ke(f: FaseSim) {
        fase = f
        lamaFase = 0.0
    }

    // --- Controls ----------------------------------------------------------------------------

    fun jamMinum(): List<EfekSim> {
        if (!bisaJamMinum) return emptyList()
        ke(FaseSim.ALARM)
        sudahDiingatkan = false
        return listOf(EfekSim.JAM_MINUM)
    }

    fun sidikJari(benar: Boolean) {
        if (!bisaSidikJari) return
        if (benar) {
            ke(FaseSim.SIAP)
            tambah(JenisPeringatan.TERVERIFIKASI)
            cobaKeluarkan()
        } else {
            ke(FaseSim.DITOLAK)
            tambah(JenisPeringatan.SIDIK_JARI_DITOLAK)
        }
    }

    /** Hold a hand under the sensor, or take it away. */
    fun setTangan(ada: Boolean) {
        if (fase == FaseSim.MENGAMBIL) return       // the hand is busy
        tangan = ada
        if (ada) cobaKeluarkan()
    }

    fun ambil() {
        if (!bisaAmbil) return
        tangan = true
        ke(FaseSim.MENGAMBIL)
    }

    fun lewati(): List<EfekSim> {
        if (!bisaLewati) return emptyList()
        ke(FaseSim.TERLEWAT)
        tambah(JenisPeringatan.DOSIS_TERLEWAT)
        return listOf(EfekSim.LEWATI_DOSIS)
    }

    fun setAkanMacet(ya: Boolean) { akanMacet = ya }

    /** Staff clear the jam: the pouch goes back under the gate and the box waits for the hand again. */
    fun atasiMacet() {
        if (!bisaAtasiMacet) return
        sisa += 1
        akanMacet = false
        ke(FaseSim.SIAP)
        tambah(JenisPeringatan.MACET_DIATASI)
        cobaKeluarkan()
    }

    fun isiUlang() {
        if (!bisaIsiUlang) return
        sisa = KAPASITAS
        tambah(JenisPeringatan.KARTRID_DIISI, KAPASITAS.toString())
        cobaKeluarkan()
    }

    fun keluhan() = tambah(JenisPeringatan.KELUHAN)

    /** The box gave nothing for the patient's fingerprint: back to waiting. */
    fun tidakDiberi() {
        if (fase != FaseSim.ALARM) return
        tambah(JenisPeringatan.TIDAK_DIBERI)
        ke(FaseSim.SIAGA)
    }

    /** Pouches as the box counts them (it keeps the count across app restarts). */
    fun setSisa(n: Int) {
        if (fase != FaseSim.MENGELUARKAN && fase != FaseSim.MACET) sisa = n.coerceIn(0, KAPASITAS)
    }

    fun setListrikPadam(ya: Boolean) {
        if (ya == listrikPadam) return
        listrikPadam = ya
        tambah(if (ya) JenisPeringatan.LISTRIK_PADAM else JenisPeringatan.LISTRIK_KEMBALI)
    }

    /** Verified and a hand is there: feed one pouch, unless the cartridge is empty. */
    private fun cobaKeluarkan() {
        if (fase != FaseSim.SIAP || !tangan) return
        if (sisa <= 0) {
            if (_peringatan.lastOrNull()?.jenis != JenisPeringatan.KARTRID_KOSONG) tambah(JenisPeringatan.KARTRID_KOSONG)
            return
        }
        sisa -= 1
        ke(FaseSim.MENGELUARKAN)
    }

    // --- Time ------------------------------------------------------------------------------

    /** Moves the simulation on by [dt] seconds; returns what the app has to do. */
    fun detak(dt: Double): List<EfekSim> {
        waktu += dt
        lamaFase += dt
        val arah = if (tangan) 1.0 else -1.0
        posisiTangan = (posisiTangan + arah * dt / LAMA_TANGAN).coerceIn(0.0, 1.0)
        val efek = ArrayList<EfekSim>()
        when (fase) {
            FaseSim.DITOLAK -> if (lamaFase >= LAMA_DITOLAK) ke(FaseSim.ALARM)
            FaseSim.MENGELUARKAN -> when {
                akanMacet && lamaFase >= MACET_PADA -> {
                    ke(FaseSim.MACET)
                    tambah(JenisPeringatan.MACET)
                }
                lamaFase >= LAMA_KELUAR -> {
                    ke(FaseSim.DI_BAKI)
                    tambah(JenisPeringatan.KANTONG_KELUAR)
                    if (sisa in 1..BATAS_MENIPIS) tambah(JenisPeringatan.KARTRID_MENIPIS, sisa.toString())
                    if (sisa == 0) tambah(JenisPeringatan.KARTRID_KOSONG)
                }
            }
            FaseSim.DI_BAKI -> if (!sudahDiingatkan && lamaFase >= BATAS_DI_BAKI) {
                sudahDiingatkan = true
                tambah(JenisPeringatan.BELUM_DIAMBIL)
            }
            FaseSim.MENGAMBIL -> if (lamaFase >= LAMA_AMBIL) {
                tangan = false
                posisiTangan = 0.0
                ke(FaseSim.SIAGA)
                tambah(JenisPeringatan.DIAMBIL)
                efek.add(EfekSim.CATAT_DIMINUM)
            }
            else -> {}
        }
        return efek
    }

    companion object {
        const val KAPASITAS = 15
        const val SISA_AWAL = 12
        const val BATAS_MENIPIS = 3
        const val MAKS_PERINGATAN = 30
        const val LAMA_TANGAN = 0.9
        const val LAMA_DITOLAK = 1.5
        /** Slide, tip and fall: the same motion as [AnimasiDispenser] from GESER to the end of JATUH. */
        val LAMA_KELUAR = AnimasiDispenser.JATUH.second - AnimasiDispenser.GESER.first
        /** A jammed pouch stops this far into the slide, still under the gate. */
        const val MACET_PADA = 1.2
        /** Pouch left on the tray this long: remind. */
        const val BATAS_DI_BAKI = 8.0
        /** Hand reaches the pouch, lifts it and leaves: AMBIL to the end of PERGI. */
        val LAMA_AMBIL = AnimasiDispenser.PERGI.second - AnimasiDispenser.AMBIL.first
    }
}
