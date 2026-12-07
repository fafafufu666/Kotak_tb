package com.fallbracelet

import com.fallbracelet.kotak.ConfigKotak
import com.fallbracelet.kotak.FlashKotak
import com.fallbracelet.kotak.HasilSidikJari
import com.fallbracelet.kotak.JenisKejadianKotak
import com.fallbracelet.kotak.KeadaanKotak
import com.fallbracelet.kotak.KejadianKotak
import com.fallbracelet.kotak.KotakProtokol as P
import com.fallbracelet.kotak.KotakSimulasi
import com.fallbracelet.kotak.PerintahKotak
import com.fallbracelet.kotak.PolaBunyi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.random.Random

/** The simulated ESP32 behaves like the dispenser firmware should (PRD 5.2 F1–F6), over protocol v4 bytes. */
class KotakSimulasiTest {
    private class Flash : FlashKotak {
        var isi: String? = null
        override fun muat() = isi
        override fun simpan(isi: String) { this.isi = isi }
    }

    /** The phone's side, at byte level. */
    private inner class Hp(val k: KotakSimulasi) {
        val kejadian = ArrayList<KejadianKotak>()
        val status = ArrayList<com.fallbracelet.kotak.StatusKotak>()
        val bunyi = ArrayList<PolaBunyi>()
        init {
            k.keluar = { uuid, b ->
                when (uuid) {
                    P.EVENT -> kejadian += P.bacaKejadian(b)!!
                    P.STATUS -> status += P.bacaStatus(b)!!
                }
            }
            k.bunyi = { bunyi += it }
        }
        /** Connect, set the clock to [epochS] (WIB), subscribe, like the app does. */
        fun sambung(epochS: Long, t: Long) {
            k.sambung()
            k.tulis(P.TIME, P.tulisWaktu(epochS, 420), t)
            k.langganan(P.STATUS, true, t)
            k.langganan(P.EVENT, true, t)
        }
        fun ack(seq: Long, t: Long) = k.tulis(P.EVENT_ACK, P.tulisAck(seq), t)
        /** ACK everything that comes, the way the app does. */
        fun ackSemua(t: Long) { while (true) { val e = kejadian.lastOrNull() ?: return; val n = kejadian.size; ack(e.seq, t); if (kejadian.size == n) return } }
    }

    private val wib = ZoneOffset.ofHours(7)
    private fun epoch(y: Int, mo: Int, d: Int, h: Int, mi: Int) = LocalDateTime.of(y, mo, d, h, mi).toEpochSecond(wib)
    private val t0 = 1_000_000L // real clock, ms

    private fun kotakBaru(flash: Flash = Flash()) = KotakSimulasi(flash, Random(7)).apply { hidup(t0) }

