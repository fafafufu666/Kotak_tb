package com.fallbracelet.ui.pasien

import android.annotation.SuppressLint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.webkit.WebViewAssetLoader
import com.fallbracelet.kotak
import com.fallbracelet.kotak.DispenserVirtual

/**
 * The virtual dispenser on this same tablet: the relay's page (relay/web/dispenser.html and its
 * aset/, copied into the APK's assets at build time) in a WebView. The page talks to
 * [DispenserVirtual] through the `TuntasApk` JavaScript object instead of the relay, so no laptop
 * or WiFi is needed. The brain stays the simulated box (KotakSimulasi) in this app.
 */
class DispenserLokalActivity : ComponentActivity() {
    private lateinit var web: WebView
    private val utama = Handler(Looper.getMainLooper())
    private val virtual: DispenserVirtual get() = kotak.virtual

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // https://appassets.androidplatform.net/dispenser/... -> assets/dispenser/..., so the page's
        // absolute paths (/dispenser/aset/three.module.min.js, model.bin) work unchanged.
        // The handler gets the path WITHOUT its registered prefix, so it is registered at "/":
        // registered at "/dispenser/" it would look for assets/dispenser.html and fail
        // (net::ERR_INVALID_RESPONSE, seen on the tablet 06-12-2026).
        val pemuat = WebViewAssetLoader.Builder()
            .addPathHandler("/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        web = WebView(this)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            // The page plays the box's buzzer with Web Audio without waiting for a tap.
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                pemuat.shouldInterceptRequest(request.url)

            // Only the page's own origin opens in here.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.url.host != WebViewAssetLoader.DEFAULT_DOMAIN
        }
        web.addJavascriptInterface(Jembatan(), "TuntasApk")
        setContentView(web)
        web.loadUrl("https://${WebViewAssetLoader.DEFAULT_DOMAIN}/dispenser/dispenser.html")
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
        virtual.pasangLokal { jenis, json -> utama.post { kirim(jenis, json) } }
    }

    override fun onPause() {
        // Closed or in the background: the buzzer goes back to the tablet's speaker.
        virtual.pasangLokal(null)
        web.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    private fun kirim(jenis: String, json: String) {
        if (isFinishing || isDestroyed) return
        // json is a JSON object from org.json: a valid JavaScript expression as it is.
        web.evaluateJavascript("window.dariApk && window.dariApk('$jenis', $json)", null)
    }

    /** What the page calls; runs on the WebView's own thread. */
    private inner class Jembatan {
        /** The page has loaded: who the patient is and the box's state now. */
        @JavascriptInterface
        fun siap(): String = org.json.JSONObject()
            .put("nama", "")
            .put("keadaan", virtual.keadaanLokal())
            .toString()

        /** One sensor word (the firmware's serial commands); returns the id that comes back in "hasil". */
        @JavascriptInterface
        fun sensor(perintah: String): Long = virtual.sensorLokal(perintah)

        @JavascriptInterface
        fun tutup() { utama.post { finish() } }
    }
}
