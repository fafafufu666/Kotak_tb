package com.fallbracelet.ui.pasien

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.fallbracelet.R
import com.fallbracelet.data.JenisKejadian
import com.fallbracelet.data.KejadianPasien
import com.fallbracelet.data.PutusanIzin
import com.fallbracelet.data.SumberKejadian

/** What a stored box event, complaint or travel request says in Riwayat. */
@Composable
fun teksCatatan(k: KejadianPasien): String {
    val n = k.nilai ?: 0
    val dasar = when (k.jenis) {
        JenisKejadian.SIDIK_JARI_DITOLAK.name -> stringResource(R.string.catatan_sidik_jari_ditolak)
        JenisKejadian.MACET.name -> stringResource(R.string.catatan_macet)
        JenisKejadian.KENOP_DARURAT.name -> stringResource(R.string.catatan_kenop)
        JenisKejadian.KARTRID_KOSONG.name -> stringResource(R.string.catatan_kartrid_kosong)
        JenisKejadian.ISI_ULANG.name -> stringResource(R.string.catatan_isi_ulang, n)
        JenisKejadian.LISTRIK_PADAM.name -> stringResource(R.string.catatan_listrik_padam)
        JenisKejadian.LISTRIK_PULIH.name -> stringResource(R.string.catatan_listrik_pulih)
        JenisKejadian.BATERAI_LEMAH.name -> stringResource(R.string.catatan_baterai_lemah)
        JenisKejadian.SIDIK_JARI_TERDAFTAR.name -> stringResource(R.string.catatan_terdaftar)
        JenisKejadian.SIDIK_JARI_DIHAPUS.name -> stringResource(R.string.catatan_dihapus)
        JenisKejadian.WADAH_BEPERGIAN.name -> stringResource(R.string.catatan_wadah, n)
        JenisKejadian.KELUHAN.name -> stringResource(
            if (k.sumber == SumberKejadian.PASIEN.name) R.string.catatan_keluhan_aplikasi else R.string.catatan_keluhan_kotak,
        )
        JenisKejadian.IZIN_BEPERGIAN.name -> stringResource(R.string.catatan_izin, n)
        else -> k.jenis
    }
    val adaBaterai = k.jenis in setOf(JenisKejadian.LISTRIK_PADAM.name, JenisKejadian.LISTRIK_PULIH.name, JenisKejadian.BATERAI_LEMAH.name)
    return if (adaBaterai && k.nilai != null) stringResource(R.string.catatan_baterai, dasar, n) else dasar
}

/** The PMO side of a complaint or travel request; null for the other records. */
@Composable
fun teksPmoCatatan(k: KejadianPasien): String? {
    if (k.jenis !in JenisKejadian.KE_PMO) return null
    val oleh = k.putusanOleh
    return when {
        oleh != null && k.putusan == PutusanIzin.SETUJU.name -> stringResource(R.string.catatan_pmo_setuju, oleh)
        oleh != null && k.putusan == PutusanIzin.TOLAK.name -> stringResource(R.string.catatan_pmo_tolak, oleh)
        oleh != null -> stringResource(R.string.catatan_pmo_dilihat, oleh)
        k.terkirimPada != null -> stringResource(R.string.catatan_pmo_terkirim)
        else -> stringResource(R.string.catatan_pmo_menunggu)
    }
}

/** Events worth a warning colour in Riwayat. */
fun catatanPenting(k: KejadianPasien): Boolean = k.jenis in setOf(
    JenisKejadian.MACET.name, JenisKejadian.KARTRID_KOSONG.name, JenisKejadian.LISTRIK_PADAM.name,
    JenisKejadian.BATERAI_LEMAH.name, JenisKejadian.KELUHAN.name, JenisKejadian.SIDIK_JARI_DITOLAK.name,
)
