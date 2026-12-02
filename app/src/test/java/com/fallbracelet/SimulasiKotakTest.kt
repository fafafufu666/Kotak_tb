package com.fallbracelet

import com.fallbracelet.ui.pasien.EfekSim
import com.fallbracelet.ui.pasien.FaseSim
import com.fallbracelet.ui.pasien.JenisPeringatan
import com.fallbracelet.ui.pasien.SimulasiKotak
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimulasiKotakTest {
    /** Runs the clock in 50 ms steps and collects what the app is asked to do. */
    private fun SimulasiKotak.jalan(detik: Double): List<EfekSim> {
        val efek = ArrayList<EfekSim>()
        var t = 0.0
        while (t < detik - 1e-9) { efek += detak(0.05); t += 0.05 }
        return efek
    }

    private fun SimulasiKotak.jenis() = peringatan.map { it.jenis }

    private fun keBaki(s: SimulasiKotak) {
        assertEquals(listOf(EfekSim.JAM_MINUM), s.jamMinum())
        s.sidikJari(true)
        s.setTangan(true)
        assertEquals(FaseSim.MENGELUARKAN, s.fase)
        s.jalan(SimulasiKotak.LAMA_KELUAR + 0.1)
        assertEquals(FaseSim.DI_BAKI, s.fase)
    }

    @Test fun oneDoseFromDoseTimeToRecorded() {
        val s = SimulasiKotak(sisaAwal = 10)
        keBaki(s)
        assertEquals(9, s.sisa)
        s.ambil()
        val efek = s.jalan(SimulasiKotak.LAMA_AMBIL + 0.1)
        assertEquals(listOf(EfekSim.CATAT_DIMINUM), efek)
        assertEquals(FaseSim.SIAGA, s.fase)
        assertFalse(s.tangan)
        assertTrue(JenisPeringatan.KANTONG_KELUAR in s.jenis())
        assertEquals(JenisPeringatan.DIAMBIL, s.peringatan.first().jenis)   // newest first
    }

    @Test fun handFirstThenFingerprintAlsoDispenses() {
        val s = SimulasiKotak()
        s.jamMinum()
        s.setTangan(true)
        assertEquals(FaseSim.ALARM, s.fase)          // nothing without the fingerprint
        s.sidikJari(true)
        assertEquals(FaseSim.MENGELUARKAN, s.fase)
    }

    @Test fun wrongFingerprintIsRefusedThenTheBoxWaitsAgain() {
        val s = SimulasiKotak()
        s.jamMinum()
        s.setTangan(true)
        s.sidikJari(false)
        assertEquals(FaseSim.DITOLAK, s.fase)
        assertEquals(JenisPeringatan.SIDIK_JARI_DITOLAK, s.peringatan.first().jenis)
        s.jalan(SimulasiKotak.LAMA_DITOLAK + 0.1)
        assertEquals(FaseSim.ALARM, s.fase)
        assertEquals(SimulasiKotak.SISA_AWAL, s.sisa)   // nothing came out
    }

    @Test fun pouchLeftOnTheTrayIsRemindedOnce() {
        val s = SimulasiKotak()
        keBaki(s)
        s.jalan(SimulasiKotak.BATAS_DI_BAKI * 3)
        assertEquals(1, s.jenis().count { it == JenisPeringatan.BELUM_DIAMBIL })
        assertEquals(FaseSim.DI_BAKI, s.fase)
    }

    @Test fun jamStopsTheFeedAndClearingItTriesAgain() {
        val s = SimulasiKotak(sisaAwal = 5)
        s.setAkanMacet(true)
        s.jamMinum(); s.sidikJari(true); s.setTangan(true)
        s.jalan(SimulasiKotak.LAMA_KELUAR + 1)
        assertEquals(FaseSim.MACET, s.fase)
        assertTrue(JenisPeringatan.MACET in s.jenis())
        assertFalse(JenisPeringatan.KANTONG_KELUAR in s.jenis())
        s.atasiMacet()                                   // the hand is still there: feeds again
        assertEquals(FaseSim.MENGELUARKAN, s.fase)
        assertEquals(4, s.sisa)
        s.jalan(SimulasiKotak.LAMA_KELUAR + 0.1)
        assertEquals(FaseSim.DI_BAKI, s.fase)
    }

    @Test fun lowAndEmptyCartridge() {
        val s = SimulasiKotak(sisaAwal = 1)
        keBaki(s)
        assertEquals(0, s.sisa)
        assertTrue(JenisPeringatan.KARTRID_KOSONG in s.jenis())
        s.ambil(); s.jalan(SimulasiKotak.LAMA_AMBIL + 0.1)
        // next dose: verified, hand held out, but nothing to give
        s.jamMinum(); s.sidikJari(true); s.setTangan(true)
        assertEquals(FaseSim.SIAP, s.fase)
        assertEquals(JenisPeringatan.KARTRID_KOSONG, s.peringatan.first().jenis)
        s.isiUlang()
        assertEquals(FaseSim.MENGELUARKAN, s.fase)       // refilled while waiting: it feeds
        assertEquals(SimulasiKotak.KAPASITAS - 1, s.sisa)

        val t = SimulasiKotak(sisaAwal = SimulasiKotak.BATAS_MENIPIS + 1)
        keBaki(t)
        assertEquals("3", t.peringatan.first { it.jenis == JenisPeringatan.KARTRID_MENIPIS }.nilai)
    }

    @Test fun skippingTheDoseAsksTheAppToMoveToMissed() {
        val s = SimulasiKotak()
        assertTrue(s.lewati().isEmpty())                 // not at dose time
        s.jamMinum()
        assertEquals(listOf(EfekSim.LEWATI_DOSIS), s.lewati())
        assertEquals(FaseSim.TERLEWAT, s.fase)
        assertTrue(s.bisaJamMinum)                       // next dose can start
    }

    @Test fun controlsOutOfTurnDoNothing() {
        val s = SimulasiKotak()
        s.sidikJari(true); s.ambil(); s.atasiMacet()
        assertEquals(FaseSim.SIAGA, s.fase)
        s.jamMinum()
        assertTrue(s.jamMinum().isEmpty())               // already ringing
    }

    @Test fun complaintAndPowerCutAreAlerts() {
        val s = SimulasiKotak()
        s.keluhan()
        s.setListrikPadam(true)
        s.setListrikPadam(true)                          // no duplicate
        s.setListrikPadam(false)
        assertEquals(listOf(JenisPeringatan.LISTRIK_KEMBALI, JenisPeringatan.LISTRIK_PADAM, JenisPeringatan.KELUHAN), s.jenis())
    }
}
