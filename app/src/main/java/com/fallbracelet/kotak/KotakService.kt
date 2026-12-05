package com.fallbracelet.kotak

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.fallbracelet.R
import com.fallbracelet.ble.LinkState
import com.fallbracelet.caregiver.ForegroundStartGate
import com.fallbracelet.kotak
import com.fallbracelet.ui.MainActivity
import kotlinx.coroutines.launch

/**
 * Keeps the app process, and so the BLE link to the real box, alive in the background while a
 * box is paired in patient mode (PRD 2: an opening shows in the app within 5 s while the phone is
 * near). The box keeps its events in flash meanwhile, so nothing is lost if Android stops us.
 *
 * Also runs while the virtual dispenser is on (the simulated box, with a web page as its body):
 * then the simulated firmware and the relay stream live in this process, so it holds a partial
 * wake lock and a WiFi lock to keep both going with the screen off. Android and Xiaomi's battery
 * saver can still stop the app; the demo guide lists the settings that prevent it.
 */
class KotakService : LifecycleService() {
    private var started = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onDestroy() {
        super.onDestroy()
        kunci(false)
        NotificationManagerCompat.from(this).cancel(ID)
    }

    /** Hold or release the CPU and WiFi locks for the virtual dispenser. */
    @Suppress("DEPRECATION", "WakelockTimeout")
    private fun kunci(tahan: Boolean) {
        if (tahan) {
            if (wakeLock == null) wakeLock = runCatching {
                getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Tuntas:dispenserVirtual").apply { acquire() }
            }.onFailure { Log.w(TAG, "no wake lock", it) }.getOrNull()
            if (wifiLock == null) wifiLock = runCatching {
                applicationContext.getSystemService(WifiManager::class.java)
                    .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Tuntas:dispenserVirtual").apply { acquire() }
            }.onFailure { Log.w(TAG, "no WiFi lock", it) }.getOrNull()
        } else {
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
            wifiLock?.let { if (it.isHeld) it.release() }
            wifiLock = null
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val requested = intent != null
        try {
            ServiceCompat.startForeground(
                this, ID, notifikasi(this, LinkState.CONNECTING, kotak.virtualDipakai),
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0,
            )
        } catch (e: Exception) {
            // No Bluetooth permission yet, or Android won't start us from the background.
            Log.w(TAG, "Could not start in foreground", e)
            if (requested) gate.onStartFinished()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (requested && gate.onStartFinished()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!started) {
            started = true
            lifecycleScope.launch {
                kotlinx.coroutines.flow.combine(kotak.tautan.link, kotak.virtual.aktif) { l, v -> l to v }.collect { (l, v) ->
                    val maya = v && kotak.virtualDipakai
                    kunci(maya)
                    @Suppress("MissingPermission")
                    runCatching { NotificationManagerCompat.from(this@KotakService).notify(ID, notifikasi(this@KotakService, l, maya)) }
                }
            }
        }
        return START_STICKY
    }

    companion object {
        private const val TAG = "KotakService"
        private const val ID = 400_100
        private const val SALURAN = "kotak"
        private val gate = ForegroundStartGate()

        /** The quiet channel for the "connected to the box" notification. */
        fun buatSaluran(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(SALURAN, context.getString(R.string.saluran_kotak), NotificationManager.IMPORTANCE_LOW).apply {
                    description = context.getString(R.string.saluran_kotak_isi)
                    setShowBadge(false)
                },
            )
        }

        private fun notifikasi(context: Context, l: LinkState, virtual: Boolean = false) =
            NotificationCompat.Builder(context, SALURAN)
                .setSmallIcon(R.drawable.ic_stat_bracelet)
                .setContentTitle(context.getString(R.string.app_name))
                .setContentText(
                    context.getString(
                        when {
                            virtual -> R.string.layanan_kotak_virtual
                            l == LinkState.CONNECTED -> R.string.layanan_kotak_terhubung
                            else -> R.string.layanan_kotak_mencari
                        },
                    ),
                )
                .setOngoing(true)
                .setSilent(true)
                .setContentIntent(
                    PendingIntent.getActivity(
                        context, ID, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                )
                .build()

        fun start(context: Context) {
            gate.onStartRequested()
            runCatching { ContextCompat.startForegroundService(context, Intent(context, KotakService::class.java)) }
                .onFailure {
                    Log.w(TAG, "start failed", it)
                    gate.onStartFinished()
                }
        }

        fun stop(context: Context) {
            if (gate.onStopRequested()) context.stopService(Intent(context, KotakService::class.java))
        }
    }
}
