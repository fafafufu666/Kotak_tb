package com.fallbracelet.caregiver

import com.fallbracelet.adherence.CatatanHari
import com.fallbracelet.data.EskalasiEntity
import com.fallbracelet.data.JenisKejadian
import com.fallbracelet.data.KejadianPasien
import com.fallbracelet.data.PutusanIzin
import com.fallbracelet.data.SumberKejadian
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/*
 * "Simulasi PMO" (demo mode only): the PMO's dashboard shown on the patient's own tablet, built
 * from this phone's records instead of the relay, so a one-tablet demo can show what the PMO
 * sees. The same fields the relay would carry (see PasienManager.sinkronPmo and ringkasanJson),
 * read into the PMO screen's own types. Plain Kotlin, unit tested.
 */
object SimulasiPmo {
    /** Days in the 7-day row, as the daily summary sends them. */
    const val HARI_RINGKASAN = 7

    /**
     * Ids of the PMO screen: an ESKALASI has no local number, so its missed date is the id,
     * as a negative number (-(epochDay + 1)); complaints and travel requests keep their row id.
     */
    fun idEskalasi(tanggal: LocalDate): Long = -(tanggal.toEpochDay() + 1)

    /** The missed date behind an ESKALASI id, or null for a complaint or travel request. */
    fun tanggalEskalasi(id: Long): LocalDate? = if (id < 0) LocalDate.ofEpochDay(-id - 1) else null

    fun pasien(
        nama: String,
        sekarang: Long,
        hariIni: LocalDate,
        hariKe: Int,
        totalHari: Int,
        bepergianSampai: LocalDate?,
        semuaHari: List<CatatanHari>,
        eskalasi: List<EskalasiEntity>,
        kejadian: List<KejadianPasien>,
        adaKeluhan: Boolean,
        pesanEskalasi: String,
        pesanKeluhan: String,
        zona: ZoneId,
    ): PasienPmo {
        val kabar = eskalasi.filter { it.kirim }.map { kabarEskalasi(it, adaKeluhan, pesanEskalasi) } +
            kejadian.filter { it.jenis == JenisKejadian.KELUHAN.name || it.jenis == JenisKejadian.IZIN_BEPERGIAN.name }
                .map { kabarPermintaan(it, bepergianSampai, pesanKeluhan, zona) }
        return PasienPmo(
            id = 0,
            nama = nama,
            offline = false,
            lastHeartbeat = sekarang,
            ringkasan = RingkasanPmo(
                tanggal = hariIni, demo = true, hariKe = hariKe, totalHari = totalHari,
                at = sekarang, bepergianSampai = bepergianSampai,
            ),
            hari = semuaHari.takeLast(HARI_RINGKASAN).map { HariPmo(it.tanggal, it.status.name) },
            kabar = PasienPmo.urutkan(kabar),
        )
    }

    private fun kabarEskalasi(e: EskalasiEntity, adaKeluhan: Boolean, pesan: String) = KabarPmo(
        id = idEskalasi(LocalDate.parse(e.tanggal)),
        wearerId = 0,
        type = KabarPmo.ESKALASI,
        message = pesan,
        receivedAt = e.dibuatPada,
        ackedBy = e.dilihatOleh,
        ackedAt = e.dilihatPada,
        escalations = 0,
        demo = true,
        detail = DetailEskalasi(
            tanggal = LocalDate.parse(e.tanggal),
            hariKe = e.hariKe,
            terlewatBerturut = e.terlewatBerturut,
            terakhirDibuka = e.terakhirDibuka,
            hariRawan = e.hariRawan,
            adaKeluhan = adaKeluhan,
        ),
    )

    private fun kabarPermintaan(e: KejadianPasien, bepergianSampai: LocalDate?, pesanKeluhan: String, zona: ZoneId): KabarPmo {
        val izin = e.jenis == JenisKejadian.IZIN_BEPERGIAN.name
        return KabarPmo(
            id = e.id,
            wearerId = 0,
            type = if (izin) KabarPmo.IZIN_BEPERGIAN else KabarPmo.KELUHAN,
            message = if (izin) "Pasien meminta izin mengisi wadah bepergian untuk ${e.nilai} hari." else pesanKeluhan,
            receivedAt = e.waktu,
            ackedBy = e.putusanOleh,
            ackedAt = e.putusanPada,
            escalations = 0,
            demo = true,
            detail = DetailEskalasi(
                tanggal = Instant.ofEpochMilli(e.waktu).atZone(zona).toLocalDate(),
                hariKe = null,
                terlewatBerturut = null,
                terakhirDibuka = null,
                hariRawan = false,
                hari = if (izin) e.nilai else null,
                sampai = if (izin) bepergianSampai else null,
                dariKotak = !izin && e.sumber != SumberKejadian.PASIEN.name,
            ),
            setuju = if (izin) e.putusan?.let { it == PutusanIzin.SETUJU.name } else null,
        )
    }
}
