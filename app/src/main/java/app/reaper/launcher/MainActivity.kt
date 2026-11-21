package app.reaper.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * The whole launcher is one full-screen WebView showing assets/index.html.
 * Kotlin only does the phone-level work (app list, launching, battery, torch, notifications...).
 * The page is served from the fake host https://launcher.local so it can use localStorage
 * and load app icons from https://launcher.local/icon/<package>. No real network is used.
 */
class MainActivity : Activity() {

    companion object {
        const val HOST = "launcher.local"
        private const val REQ_PICK_IMAGE = 41

        @Volatile
        var instance: MainActivity? = null
    }

    lateinit var web: WebView

    @Volatile
    var torchOn = false

    private var hideStatus = true
    private var hideNav = false
    private var lastInsetsJs = ""
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private val iconCache = ConcurrentHashMap<String, ByteArray>()

    private val pkgReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val p = intent?.data?.schemeSpecificPart
            if (p != null) {
                iconCache.remove("i:$p")
                iconCache.remove("m:$p")
            }
            js("window.onAppsChanged&&onAppsChanged()")
        }
    }

    fun js(code: String) {
        runOnUiThread {
            if (::web.isInitialized) web.evaluateJavascript(code, null)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        instance = this
        WindowCompat.setDecorFitsSystemWindows(window, false)

        web = WebView(this)
        web.setBackgroundColor(Color.TRANSPARENT)
        web.overScrollMode = View.OVER_SCROLL_NEVER
        web.isVerticalScrollBarEnabled = false
        web.isHorizontalScrollBarEnabled = false
        web.isHapticFeedbackEnabled = false
        web.setOnLongClickListener { true }
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setSupportZoom(false)
            builtInZoomControls = false
            textZoom = 100
        }
        web.addJavascriptInterface(Bridge(this), "Native")

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val u = request?.url ?: return null
                if (u.host != HOST) return notFound()
                val path = u.path ?: "/"
                return when {
                    path.startsWith("/icon/") -> iconResponse(path.removePrefix("/icon/"), false)
                    path.startsWith("/mono/") -> iconResponse(path.removePrefix("/mono/"), true)
                    else -> assetResponse(path)
                }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                return request?.url?.host != HOST
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (lastInsetsJs.isNotEmpty()) js(lastInsetsJs)
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                fileCb?.onReceiveValue(null)
                fileCb = filePathCallback
                val i = Intent(Intent.ACTION_GET_CONTENT)
                i.addCategory(Intent.CATEGORY_OPENABLE)
                i.type = "image/*"
                try {
                    startActivityForResult(Intent.createChooser(i, "Wallpaper"), REQ_PICK_IMAGE)
                } catch (e: Exception) {
                    fileCb?.onReceiveValue(null)
                    fileCb = null
                }
                return true
            }
        }

        setContentView(web)

        ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { _, ins ->
            val bars = ins.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = if (Build.VERSION.SDK_INT >= 30)
                ins.getInsets(WindowInsetsCompat.Type.ime()).bottom else 0
            val d = resources.displayMetrics.density
            fun f(v: Int) = String.format(Locale.US, "%.1f", v / d)
            lastInsetsJs = "window.setInsets&&setInsets(${f(bars.top)},${f(bars.bottom)},${f(ime)})"
            js(lastInsetsJs)
            ins
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, pkgReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        try {
            val cm = getSystemService(CameraManager::class.java)
            cm.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                    torchOn = enabled
                }
            }, null)
        } catch (e: Exception) {
            // no flashlight: ignore
        }

        web.loadUrl("https://$HOST/index.html")
    }

    override fun onResume() {
        super.onResume()
        applyBars()
        js("window.onResume&&onResume()")
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyBars()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Intent.ACTION_MAIN) js("window.onHome&&onHome()")
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // A launcher never closes. The page decides what "back" means.
        js("window.onBack&&onBack()")
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_IMAGE) {
            fileCb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
            fileCb = null
        }
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(pkgReceiver)
        } catch (e: Exception) {
            // already gone
        }
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun setBars(status: Boolean, nav: Boolean) {
        hideStatus = status
        hideNav = nav
        runOnUiThread { applyBars() }
    }

    private fun applyBars() {
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hideStatus) c.hide(WindowInsetsCompat.Type.statusBars())
        else c.show(WindowInsetsCompat.Type.statusBars())
        if (hideNav) c.hide(WindowInsetsCompat.Type.navigationBars())
        else c.show(WindowInsetsCompat.Type.navigationBars())
    }

    // ---------- serving the page and app icons ----------

    private fun notFound() = WebResourceResponse(
        "text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0))
    )

    private fun assetResponse(path: String): WebResourceResponse {
        val name = path.trimStart('/').ifEmpty { "index.html" }
        if (name.contains("..")) return notFound()
        return try {
            val mime = when (name.substringAfterLast('.', "")) {
                "html" -> "text/html"
                "js" -> "text/javascript"
                "css" -> "text/css"
                "json" -> "application/json"
                "png" -> "image/png"
                "svg" -> "image/svg+xml"
                else -> "application/octet-stream"
            }
            WebResourceResponse(mime, "utf-8", assets.open(name))
        } catch (e: Exception) {
            notFound()
        }
    }

    private fun iconResponse(pkg: String, mono: Boolean): WebResourceResponse {
        val b = iconBytes(pkg, mono) ?: return notFound()
        return WebResourceResponse("image/png", null, 200, "OK", emptyMap(), ByteArrayInputStream(b))
    }

    private fun iconBytes(pkg: String, mono: Boolean): ByteArray? {
        val key = (if (mono) "m:" else "i:") + pkg
        iconCache[key]?.let { return it }
        return try {
            val d = packageManager.getApplicationIcon(pkg)
            val size = 192
            val bmp: Bitmap = if (mono) {
                var layer: Drawable? = null
                if (d is AdaptiveIconDrawable) {
                    if (Build.VERSION.SDK_INT >= 33) layer = d.monochrome
                    if (layer == null) layer = d.foreground
                }
                if (layer != null) layerBitmap(layer, size) else fullBitmap(d, size)
            } else {
                fullBitmap(d, size)
            }
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            val bytes = out.toByteArray()
            iconCache[key] = bytes
            bytes
        } catch (e: Exception) {
            null
        }
    }

    private fun fullBitmap(d: Drawable, size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val dd = d.constantState?.newDrawable()?.mutate() ?: d
        dd.setBounds(0, 0, size, size)
        dd.draw(c)
        return bmp
    }

    /** Draws one adaptive-icon layer, cropped to the visible 72dp of its 108dp canvas. */
    private fun layerBitmap(layer: Drawable, size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val o = (size * 18f / 72f).toInt()
        val dd = layer.constantState?.newDrawable()?.mutate() ?: layer
        dd.setBounds(-o, -o, size + o, size + o)
        dd.draw(c)
        return bmp
    }
}
