package com.fallbracelet.kotak

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.media.AudioManager
import android.media.ToneGenerator
import com.fallbracelet.PasienManager
import com.fallbracelet.ble.LinkState
import com.fallbracelet.data.AppMode
import com.fallbracelet.data.AppSettings
import com.fallbracelet.data.JenisKejadian
import com.fallbracelet.data.SumberKejadian
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Patient mode's medicine box (PRD 5). With a box paired (P3) it is the real ESP32 over BLE
 * ([TautanBle]); after "Lewati, pakai kotak simulasi" it is [KotakSimulasi], an ESP32 stand-in
 * inside the app reached through [TautanSimulasi]. Both are the pouch dispenser and speak
 * protocol v4, and this class does the same with either:
 * - connects while patient mode is set up, sets the box clock (the app's clock, so the virtual one
 *   in demo mode) and writes the dose time, alarm length and early window when they change;
 * - stores each DOSE_TAKEN (fingerprint accepted, pouch lifted off the tray) through
 *   [PasienManager.catatDariKotak] (box time, or receive time if the box clock wasn't set), then
 *   ACKs it, so the box only drops it once it is stored. The other events (jam, knob, power,
 *   refill, complaint, enrolment, travel case) are stored the same way for Riwayat;
 * - keeps [KotakService] running while the real box is in use, and plays the simulated buzzer.
 */
class KotakManager(
    private val context: Context,
    private val pasien: PasienManager,
    private val scope: CoroutineScope,
    private val hp: StateFlow<AppSettings>,
) {
    private val prefs = context.getSharedPreferences("kotak_simulasi", Context.MODE_PRIVATE)
    private val flash = object : FlashKotak {
        override fun muat(): String? = prefs.getString(KUNCI_FLASH, null)
        override fun simpan(isi: String) { prefs.edit().putString(KUNCI_FLASH, isi).apply() }
    }

    /** The simulated ESP32. Powered on with the app (the box is on USB power in the demo). */
    val simulasi = KotakSimulasi(flash).apply {
        hidup(System.currentTimeMillis())
        // A new simulated box comes filled, as staff would hand it over.
        if (sisa == null) isiUlang(SISA_SIMULASI, System.currentTimeMillis())
    }
    private val tautanSimulasi = TautanSimulasi(simulasi, scope)
    private var tautanBle: TautanBle? = null
    private val pilihan = MutableStateFlow<TautanKotak>(tautanSimulasi)

    /** The box in use now, real or simulated; what the screens show. */
    val tautan = TautanAktif(pilihan.asStateFlow(), scope)

    private val _dalamJangkauan = MutableStateFlow(true)
    /** Simulated range: false = as if the phone were away from the box or Bluetooth were off. */
    val dalamJangkauan: StateFlow<Boolean> = _dalamJangkauan.asStateFlow()

    /** The virtual dispenser: a web page (via the relay) as the simulated box's body. */
    val virtual = DispenserVirtual(
        scope, prefs, hp,
        JembatanVirtual(simulasi, setJangkauan = ::setDalamJangkauan, aturUlang = ::aturUlangDemoKotak),
    ) { hasil -> JembatanVirtual.keadaanJson(simulasi.potret(System.currentTimeMillis()), infoAplikasi(), _dalamJangkauan.value, hasil) }

    private val _ujiDiterima = MutableStateFlow<Instant?>(null)
    /** When the last TEST event arrived (shown in Pengaturan). */
    val ujiDiterima: StateFlow<Instant?> = _ujiDiterima.asStateFlow()

    // The alarm stream, like a real buzzer: it doesn't go quiet when the phone is on silent.
    private val nada = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 70) }.getOrNull()

    fun mulai() {
        // The buzzer sounds on the virtual dispenser page while it is open, else on this phone.
        simulasi.bunyi = { pola -> if (virtual.halamanBersuara) virtual.bunyi(pola) else scope.launch { bunyikan(pola) } }
        virtual.mulai()
        // The box's main loop.
        scope.launch {
            while (true) {
                simulasi.detak(System.currentTimeMillis())
                delay(DETAK_MS)
            }
        }
        // Which box, and whether to connect: the paired real box, or the simulated one while "in range".
        scope.launch {
            combine(pasien.pengaturan, hp, _dalamJangkauan, virtual.aktif) { p, s, jangkau, maya ->
                when {
                    p == null || !p.sudahMulai || s.mode != AppMode.WEARER -> Pilihan.Mati
                    s.deviceAddress != null -> Pilihan.Asli(s.deviceAddress)
                    p.kotakDilewati -> Pilihan.Simulasi(jangkau, maya)
                    else -> Pilihan.Mati
                }
            }.distinctUntilChanged().collect { pilih(it) }
        }
        // Events from whichever box is in use, with where they came from.
        scope.launch {
            pilihan.collectLatest { t -> t.kejadian.collect { tangani(t, it) } }
        }
        // Dose time and alarm length to the box, on connecting and whenever they change (PRD P8).
        scope.launch {
            combine(tautan.link, pasien.keadaan.filterNotNull().map { it.jamMinum }.distinctUntilChanged(), tautan.config) { link, jam, c ->
                Triple(link, jam, c)
            }.collect { (link, jam, c) ->
                if (link != LinkState.CONNECTED || jam == null || c == null) return@collect
                val dosis = pasien.aturan.aturan.dosis
                val durasi = dosis.durasiAlarmKotakMenit.coerceIn(KotakProtokol.ALARM_MENIT_MIN, KotakProtokol.ALARM_MENIT_MAKS)
                val awal = dosis.jendelaAwalMenit.coerceIn(0, 255)
                if (c.jam != jam.hour || c.menit != jam.minute || c.durasiAlarmMenit != durasi || c.jendelaAwalMenit != awal) {
                    tautan.tulisConfig(c.copy(jam = jam.hour, menit = jam.minute, durasiAlarmMenit = durasi, jendelaAwalMenit = awal))
                }
            }
        }
        // Demo mode moves the app's clock: the box follows, so its events and its alarm match the app.
        scope.launch {
            pasien.pengaturan.filterNotNull().map { it.demo.aktif to it.demo.geserJam }.distinctUntilChanged().collect {
                if (tautan.link.value == LinkState.CONNECTED) {
                    val (epoch, selisih) = pasien.waktuUntukKotak()
                    tautan.setelWaktu(epoch, selisih)
                }
            }
        }
    }

    private sealed interface Pilihan {
        data object Mati : Pilihan
        data class Asli(val alamat: String) : Pilihan
        data class Simulasi(val dalamJangkauan: Boolean, val virtual: Boolean) : Pilihan
    }

    private fun pilih(p: Pilihan) {
        Log.i(TAG, "Box: $p")
        if (p !is Pilihan.Asli || tautanBle?.alamat != p.alamat) {
            tautanBle?.putus()
            tautanBle = null
        }
        when (p) {
            is Pilihan.Asli -> {
                tautanSimulasi.putus()
                val ble = tautanBle ?: TautanBle(context, scope, p.alamat).also { tautanBle = it }
                pilihan.value = ble
                if (bolehBluetooth()) ble.sambung { pasien.waktuUntukKotak() }
                KotakService.start(context)
            }
            is Pilihan.Simulasi -> {
                // The virtual dispenser must keep working with the screen off: foreground service,
                // wake lock and WiFi lock (KotakService) while it is on.
                if (p.virtual) KotakService.start(context) else KotakService.stop(context)
                pilihan.value = tautanSimulasi
                if (p.dalamJangkauan) tautanSimulasi.sambung { pasien.waktuUntukKotak() } else tautanSimulasi.putus()
            }
            Pilihan.Mati -> {
                KotakService.stop(context)
                tautanSimulasi.putus()
                pilihan.value = tautanSimulasi
            }
        }
    }

    private fun bolehBluetooth() = Build.VERSION.SDK_INT < 31 ||
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /**
     * When the app comes to the front or a permission prompt closes: connect to the paired box if
     * that was waiting on the Bluetooth permission, and start [KotakService] again if Android
     * refused it from the background.
     */
    fun cobaLagi() {
        val ble = tautanBle ?: return
        if (!bolehBluetooth()) return
        if (ble.link.value == LinkState.DISCONNECTED) ble.sambung { pasien.waktuUntukKotak() }
        KotakService.start(context)
    }

    /** Store, then ACK: the box keeps the event in flash until it hears the ACK (PRD F2). */
    private suspend fun tangani(t: TautanKotak, e: KejadianKotak) {
        val asli = t is TautanBle
        Log.i(TAG, "Event ${e.seq} ${e.jenis} from ${if (asli) "box" else "simulated box"}")
        val waktu = if (e.epochDetik > 0) Instant.ofEpochSecond(e.epochDetik) else Instant.ofEpochSecond(pasien.waktuUntukKotak().first)
        val nama = if (asli) t.config.value?.nama ?: hp.value.deviceName ?: (t as TautanBle).alamat else simulasi.nama
        val sumber = if (asli) SumberKejadian.KOTAK else SumberKejadian.SIMULASI
        when (e.jenis) {
            JenisKejadianKotak.DOSE_TAKEN -> pasien.catatDariKotak(waktu, sumber, nama, e.seq)
            JenisKejadianKotak.TEST -> _ujiDiterima.value = Instant.now()
            JenisKejadianKotak.BOX_ON -> Unit
            else -> jenisCatatan(e)?.let { (jenis, nilai) -> pasien.catatKejadianKotak(jenis, waktu, sumber, nama, e.seq, nilai) }
        }
        t.ack(e.seq)
    }

    // --- What the patient (or the demo) does to the simulated box -------------------------------

    /**
     * The patient takes today's dose from the simulated box in one go: fingerprint, hand, the
     * pouch falls through the beam, and is lifted off the tray (DOSE_TAKEN comes back over the
     * protocol). Null when it went through; else why the box gave nothing.
     */
    suspend fun ambilDosisSimulasi(): HasilAmbilSimulasi? {
        val now = { System.currentTimeMillis() }
        when (simulasi.sidikJari(true, now())) {
            HasilSidikJari.DITERIMA -> Unit
            else -> return HasilAmbilSimulasi.BELUM_WAKTUNYA
        }
        if (!simulasi.tangan(now())) return HasilAmbilSimulasi.KOSONG
        delay(KELUAR_MS)
        simulasi.kantongTerhitung(now())
        delay(AMBIL_MS)
        simulasi.kantongDiambil(now())
        return null
    }

    enum class HasilAmbilSimulasi { BELUM_WAKTUNYA, KOSONG }

    fun setDalamJangkauan(ya: Boolean) {
        _dalamJangkauan.value = ya
    }

    /** The virtual dispenser uses the simulated box only, never the paired real one. */
    val virtualDipakai: Boolean get() = virtual.aktif.value && tautan.pilihan.value === tautanSimulasi

    /**
     * Demo reset of the simulated dispenser (the page's "Atur ulang demo" and the app's): idle,
     * USB power, cartridge refilled, in range. Today's pouch is forgotten only in demo mode.
     */
    fun aturUlangDemoKotak() {
        val demo = pasien.pengaturan.value?.demo?.aktif == true
        simulasi.aturUlangDemo(SISA_SIMULASI, lupakanDiambil = demo, sekarangMs = System.currentTimeMillis())
        _dalamJangkauan.value = true
        virtual.segarkan()
    }

    private fun infoAplikasi(): InfoAplikasi? {
        val k = pasien.keadaan.value ?: return null
        return InfoAplikasi(
            hariKe = k.hariKe, totalHari = k.totalHari, dosisTercatat = k.dosisTercatat,
            statusHariIni = k.hariIni?.status?.name, waktuTercatatMs = k.hariIni?.waktuTercatat?.toEpochMilli(),
            demo = k.pengaturan.demo.aktif, statusNilai = pasien.aturan.aturan.statusNilai,
            jamAplikasiMs = k.sekarang.toEpochMilli(),
        )
    }

    /** Asks the box to register the patient's finger (ENROLL): the next finger on its sensor. */
    suspend fun daftarSidikJari(): Boolean = tautan.perintah(PerintahKotak.ENROLL)

    /** Removes the registered finger (FP_DELETE), e.g. when the patient leaves the programme. */
    suspend fun hapusSidikJari(): Boolean = tautan.perintah(PerintahKotak.FP_DELETE)

    /** After the PMO approved: the box fills the travel case with [hari] pouches once the patient's finger is on it. */
    suspend fun isiWadahBepergian(hari: Int): Boolean =
        tautan.perintah(PerintahKotak.TRAVEL_FILL, hari.coerceIn(1, KotakProtokol.BEPERGIAN_HARI_MAKS).toByte())

    /** The simulated box's fingerprint sensor, for enrolment in Pengaturan (simulated box only). */
    fun tempelJariSimulasi(): HasilSidikJari = simulasi.sidikJari(true, System.currentTimeMillis())

    /**
     * The simulated box fills the travel case after TRAVEL_FILL: finger, hand, the pouches through the
     * beam one by one, the case lifted off. False if the box wasn't waiting for it.
     */
    suspend fun isiWadahSimulasi(): Boolean {
        val now = { System.currentTimeMillis() }
        if (simulasi.sidikJari(true, now()) != HasilSidikJari.DITERIMA) return false
        if (!simulasi.tangan(now())) return false
        while (simulasi.potret(now()).status.keadaan == KeadaanKotak.MENGELUARKAN) {
            delay(KELUAR_MS / 2)
            simulasi.kantongTerhitung(now())
        }
        delay(AMBIL_MS)
        simulasi.kantongDiambil(now())
        return true
    }

    /** The simulated box's emergency knob (only does something while it is jammed). */
    fun kenopDaruratSimulasi(): Boolean = simulasi.kenopDarurat(System.currentTimeMillis())

    /** P3 "Uji bunyi" / FIND. */
    fun cari() = scope.launch { tautan.perintah(PerintahKotak.FIND) }

    /** A TEST event through the whole path. */
    fun uji() = scope.launch { tautan.perintah(PerintahKotak.TEST) }

    /** Demo: ring the box's dose reminder now (PRD 9 "Picu alarm kotak"). */
    fun picuAlarm() = scope.launch { tautan.perintah(PerintahKotak.DEMO_ALARM) }

    fun hentikanAlarm() = scope.launch { tautan.perintah(PerintahKotak.STOP_ALARM) }

    private suspend fun bunyikan(pola: PolaBunyi) {
        val n = nada ?: return
        val (kali, nadaId) = when (pola) {
            PolaBunyi.CARI -> 2 to ToneGenerator.TONE_PROP_BEEP2
            PolaBunyi.ALARM -> 3 to ToneGenerator.TONE_PROP_BEEP
        }
        repeat(kali) {
            n.startTone(nadaId, 300)
            delay(450)
        }
    }

    companion object {
        /** How a box event other than a dose is stored; null for those not kept. */
        fun jenisCatatan(e: KejadianKotak): Pair<JenisKejadian, Int?>? = when (e.jenis) {
            JenisKejadianKotak.FP_REJECTED -> JenisKejadian.SIDIK_JARI_DITOLAK to null
            JenisKejadianKotak.JAM -> JenisKejadian.MACET to null
            JenisKejadianKotak.MANUAL_RELEASE -> JenisKejadian.KENOP_DARURAT to null
            JenisKejadianKotak.CARTRIDGE_EMPTY -> JenisKejadian.KARTRID_KOSONG to null
            JenisKejadianKotak.REFILLED -> JenisKejadian.ISI_ULANG to e.nilai
            JenisKejadianKotak.COMPLAINT -> JenisKejadian.KELUHAN to null
            JenisKejadianKotak.POWER -> (if (e.nilai == 1) JenisKejadian.LISTRIK_PADAM else JenisKejadian.LISTRIK_PULIH) to e.bateraiPersen
            JenisKejadianKotak.LOW_BATTERY -> JenisKejadian.BATERAI_LEMAH to e.bateraiPersen
            JenisKejadianKotak.FP_ENROLLED -> (if (e.nilai == 0) JenisKejadian.SIDIK_JARI_TERDAFTAR else JenisKejadian.SIDIK_JARI_DIHAPUS) to null
            JenisKejadianKotak.TRAVEL_FILLED -> JenisKejadian.WADAH_BEPERGIAN to e.nilai
            JenisKejadianKotak.DOSE_TAKEN, JenisKejadianKotak.TEST, JenisKejadianKotak.BOX_ON, JenisKejadianKotak.TIDAK_DIKENAL -> null
        }

        private const val TAG = "KotakManager"
        private const val KUNCI_FLASH = "flash"
        private const val DETAK_MS = 500L
        private const val KELUAR_MS = 1_500L
        private const val AMBIL_MS = 1_000L
        private const val SISA_SIMULASI = 12
    }
}
