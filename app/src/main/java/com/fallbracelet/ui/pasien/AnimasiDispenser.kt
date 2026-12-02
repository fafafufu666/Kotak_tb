package com.fallbracelet.ui.pasien

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A point in the dispenser's side view, mm: y (front is negative), z (up). */
data class Titik(val y: Double, val z: Double)

/**
 * The motion of `hardware/dispenser/animate.py` (one dose from the side), as plain Kotlin. The
 * demo page's [SimulasiKotak] picks the moment [t] (seconds on the script's timeline) for each of
 * its phases. Sizes come from the exported model (`assets/dispenser_samping.json`, "ukuran").
 */
class AnimasiDispenser(private val ukuran: Map<String, Double>) {
    private fun u(k: String) = ukuran[k] ?: error("ukuran $k tidak ada")

    val pouchD = u("POUCH_D")
    val pouchT = u("POUCH_T")
    val tebal = 5.0                                   // pouch thickness as drawn
    val jarak = pouchT + 0.2                          // pitch of the stack
    val z0 = u("Z_SHELF") + 0.8                       // bottom of the lowest pouch
    val yBelakang0 = u("SHAFT_Y0") + 1 + pouchD       // back edge of a pouch in the stack
    private val pivot = Titik(u("ALC_BACK_Y"), u("Z_SHELF"))
    val zBaki = u("Z_TRAY") - 1.5 + 0.3
    private val rollerR = u("ROLLER_R") + 0.75
    private val jarakGeser = yBelakang0 - 21.0
    private val sudutJungkit = Math.toRadians(55.0)
    private val ycMendarat = -20.0
    private val beamY = u("BEAM_Y")
    private val beamZ = u("BEAM_Z")

    /** Roller angle, radians counterclockwise: it turns while it feeds. */
    fun sudutRoller(t: Double) = halus(fase(t, GESER)) * jarakGeser / rollerR

    /** How far the stack has dropped (one pitch once the pouch has gone). */
    fun turun(t: Double) = halus(fase(t, TURUN)) * jarak

    /** The pouch is across the IR beam (it counts the falling pouch). */
    fun sinarTerputus(kantong: List<Titik>): Boolean {
        val ys = kantong.map { it.y }
        val zs = kantong.map { it.z }
        return ys.min() - 2 < beamY && beamY < ys.max() + 2 && zs.min() - 2 < beamZ && beamZ < zs.max() + 2
    }

    /** The hand held under the sensor: from out of view ([p] = 0) to resting in the alcove (1). */
    fun tanganDiam(p: Double): Titik = Titik(-140 + (TANGAN_DIAM.y + 140) * halus(p), TANGAN_DIAM.z)

    /** Corners of the dispensed pouch: slides out, tips over the edge, falls, is carried away. */
    fun kantong(t: Double): List<Titik> {
        val w = pouchD
        val geser = halus(fase(t, GESER)) * jarakGeser
        val cy0 = yBelakang0 - w / 2 - geser
        val cz0 = z0 + tebal / 2
        if (t < JUNGKIT.first) return persegi(cy0, cz0, w, tebal, 0.0)
        val f = fase(t, JUNGKIT)
        val a = halus(f) * sudutJungkit
        val vy = cy0 - halus(f) * 8.0 - pivot.y
        val vz = cz0 - pivot.z
        val cy1 = pivot.y + vy * cos(a) - vz * sin(a)
        val cz1 = pivot.z + vy * sin(a) + vz * cos(a)
        if (t < JATUH.first) return persegi(cy1, cz1, w, tebal, a)
        val j = fase(t, JATUH)
        val cy2 = cy1 + (ycMendarat - cy1) * halus(j)
        val cz2 = cz1 + (zBaki + tebal / 2 - cz1) * j * j
        val a2 = sudutJungkit * (1 - halus(j))
        if (t < AMBIL.second + 0.2) return persegi(cy2, cz2, w, tebal, a2)
        val h = tangan(t)!!
        return persegi(h.y - 20, h.z + 6 + tebal / 2, w, tebal, 0.0)
    }

    /** Fingertip of the open hand, palm up; null when it is out of view. */
    fun tangan(t: Double): Titik? {
        if (t < 2.0) return null
        val diam = TANGAN_DIAM
        val raih = Titik(-8.0, zBaki + 1.0)
        return when {
            t < 2.9 -> halus(fase(t, 2.0 to 2.9)).let { Titik(-140 + (diam.y + 140) * it, diam.z) }
            t < AMBIL.first -> diam
            t < AMBIL.second -> halus(fase(t, AMBIL)).let { Titik(diam.y + (raih.y - diam.y) * it, diam.z + (raih.z - diam.z) * it) }
            t < PERGI.first -> Titik(raih.y, raih.z + 10 * halus(fase(t, AMBIL.second to PERGI.first)))
            else -> Titik(raih.y - 150 * halus(fase(t, PERGI)), raih.z + 10)
        }
    }

    /** Outline of the hand from the side: forearm, palm, fingers. */
    fun bentukTangan(ujung: Titik): List<Titik> = listOf(
        -160.0 to -4.0, -70.0 to -6.0, -40.0 to -7.0, -8.0 to -5.0, 0.0 to -2.0, 1.0 to 1.0, -6.0 to 3.0,
        -36.0 to 4.0, -44.0 to 10.0, -52.0 to 9.0, -58.0 to 6.0, -70.0 to 9.0, -160.0 to 9.0,
    ).map { (dy, dz) -> Titik(ujung.y + dy, ujung.z + dz) }

    private fun persegi(cy: Double, cz: Double, w: Double, h: Double, a: Double): List<Titik> {
        val c = cos(a)
        val s = sin(a)
        return listOf(-w / 2 to -h / 2, w / 2 to -h / 2, w / 2 to h / 2, -w / 2 to h / 2)
            .map { (x, z) -> Titik(cy + x * c - z * s, cz + x * s + z * c) }
    }

    companion object {
        val TANGAN_DIAM = Titik(-48.0, 48.0)
        val GESER = 3.2 to 5.2     // roller drags the pouch out
        val JUNGKIT = 5.2 to 5.8   // tips over the edge
        val JATUH = 5.8 to 6.3     // falls to the tray
        val TURUN = 5.4 to 6.4     // stack drops one place
        val AMBIL = 7.4 to 8.2     // hand moves to the pouch
        val PERGI = 8.4 to 9.6     // hand leaves with it

        fun halus(t: Double): Double = min(max(t, 0.0), 1.0).let { it * it * (3 - 2 * it) }
        fun fase(t: Double, r: Pair<Double, Double>) = min(max((t - r.first) / (r.second - r.first), 0.0), 1.0)
    }
}
