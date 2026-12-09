package com.fallbracelet

import com.fallbracelet.adherence.CatatanHari
import com.fallbracelet.adherence.JadwalDosis
import com.fallbracelet.adherence.StatusDosis
import com.fallbracelet.caregiver.JenisSel
import com.fallbracelet.caregiver.SimulasiPmo
import com.fallbracelet.caregiver.TampilanPmo
import com.fallbracelet.data.EskalasiEntity
import com.fallbracelet.data.JenisKejadian
import com.fallbracelet.data.KejadianPasien
import com.fallbracelet.data.PutusanIzin
import com.fallbracelet.data.SumberKejadian
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** "Simulasi PMO": the PMO's dashboard built from the patient tablet's own records. */
class SimulasiPmoTest {
    private val zona = ZoneId.of("Asia/Jakarta")
    private val hariIni = LocalDate.of(2026, 12, 9)
    private val sekarang = hariIni.atTime(9, 0).atZone(zona).toInstant().toEpochMilli()

    private fun hari(tanggal: LocalDate, status: StatusDosis): CatatanHari {
        val jam = tanggal.atTime(7, 0).atZone(zona).toInstant()
        return CatatanHari(
            tanggal, 1, LocalTime.of(7, 0),
            JadwalDosis(tanggal, jam.minusSeconds(7200), jam, jam.plusSeconds(3600), jam.plusSeconds(14400)),
            status, null,
        )
    }

    private fun eskalasi(tanggal: LocalDate, kirim: Boolean = true, oleh: String? = null) = EskalasiEntity(
        kunci = "demo-x/$tanggal", tanggal = tanggal.toString(), perangkat = "demo-x", demo = true,
        dibuatPada = sekarang - 1000, hariKe = 57, terlewatBerturut = 2, terakhirDibuka = null, hariRawan = true,
        kirim = kirim, terkirimPada = null, idRelay = null,
        dilihatOleh = oleh, dilihatPada = oleh?.let { sekarang },
    )

    private fun pasien(
        semuaHari: List<CatatanHari> = emptyList(),
        esk: List<EskalasiEntity> = emptyList(),
        kejadian: List<KejadianPasien> = emptyList(),
        bepergianSampai: LocalDate? = null,
    ) = SimulasiPmo.pasien(
        nama = "Ani", sekarang = sekarang, hariIni = hariIni, hariKe = 58, totalHari = 168,
        bepergianSampai = bepergianSampai, semuaHari = semuaHari, eskalasi = esk, kejadian = kejadian,
        adaKeluhan = false, pesanEskalasi = "Coba sapa", pesanKeluhan = "Ada keluhan", zona = zona,
    )

    @Test
    fun idsRoundTripAndNeverCollideWithRowIds() {
        val t = LocalDate.of(1970, 1, 1)
        assertTrue(SimulasiPmo.idEskalasi(t) < 0)
        assertEquals(t, SimulasiPmo.tanggalEskalasi(SimulasiPmo.idEskalasi(t)))
        assertEquals(hariIni, SimulasiPmo.tanggalEskalasi(SimulasiPmo.idEskalasi(hariIni)))
        assertNull(SimulasiPmo.tanggalEskalasi(5))
    }

    @Test
    fun sentEscalationsBecomeUnseenAlerts() {
        val kemarin = hariIni.minusDays(1)
        val p = pasien(esk = listOf(eskalasi(kemarin.minusDays(1), kirim = false), eskalasi(kemarin)))
        assertEquals("Ani", p.nama)
        assertEquals(1, p.eskalasi.size)
        val e = p.belumDilihat.single()
        assertEquals(SimulasiPmo.idEskalasi(kemarin), e.id)
        assertEquals(2, e.detail!!.terlewatBerturut)
        assertTrue(e.detail!!.hariRawan)
        assertNull(e.detail!!.terakhirDibuka)
        assertEquals("Coba sapa", e.message)
        assertTrue(TampilanPmo.perluBerdering(e, p, sekarang))
    }

    @Test
    fun seenEscalationShowsWhoSawIt() {
        val p = pasien(esk = listOf(eskalasi(hariIni.minusDays(1), oleh = "PMO (demo)")))
        assertTrue(p.belumDilihat.isEmpty())
        assertEquals("PMO (demo)", p.eskalasi.single().ackedBy)
    }

    @Test
    fun summaryIsTodayInDemoWithTheLastSevenDays() {
        val hariList = (9 downTo 0).map { hari(hariIni.minusDays(it.toLong()), if (it in 1..2) StatusDosis.TERLEWAT else StatusDosis.DIMINUM_KOTAK) }
        val p = pasien(semuaHari = hariList)
        val r = p.ringkasan!!
        assertEquals(hariIni, r.tanggal)
        assertTrue(r.demo)
        assertEquals(58, r.hariKe)
        assertEquals(168, r.totalHari)
        assertEquals(7, p.hari.size)
        val minggu = TampilanPmo.minggu(p)!!
        assertEquals(listOf("✓", "✓", "✓", "✓", "✗", "✗", "✓"), minggu.map { it.simbol })
        assertEquals(JenisSel.BURUK, minggu[4].jenis)
    }

    @Test
    fun complaintsAndTravelRequests() {
        val waktu = sekarang - 60_000
        val keluhan = KejadianPasien(id = 3, jenis = JenisKejadian.KELUHAN.name, waktu = waktu, diterimaPada = waktu,
            sumber = SumberKejadian.KOTAK.name, demo = true)
        val izin = KejadianPasien(id = 4, jenis = JenisKejadian.IZIN_BEPERGIAN.name, waktu = waktu - 1, diterimaPada = waktu,
            sumber = SumberKejadian.PASIEN.name, demo = true, nilai = 3,
            putusan = PutusanIzin.TOLAK.name, putusanOleh = "PMO (demo)", putusanPada = sekarang)
        val lain = KejadianPasien(id = 5, jenis = JenisKejadian.entries.first { it != JenisKejadian.KELUHAN && it != JenisKejadian.IZIN_BEPERGIAN }.name,
            waktu = waktu, diterimaPada = waktu, sumber = SumberKejadian.KOTAK.name, demo = true)
        val p = pasien(kejadian = listOf(keluhan, izin, lain), bepergianSampai = hariIni.plusDays(2))
        assertEquals(listOf(3L, 4L), p.permintaan.map { it.id })
        val k = p.permintaan[0]
        assertTrue(k.keluhan)
        assertFalse(k.dilihat)
        assertTrue(k.detail!!.dariKotak)
        assertEquals("Ada keluhan", k.message)
        val i = p.permintaan[1]
        assertTrue(i.izin)
        assertEquals(false, i.setuju)
        assertEquals(3, i.detail!!.hari)
        assertEquals(hariIni.plusDays(2), i.detail!!.sampai)
        assertTrue(p.eskalasi.isEmpty())
    }
}
