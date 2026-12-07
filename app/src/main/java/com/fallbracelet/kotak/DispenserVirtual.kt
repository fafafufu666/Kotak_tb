package com.fallbracelet.kotak

import android.content.SharedPreferences
import android.util.Log
import com.fallbracelet.data.AppSettings
import com.fallbracelet.relay.RelayClient
import com.fallbracelet.relay.RelayException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** How far the virtual dispenser's link has got, for Pengaturan and the banner. */
data class KeadaanVirtual(
    /** The relay stream to this app is open. */
    val relayTersambung: Boolean = false,
    /** A page has been paired with this patient. */
    val dipasangkan: Boolean = false,
    /** The paired page is open now. */
    val halamanTersambung: Boolean = false,
    /** Why it isn't connected, in the user's words; null when fine. */
    val masalah: String? = null,
)

data class KodeVirtual(val kode: String, val sampaiMs: Long)

/**
 * The relay link of the virtual dispenser (relay/dispenser.mjs). While [aktif] and a relay is set
 * up, it keeps the app's stream open (sensor words from the page go to [jembatan]) and sends the
 * box's state to the page on every change and every few seconds. [keadaanSekarang] builds the
 * state; [hasilTerakhir] is the last sensor's result, carried in it.
 */
class DispenserVirtual(
    private val scope: CoroutineScope,
    private val prefs: SharedPreferences,
    private val hp: StateFlow<AppSettings>,
    private val jembatan: JembatanVirtual,
    private val keadaanSekarang: (hasil: Triple<Long, String, HasilSensor>?) -> JSONObject,
) {
    private val _aktif = MutableStateFlow(prefs.getBoolean(KUNCI_AKTIF, false))
    /** The patient app uses the virtual dispenser (only with the simulated box). */
    val aktif: StateFlow<Boolean> = _aktif.asStateFlow()

    private val _keadaan = MutableStateFlow(KeadaanVirtual())
    val keadaan: StateFlow<KeadaanVirtual> = _keadaan.asStateFlow()

    private val _kode = MutableStateFlow<KodeVirtual?>(null)
    val kode: StateFlow<KodeVirtual?> = _kode.asStateFlow()

    @Volatile private var hasil: Triple<Long, String, HasilSensor>? = null
    /** Send the state to the relay page now (cleared by [kirimTerus]). */
    @Volatile private var kirimSegera = false
    /** Send the state to the in-app page now (cleared by [kirimLokalTerus]); a flag of its own, so the
     *  relay loop, or its absence, can't make the in-app page get the state on every check. */
    @Volatile private var kirimSegeraLokal = false
    @Volatile private var bunyiTertunda: String? = null

    /**
     * The page inside this app (DispenserLokalActivity, a WebView with the same page from the APK's
     * assets): while it is set, the state and the buzzer go to it directly, with no relay or WiFi.
     */
    @Volatile private var lokal: ((jenis: String, json: String) -> Unit)? = null
    private var idLokal = 0L

    /** The in-app page is open (true) or closed (false); [kirim] gets "keadaan"/"bunyi" and a JSON object. */
    fun pasangLokal(kirim: ((jenis: String, json: String) -> Unit)?) {
        lokal = kirim
        segarkan()
    }

    /** A sensor word from the in-app page; returns its id, which comes back in the state's "hasil". */
    @Synchronized
    fun sensorLokal(perintah: String): Long {
        val id = ++idLokal
        val h = jembatan.jalankan(perintah, System.currentTimeMillis())
        Log.i(TAG, "sensor (lokal) $id '$perintah' -> $h")
        hasil = Triple(id, perintah, h)
        segarkan()
        return id
    }

    /** The state for the in-app page when it opens. */
    fun keadaanLokal(): JSONObject = keadaanSekarang(hasil)

    fun mulai() {
        scope.launch { kirimLokalTerus() }
        scope.launch {
            combine(_aktif, hp) { a, s -> if (a && s.relayUrl.isNotBlank() && s.wearerToken != null) s.relayUrl to s.wearerToken else null }
                .distinctUntilChanged()
                .collectLatest { r ->
                    if (r == null) {
                        _keadaan.value = KeadaanVirtual(masalah = if (_aktif.value) MASALAH_RELAY else null)
                        return@collectLatest
                    }
                    val (url, token) = r
                    val kirim = scope.launch { kirimTerus(url, token) }
                    try { dengarTerus(url, token) } finally { kirim.cancel() }
                }
        }
    }

    fun setAktif(ya: Boolean) {
        prefs.edit().putBoolean(KUNCI_AKTIF, ya).apply()
        _aktif.value = ya
        if (!ya) _kode.value = null
    }

    /** A pairing code for the page (valid 10 minutes). */
    suspend fun mintaKode(): KodeVirtual? = try {
        val r = klien()?.post("/v1/dispenser/kode") ?: return null
        KodeVirtual(r.getString("code"), r.getLong("expiresAt")).also { _kode.value = it }
    } catch (e: RelayException) {
        _keadaan.value = _keadaan.value.copy(masalah = MASALAH_RELAY)
        null
    }

    /** Forget the paired page. */
    suspend fun lepas() {
        runCatching { klien()?.delete("/v1/dispenser") }
        _kode.value = null
    }

    /** The simulated buzzer: played on the page, which is the dispenser's body. */
    fun bunyi(pola: PolaBunyi) {
        val l = lokal
        if (l != null) {
            l("bunyi", JSONObject().put("pola", pola.name).toString())
            return
        }
        bunyiTertunda = pola.name
        kirimSegera = true
    }

    /** True when a page is open and plays the box's sounds, so the phone stays quiet. */
    val halamanBersuara: Boolean get() = lokal != null || (_aktif.value && _keadaan.value.halamanTersambung)

    fun segarkan() {
        kirimSegera = true
        kirimSegeraLokal = true
    }

    private fun klien(): RelayClient? {
        val s = hp.value
        val t = s.wearerToken ?: return null
        if (s.relayUrl.isBlank()) return null
        return RelayClient(s.relayUrl, t)
    }

    /** The app's stream from the relay, reopened with a back-off whenever it drops. */
    private suspend fun dengarTerus(url: String, token: String) {
        var jeda = 1_000L
        while (scope.isActive) {
            try {
                bacaAliran(url, token)
                jeda = 1_000L
            } catch (e: Exception) {
                Log.w(TAG, "stream dropped: ${e.message}")
                _keadaan.value = _keadaan.value.copy(relayTersambung = false, halamanTersambung = false, masalah = MASALAH_RELAY)
            }
            delay(jeda)
            jeda = (jeda * 2).coerceAtMost(15_000L)
        }
    }

    private suspend fun bacaAliran(url: String, token: String) = withContext(Dispatchers.IO) {
        val c = RelayClient(url, token).open("/v1/dispenser/apk-stream")
        c.connectTimeout = 10_000
        c.readTimeout = 60_000 // the relay sends a keepalive every 25 s
        c.setRequestProperty("Accept", "text/event-stream")
        try {
            if (c.responseCode != 200) throw RelayException(c.responseCode, "HTTP ${c.responseCode}")
            val reader = c.inputStream.bufferedReader()
            var jenis = "message"
            val data = StringBuilder()
            while (true) {
                val baris = reader.readLine() ?: break
                when {
                    baris.isEmpty() -> {
                        if (data.isNotEmpty()) tangani(jenis, JSONObject(data.toString()))
                        jenis = "message"; data.clear()
                    }
                    baris.startsWith("event:") -> jenis = baris.substringAfter(':').trim()
                    baris.startsWith("data:") -> data.append(baris.substringAfter(':').trim())
                }
            }
        } finally {
            c.disconnect()
        }
    }

    private fun tangani(jenis: String, d: JSONObject) {
        when (jenis) {
            "hello" -> _keadaan.value = KeadaanVirtual(
                relayTersambung = true, dipasangkan = d.optBoolean("dipasangkan"), halamanTersambung = d.optBoolean("halamanTersambung"),
            )
            "halaman" -> _keadaan.value = _keadaan.value.copy(
                dipasangkan = d.optBoolean("dipasangkan"), halamanTersambung = d.optBoolean("tersambung"),
            ).also { if (d.optBoolean("dipasangkan")) _kode.value = null }
            "sensor" -> {
                val perintah = d.optString("perintah")
                val h = jembatan.jalankan(perintah, System.currentTimeMillis())
                Log.i(TAG, "sensor ${d.optLong("id")} '$perintah' -> $h")
                hasil = Triple(d.optLong("id"), perintah, h)
            }
        }
        segarkan()
    }

    /** State to the in-app page, the same way as [kirimTerus] does to the relay. */
    private suspend fun kirimLokalTerus() {
        var terakhir: String? = null
        var terakhirMs = 0L
        var tadi: ((String, String) -> Unit)? = null
        while (scope.isActive) {
            val l = lokal
            if (l !== tadi) { terakhir = null; tadi = l }
            if (l != null) {
                val j = keadaanSekarang(hasil)
                val kunci = JembatanVirtual.tanpaJam(j)
                val sekarang = System.currentTimeMillis()
                if (kirimSegeraLokal || kunci != terakhir || sekarang - terakhirMs >= LOKAL_ULANG_MS) {
                    kirimSegeraLokal = false
                    terakhir = kunci
                    terakhirMs = sekarang
                    l("keadaan", j.toString())
                }
            }
            delay(PERIKSA_MS)
        }
    }

    /** State to the page: at once on a change, otherwise every [ULANG_MS] so a reopened page catches up. */
    private suspend fun kirimTerus(url: String, token: String) {
        val klien = RelayClient(url, token)
        var terakhir: String? = null
        var terakhirMs = 0L
        while (scope.isActive) {
            val j = keadaanSekarang(hasil)
            val kunci = JembatanVirtual.tanpaJam(j)
            val sekarang = System.currentTimeMillis()
            val pola = bunyiTertunda
            if (pola != null || kirimSegera || kunci != terakhir || sekarang - terakhirMs >= ULANG_MS) {
                kirimSegera = false
                bunyiTertunda = null
                val badan = JSONObject().put("keadaan", j)
                if (pola != null) badan.put("bunyi", pola)
                try {
                    val r = klien.post("/v1/dispenser/keadaan", badan)
                    terakhir = kunci
                    terakhirMs = sekarang
                    _keadaan.value = _keadaan.value.copy(
                        dipasangkan = r.optBoolean("dipasangkan"), halamanTersambung = r.optBoolean("halamanTersambung"),
                        masalah = if (_keadaan.value.relayTersambung) null else _keadaan.value.masalah,
                    )
                } catch (e: RelayException) {
                    Log.w(TAG, "state not sent: ${e.message}")
                }
            }
            delay(PERIKSA_MS)
        }
    }

    private companion object {
        const val TAG = "DispenserVirtual"
        const val KUNCI_AKTIF = "virtual_aktif"
        const val PERIKSA_MS = 250L
        const val ULANG_MS = 5_000L
        /** The in-app page's clocks tick every second. */
        const val LOKAL_ULANG_MS = 1_000L
        const val MASALAH_RELAY = "relay"
    }
}
