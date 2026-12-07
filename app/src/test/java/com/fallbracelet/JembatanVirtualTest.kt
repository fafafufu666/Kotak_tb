package com.fallbracelet

import com.fallbracelet.kotak.ConfigKotak
import com.fallbracelet.kotak.FlashKotak
import com.fallbracelet.kotak.HasilSensor
import com.fallbracelet.kotak.InfoAplikasi
import com.fallbracelet.kotak.JembatanVirtual
import com.fallbracelet.kotak.JenisKejadianKotak
import com.fallbracelet.kotak.KeadaanKotak
import com.fallbracelet.kotak.KejadianKotak
import com.fallbracelet.kotak.KotakProtokol as P
import com.fallbracelet.kotak.KotakSimulasi
import com.fallbracelet.kotak.PesanVirtual
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.random.Random

/** The virtual dispenser page's sensor words drive the simulated firmware like its real sensors would. */
class JembatanVirtualTest {
    private class Flash : FlashKotak {
        var isi: String? = null
        override fun muat() = isi
        override fun simpan(isi: String) { this.isi = isi }
    }

    private val wib = ZoneOffset.ofHours(7)
    private fun epoch(h: Int, mi: Int, d: Int = 5) = LocalDateTime.of(2026, 12, d, h, mi).toEpochSecond(wib)
    private val t0 = 5_000_000L

    /** A simulated box connected like the app connects it, dose time 07.00, window from 06.00; the phone ACKs everything. */
    private inner class Uji(jam: Int = 7, menit: Int = 5) {
        val k = KotakSimulasi(Flash(), Random(3)).apply { hidup(t0) }
        val kejadian = ArrayList<KejadianKotak>()
        var jangkauan: Boolean? = null
        var aturUlang = 0
        var t = t0
        val j = JembatanVirtual(k, setJangkauan = { jangkauan = it; if (it) sambung() else k.putus() }, aturUlang = { aturUlang++ })

        init {
            k.keluar = { uuid, b ->
                if (uuid == P.EVENT) {
                    val e = P.bacaKejadian(b)!!
                    kejadian += e
                    k.tulis(P.EVENT_ACK, P.tulisAck(e.seq), t)
                }
            }
            sambung(epoch(jam, menit))
            k.tulis(P.CONFIG, P.tulisConfig(ConfigKotak(jam = 7, menit = 0, durasiAlarmMenit = 10, jendelaAwalMenit = 60)), t)
            k.isiUlang(12, t)
            kejadian.clear()
        }

        fun sambung(epochS: Long? = null) {
            k.sambung()
            if (epochS != null) k.tulis(P.TIME, P.tulisWaktu(epochS, 420), t)
            k.langganan(P.STATUS, true, t)
            k.langganan(P.EVENT, true, t)
        }

        fun s(perintah: String, majuMs: Long = 1_000): HasilSensor { t += majuMs; return j.jalankan(perintah, t) }
        fun keadaan() = k.potret(t).status.keadaan
    }

    @Test fun sensorPatternIsTheRelays() {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        var f: File? = null
        while (dir != null && f == null) {
            f = File(dir, "relay/dispenser.mjs").takeIf { it.exists() }
            dir = dir.parentFile
        }
        assertNotNull("relay/dispenser.mjs not found", f)
        val js = Regex("""export const SENSOR = /(.+)/;""").find(f!!.readText())!!.groupValues[1]
        assertEquals(PesanVirtual.POLA_SENSOR, js)
    }

    @Test fun oneDoseFromSensorWordsIsDoseTaken() {
        val u = Uji()
        assertEquals(HasilSensor.OK, u.s("jari"))
        assertEquals(KeadaanKotak.SIAP, u.keadaan())
        assertEquals(HasilSensor.OK, u.s("tangan"))
        assertEquals(KeadaanKotak.MENGELUARKAN, u.keadaan())
        assertEquals(HasilSensor.OK, u.s("keluar"))
        assertEquals(KeadaanKotak.DI_BAKI, u.keadaan())
        assertNotNull(u.k.potret(u.t).diBakiSejakMs)
        assertEquals(HasilSensor.OK, u.s("ambil", 4_000))
        val dosis = u.kejadian.single { it.jenis == JenisKejadianKotak.DOSE_TAKEN }
        assertEquals(epoch(7, 5) + 7, dosis.epochDetik) // the box's own clock, 7 s after the clock was set
        assertEquals(4, dosis.nilai) // seconds on the tray
        assertEquals(11, dosis.sisaKantong)
        assertEquals(KeadaanKotak.SIAGA, u.keadaan())
        // Today's pouch is out: a second try gives nothing.
        assertEquals(HasilSensor.BELUM_WAKTUNYA, u.s("jari"))
    }

