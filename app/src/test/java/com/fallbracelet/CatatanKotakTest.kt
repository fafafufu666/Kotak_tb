package com.fallbracelet

import com.fallbracelet.data.JenisKejadian
import com.fallbracelet.kotak.JenisKejadianKotak
import com.fallbracelet.kotak.KejadianKotak
import com.fallbracelet.kotak.KotakManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Every box event that isn't a dose is stored for Riwayat under its own kind (protocol v4). */
class CatatanKotakTest {
    private fun e(jenis: JenisKejadianKotak, nilai: Int = 0, baterai: Int? = 80) =
        KejadianKotak(seq = 1, jenis = jenis, bateraiPersen = baterai, epochDetik = 0, nilai = nilai)

    @Test fun eachBoxEventHasAKind() {
        assertEquals(JenisKejadian.SIDIK_JARI_DITOLAK to null, KotakManager.jenisCatatan(e(JenisKejadianKotak.FP_REJECTED)))
        assertEquals(JenisKejadian.MACET to null, KotakManager.jenisCatatan(e(JenisKejadianKotak.JAM)))
        assertEquals(JenisKejadian.KENOP_DARURAT to null, KotakManager.jenisCatatan(e(JenisKejadianKotak.MANUAL_RELEASE)))
        assertEquals(JenisKejadian.KARTRID_KOSONG to null, KotakManager.jenisCatatan(e(JenisKejadianKotak.CARTRIDGE_EMPTY)))
        assertEquals(JenisKejadian.ISI_ULANG to 15, KotakManager.jenisCatatan(e(JenisKejadianKotak.REFILLED, 15)))
        assertEquals(JenisKejadian.KELUHAN to null, KotakManager.jenisCatatan(e(JenisKejadianKotak.COMPLAINT)))
        assertEquals(JenisKejadian.LISTRIK_PADAM to 80, KotakManager.jenisCatatan(e(JenisKejadianKotak.POWER, 1)))
        assertEquals(JenisKejadian.LISTRIK_PULIH to 80, KotakManager.jenisCatatan(e(JenisKejadianKotak.POWER, 0)))
        assertEquals(JenisKejadian.BATERAI_LEMAH to 19, KotakManager.jenisCatatan(e(JenisKejadianKotak.LOW_BATTERY, baterai = 19)))
        assertEquals(JenisKejadian.SIDIK_JARI_TERDAFTAR to null, KotakManager.jenisCatatan(e(JenisKejadianKotak.FP_ENROLLED, 0)))
        assertEquals(JenisKejadian.SIDIK_JARI_DIHAPUS to null, KotakManager.jenisCatatan(e(JenisKejadianKotak.FP_ENROLLED, 1)))
        assertEquals(JenisKejadian.WADAH_BEPERGIAN to 3, KotakManager.jenisCatatan(e(JenisKejadianKotak.TRAVEL_FILLED, 3)))
        // The dose has its own path; TEST and BOX_ON aren't kept.
        listOf(JenisKejadianKotak.DOSE_TAKEN, JenisKejadianKotak.TEST, JenisKejadianKotak.BOX_ON, JenisKejadianKotak.TIDAK_DIKENAL)
            .forEach { assertNull(it.name, KotakManager.jenisCatatan(e(it))) }
    }

    @Test fun onlyComplaintsAndTravelRequestsGoToThePmo() {
        assertEquals(setOf("KELUHAN", "IZIN_BEPERGIAN"), JenisKejadian.KE_PMO)
    }
}
