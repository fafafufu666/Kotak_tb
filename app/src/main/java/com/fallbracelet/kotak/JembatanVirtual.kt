package com.fallbracelet.kotak

import org.json.JSONObject

/**
 * The virtual dispenser's messages (relay/dispenser.mjs): a web page on a second device is the
 * dispenser's body, [KotakSimulasi] in this app is its brain. Sensor words come from the page; the
 * box's state goes back. The words are the firmware's serial bench commands
 * (firmware/kotak_obat/kotak_obat.ino), plus "macet", "jangkauan ya|tidak", "atur-ulang" and "alarm"
 * (the protocol's DEMO_ALARM command, for the page's one-dose button outside the dose window), "kenop"
 * (the emergency knob) and "daftar" (fingerprint enrolment, what ENROLL starts).
 */
object PesanVirtual {
    /** Version of the state JSON the page reads. */
    const val VERSI = 1
    /** Shown on the page and in the app whenever the virtual dispenser is on. */
    const val LABEL = "DISPENSER VIRTUAL / SIMULASI"
    /** The same pattern as SENSOR in relay/dispenser.mjs (JembatanVirtualTest compares them). */
    const val POLA_SENSOR = "^(alarm|jari|jari lain|tangan|keluar|macet|kenop|ambil|bebas|keluhan|padam|listrik|daftar|jangkauan (ya|tidak)|atur-ulang|isi ([0-9]|[12][0-9]|30))$"
    val SENSOR = Regex(POLA_SENSOR)

    /** Things on the poster that the app or the protocol doesn't have yet: the page labels them "belum dibuat". */
    val BELUM_DIBUAT = listOf(
        "layar_dispenser" to "Driver layar dispenser asli belum ada; isi layar ini dari aplikasi",
        "perangkat_keras" to "Driver sensor sidik jari, sensor tangan, layar dan LED belum ada di firmware; di sini disimulasikan",
    )
}

/** What a sensor word led to, for the page to show. */
enum class HasilSensor {
    OK,
    /** Not the patient's finger: FP_REJECTED. */
    DITOLAK,
    /** Fingerprint accepted but today's pouch was taken, or the dose window hasn't opened. */
    BELUM_WAKTUNYA,
    /** No patient fingerprint registered yet ("daftar" / ENROLL first). */
    BELUM_TERDAFTAR,
    /** Enrolment was on: this finger is now the patient's. */
    TERDAFTAR,
    /** A verified hand and no pouch: CARTRIDGE_EMPTY. */
    KOSONG,
    /** The sensor fired at a moment the firmware ignores it (e.g. a hand before the fingerprint). */
    TIDAK_BERLAKU,
    TIDAK_DIKENAL,
}

/** The app's side of the numbers on the poster's display ("58/168 dosis"); marked "dari aplikasi" on the page. */
data class InfoAplikasi(
    val hariKe: Int,
    val totalHari: Int,
    val dosisTercatat: Int,
    /** StatusDosis name of today's dose, null outside the treatment. */
    val statusHariIni: String?,
    val waktuTercatatMs: Long?,
    val demo: Boolean,
    /** `status_nilai` of the rules file (CONTOH, USULAN or FINAL); the page says the values aren't decided unless FINAL. */
    val statusNilai: String,
    /** The app's clock (the virtual one in demo mode). */
    val jamAplikasiMs: Long,
)

/**
 * Runs the page's sensor words on [sim]. [setJangkauan] moves the phone in or out of Bluetooth
 * range (the simulated link, as in Pengaturan); [aturUlang] is the demo reset.
 */