    @Test fun anotherFingerIsRejectedAndTheBoxKeepsWaiting() {
        val u = Uji()
        assertEquals(HasilSensor.DITOLAK, u.s("jari lain"))
        assertEquals(JenisKejadianKotak.FP_REJECTED, u.kejadian.single().jenis)
        assertEquals(KeadaanKotak.SIAGA, u.keadaan())
        assertEquals(HasilSensor.OK, u.s("jari"))
    }

    @Test fun sensorsOutOfTurnDoNothing() {
        val u = Uji()
        assertEquals(HasilSensor.TIDAK_BERLAKU, u.s("tangan"))
        assertEquals(HasilSensor.TIDAK_BERLAKU, u.s("keluar"))
        assertEquals(HasilSensor.TIDAK_BERLAKU, u.s("ambil"))
        assertEquals(HasilSensor.TIDAK_BERLAKU, u.s("bebas"))
        assertEquals(KeadaanKotak.SIAGA, u.keadaan())
        assertTrue(u.kejadian.isEmpty())
    }

    @Test fun beforeTheDoseWindowTheFingerprintGivesNothing() {
        val u = Uji(jam = 5, menit = 30) // window opens 06.00
        assertEquals(HasilSensor.BELUM_WAKTUNYA, u.s("jari"))
        assertFalse(u.k.potret(u.t).bolehMemberi)
    }

    @Test fun theDemoAlarmOpensTheWayForADose() {
        val u = Uji(jam = 5, menit = 30) // outside the window, as on the page's one-dose button
        assertEquals(HasilSensor.OK, u.s("alarm"))
        assertEquals(KeadaanKotak.ALARM, u.keadaan())
        assertTrue(u.k.potret(u.t).bolehMemberi)
        assertEquals(HasilSensor.OK, u.s("jari"))
        assertEquals(KeadaanKotak.SIAP, u.keadaan())
    }

    @Test fun emptyCartridgeRefusesTheDose() {
        val u = Uji()
        assertEquals(HasilSensor.OK, u.s("isi 0"))
        assertEquals(HasilSensor.OK, u.s("jari"))
        assertEquals(HasilSensor.KOSONG, u.s("tangan"))
        assertEquals(listOf(JenisKejadianKotak.REFILLED, JenisKejadianKotak.CARTRIDGE_EMPTY), u.kejadian.map { it.jenis })
        assertEquals(KeadaanKotak.SIAP, u.keadaan())
    }

    @Test fun jamThenClearedStillGivesTheDose() {
        val u = Uji()
        u.s("jari"); u.s("tangan")
        assertEquals(HasilSensor.OK, u.s("macet"))
        assertEquals(KeadaanKotak.MACET, u.keadaan())
        assertEquals(HasilSensor.OK, u.s("bebas"))
        assertEquals(HasilSensor.OK, u.s("tangan"))
        u.s("keluar"); u.s("ambil")
        assertEquals(listOf(JenisKejadianKotak.JAM, JenisKejadianKotak.DOSE_TAKEN), u.kejadian.map { it.jenis })
    }

    @Test fun complaintAndPowerCut() {
        val u = Uji()
        assertEquals(HasilSensor.OK, u.s("keluhan"))
        assertEquals(JenisKejadianKotak.COMPLAINT, u.kejadian.single().jenis)
        u.s("padam")
        assertTrue(u.k.potret(u.t).status.pakaiBaterai)
        u.s("listrik")
        assertFalse(u.k.potret(u.t).status.pakaiBaterai)
    }

    @Test fun outOfRangeDoseArrivesLaterWithItsRealTime() {
        val u = Uji()
        assertEquals(HasilSensor.OK, u.s("jangkauan tidak"))
        assertEquals(false, u.jangkauan)
        u.s("jari"); u.s("tangan"); u.s("keluar"); u.s("ambil")
        assertTrue(u.kejadian.isEmpty())
        assertEquals(1, u.k.potret(u.t).status.antrean)
        u.s("jangkauan ya", 3_600_000) // an hour later
        val dosis = u.kejadian.single()
        assertEquals(JenisKejadianKotak.DOSE_TAKEN, dosis.jenis)
        assertEquals(epoch(7, 5) + 5, dosis.epochDetik) // when it was taken, not when it arrived
    }