    @Test fun freshBoxStartsAtARandomSeqAndSaysItIsOn() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 6, 0), t0)
        val on = hp.kejadian.single()
        assertEquals(JenisKejadianKotak.BOX_ON, on.jenis)
        assertEquals(0L, on.epochDetik) // queued before the clock was set (F3)
        assertNotEquals(1L, on.seq)
        assertTrue(k.nama.startsWith("Kotak-"))
    }

    private fun st(k: KotakSimulasi, t: Long) = P.bacaStatus(k.baca(P.STATUS, t)!!)!!

    /** Dose at 07.00, window opens two hours before. */
    private fun aturDosis(k: KotakSimulasi, t: Long) = k.tulis(P.CONFIG, P.tulisConfig(ConfigKotak(7, 0, 10, jendelaAwalMenit = 120)), t)

    /** The patient's finger, a hand, the pouch through the beam, lifted off the tray 30 s later. */
    private fun ambilDosis(k: KotakSimulasi, t: Long): HasilSidikJari {
        val h = k.sidikJari(true, t)
        if (h != HasilSidikJari.DITERIMA) return h
        assertTrue(k.tangan(t + 1_000))
        k.kantongTerhitung(t + 4_000)
        k.kantongDiambil(t + 34_000)
        return h
    }

    @Test fun takenPouchGoesOutWithTheBoxTimeAndLeavesOnlyAfterTheAck() {
        val k = kotakBaru()
        val hp = Hp(k)
        val e0 = epoch(2026, 11, 24, 7, 5)
        hp.sambung(e0, t0)
        aturDosis(k, t0)
        k.isiUlang(10, t0)
        hp.ackSemua(t0)
        assertEquals(HasilSidikJari.DITERIMA, ambilDosis(k, t0 + 1_000))
        val dosis = hp.kejadian.last()
        assertEquals(JenisKejadianKotak.DOSE_TAKEN, dosis.jenis)
        assertEquals(e0 + 35, dosis.epochDetik)    // when it was lifted, box time
        assertEquals(30, dosis.nilai)              // seconds on the tray
        assertEquals(9, dosis.sisaKantong)
        assertEquals(1, st(k, t0 + 35_000).antrean)
        hp.ack(dosis.seq + 1, t0 + 35_100) // wrong seq: ignored
        assertEquals(1, st(k, t0 + 35_100).antrean)
        hp.ack(dosis.seq, t0 + 35_200)
        assertEquals(0, st(k, t0 + 35_200).antrean)
    }

    @Test fun eachStepShowsInTheStatus() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 7, 0), t0)
        aturDosis(k, t0)
        k.isiUlang(5, t0)
        k.sidikJari(true, t0 + 1)
        assertEquals(KeadaanKotak.SIAP, st(k, t0 + 1).keadaan)
        k.tangan(t0 + 2)
        assertEquals(KeadaanKotak.MENGELUARKAN, st(k, t0 + 2).keadaan)
        k.kantongTerhitung(t0 + 3)
        assertEquals(KeadaanKotak.DI_BAKI, st(k, t0 + 3).keadaan)
        assertEquals(4, st(k, t0 + 3).sisaKantong)
        assertEquals(KeadaanKotak.DI_BAKI, hp.status.last().keadaan) // pushed, not only readable
        k.kantongDiambil(t0 + 4)
        assertEquals(KeadaanKotak.SIAGA, st(k, t0 + 4).keadaan)
    }

    @Test fun nothingWithoutThePatientsFinger() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 7, 0), t0)
        aturDosis(k, t0)
        hp.ackSemua(t0)
        assertFalse(k.tangan(t0 + 1))                                   // a hand alone does nothing
        assertEquals(HasilSidikJari.DITOLAK, k.sidikJari(false, t0 + 2))
        assertEquals(JenisKejadianKotak.FP_REJECTED, hp.kejadian.last().jenis)
        assertFalse(k.tangan(t0 + 3))
        assertEquals(KeadaanKotak.SIAGA, st(k, t0 + 3).keadaan)
    }

    @Test fun onePouchADayFromTheStartOfTheWindow() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 4, 30), t0)
        aturDosis(k, t0)
        assertEquals(HasilSidikJari.BELUM_WAKTUNYA, k.sidikJari(true, t0 + 1))  // window opens 05.00
        k.tulis(P.TIME, P.tulisWaktu(epoch(2026, 11, 24, 6, 40), 420), t0 + 2)
        assertEquals(HasilSidikJari.DITERIMA, ambilDosis(k, t0 + 3))
        assertEquals(HasilSidikJari.BELUM_WAKTUNYA, k.sidikJari(true, t0 + 60_000))  // already taken today
        k.tulis(P.TIME, P.tulisWaktu(epoch(2026, 11, 25, 6, 0), 420), t0 + 70_000)
        assertEquals(HasilSidikJari.DITERIMA, k.sidikJari(true, t0 + 70_001))        // next day
    }

    @Test fun anAcceptedFingerWaitsAMinuteForAHand() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 7, 0), t0)
        aturDosis(k, t0)
        k.sidikJari(true, t0)
        k.detak(t0 + KotakSimulasi.SIAP_MS)
        assertFalse(k.tangan(t0 + KotakSimulasi.SIAP_MS + 1))
        assertEquals(HasilSidikJari.DITERIMA, k.sidikJari(true, t0 + KotakSimulasi.SIAP_MS + 2))
    }

    @Test fun emptyCartridgeAndRefill() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 7, 0), t0)
        aturDosis(k, t0)
        k.isiUlang(0, t0)
        hp.ackSemua(t0)
        k.sidikJari(true, t0 + 1)
        assertFalse(k.tangan(t0 + 2))
        assertEquals(JenisKejadianKotak.CARTRIDGE_EMPTY, hp.kejadian.last().jenis)
        assertEquals(KeadaanKotak.SIAP, st(k, t0 + 2).keadaan)  // still verified
        hp.ackSemua(t0 + 2)
        k.isiUlang(15, t0 + 3)
        val isi = hp.kejadian.last()
        assertEquals(JenisKejadianKotak.REFILLED, isi.jenis)
        assertEquals(15, isi.nilai)
        assertTrue(k.tangan(t0 + 4))
    }

    @Test fun jamIsReportedAndClearedWithoutLosingAPouch() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 7, 0), t0)
        aturDosis(k, t0)
        k.isiUlang(6, t0)
        hp.ackSemua(t0)
        k.sidikJari(true, t0 + 1)
        k.tangan(t0 + 2)
        k.macet(t0 + 10_000)
        assertEquals(JenisKejadianKotak.JAM, hp.kejadian.last().jenis)
        assertEquals(KeadaanKotak.MACET, st(k, t0 + 10_000).keadaan)
        assertEquals(HasilSidikJari.BELUM_WAKTUNYA, k.sidikJari(true, t0 + 10_001)) // busy until cleared
        k.macetDiatasi(t0 + 60_000)
        assertTrue(k.tangan(t0 + 61_000))
        k.kantongTerhitung(t0 + 64_000)
        assertEquals(5, k.sisa)
    }

    @Test fun complaintAndPowerCut() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 12, 0), t0)
        hp.ackSemua(t0)
        k.keluhan(t0 + 1)
        assertEquals(JenisKejadianKotak.COMPLAINT, hp.kejadian.last().jenis)
        k.listrikPadam(true, t0 + 2)
        assertTrue(hp.status.last().pakaiBaterai)
        k.listrikPadam(false, t0 + 3)
        assertFalse(hp.status.last().pakaiBaterai)
    }

    @Test fun noAckMeansTheSameEventAgain() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 7, 0), t0)
        val pertama = hp.kejadian.single()
        k.detak(t0 + KotakSimulasi.ULANG_MS - 1)
        assertEquals(1, hp.kejadian.size)
        k.detak(t0 + KotakSimulasi.ULANG_MS)
        assertEquals(listOf(pertama, pertama), hp.kejadian)
    }

    /** PRD scenario 3: Bluetooth off, take the dose, back on: the event arrives with its real time. */
    @Test fun takenWhileOutOfRangeArrivesLaterWithItsOwnTime() {
        val k = kotakBaru()
        val hp = Hp(k)
        val e0 = epoch(2026, 11, 24, 6, 50)
        hp.sambung(e0, t0)
        aturDosis(k, t0)
        hp.ackSemua(t0)
        k.putus()
        ambilDosis(k, t0 + 10 * 60_000) // 07.00, phone away; lifted at 07.00.34
        val sebelum = hp.kejadian.size
        k.detak(t0 + 30 * 60_000)
        assertEquals(sebelum, hp.kejadian.size) // nothing goes out while disconnected
        hp.sambung(e0 + 40 * 60, t0 + 40 * 60_000) // 07.30, back in range
        val dosis = hp.kejadian.last()
        assertEquals(JenisKejadianKotak.DOSE_TAKEN, dosis.jenis)
        assertEquals(e0 + 10 * 60 + 34, dosis.epochDetik)
    }

    @Test fun ringsAtTheDoseTimeUntilThePouchIsTaken() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 6, 59), t0)
        k.tulis(P.CONFIG, P.tulisConfig(ConfigKotak(7, 0, 10, nama = "dari HP")), t0)
        assertEquals(k.nama, P.bacaConfig(k.baca(P.CONFIG, t0)!!)!!.nama) // the box keeps its own name
        k.detak(t0 + 30_000)
        assertFalse(hp.bunyi.contains(PolaBunyi.ALARM))
        k.detak(t0 + 60_000) // 07.00
        assertEquals(KeadaanKotak.ALARM, st(k, t0 + 60_000).keadaan)
        assertTrue(hp.bunyi.contains(PolaBunyi.ALARM))
        hp.ackSemua(t0 + 60_000)
        ambilDosis(k, t0 + 120_000)
        assertTrue(hp.kejadian.last().saatAlarm)
        assertEquals(KeadaanKotak.SIAGA, st(k, t0 + 160_000).keadaan)
        k.detak(t0 + 180_000)
        assertEquals(KeadaanKotak.SIAGA, st(k, t0 + 180_000).keadaan) // not again today
    }

    @Test fun stopsRingingAfterTheAlarmLength() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 7, 0), t0)
        k.tulis(P.CONFIG, P.tulisConfig(ConfigKotak(7, 0, 10)), t0)
        k.detak(t0)
        assertEquals(KeadaanKotak.ALARM, st(k, t0).keadaan)
        k.detak(t0 + 10 * 60_000)
        assertEquals(KeadaanKotak.SIAGA, st(k, t0 + 10 * 60_000).keadaan)
    }

    @Test fun clockMovedIntoTheWindowStillRings() {
        val k = kotakBaru()
        val hp = Hp(k)
        // The phone moves the clock to 07.05 (e.g. demo): inside the alarm time, nothing taken → rings
        hp.sambung(epoch(2026, 11, 24, 6, 0), t0)
        aturDosis(k, t0)
        k.tulis(P.TIME, P.tulisWaktu(epoch(2026, 11, 24, 7, 5), 420), t0 + 1)
        k.detak(t0 + 2)
        assertEquals(KeadaanKotak.ALARM, st(k, t0 + 2).keadaan)
    }

    @Test fun takenEarlyInTheWindowMeansNoRing() {
        val k = kotakBaru()
        val hp = Hp(k)
        // Window opens 05.00 for a 07.00 dose: taken at 06.40, so no ring at 07.00
        hp.sambung(epoch(2026, 11, 24, 6, 40), t0)
        aturDosis(k, t0)
        ambilDosis(k, t0 + 1)
        k.detak(t0 + 20 * 60_000)
        assertEquals(KeadaanKotak.SIAGA, st(k, t0 + 20 * 60_000).keadaan)
        // Next day nothing taken: it rings at 07.00
        k.tulis(P.TIME, P.tulisWaktu(epoch(2026, 11, 25, 7, 0), 420), t0 + 22 * 60_000)
        k.detak(t0 + 22 * 60_000 + 1)
        assertEquals(KeadaanKotak.ALARM, st(k, t0 + 22 * 60_000 + 1).keadaan)
    }

    @Test fun aDemoAlarmEarlierInTheDayDoesNotSilenceTheDoseAlarm() {
        val k = kotakBaru()
        val hp = Hp(k)
        // 01.00, dose at 07.00: demo alarm, stopped
        hp.sambung(epoch(2026, 11, 24, 1, 0), t0)
        aturDosis(k, t0)
        k.tulis(P.COMMAND, byteArrayOf(PerintahKotak.DEMO_ALARM), t0 + 1)
        assertEquals(KeadaanKotak.ALARM, st(k, t0 + 1).keadaan)
        k.tulis(P.COMMAND, byteArrayOf(PerintahKotak.STOP_ALARM), t0 + 2)
        // 07.00 the same day, nothing taken in the window: it rings
        k.tulis(P.TIME, P.tulisWaktu(epoch(2026, 11, 24, 7, 0), 420), t0 + 3)
        k.detak(t0 + 4)
        assertEquals(KeadaanKotak.ALARM, st(k, t0 + 4).keadaan)
    }

    @Test fun aDemoAlarmThatRanOutBeforeAClockJumpDoesNotSilenceTheDoseAlarm() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 1, 0), t0)
        aturDosis(k, t0)
        k.alarmDemo(t0 + 1)
        // The demo clock jumps to 07.00 while the demo alarm (until 01.10) is still on
        k.tulis(P.TIME, P.tulisWaktu(epoch(2026, 11, 24, 7, 0), 420), t0 + 2)
        k.detak(t0 + 3) // the demo alarm ends (at 01.10)
        k.detak(t0 + 4) // the dose alarm starts
        assertEquals(KeadaanKotak.ALARM, st(k, t0 + 4).keadaan)
    }

    @Test fun aPouchTakenDuringAnEarlyDemoAlarmStillLeavesTodaysDose() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 1, 0), t0)
        aturDosis(k, t0)
        k.alarmDemo(t0 + 1)
        assertEquals(HasilSidikJari.DITERIMA, ambilDosis(k, t0 + 2)) // taken at 01.00, before the window
        k.tulis(P.TIME, P.tulisWaktu(epoch(2026, 11, 24, 7, 0), 420), t0 + 60_000)
        k.detak(t0 + 60_001)
        assertEquals(KeadaanKotak.ALARM, st(k, t0 + 60_001).keadaan)
    }

    @Test fun stoppingTheAlarmAfterTheDoseTimeSilencesItForTheDay() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 7, 0), t0)
        aturDosis(k, t0)
        k.detak(t0 + 1)
        assertEquals(KeadaanKotak.ALARM, st(k, t0 + 1).keadaan)
        k.tulis(P.COMMAND, byteArrayOf(PerintahKotak.STOP_ALARM), t0 + 60_000)
        k.detak(t0 + 61_000)
        assertEquals(KeadaanKotak.SIAGA, st(k, t0 + 61_000).keadaan)
    }

    @Test fun commands() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 12, 0), t0)
        hp.ackSemua(t0)
        k.tulis(P.COMMAND, byteArrayOf(PerintahKotak.FIND), t0)
        assertEquals(PolaBunyi.CARI, hp.bunyi.last())
        assertEquals(KeadaanKotak.CARI, P.bacaStatus(k.baca(P.STATUS, t0)!!)!!.keadaan)
        k.tulis(P.COMMAND, byteArrayOf(PerintahKotak.TEST), t0 + 10)
        assertEquals(JenisKejadianKotak.TEST, hp.kejadian.last().jenis)
        hp.ackSemua(t0 + 10)
        k.tulis(P.COMMAND, byteArrayOf(PerintahKotak.DEMO_ALARM), t0 + 20)
        assertEquals(KeadaanKotak.ALARM, P.bacaStatus(k.baca(P.STATUS, t0 + 20)!!)!!.keadaan)
        k.tulis(P.COMMAND, byteArrayOf(PerintahKotak.STOP_ALARM), t0 + 30)
        assertEquals(KeadaanKotak.SIAGA, P.bacaStatus(k.baca(P.STATUS, t0 + 4_000)!!)!!.keadaan)
        assertFalse(k.tulis(P.COMMAND, byteArrayOf(0x7F), t0 + 40))
    }

    @Test fun flashKeepsTheQueueCounterAndDoseTimeOverARestart() {
        val flash = Flash()
        val k = kotakBaru(flash)
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 7, 0), t0)
        k.tulis(P.CONFIG, P.tulisConfig(ConfigKotak(7, 30, 15)), t0)
        k.isiUlang(8, t0)
        k.tulis(P.TIME, P.tulisWaktu(epoch(2026, 11, 24, 7, 35), 420), t0)   // inside the 07.30 window
        k.putus()
        ambilDosis(k, t0 + 1_000)
        val nama = k.nama
        val lagi = KotakSimulasi(flash, Random(99)).apply { hidup(t0 + 5_000) } // reboot
        val hp2 = Hp(lagi)
        hp2.sambung(epoch(2026, 11, 24, 7, 40), t0 + 6_000)
        assertEquals(nama, lagi.nama)
        assertEquals(ConfigKotak(7, 30, 15, nama = nama), P.bacaConfig(lagi.baca(P.CONFIG, t0)!!)!!)
        assertEquals(7, lagi.sisa)
        // today's pouch is still known to be taken after the reboot
        assertEquals(HasilSidikJari.BELUM_WAKTUNYA, lagi.sidikJari(true, t0 + 6_001))
        // BOX_ON (first boot), REFILLED, DOSE_TAKEN, BOX_ON (reboot), in order, with increasing seq
        val seqs = ArrayList<Long>()
        while (true) {
            val e = hp2.kejadian.lastOrNull() ?: break
            if (seqs.lastOrNull() == e.seq) break
            seqs += e.seq
            hp2.ack(e.seq, t0 + 6_000)
        }
        assertEquals(
            listOf(JenisKejadianKotak.BOX_ON, JenisKejadianKotak.REFILLED, JenisKejadianKotak.DOSE_TAKEN, JenisKejadianKotak.BOX_ON),
            hp2.kejadian.map { it.jenis },
        )
        assertEquals(seqs.sorted(), seqs)
    }

    @Test fun statusIsPushedWhenSomethingChanges() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 12, 0), t0)
        hp.ackSemua(t0)
        val n = hp.status.size
        k.detak(t0 + 5_000) // only uptime changed
        assertEquals(n, hp.status.size)
        k.isiUlang(3, t0 + 6_000)
        assertEquals(3, hp.status.last().sisaKantong)
    }
    @Test fun powerCutIsRecordedAndTheBackupBatteryRunsTheBox() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 7, 0), t0)
        aturDosis(k, t0)
        k.isiUlang(5, t0)
        hp.ackSemua(t0)
        k.detak(t0)
        k.listrikPadam(true, t0 + 1)
        val padam = hp.kejadian.last()
        assertEquals(JenisKejadianKotak.POWER, padam.jenis)
        assertEquals(1, padam.nilai)
        hp.ackSemua(t0 + 1)
        k.listrikPadam(true, t0 + 2) // no change, nothing new
        assertEquals(padam.seq, hp.kejadian.last().seq)
        // Still gives the dose on battery.
        assertEquals(HasilSidikJari.DITERIMA, ambilDosis(k, t0 + 10))
        hp.ackSemua(t0 + 40_000)
        // Drains about 1 %/min; LOW_BATTERY once at 20 %.
        var t = t0 + 40_000
        repeat(90) { t += 60_000; k.detak(t); hp.ackSemua(t) }
        assertEquals(1, hp.kejadian.count { it.jenis == JenisKejadianKotak.LOW_BATTERY })
        assertTrue(st(k, t).bateraiLemah)
        assertTrue(st(k, t).bateraiPersen!! >= 5)
        k.listrikPadam(false, t + 1)
        assertEquals(JenisKejadianKotak.POWER, hp.kejadian.last().jenis)
        assertEquals(0, hp.kejadian.last().nilai)
    }

    @Test fun emergencyKnobReleasesAJammedPouch() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 7, 0), t0)
        aturDosis(k, t0)
        k.isiUlang(6, t0)
        hp.ackSemua(t0)
        assertFalse(k.kenopDarurat(t0)) // not jammed: nothing
        k.sidikJari(true, t0 + 1)
        k.tangan(t0 + 2)
        k.macet(t0 + 10_000)
        hp.ackSemua(t0 + 10_000)
        assertTrue(k.kenopDarurat(t0 + 20_000))
        assertEquals(JenisKejadianKotak.MANUAL_RELEASE, hp.kejadian.last().jenis)
        assertEquals(KeadaanKotak.DI_BAKI, st(k, t0 + 20_000).keadaan)
        assertEquals(5, k.sisa)
        hp.ackSemua(t0 + 20_000)
        k.kantongDiambil(t0 + 30_000)
        assertEquals(JenisKejadianKotak.DOSE_TAKEN, hp.kejadian.last().jenis)
    }

    @Test fun enrolTheFingerThenDeleteIt() {
        val k = KotakSimulasi(Flash(), Random(7), terdaftarAwal = false).apply { hidup(t0) }
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 7, 0), t0)
        aturDosis(k, t0)
        k.isiUlang(5, t0)
        hp.ackSemua(t0)
        assertFalse(st(k, t0).sidikJariTerdaftar)
        assertEquals(HasilSidikJari.BELUM_TERDAFTAR, k.sidikJari(true, t0 + 1))
        assertTrue(k.tulis(P.COMMAND, byteArrayOf(PerintahKotak.ENROLL), t0 + 2))
        assertEquals(KeadaanKotak.PENDAFTARAN, st(k, t0 + 2).keadaan)
        assertEquals(HasilSidikJari.TERDAFTAR, k.sidikJari(true, t0 + 3))
        assertEquals(JenisKejadianKotak.FP_ENROLLED, hp.kejadian.last().jenis)
        assertEquals(0, hp.kejadian.last().nilai)
        assertTrue(st(k, t0 + 3).sidikJariTerdaftar)
        assertEquals(KeadaanKotak.SIAGA, st(k, t0 + 3).keadaan)
        assertEquals(HasilSidikJari.DITERIMA, ambilDosis(k, t0 + 10))
        hp.ackSemua(t0 + 50_000)
        // ENROLL that nobody answers ends after a minute.
        k.tulis(P.COMMAND, byteArrayOf(PerintahKotak.ENROLL), t0 + 60_000)
        k.detak(t0 + 121_000)
        assertEquals(KeadaanKotak.SIAGA, st(k, t0 + 121_000).keadaan)
        assertTrue(k.tulis(P.COMMAND, byteArrayOf(PerintahKotak.FP_DELETE), t0 + 122_000))
        assertEquals(1, hp.kejadian.last().nilai)
        assertFalse(st(k, t0 + 122_000).sidikJariTerdaftar)
    }

    @Test fun enrolmentSurvivesARestartAndOldBoxesCountAsEnrolled() {
        val flash = Flash()
        val k = KotakSimulasi(flash, Random(7), terdaftarAwal = false).apply { hidup(t0) }
        assertFalse(k.terdaftar)
        k.sambung()
        k.tulis(P.COMMAND, byteArrayOf(PerintahKotak.ENROLL), t0)
        k.sidikJari(true, t0 + 1)
        val k2 = KotakSimulasi(flash, Random(8), terdaftarAwal = false).apply { hidup(t0 + 10) }
        assertTrue(k2.terdaftar)
        // A flash saved before enrolment existed has no "terdaftar" key.
        val lama = Flash().apply { isi = flash.isi!!.replace(",\"terdaftar\":true", "").replace("\"terdaftar\":true,", "") }
        assertFalse(lama.isi!!.contains("terdaftar"))
        assertTrue(KotakSimulasi(lama, Random(9), terdaftarAwal = false).apply { hidup(t0) }.terdaftar)
    }

    @Test fun travelFillGivesTheApprovedDaysAndDoesNotCountAsTodaysDose() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 7, 0), t0)
        aturDosis(k, t0)
        k.isiUlang(10, t0)
        hp.ackSemua(t0)
        assertFalse(k.tulis(P.COMMAND, byteArrayOf(PerintahKotak.TRAVEL_FILL), t0)) // no day count
        assertFalse(k.tulis(P.COMMAND, byteArrayOf(PerintahKotak.TRAVEL_FILL, 8), t0)) // over 7
        assertTrue(k.tulis(P.COMMAND, byteArrayOf(PerintahKotak.TRAVEL_FILL, 3), t0))
        assertEquals(KeadaanKotak.ISI_BEPERGIAN, st(k, t0).keadaan)
        assertEquals(HasilSidikJari.DITERIMA, k.sidikJari(true, t0 + 1))
        assertTrue(k.tangan(t0 + 2))
        k.kantongTerhitung(t0 + 3_000)
        k.kantongTerhitung(t0 + 6_000)
        assertEquals(KeadaanKotak.MENGELUARKAN, st(k, t0 + 6_000).keadaan)
        assertEquals(1, k.potret(t0 + 6_000).isiBepergian)
        k.kantongTerhitung(t0 + 9_000)
        assertEquals(KeadaanKotak.DI_BAKI, st(k, t0 + 9_000).keadaan)
        k.kantongDiambil(t0 + 20_000)
        val isi = hp.kejadian.last()
        assertEquals(JenisKejadianKotak.TRAVEL_FILLED, isi.jenis)
        assertEquals(3, isi.nilai)
        assertEquals(7, isi.sisaKantong)
        hp.ackSemua(t0 + 20_000)
        // Today's dose is still due and given as usual.
        assertEquals(HasilSidikJari.DITERIMA, ambilDosis(k, t0 + 30_000))
        assertEquals(JenisKejadianKotak.DOSE_TAKEN, hp.kejadian.last().jenis)
    }

    @Test fun travelFillStopsWhenTheCartridgeRunsOut() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 7, 0), t0)
        aturDosis(k, t0)
        k.isiUlang(2, t0)
        hp.ackSemua(t0)
        k.tulis(P.COMMAND, byteArrayOf(PerintahKotak.TRAVEL_FILL, 5), t0)
        k.sidikJari(true, t0 + 1)
        k.tangan(t0 + 2)
        k.kantongTerhitung(t0 + 3_000)
        k.kantongTerhitung(t0 + 6_000)
        assertEquals(KeadaanKotak.DI_BAKI, st(k, t0 + 6_000).keadaan)
        assertEquals(JenisKejadianKotak.CARTRIDGE_EMPTY, hp.kejadian.last().jenis)
        hp.ackSemua(t0 + 6_000)
        k.kantongDiambil(t0 + 10_000)
        assertEquals(JenisKejadianKotak.TRAVEL_FILLED, hp.kejadian.last().jenis)
        assertEquals(2, hp.kejadian.last().nilai)
    }

    @Test fun anUnusedTravelFillLapses() {
        val k = kotakBaru()
        val hp = Hp(k)
        hp.sambung(epoch(2026, 11, 24, 12, 0), t0)
        k.isiUlang(5, t0)
        k.tulis(P.COMMAND, byteArrayOf(PerintahKotak.TRAVEL_FILL, 2), t0)
        k.detak(t0 + 9 * 60_000)
        assertEquals(KeadaanKotak.ISI_BEPERGIAN, st(k, t0 + 9 * 60_000).keadaan)
        k.detak(t0 + 10 * 60_000)
        assertEquals(KeadaanKotak.SIAGA, st(k, t0 + 10 * 60_000).keadaan)
        assertEquals(null, k.potret(t0 + 10 * 60_000).isiBepergian)
    }
}
