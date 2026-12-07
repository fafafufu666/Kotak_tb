package com.fallbracelet

import com.fallbracelet.kotak.ConfigKotak
import com.fallbracelet.kotak.JenisKejadianKotak
import com.fallbracelet.kotak.KeadaanKotak
import com.fallbracelet.kotak.KejadianKotak
import com.fallbracelet.kotak.KotakProtokol
import com.fallbracelet.kotak.PerintahKotak
import com.fallbracelet.kotak.StatusKotak
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Protocol v4 byte layouts (PROTOCOL.md), and the Kotlin mirror against firmware/kotak_obat/ble_protocol.h. */
class KotakProtokolTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test fun statusFromTheBox() {
        // ON_TRAY, no battery, 9 pouches left, clock set + config set + on battery, 3 waiting, uptime 3600 s
        val s = KotakProtokol.bacaStatus(bytes(5, 0xFF, 0, 0, 9, 0b1101, 3, 0, 0x10, 0x0E, 0, 0))!!
        assertEquals(KeadaanKotak.DI_BAKI, s.keadaan)
        assertNull(s.bateraiPersen)
        assertEquals(9, s.sisaKantong)
        assertTrue(s.jamDisetel && s.configDisetel && s.pakaiBaterai && !s.bateraiLemah)
        assertNull(KotakProtokol.bacaStatus(bytes(0, 0xFF, 0, 0, 0xFF, 0, 0, 0, 0, 0, 0, 0))!!.sisaKantong) // not counted yet
        assertEquals(3, s.antrean)
        assertEquals(3600L, s.uptimeDetik)
    }

    @Test fun eventFromTheBox() {
        // seq 0xFFFFFFFE (unsigned), DOSE_TAKEN, no battery, epoch 0x68FC8360, 300 s on the tray,
        // during the alarm, 11 pouches left
        val e = KotakProtokol.bacaKejadian(bytes(0xFE, 0xFF, 0xFF, 0xFF, 1, 0xFF, 0x60, 0x83, 0xFC, 0x68, 0x2C, 0x01, 1, 11, 0, 0))!!
        assertEquals(0xFFFFFFFEL, e.seq)
        assertEquals(JenisKejadianKotak.DOSE_TAKEN, e.jenis)
        assertNull(e.bateraiPersen)
        assertEquals(0x68FC8360L, e.epochDetik)
        assertEquals(300, e.nilai)
        assertTrue(e.saatAlarm)
        assertEquals(11, e.sisaKantong)
    }

    @Test fun boxSideAndPhoneSideAgree() {
        val st = StatusKotak(KeadaanKotak.MACET, 76, 3950, 4, jamDisetel = true, bateraiLemah = true, configDisetel = false, pakaiBaterai = true, antrean = 513, uptimeDetik = 99_999)
        assertEquals(st, KotakProtokol.bacaStatus(KotakProtokol.buatStatus(st)))
        val e = KejadianKotak(4_000_000_000L, JenisKejadianKotak.REFILLED, null, 1_795_400_000, nilai = 15, sisaKantong = 15)
        assertEquals(e, KotakProtokol.bacaKejadian(KotakProtokol.buatKejadian(e)))
        val c = ConfigKotak(jam = 7, menit = 30, durasiAlarmMenit = 10, jendelaAwalMenit = 120, nama = "Kotak-1A2B")
        assertEquals(c, KotakProtokol.bacaConfig(KotakProtokol.tulisConfig(c)))
        assertEquals(42L, KotakProtokol.bacaAck(KotakProtokol.tulisAck(42)))
        assertEquals(1_795_400_000L to 420, KotakProtokol.bacaWaktu(KotakProtokol.tulisWaktu(1_795_400_000, 420)))
    }

    @Test fun configLimits() {
        val unset = KotakProtokol.bacaConfig(KotakProtokol.buatConfig(ConfigKotak(jam = null, menit = 0, durasiAlarmMenit = 0)))!!
        assertNull(unset.jam)
        assertEquals(1, unset.durasiAlarmMenit)
        assertEquals(60, KotakProtokol.bacaConfig(KotakProtokol.buatConfig(ConfigKotak(7, 0, 200)))!!.durasiAlarmMenit)
        val panjang = ConfigKotak(7, 0, 10, nama = "ÉÉÉÉÉÉÉÉÉÉ") // 20 bytes in UTF-8, the field holds 19
        assertEquals("ÉÉÉÉÉÉÉÉÉ", KotakProtokol.bacaConfig(KotakProtokol.buatConfig(panjang))!!.nama)
        assertEquals(255, KotakProtokol.bacaConfig(KotakProtokol.buatConfig(ConfigKotak(7, 0, 10, jendelaAwalMenit = 999)))!!.jendelaAwalMenit)
    }

    @Test fun shortPacketsAreRejected() {
        assertNull(KotakProtokol.bacaStatus(ByteArray(11)))
        assertNull(KotakProtokol.bacaKejadian(ByteArray(15)))
        assertNull(KotakProtokol.bacaConfig(ByteArray(23)))
        assertNull(KotakProtokol.bacaWaktu(ByteArray(5)))
        assertFalse(KotakProtokol.tulisAck(1).size != 4)
    }

    /** The firmware header and this mirror must say the same thing. */
    @Test fun matchesTheFirmwareHeader() {
        val h = header().readText()
        fun def(name: String): String = Regex("#define\\s+$name\\s+(\\S+)").find(h)?.groupValues?.get(1) ?: error("$name missing")
        fun num(name: String): Int = def(name).let { if (it.startsWith("0x")) it.drop(2).toInt(16) else it.toInt() }
        assertEquals(KotakProtokol.VERSI, num("PROTOCOL_VERSION"))
        assertEquals("\"${KotakProtokol.AWALAN_NAMA}\"", def("DEVICE_NAME_PREFIX"))
        mapOf("UUID_SERVICE" to KotakProtokol.LAYANAN, "UUID_STATUS" to KotakProtokol.STATUS, "UUID_EVENT" to KotakProtokol.EVENT,
            "UUID_EVENT_ACK" to KotakProtokol.EVENT_ACK, "UUID_TIME" to KotakProtokol.TIME, "UUID_CONFIG" to KotakProtokol.CONFIG,
            "UUID_COMMAND" to KotakProtokol.COMMAND).forEach { (n, u) -> assertEquals(n, "\"$u\"", def(n)) }
        assertEquals(KotakProtokol.UKURAN_STATUS, num("STATUS_SIZE"))
        assertEquals(KotakProtokol.UKURAN_EVENT, num("EVENT_SIZE"))
        assertEquals(KotakProtokol.UKURAN_ACK, num("EVENT_ACK_SIZE"))
        assertEquals(KotakProtokol.UKURAN_TIME, num("TIME_SIZE"))
        assertEquals(KotakProtokol.UKURAN_CONFIG, num("CONFIG_SIZE"))
        assertEquals(KotakProtokol.BYTE_NAMA, num("NAME_BYTES"))
        assertEquals(KotakProtokol.TANPA_BATERAI, num("BATTERY_NONE"))
        assertEquals(KotakProtokol.JAM_BELUM_DISETEL, num("DOSE_HOUR_UNSET"))
        assertEquals(KotakProtokol.FLAG_JAM_DISETEL, num("FLAG_CLOCK_SET"))
        assertEquals(KotakProtokol.FLAG_BATERAI_LEMAH, num("FLAG_LOW_BATT"))
        assertEquals(KotakProtokol.FLAG_CONFIG_DISETEL, num("FLAG_CONFIG_SET"))
        assertEquals(KotakProtokol.FLAG_PAKAI_BATERAI, num("FLAG_ON_BATTERY"))
        assertEquals(KotakProtokol.FLAG_SIDIK_JARI_TERDAFTAR, num("FLAG_FP_ENROLLED"))
        assertEquals(KotakProtokol.BEPERGIAN_HARI_MAKS, num("TRAVEL_DAYS_MAX"))
        assertEquals(KotakProtokol.KANTONG_TIDAK_DIKETAHUI, num("POUCHES_UNKNOWN"))
        assertEquals(KotakProtokol.ALARM_MENIT_MIN, num("ALARM_MIN_MIN"))
        assertEquals(KotakProtokol.ALARM_MENIT_MAKS, num("ALARM_MIN_MAX"))
        assertEquals(KeadaanKotak.SIAGA.kode, num("STATE_IDLE"))
        assertEquals(KeadaanKotak.ALARM.kode, num("STATE_ALARM"))
        assertEquals(KeadaanKotak.CARI.kode, num("STATE_FIND"))
        assertEquals(KeadaanKotak.SIAP.kode, num("STATE_READY"))
        assertEquals(KeadaanKotak.MENGELUARKAN.kode, num("STATE_DISPENSING"))
        assertEquals(KeadaanKotak.DI_BAKI.kode, num("STATE_ON_TRAY"))
        assertEquals(KeadaanKotak.MACET.kode, num("STATE_JAM"))
        assertEquals(KeadaanKotak.PENDAFTARAN.kode, num("STATE_ENROLL"))
        assertEquals(KeadaanKotak.ISI_BEPERGIAN.kode, num("STATE_TRAVEL"))
        mapOf(
            "EVT_DOSE_TAKEN" to JenisKejadianKotak.DOSE_TAKEN, "EVT_FP_REJECTED" to JenisKejadianKotak.FP_REJECTED,
            "EVT_BOX_ON" to JenisKejadianKotak.BOX_ON, "EVT_LOW_BATTERY" to JenisKejadianKotak.LOW_BATTERY,
            "EVT_TEST" to JenisKejadianKotak.TEST, "EVT_JAM" to JenisKejadianKotak.JAM, "EVT_REFILLED" to JenisKejadianKotak.REFILLED,
            "EVT_COMPLAINT" to JenisKejadianKotak.COMPLAINT, "EVT_CARTRIDGE_EMPTY" to JenisKejadianKotak.CARTRIDGE_EMPTY,
            "EVT_POWER" to JenisKejadianKotak.POWER, "EVT_MANUAL_RELEASE" to JenisKejadianKotak.MANUAL_RELEASE,
            "EVT_FP_ENROLLED" to JenisKejadianKotak.FP_ENROLLED, "EVT_TRAVEL_FILLED" to JenisKejadianKotak.TRAVEL_FILLED,
        ).forEach { (n, j) -> assertEquals(n, j.kode, num(n)) }
        assertTrue("the old lid events are gone", "EVT_LID" !in h)
        assertEquals(PerintahKotak.FIND.toInt(), num("CMD_FIND"))
        assertEquals(PerintahKotak.TEST.toInt(), num("CMD_TEST"))
        assertEquals(PerintahKotak.DEMO_ALARM.toInt(), num("CMD_DEMO_ALARM"))
        assertEquals(PerintahKotak.STOP_ALARM.toInt(), num("CMD_STOP_ALARM"))
        assertEquals(PerintahKotak.ENROLL.toInt(), num("CMD_ENROLL"))
        assertEquals(PerintahKotak.TRAVEL_FILL.toInt(), num("CMD_TRAVEL_FILL"))
        assertEquals(PerintahKotak.FP_DELETE.toInt(), num("CMD_FP_DELETE"))
    }

    private fun header(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val f = File(dir, "firmware/kotak_obat/ble_protocol.h")
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("firmware/kotak_obat/ble_protocol.h not found")
    }
}