    @Test fun resetAndUnknownWords() {
        val u = Uji()
        assertEquals(HasilSensor.OK, u.s("atur-ulang"))
        assertEquals(1, u.aturUlang)
        listOf("isi 31", "buka", "jari; rm", "").forEach { assertEquals(it, HasilSensor.TIDAK_DIKENAL, u.s(it)) }
    }

    @Test fun demoResetForgetsTodaysPouchOnlyWhenAsked() {
        val u = Uji()
        u.s("jari"); u.s("tangan"); u.s("keluar"); u.s("ambil")
        u.k.aturUlangDemo(12, lupakanDiambil = false, sekarangMs = u.t)
        assertEquals(HasilSensor.BELUM_WAKTUNYA, u.s("jari"))
        u.k.aturUlangDemo(12, lupakanDiambil = true, sekarangMs = u.t)
        val p = u.k.potret(u.t)
        assertEquals(12, p.status.sisaKantong)
        assertTrue(p.bolehMemberi)
        assertEquals(HasilSensor.OK, u.s("jari"))
    }

    @Test fun stateJsonForThePage() {
        val u = Uji()
        u.s("jari")
        val app = InfoAplikasi(
            hariKe = 58, totalHari = 168, dosisTercatat = 57, statusHariIni = "BELUM", waktuTercatatMs = null,
            demo = true, statusNilai = "USULAN", jamAplikasiMs = 123L,
        )
        val j = JembatanVirtual.keadaanJson(u.k.potret(u.t), app, dalamJangkauan = true, hasil = Triple(4L, "jari", HasilSensor.OK))
        assertEquals(PesanVirtual.LABEL, j.getString("label"))
        assertEquals(PesanVirtual.VERSI, j.getInt("v"))
        val kotak = j.getJSONObject("kotak")
        assertEquals("SIAP", kotak.getString("keadaan"))
        assertEquals(12, kotak.getInt("sisa"))
        assertEquals("07.00", kotak.getString("jamMinum"))
        assertTrue(kotak.getBoolean("bolehMemberi"))
        assertTrue(kotak.isNull("diBakiSejakMs"))
        val a = j.getJSONObject("aplikasi")
        assertEquals(57, a.getInt("dosisTercatat"))
        assertEquals(168, a.getInt("totalHari"))
        assertEquals("USULAN", a.getString("statusNilai"))
        assertEquals("OK", j.getJSONObject("hasil").getString("hasil"))
        assertTrue(j.getJSONObject("belumDibuat").has("layar_dispenser"))
        // The clock fields alone don't count as a change.
        u.t += 5_000
        val nanti = JembatanVirtual.keadaanJson(u.k.potret(u.t), app.copy(jamAplikasiMs = 999L), true, Triple(4L, "jari", HasilSensor.OK))
        assertEquals(JembatanVirtual.tanpaJam(j), JembatanVirtual.tanpaJam(nanti))
        // Without the app's numbers the page still gets the box.
        assertFalse(JembatanVirtual.keadaanJson(u.k.potret(u.t), null, false, null).has("aplikasi"))
    }
    @Test fun knobAndEnrolmentWords() {
        val u = Uji()
        assertEquals(HasilSensor.TIDAK_BERLAKU, u.s("kenop")) // not jammed
        assertEquals(HasilSensor.OK, u.s("jari"))
        assertEquals(HasilSensor.OK, u.s("tangan"))
        assertEquals(HasilSensor.OK, u.s("macet"))
        assertEquals(HasilSensor.OK, u.s("kenop"))
        assertEquals(KeadaanKotak.DI_BAKI, u.keadaan())
        assertEquals(JenisKejadianKotak.MANUAL_RELEASE, u.kejadian.last().jenis)
        assertEquals(HasilSensor.OK, u.s("ambil", 20_000))
        assertEquals(JenisKejadianKotak.DOSE_TAKEN, u.kejadian.last().jenis)
        assertEquals(HasilSensor.OK, u.s("daftar"))
        assertEquals(KeadaanKotak.PENDAFTARAN, u.keadaan())
        assertEquals(HasilSensor.TERDAFTAR, u.s("jari"))
        assertEquals(JenisKejadianKotak.FP_ENROLLED, u.kejadian.last().jenis)
        val j = JembatanVirtual.keadaanJson(u.k.potret(u.t), null, true, null)
        assertTrue(j.getJSONObject("kotak").getBoolean("sidikJariTerdaftar"))
        assertEquals(100, j.getJSONObject("kotak").getInt("bateraiPersen"))
    }
}
