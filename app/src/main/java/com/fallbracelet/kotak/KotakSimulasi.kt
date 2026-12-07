package com.fallbracelet.kotak

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlin.random.Random

/** The simulated box's flash (NVS): the queue, the event counter and the config survive a restart. */
interface FlashKotak {
    fun muat(): String?
    fun simpan(isi: String)
}

/** What the simulated buzzer plays; the Android side turns it into sound. */
enum class PolaBunyi { CARI, ALARM }

/** The box as the virtual dispenser page sees it (see [KotakSimulasi.potret]). Times are box clock, ms. */
data class PotretKotak(
    val status: StatusKotak,
    val nama: String,
    val jamDosis: Int?,
    val menitDosis: Int,
    val durasiAlarmMenit: Int,
    val jendelaAwalMenit: Int,
    /** Null until the phone has set the clock. */
    val jamKotakMs: Long?,
    val selisihUtcMenit: Int,
    val terakhirDiambilMs: Long?,
    /** When the pouch on the tray came out; null when the tray is empty. */
    val diBakiSejakMs: Long?,
    /** Linked to the phone (in Bluetooth range). */
    val tersambung: Boolean,
    /** Today's pouch is due now (dose window open or reminder ringing, not taken yet). */
    val bolehMemberi: Boolean,
    /** TRAVEL_FILL approved: pouches still to go into the travel case; null when no fill is on. */
    val isiBepergian: Int? = null,
    /** Pouches already given into the travel case in this fill. */
    val bepergianDiberi: Int = 0,
)

/** What the fingerprint sensor's answer led to. */
enum class HasilSidikJari {
    /** The patient: READY, waiting for a hand. */
    DITERIMA,
    /** Not the patient's finger: FP_REJECTED queued. */
    DITOLAK,
    /** Today's pouch was already taken, or the dose window hasn't opened yet: nothing happens. */
    BELUM_WAKTUNYA,
    /** No patient fingerprint is registered yet (ENROLL first): nothing happens. */
    BELUM_TERDAFTAR,
    /** ENROLL was on: this finger is now the registered patient's (FP_ENROLLED queued). */
    TERDAFTAR,
}

/**
 * A stand-in for the pouch dispenser's ESP32 firmware (PRD 5.2), driven only through protocol v4
 * bytes: the phone writes TIME, CONFIG, EVENT_ACK and COMMAND and reads STATUS, CONFIG and EVENT,
 * exactly as it will over BLE. Its sensors are the functions under "Sensors" (fingerprint, hand,
 * IR beam, tray, lid lock, complaint button, USB power): the Simulasi tab and the demo button call
 * them. Behaves like the firmware should (PROTOCOL.md):
 * - F1: one pouch a day from the start of the dose window, only after the patient's fingerprint;
 *   lifting it off the tray queues DOSE_TAKEN with the box's clock (the dose record);
 * - F2: events wait in flash and go out one at a time, oldest first, until the phone ACKs
 *   that seq; with no ACK after [ULANG_MS] the same event is sent again;
 * - F3: the clock comes from the phone's TIME; before that, events carry time 0;
 * - F4: at the dose time the buzzer rings until the pouch is taken or the alarm length passes,
 *   unless today's pouch was already taken;
 * - F5: FIND, TEST, DEMO_ALARM (and STOP_ALARM);
 * - F6: STATUS carries the state, pouches left, the clock-set flag, the queue length and power.
 *
 * Android-free and synchronised; time always comes in as a parameter (real clock, ms), so tests
 * can drive it. [keluar] receives notifications and indications, [bunyi] the buzzer.
 */