class JembatanVirtual(
    private val sim: KotakSimulasi,
    private val setJangkauan: (Boolean) -> Unit,
    private val aturUlang: () -> Unit,
) {
    fun jalankan(perintah: String, sekarangMs: Long): HasilSensor {
        if (!PesanVirtual.SENSOR.matches(perintah)) return HasilSensor.TIDAK_DIKENAL
        val sebelum = sim.potret(sekarangMs).status.keadaan
        fun berubahKe(vararg k: KeadaanKotak) =
            if (sim.potret(sekarangMs).status.keadaan in k) HasilSensor.OK else HasilSensor.TIDAK_BERLAKU
        return when (perintah) {
            "alarm" -> { sim.alarmDemo(sekarangMs); berubahKe(KeadaanKotak.ALARM) }
            "jari" -> when (sim.sidikJari(true, sekarangMs)) {
                HasilSidikJari.DITERIMA -> HasilSensor.OK
                HasilSidikJari.DITOLAK -> HasilSensor.DITOLAK
                HasilSidikJari.BELUM_WAKTUNYA -> HasilSensor.BELUM_WAKTUNYA
                HasilSidikJari.BELUM_TERDAFTAR -> HasilSensor.BELUM_TERDAFTAR
                HasilSidikJari.TERDAFTAR -> HasilSensor.TERDAFTAR
            }
            "daftar" -> if (sim.daftar(sekarangMs)) HasilSensor.OK else HasilSensor.TIDAK_BERLAKU
            "kenop" -> if (sim.kenopDarurat(sekarangMs)) HasilSensor.OK else HasilSensor.TIDAK_BERLAKU
            "jari lain" -> { sim.sidikJari(false, sekarangMs); HasilSensor.DITOLAK }
            "tangan" -> when {
                sim.tangan(sekarangMs) -> HasilSensor.OK
                sebelum == KeadaanKotak.SIAP && sim.sisa == 0 -> HasilSensor.KOSONG
                else -> HasilSensor.TIDAK_BERLAKU
            }
            "keluar" -> { sim.kantongTerhitung(sekarangMs); if (sebelum == KeadaanKotak.MENGELUARKAN) berubahKe(KeadaanKotak.DI_BAKI, KeadaanKotak.MENGELUARKAN) else HasilSensor.TIDAK_BERLAKU }
            "macet" -> { sim.macet(sekarangMs); if (sebelum == KeadaanKotak.MENGELUARKAN) berubahKe(KeadaanKotak.MACET) else HasilSensor.TIDAK_BERLAKU }
            "ambil" -> { sim.kantongDiambil(sekarangMs); if (sebelum == KeadaanKotak.DI_BAKI) HasilSensor.OK else HasilSensor.TIDAK_BERLAKU }
            "bebas" -> { sim.macetDiatasi(sekarangMs); if (sebelum == KeadaanKotak.MACET) HasilSensor.OK else HasilSensor.TIDAK_BERLAKU }
            "keluhan" -> { sim.keluhan(sekarangMs); HasilSensor.OK }
            "padam" -> { sim.listrikPadam(true, sekarangMs); HasilSensor.OK }
            "listrik" -> { sim.listrikPadam(false, sekarangMs); HasilSensor.OK }
            "jangkauan ya" -> { setJangkauan(true); HasilSensor.OK }
            "jangkauan tidak" -> { setJangkauan(false); HasilSensor.OK }
            "atur-ulang" -> { aturUlang(); HasilSensor.OK }
            else -> { sim.isiUlang(perintah.removePrefix("isi ").toInt(), sekarangMs); HasilSensor.OK } // "isi N"
        }
    }

    companion object {
        /**
         * The state the page draws, as JSON. Box fields come from the simulated firmware (what the
         * real box knows through protocol v4); [app] fields are the app's, and the page marks them
         * "dari aplikasi" because the real box isn't told them.
         */
        fun keadaanJson(
            p: PotretKotak,
            app: InfoAplikasi?,
            dalamJangkauan: Boolean,
            hasil: Triple<Long, String, HasilSensor>?,
        ): JSONObject {
            val s = p.status
            val kotak = JSONObject()
                .put("keadaan", s.keadaan.name)
                .put("sisa", s.sisaKantong ?: JSONObject.NULL)
                .put("pakaiBaterai", s.pakaiBaterai)
                .put("antrean", s.antrean)
                .put("jamDisetel", s.jamDisetel)
                .put("nama", p.nama)
                .put("jamMinum", p.jamDosis?.let { "%02d.%02d".format(it, p.menitDosis) } ?: JSONObject.NULL)
                .put("durasiAlarmMenit", p.durasiAlarmMenit)
                .put("jendelaAwalMenit", p.jendelaAwalMenit)
                .put("jamKotakMs", p.jamKotakMs ?: JSONObject.NULL)
                .put("selisihUtcMenit", p.selisihUtcMenit)
                .put("terakhirDiambilMs", p.terakhirDiambilMs ?: JSONObject.NULL)
                .put("diBakiSejakMs", p.diBakiSejakMs ?: JSONObject.NULL)
                .put("bolehMemberi", p.bolehMemberi)
                .put("tersambungHp", p.tersambung)
                .put("bateraiPersen", s.bateraiPersen ?: JSONObject.NULL)
                .put("bateraiLemah", s.bateraiLemah)
                .put("sidikJariTerdaftar", s.sidikJariTerdaftar)
                .put("isiBepergian", p.isiBepergian ?: JSONObject.NULL)
                .put("bepergianDiberi", p.bepergianDiberi)
            val j = JSONObject()
                .put("v", PesanVirtual.VERSI)
                .put("label", PesanVirtual.LABEL)
                .put("kotak", kotak)
                .put("dalamJangkauan", dalamJangkauan)
            if (app != null) {
                j.put("aplikasi", JSONObject()
                    .put("hariKe", app.hariKe).put("totalHari", app.totalHari).put("dosisTercatat", app.dosisTercatat)
                    .put("statusHariIni", app.statusHariIni ?: JSONObject.NULL)
                    .put("waktuTercatatMs", app.waktuTercatatMs ?: JSONObject.NULL)
                    .put("demo", app.demo).put("statusNilai", app.statusNilai)
                    .put("jamAplikasiMs", app.jamAplikasiMs))
            }
            if (hasil != null) {
                j.put("hasil", JSONObject().put("id", hasil.first).put("perintah", hasil.second).put("hasil", hasil.third.name))
            }
            val belum = JSONObject()
            PesanVirtual.BELUM_DIBUAT.forEach { (k, v) -> belum.put(k, v) }
            j.put("belumDibuat", belum)
            return j
        }

        /** The same state without the fields that change every second, to tell real changes apart. */
        fun tanpaJam(j: JSONObject): String {
            val c = JSONObject(j.toString())
            c.optJSONObject("kotak")?.remove("jamKotakMs")
            c.optJSONObject("aplikasi")?.remove("jamAplikasiMs")
            return c.toString()
        }
    }
}
