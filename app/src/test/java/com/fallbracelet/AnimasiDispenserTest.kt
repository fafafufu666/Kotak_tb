package com.fallbracelet

import com.fallbracelet.ui.pasien.AnimasiDispenser
import com.fallbracelet.ui.pasien.ModelSamping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AnimasiDispenserTest {
    private val model = ModelSamping.baca(File("src/main/assets/${ModelSamping.ASET}").readText())
    private val a = AnimasiDispenser(model.ukuran)
    private val u = model.ukuran
    private fun waktu(langkah: Int = 1100) = (0..langkah).map { it * 11.0 / langkah }

    @Test fun assetHasTheBoxParts() {
        val nama = model.bagian.map { it.first }.toSet()
        assertEquals(setOf("bottom", "base", "middle", "column", "deck", "lid"), nama)
        assertTrue(model.bagian.all { (_, polis) -> polis.isNotEmpty() && polis.all { it.size >= 3 } })
    }

    @Test fun pouchStartsUnderTheStackOnTheShelf() {
        val k = a.kantong(0.0)
        assertEquals(u.getValue("SHAFT_Y0") + 1, k.minOf { it.y }, 1e-9)
        assertEquals(u.getValue("Z_SHELF") + 0.8, k.minOf { it.z }, 1e-9)
    }

    @Test fun pouchLandsFlatOnTheTrayInsideTheAlcove() {
        val k = a.kantong(7.0)
        assertEquals(a.zBaki, k.minOf { it.z }, 1e-6)
        assertEquals(a.tebal, k.maxOf { it.z } - k.minOf { it.z }, 1e-6)
        assertTrue(k.minOf { it.y } > u.getValue("FRONT_Y"))
        assertTrue(k.maxOf { it.y } < u.getValue("ALC_BACK_Y"))
    }

    @Test fun pouchStaysUnderTheGateWhileItSlides() {
        // the shaft's front wall starts GATE_H (POUCH_T + 1.5) above the shelf
        waktu().filter { it < AnimasiDispenser.JUNGKIT.first }.forEach { t ->
            assertTrue(a.kantong(t).maxOf { it.z } < u.getValue("Z_SHELF") + u.getValue("POUCH_T") + 1.5)
        }
    }

    @Test fun beamIsBrokenOnlyWhileThePouchFalls() {
        val putus = waktu().filter { it < AnimasiDispenser.AMBIL.first && a.sinarTerputus(a.kantong(it)) }
        assertTrue(putus.isNotEmpty())
        assertTrue(putus.all { it >= AnimasiDispenser.JUNGKIT.first && it <= AnimasiDispenser.JATUH.second })
    }

    @Test fun stackDropsOnePlaceAfterThePouchHasGone() {
        assertEquals(0.0, a.turun(5.0), 1e-9)
        assertEquals(a.jarak, a.turun(7.0), 1e-9)
    }

    @Test fun handComesInRestsAndLeavesWithThePouch() {
        assertTrue(a.tanganDiam(0.0).y < u.getValue("FRONT_Y"))                 // out of view
        assertEquals(AnimasiDispenser.TANGAN_DIAM, a.tanganDiam(1.0))           // in the alcove
        val akhir = AnimasiDispenser.PERGI.second
        assertTrue(a.tangan(akhir)!!.y < u.getValue("FRONT_Y"))
        assertTrue(a.kantong(akhir).maxOf { it.y } < u.getValue("FRONT_Y"))    // carried out of the box
    }
}