class KotakSimulasi(
    private val flash: FlashKotak,
    private val acak: Random = Random.Default,
    /** Whether a fresh box (empty flash) comes with the patient's fingerprint already registered. */
    private val terdaftarAwal: Boolean = true,
) {
    /** STATUS notifications and EVENT indications to the phone (only while it is subscribed). */
    var keluar: ((UUID, ByteArray) -> Unit)? = null
    var bunyi: ((PolaBunyi) -> Unit)? = null

    // Kept in flash
    private var seqBerikut = 0L
    private val antrean = ArrayList<KejadianKotak>()
    private var config = ConfigKotak(jam = null, menit = 0, durasiAlarmMenit = 10, nama = "")
    private var sisaKantong: Int? = null
    private var terakhirDiambilMs: Long? = null          // box clock
    private var sidikJariTerdaftar = terdaftarAwal

    // Lost at power-off, like RAM
    private var hidupPadaMs = 0L
    private var jam: Pair<Long, Long>? = null          // (box epoch ms at set, real ms at set)
    private var selisihUtcMenit = 0
    private var tersambung = false
    private var langgananStatus = false
    private var langgananEvent = false
    private var menungguAck: Long? = null
    private var dikirimPadaMs = 0L
    private var tahap = Tahap.SIAGA
    private var tahapPadaMs = 0L                         // real clock
    private var diBakiPadaMs = 0L                        // box clock
    private var pakaiBaterai = false
    private var alarmSampaiMs: Long? = null              // box clock
    private var alarmSelesaiTanggal: LocalDate? = null
    private var alarmBunyiTerakhirMs = 0L
    private var cariSampaiMs = 0L                        // real clock
    private var statusTerkirim: ByteArray? = null
    // Backup battery (PRD: the dose can still be taken in a power cut): % charge, drains on battery
    private var baterai = 100.0
    private var bateraiDetakMs: Long? = null
    private var bateraiLemahTerkirim = false
    // TRAVEL_FILL: pouches approved for the travel case, given so far, and until when it waits (real clock)
    private var bepergianHari = 0
    private var bepergianDiberi = 0
    private var bepergianSampaiMs = 0L
    private var isiBepergian = false

    val nama: String get() = config.nama

    /** Pouches in the cartridge (null: not counted yet). */
    val sisa: Int? @Synchronized get() = sisaKantong

    /** A patient fingerprint is stored in the sensor. */
    val terdaftar: Boolean @Synchronized get() = sidikJariTerdaftar

    /** Power on: load flash (a fresh box gets a random event counter and a name), queue BOX_ON. */
    @Synchronized
    fun hidup(sekarangMs: Long) {
        hidupPadaMs = sekarangMs
        muat()
        antre(JenisKejadianKotak.BOX_ON, sekarangMs)
    }

    // --- The BLE link ---------------------------------------------------------------------------

    @Synchronized
    fun sambung() {
        tersambung = true
    }

    /** Out of range, or Bluetooth off: the queue stays, and the unACKed event goes again next time. */
    @Synchronized
    fun putus() {
        tersambung = false
        langgananStatus = false
        langgananEvent = false
        menungguAck = null
        statusTerkirim = null
    }

    @Synchronized
    fun baca(karakteristik: UUID, sekarangMs: Long): ByteArray? = when (karakteristik) {
        KotakProtokol.STATUS -> KotakProtokol.buatStatus(status(sekarangMs))
        KotakProtokol.CONFIG -> KotakProtokol.buatConfig(config)
        KotakProtokol.EVENT -> antrean.firstOrNull()?.let(KotakProtokol::buatKejadian) ?: ByteArray(KotakProtokol.UKURAN_EVENT)
        else -> null
    }

    /** A write from the phone; false for an unknown characteristic or a malformed value. */
    @Synchronized
    fun tulis(karakteristik: UUID, nilai: ByteArray, sekarangMs: Long): Boolean {
        if (!tersambung) return false
        when (karakteristik) {
            KotakProtokol.TIME -> {
                val (epoch, selisih) = KotakProtokol.bacaWaktu(nilai) ?: return false
                jam = epoch * 1000 to sekarangMs
                selisihUtcMenit = selisih
            }
            KotakProtokol.CONFIG -> {
                val c = KotakProtokol.bacaConfig(nilai) ?: return false
                // Name and version are the box's own: only the dose time and alarm length are taken.
                config = config.copy(
                    jam = c.jam, menit = c.menit,
                    durasiAlarmMenit = c.durasiAlarmMenit.coerceIn(KotakProtokol.ALARM_MENIT_MIN, KotakProtokol.ALARM_MENIT_MAKS),
                    jendelaAwalMenit = c.jendelaAwalMenit,
                )
                simpan()
            }
            KotakProtokol.EVENT_ACK -> {
                val seq = KotakProtokol.bacaAck(nilai) ?: return false
                if (antrean.firstOrNull()?.seq == seq) {
                    antrean.removeAt(0)
                    simpan()
                    menungguAck = null
                    kirimBerikut(sekarangMs)
                }
            }
            KotakProtokol.COMMAND -> when (nilai.firstOrNull()) {
                PerintahKotak.FIND -> {
                    cariSampaiMs = sekarangMs + CARI_MS
                    bunyi?.invoke(PolaBunyi.CARI)
                }
                PerintahKotak.TEST -> antre(JenisKejadianKotak.TEST, sekarangMs)
                PerintahKotak.DEMO_ALARM -> mulaiAlarm(waktuKotak(sekarangMs) + config.durasiAlarmMenit * 60_000L, sekarangMs)
                PerintahKotak.STOP_ALARM -> hentikanAlarm(sekarangMs)
                PerintahKotak.ENROLL -> if (!daftar(sekarangMs)) return false
                PerintahKotak.FP_DELETE -> {
                    if (tahap == Tahap.PENDAFTARAN || tahap == Tahap.SIAP) ke(Tahap.SIAGA, sekarangMs)
                    sidikJariTerdaftar = false
                    simpan()
                    antre(JenisKejadianKotak.FP_ENROLLED, sekarangMs, nilai = 1)
                }
                PerintahKotak.TRAVEL_FILL -> {
                    val hari = nilai.getOrNull(1)?.toInt() ?: return false
                    if (hari !in 1..KotakProtokol.BEPERGIAN_HARI_MAKS || !bebas()) return false
                    bepergianHari = hari
                    bepergianDiberi = 0
                    bepergianSampaiMs = sekarangMs + BEPERGIAN_MS
                    ke(Tahap.ISI_BEPERGIAN, sekarangMs)
                }
                else -> return false
            }
            else -> return false
        }
        kabarkanStatus(sekarangMs)
        return true
    }

    @Synchronized
    fun langganan(karakteristik: UUID, aktif: Boolean, sekarangMs: Long) {
        if (!tersambung) return
        when (karakteristik) {
            KotakProtokol.STATUS -> langgananStatus = aktif
            KotakProtokol.EVENT -> {
                langgananEvent = aktif
                if (aktif) kirimBerikut(sekarangMs)
            }
        }
    }

    // --- Sensors -----------------------------------------------------------------------------------

    /** A finger on the fingerprint sensor: the patient's ([cocok]) or someone else's. */
    @Synchronized
    fun sidikJari(cocok: Boolean, sekarangMs: Long): HasilSidikJari {
        if (!cocok) {
            antre(JenisKejadianKotak.FP_REJECTED, sekarangMs)
            return HasilSidikJari.DITOLAK
        }
        if (tahap == Tahap.PENDAFTARAN) {
            // ENROLL: this finger becomes the patient's; it is kept in the sensor only.
            sidikJariTerdaftar = true
            simpan()
            ke(Tahap.SIAGA, sekarangMs)
            antre(JenisKejadianKotak.FP_ENROLLED, sekarangMs, nilai = 0)
            return HasilSidikJari.TERDAFTAR
        }
        if (!sidikJariTerdaftar) return HasilSidikJari.BELUM_TERDAFTAR
        if (tahap == Tahap.ISI_BEPERGIAN || (tahap == Tahap.SIAP && isiBepergian)) {
            isiBepergian = true
            ke(Tahap.SIAP, sekarangMs)
            return HasilSidikJari.DITERIMA
        }
        if (tahap != Tahap.SIAGA && tahap != Tahap.SIAP) return HasilSidikJari.BELUM_WAKTUNYA
        if (!bolehMemberi(sekarangMs)) return HasilSidikJari.BELUM_WAKTUNYA
        ke(Tahap.SIAP, sekarangMs)
        return HasilSidikJari.DITERIMA
    }

    /** ENROLL (or the bench word "daftar"): the next finger on the sensor becomes the patient's. False if busy. */
    @Synchronized
    fun daftar(sekarangMs: Long): Boolean {
        if (!bebas()) return false
        ke(Tahap.PENDAFTARAN, sekarangMs)
        return true
    }

    /** A hand under the sensor: after an accepted fingerprint the roller starts. False if nothing was started. */
    @Synchronized
    fun tangan(sekarangMs: Long): Boolean {
        if (tahap != Tahap.SIAP) return false
        val sisa = sisaKantong
        if (sisa != null && sisa <= 0) {
            antre(JenisKejadianKotak.CARTRIDGE_EMPTY, sekarangMs, sisaKantong = 0)
            return false
        }
        ke(Tahap.MENGELUARKAN, sekarangMs)
        return true
    }

    /** The IR beam was broken and cleared: one pouch is on the tray, the roller stops. */
    @Synchronized
    fun kantongTerhitung(sekarangMs: Long) {
        if (tahap != Tahap.MENGELUARKAN) return
        sisaKantong = sisaKantong?.let { (it - 1).coerceAtLeast(0) }
        simpan()
        if (isiBepergian) {
            // The travel case: the roller keeps going until the approved days' pouches are in it.
            bepergianDiberi++
            val habis = sisaKantong == 0
            if (bepergianDiberi < bepergianHari && !habis) {
                ke(Tahap.MENGELUARKAN, sekarangMs)
                return
            }
            if (habis && bepergianDiberi < bepergianHari) antre(JenisKejadianKotak.CARTRIDGE_EMPTY, sekarangMs, sisaKantong = 0)
        }
        diBakiPadaMs = waktuKotak(sekarangMs)
        ke(Tahap.DI_BAKI, sekarangMs)
    }

    /**
     * The emergency knob turned the roller by hand while it was jammed: the pouch goes through the
     * IR beam as usual (MANUAL_RELEASE queued), so the dose can still be taken. False if not jammed.
     */
    @Synchronized
    fun kenopDarurat(sekarangMs: Long): Boolean {
        if (tahap != Tahap.MACET) return false
        antre(JenisKejadianKotak.MANUAL_RELEASE, sekarangMs, sisaKantong = sisaKantong)
        tahap = Tahap.MENGELUARKAN
        kantongTerhitung(sekarangMs)
        return true
    }

    /** The roller ran its time limit without a pouch through the beam. */
    @Synchronized
    fun macet(sekarangMs: Long) {
        if (tahap != Tahap.MENGELUARKAN) return
        ke(Tahap.MACET, sekarangMs)
        antre(JenisKejadianKotak.JAM, sekarangMs, sisaKantong = sisaKantong)
    }

    /** Staff cleared the jam (pouch back under the gate): the patient's fingerprint still counts. */
    @Synchronized
    fun macetDiatasi(sekarangMs: Long) {
        if (tahap == Tahap.MACET) ke(Tahap.SIAP, sekarangMs)
    }

    /** The tray sensor sees the pouch lifted off: the dose record. */
    @Synchronized
    fun kantongDiambil(sekarangMs: Long) {
        if (tahap != Tahap.DI_BAKI) return
        if (isiBepergian) {
            // The filled travel case lifted off the tray: not today's dose, a record of what went with the patient.
            val diberi = bepergianDiberi
            akhiriBepergian()
            ke(Tahap.SIAGA, sekarangMs)
            antre(JenisKejadianKotak.TRAVEL_FILLED, sekarangMs, nilai = diberi, sisaKantong = sisaKantong)
            return
        }
        val t = waktuKotak(sekarangMs)
        terakhirDiambilMs = t
        val saatAlarm = alarmSampaiMs != null
        if (saatAlarm) hentikanAlarm(sekarangMs)
        ke(Tahap.SIAGA, sekarangMs)
        val tunggu = ((t - diBakiPadaMs) / 1000).toInt().coerceIn(0, 0xFFFF)
        antre(JenisKejadianKotak.DOSE_TAKEN, sekarangMs, nilai = tunggu, saatAlarm = saatAlarm, sisaKantong = sisaKantong)
    }

    /** The cartridge was loaded (lid unlocked and locked again) with [jumlah] pouches. */
    @Synchronized
    fun isiUlang(jumlah: Int, sekarangMs: Long) {
        sisaKantong = jumlah.coerceIn(0, 254)
        antre(JenisKejadianKotak.REFILLED, sekarangMs, nilai = jumlah, sisaKantong = sisaKantong)
    }

    /** The demo alarm (as the DEMO_ALARM command): rings now, and a pouch may be given while it rings. */
    @Synchronized
    fun alarmDemo(sekarangMs: Long) {
        mulaiAlarm(waktuKotak(sekarangMs) + config.durasiAlarmMenit * 60_000L, sekarangMs)
        kabarkanStatus(sekarangMs)
    }

    @Synchronized
    fun keluhan(sekarangMs: Long) = antre(JenisKejadianKotak.COMPLAINT, sekarangMs, sisaKantong = sisaKantong)

    /** USB power lost ([padam]) or back. */
    @Synchronized
    fun listrikPadam(padam: Boolean, sekarangMs: Long) {
        if (pakaiBaterai == padam) return
        pakaiBaterai = padam
        // The backup battery keeps everything working; the change is recorded.
        antre(JenisKejadianKotak.POWER, sekarangMs, nilai = if (padam) 1 else 0)
    }

    /**
     * Everything the virtual dispenser page shows about the box at [sekarangMs], read straight from
     * the firmware state (it keeps working while the phone is "out of range").
     */
    @Synchronized
    fun potret(sekarangMs: Long) = PotretKotak(
        status = status(sekarangMs),
        nama = config.nama,
        jamDosis = config.jam, menitDosis = config.menit,
        durasiAlarmMenit = config.durasiAlarmMenit, jendelaAwalMenit = config.jendelaAwalMenit,
        jamKotakMs = if (jam != null) waktuKotak(sekarangMs) else null,
        selisihUtcMenit = selisihUtcMenit,
        terakhirDiambilMs = terakhirDiambilMs,
        diBakiSejakMs = if (tahap == Tahap.DI_BAKI) diBakiPadaMs else null,
        tersambung = tersambung,
        bolehMemberi = bolehMemberi(sekarangMs),
        isiBepergian = if (tahap == Tahap.ISI_BEPERGIAN || isiBepergian) bepergianHari - bepergianDiberi else null,
        bepergianDiberi = bepergianDiberi,
    )

    /**
     * Demo reset of the dispenser itself: back to idle with no alarm, on USB power, the cartridge at
     * [sisa] (without a REFILLED event). The queue stays: it is the phone's to collect. With
     * [lupakanDiambil] (demo mode only) the box also forgets today's pouch, so the demo can give it again.
     */
    @Synchronized
    fun aturUlangDemo(sisa: Int, lupakanDiambil: Boolean, sekarangMs: Long) {
        alarmSampaiMs = null
        alarmSelesaiTanggal = null
        cariSampaiMs = 0L
        pakaiBaterai = false
        baterai = 100.0
        bateraiLemahTerkirim = false
        akhiriBepergian()
        sidikJariTerdaftar = true // the demo's patient finger is on file again
        sisaKantong = sisa.coerceIn(0, 254)
        if (lupakanDiambil) terakhirDiambilMs = null
        simpan()
        ke(Tahap.SIAGA, sekarangMs)
    }

    /** Is today's pouch due: inside the dose window (or the reminder ringing) and not taken yet. */
    private fun bolehMemberi(sekarangMs: Long): Boolean {
        if (alarmSampaiMs != null) return true
        val mulai = mulaiJendela(sekarangMs) ?: return false
        val t = waktuKotak(sekarangMs)
        return t >= mulai && (terakhirDiambilMs ?: Long.MIN_VALUE) < mulai
    }

    /** Start of today's dose window on the box clock; null before the clock and dose time are set. */
    private fun mulaiJendela(sekarangMs: Long): Long? {
        val jamDosis = config.jam ?: return null
        if (jam == null) return null
        val hariIni = tanggalLokal(waktuKotak(sekarangMs))
        return hariIni.atTime(jamDosis, config.menit).toInstant(ZoneOffset.ofTotalSeconds(selisihUtcMenit * 60)).toEpochMilli() -
            config.jendelaAwalMenit * 60_000L
    }

    private fun ke(t: Tahap, sekarangMs: Long) {
        tahap = t
        tahapPadaMs = sekarangMs
        kabarkanStatus(sekarangMs)
    }

    /** Not busy giving, registering or filling: a command may start something new. */
    private fun bebas() = tahap == Tahap.SIAGA

    private fun akhiriBepergian() {
        isiBepergian = false
        bepergianHari = 0
        bepergianDiberi = 0
    }

    private enum class Tahap { SIAGA, SIAP, MENGELUARKAN, DI_BAKI, MACET, PENDAFTARAN, ISI_BEPERGIAN }

    // --- The main loop ----------------------------------------------------------------------------

    /** Call often (e.g. twice a second): dose alarm, FIND timeout, resending an unACKed event, STATUS. */
    @Synchronized
    fun detak(sekarangMs: Long) {
        periksaAlarm(sekarangMs)
        periksaBaterai(sekarangMs)
        if (tahap == Tahap.SIAP && sekarangMs - tahapPadaMs >= SIAP_MS) {
            // A travel fill still waits for the finger until its time is up.
            if (isiBepergian && sekarangMs < bepergianSampaiMs) ke(Tahap.ISI_BEPERGIAN, sekarangMs)
            else { akhiriBepergian(); ke(Tahap.SIAGA, sekarangMs) }
        }
        if (tahap == Tahap.PENDAFTARAN && sekarangMs - tahapPadaMs >= PENDAFTARAN_MS) ke(Tahap.SIAGA, sekarangMs)
        if (tahap == Tahap.ISI_BEPERGIAN && sekarangMs >= bepergianSampaiMs) { akhiriBepergian(); ke(Tahap.SIAGA, sekarangMs) }
        if (alarmSampaiMs != null && sekarangMs - alarmBunyiTerakhirMs >= BUNYI_ULANG_MS) {
            alarmBunyiTerakhirMs = sekarangMs
            bunyi?.invoke(PolaBunyi.ALARM)
        }
        val tunggu = menungguAck
        if (tunggu != null && sekarangMs - dikirimPadaMs >= ULANG_MS) {
            menungguAck = null
            kirimBerikut(sekarangMs)
        }
        kabarkanStatus(sekarangMs)
    }

    // --- Inside -------------------------------------------------------------------------------------

    /** The box's clock in ms; before TIME it counts from 0 at power-on, like millis(). */
    private fun waktuKotak(sekarangMs: Long): Long = jam?.let { (epoch, nyata) -> epoch + (sekarangMs - nyata) } ?: (sekarangMs - hidupPadaMs)

    private fun status(sekarangMs: Long) = StatusKotak(
        keadaan = when {
            tahap == Tahap.SIAP -> KeadaanKotak.SIAP
            tahap == Tahap.MENGELUARKAN -> KeadaanKotak.MENGELUARKAN
            tahap == Tahap.DI_BAKI -> KeadaanKotak.DI_BAKI
            tahap == Tahap.MACET -> KeadaanKotak.MACET
            tahap == Tahap.PENDAFTARAN -> KeadaanKotak.PENDAFTARAN
            tahap == Tahap.ISI_BEPERGIAN -> KeadaanKotak.ISI_BEPERGIAN
            alarmSampaiMs != null -> KeadaanKotak.ALARM
            sekarangMs < cariSampaiMs -> KeadaanKotak.CARI
            else -> KeadaanKotak.SIAGA
        },
        bateraiPersen = baterai.toInt(), bateraiMv = (3300 + baterai * 9).toInt(),
        sisaKantong = sisaKantong,
        jamDisetel = jam != null,
        bateraiLemah = baterai <= BATERAI_LEMAH,
        configDisetel = config.jam != null,
        pakaiBaterai = pakaiBaterai,
        sidikJariTerdaftar = sidikJariTerdaftar,
        antrean = antrean.size,
        uptimeDetik = (sekarangMs - hidupPadaMs) / 1000,
    )

    private fun antre(
        jenis: JenisKejadianKotak, sekarangMs: Long,
        nilai: Int = 0, saatAlarm: Boolean = false, sisaKantong: Int? = null,
    ) {
        antrean += KejadianKotak(
            seq = seqBerikut++, jenis = jenis, bateraiPersen = baterai.toInt(),
            epochDetik = if (jam != null) waktuKotak(sekarangMs) / 1000 else 0,
            nilai = nilai, saatAlarm = saatAlarm, sisaKantong = sisaKantong,
        )
        simpan()
        if (menungguAck == null) kirimBerikut(sekarangMs)
        kabarkanStatus(sekarangMs)
    }

    private fun kirimBerikut(sekarangMs: Long) {
        if (!tersambung || !langgananEvent) return
        val e = antrean.firstOrNull() ?: return
        menungguAck = e.seq
        dikirimPadaMs = sekarangMs
        keluar?.invoke(KotakProtokol.EVENT, KotakProtokol.buatKejadian(e))
    }

    private fun kabarkanStatus(sekarangMs: Long) {
        if (!tersambung || !langgananStatus) return
        val b = KotakProtokol.buatStatus(status(sekarangMs))
        if (statusTerkirim?.contentEquals(b.copyOf(8)) == true) return // uptime alone isn't news
        statusTerkirim = b.copyOf(8)
        keluar?.invoke(KotakProtokol.STATUS, b)
    }

    /** The backup battery drains while the USB power is out and charges again once it is back. */
    private fun periksaBaterai(sekarangMs: Long) {
        val tadi = bateraiDetakMs ?: sekarangMs
        bateraiDetakMs = sekarangMs
        val menit = (sekarangMs - tadi).coerceIn(0, 60_000) / 60_000.0
        baterai = if (pakaiBaterai) (baterai - menit * BATERAI_TURUN_PER_MENIT).coerceAtLeast(BATERAI_MIN)
        else (baterai + menit * BATERAI_NAIK_PER_MENIT).coerceAtMost(100.0)
        if (pakaiBaterai && baterai <= BATERAI_LEMAH && !bateraiLemahTerkirim) {
            bateraiLemahTerkirim = true
            antre(JenisKejadianKotak.LOW_BATTERY, sekarangMs)
        }
        if (baterai > BATERAI_LEMAH + 5) bateraiLemahTerkirim = false
    }

    /** F4: ring from the dose time for the alarm length, unless today's pouch was already taken. */
    private fun periksaAlarm(sekarangMs: Long) {
        val t = waktuKotak(sekarangMs)
        alarmSampaiMs?.let { sampai ->
            // Ended at its own end time, even if the clock jumped past it (demo).
            if (t >= sampai) akhiriAlarm(sampai)
            return
        }
        val jamDosis = config.jam ?: return
        if (jam == null) return
        val hariIni = tanggalLokal(t)
        if (alarmSelesaiTanggal == hariIni) return
        val mulai = hariIni.atTime(jamDosis, config.menit).toInstant(ZoneOffset.ofTotalSeconds(selisihUtcMenit * 60)).toEpochMilli()
        val sampai = mulai + config.durasiAlarmMenit * 60_000L
        if (t < mulai || t >= sampai) return
        if ((terakhirDiambilMs ?: Long.MIN_VALUE) >= mulai - config.jendelaAwalMenit * 60_000L) {
            alarmSelesaiTanggal = hariIni
            return
        }
        mulaiAlarm(sampai, sekarangMs)
    }

    private fun mulaiAlarm(sampaiMs: Long, sekarangMs: Long) {
        alarmSampaiMs = sampaiMs
        alarmBunyiTerakhirMs = sekarangMs
        bunyi?.invoke(PolaBunyi.ALARM)
    }

    private fun hentikanAlarm(sekarangMs: Long) {
        if (alarmSampaiMs == null) return
        akhiriAlarm(waktuKotak(sekarangMs))
    }

    /**
     * The ringing stopped at [akhirMs] (box clock). Today's reminder counts as done only if the
     * ringing reached the dose time: a demo alarm (DEMO_ALARM) that ended earlier in the day must not
     * silence the dose reminder later on.
     */
    private fun akhiriAlarm(akhirMs: Long) {
        alarmSampaiMs = null
        val jamDosis = config.jam ?: return
        val hari = tanggalLokal(akhirMs)
        val dosis = hari.atTime(jamDosis, config.menit).toInstant(ZoneOffset.ofTotalSeconds(selisihUtcMenit * 60)).toEpochMilli()
        if (akhirMs >= dosis) alarmSelesaiTanggal = hari
    }

    private fun tanggalLokal(epochMs: Long): LocalDate =
        Instant.ofEpochMilli(epochMs).atOffset(ZoneOffset.ofTotalSeconds(selisihUtcMenit * 60)).toLocalDate()

    private fun muat() {
        val teks = flash.muat()
        if (teks == null) {
            // A fresh box: a random first seq (never 1, so a wiped box can't reuse old numbers) and a name.
            seqBerikut = acak.nextLong(1_000, 1_000_000_000)
            config = config.copy(nama = "%s-%04X".format(KotakProtokol.AWALAN_NAMA, acak.nextInt(0x10000)))
            simpan()
            return
        }
        val j = JSONObject(teks)
        seqBerikut = j.getLong("seq")
        config = ConfigKotak(
            jam = if (j.isNull("jam")) null else j.getInt("jam"),
            menit = j.getInt("menit"), durasiAlarmMenit = j.getInt("durasi"), jendelaAwalMenit = j.optInt("awal", 0),
            nama = j.getString("nama"),
        )
        sisaKantong = if (j.isNull("sisa") || !j.has("sisa")) null else j.getInt("sisa")
        terakhirDiambilMs = if (j.has("diambil") && !j.isNull("diambil")) j.getLong("diambil") else null
        // Boxes saved before enrolment existed already worked with the patient's finger.
        sidikJariTerdaftar = j.optBoolean("terdaftar", true)
        antrean.clear()
        val a = j.getJSONArray("antrean")
        for (i in 0 until a.length()) {
            val e = a.getJSONObject(i)
            antrean += KejadianKotak(
                seq = e.getLong("seq"), jenis = JenisKejadianKotak.dari(e.getInt("jenis")), bateraiPersen = null,
                epochDetik = e.getLong("epoch"), nilai = e.optInt("nilai"), saatAlarm = e.optBoolean("alarm"),
                sisaKantong = if (e.has("sisa")) e.getInt("sisa") else null,
            )
        }
    }

    private fun simpan() {
        val a = JSONArray()
        antrean.forEach { e ->
            a.put(JSONObject().put("seq", e.seq).put("jenis", e.jenis.kode).put("epoch", e.epochDetik)
                .put("nilai", e.nilai).put("alarm", e.saatAlarm).apply { e.sisaKantong?.let { put("sisa", it) } })
        }
        flash.simpan(JSONObject()
            .put("seq", seqBerikut).put("jam", config.jam ?: JSONObject.NULL).put("menit", config.menit)
            .put("durasi", config.durasiAlarmMenit).put("awal", config.jendelaAwalMenit).put("nama", config.nama).put("antrean", a)
            .put("sisa", sisaKantong ?: JSONObject.NULL).put("diambil", terakhirDiambilMs ?: JSONObject.NULL)
            .put("terdaftar", sidikJariTerdaftar)
            .toString())
    }

    companion object {
        /** No ACK after this long: send the same event again. */
        const val ULANG_MS = 10_000L
        const val CARI_MS = 3_000L
        /** An accepted fingerprint waits this long for a hand. */
        const val SIAP_MS = 60_000L
        /** While the reminder rings, the buzzer pattern repeats this often. */
        const val BUNYI_ULANG_MS = 20_000L
        /** ENROLL waits this long for the finger. */
        const val PENDAFTARAN_MS = 60_000L
        /** An approved TRAVEL_FILL waits this long for the patient's fingerprint. */
        const val BEPERGIAN_MS = 10 * 60_000L
        const val BATERAI_LEMAH = 20.0
        const val BATERAI_MIN = 5.0
        const val BATERAI_TURUN_PER_MENIT = 1.0
        const val BATERAI_NAIK_PER_MENIT = 2.0
    }
}
