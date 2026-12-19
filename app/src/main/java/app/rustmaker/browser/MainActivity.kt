// RustBrowser untuk Android.
//
// Pasangan dari src/bin/browser.rs versi desktop (WebView2):
// shell browser.html dimuat di WebView atas, situs eksternal dimuat
// top-level di WebView kedua di bawah toolbar (bukan iframe), supaya
// situs yang menolak embed seperti Google tetap bisa dibuka.
//
// Protokol IPC dari browser.html:
//   window.ipc.postMessage("rust-maker-load:<tabId>|<url>|<top>|<w>|<h>")
//   window.ipc.postMessage("rust-maker-hide:<top>|<w>|<h>")
//   window.ipc.postMessage("rust-maker-close-tab:<tabId>")
//   window.ipc.postMessage("rust-maker-back" | "rust-maker-forward" |
//                         "rust-maker-reload" | "rust-maker-stop")
// Setiap tab memiliki WebView sendiri (tabWebViews); riwayat asli WebView
// adalah sumber kebenaran untuk halaman eksternal. Host membalas lewat
// __hostNav(tabId,url,canBack,canFwd), __hostTitle, __hostFavicon,
// __hostLoading, dan __hostDownload* di shell.

package app.rustmaker.browser

import android.Manifest
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.MediaStore
import android.util.Base64
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewFeature
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject
import org.json.JSONTokener

class MainActivity : ComponentActivity() {

    private lateinit var rootLayout: FrameLayout
    private lateinit var shellWebView: WebView
    private lateinit var contentWebView: WebView

    private var externalActive = false
    private var externalTopCss = 87.0
    // Tinggi tab strip + toolbar (baseline). Konten eksternal selalu
    // mulai tepat di bawah toolbar lewat margin atas tetap ini,
    // terpisah dari tinggi shell yang membesar sementara (overlay)
    // saat menu/panel terbuka — jadi halaman tidak terpotong di atas
    // dan tidak bergeser saat panel dibuka/ditutup.
    private var toolbarTopCss = 87.0
    private var density = 1f
    private var mobileUserAgent = ""
    private var desktopMode = false
    private var lastExternalUrl = ""

    // WebView per tab: tabId (dari shell) -> WebView. Tab 0 adalah WebView
    // placeholder dari layout XML (dipakai popup/default). Maks. 6 WebView
    // hidup; yang paling lama tidak dipakai dihancurkan (halaman akan
    // dimuat ulang dari URL terakhir saat tab dibuka lagi).
    private val tabWebViews = LinkedHashMap<Int, WebView>()
    private val tabRecency = mutableListOf<Int>()
    private val tabLastUrl = mutableMapOf<Int, String>()
    private val tabDirty = mutableSetOf<Int>()
    private var activeContentTabId = 0
    private var pendingIntentUrl: String? = null

    private val assetLoader: WebViewAssetLoader by lazy {
        WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
    }

    // Polling progres DownloadManager -> shell.
    private val downloadProgressIds = mutableMapOf<Long, String>()
    private val progressHandler = Handler(Looper.getMainLooper())
    private val progressRunnable = object : Runnable {
        override fun run() {
            pollDownloadProgress()
            if (downloadProgressIds.isNotEmpty()) {
                progressHandler.postDelayed(this, 2000L)
            }
        }
    }

    // File chooser modern (ActivityResultContracts).
    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            deliverFileChooserResult(result.resultCode, result.data)
        }

    // Izin runtime modern. ComponentActivity membuat onRequestPermissionsResult
    // final, jadi semua permintaan izin lewat kontrak ini; pendingPermKind
    // membedakan tujuan hasil ("web"/"geo"/"init").
    private var pendingPermKind: String? = null
    private val runtimePermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            // Izin ditolak bukan fatal: unduhan network tetap lewat DownloadManager,
            // hanya penyimpanan blob di Android lama yang tidak bisa dilakukan.
            val granted = result.isNotEmpty() && result.values.all { it }
            when (pendingPermKind) {
                "web" -> {
                    val pending = pendingWebPermission
                    pendingWebPermission = null
                    if (pending != null) {
                        if (granted) pending.grant(pending.resources) else pending.deny()
                    }
                }
                "geo" -> {
                    val origin = pendingGeoOrigin
                    val callback = pendingGeoCallback
                    pendingGeoOrigin = null
                    pendingGeoCallback = null
                    if (origin != null && callback != null) {
                        callback.invoke(origin, granted, granted)
                    }
                }
            }
            pendingPermKind = null
        }

    // Factory WebViewClient/WebChromeClient per tab (Clients.kt).
    internal val tabClients = TabWebViewClients(this)

    // Unduhan blob dari situs eksternal hanya boleh lewat bridge hostDl bila
    // sebelumnya ada DownloadListener untuk URL blob yang persis sama
    // (dicatat di sini, sekali pakai, kedaluwarsa 60 detik). Panggilan
    // hostDl arbitrer dari JavaScript situs tanpa peristiwa unduhan nyata
    // ditolak. Bridge shell (trustedShell) tidak melewati gerbang ini
    // karena shell adalah halaman lokal terpercaya.
    private data class PendingBlob(val filename: String, val expiresAtMs: Long)
    private val pendingBlobs = ConcurrentHashMap<String, PendingBlob>()

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private val downloadUrlsById = mutableMapOf<Long, String>()

    private val downloadCompleteReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val id = intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) ?: -1L
            if (id < 0L) return
            val originalUrl = downloadUrlsById[id] ?: ""
            var ok = false
            var path = ""
            try {
                val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                val cursor = manager.query(DownloadManager.Query().setFilterById(id))
                cursor?.use {
                    if (it.moveToFirst()) {
                        val statusIndex = it.getColumnIndex(DownloadManager.COLUMN_STATUS)
                        if (statusIndex >= 0) {
                            ok = it.getInt(statusIndex) == DownloadManager.STATUS_SUCCESSFUL
                        }
                        val fileIndex = it.getColumnIndex(DownloadManager.COLUMN_LOCAL_FILENAME)
                        if (fileIndex >= 0) {
                            path = it.getString(fileIndex) ?: path
                        }
                        if (path.isBlank()) {
                            val uriIndex = it.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
                            if (uriIndex >= 0) {
                                val uriString = it.getString(uriIndex)
                                if (!uriString.isNullOrBlank()) {
                                    path = try {
                                        Uri.parse(uriString).path ?: uriString
                                    } catch (e: Exception) {
                                        uriString
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                ok = false
            }
            downloadProgressIds.remove(id)
            if (downloadProgressIds.isEmpty()) {
                progressHandler.removeCallbacks(progressRunnable)
            }
            if (ok) {
                // Sukses: lepas pemetaan. Gagal: pertahankan agar bisa di-retry.
                downloadUrlsById.remove(id)
            }
            notifyHostDownload(originalUrl, path, ok)
        }
    }

    inner class IpcBridge {
        @android.webkit.JavascriptInterface
        fun postMessage(message: String?) {
            if (message.isNullOrBlank()) return
            runOnUiThread { handleHostMessage(message) }
        }

        @android.webkit.JavascriptInterface
        fun setDesktopMode(enabled: Boolean) {
            runOnUiThread {
                desktopMode = enabled
                storePrefs().edit().putString("rustbrowser-desktop", enabled.toString()).apply()
                for ((id, wv) in tabWebViews) {
                    wv.settings.userAgentString = if (enabled) {
                        DESKTOP_USER_AGENT
                    } else if (mobileUserAgent.isNotBlank()) {
                        mobileUserAgent
                    } else {
                        wv.settings.userAgentString
                    }
                    if (id == activeContentTabId) {
                        if (externalActive) wv.reload()
                    } else {
                        // Muat ulang saat tab dibuka lagi.
                        tabDirty.add(id)
                    }
                }
            }
        }

        @android.webkit.JavascriptInterface
        fun showFind() {
            runOnUiThread {
                val wv = activeWebViewOrNull()
                if (wv != null && externalActive) {
                    wv.showFindDialog("", true)
                } else {
                    Toast.makeText(this@MainActivity, getString(R.string.open_web_first), Toast.LENGTH_SHORT).show()
                }
            }
        }

        @android.webkit.JavascriptInterface
        fun zoomIn() {
            runOnUiThread { activeWebViewOrNull()?.zoomIn() }
        }

        @android.webkit.JavascriptInterface
        fun zoomOut() {
            runOnUiThread { activeWebViewOrNull()?.zoomOut() }
        }

        @android.webkit.JavascriptInterface
        fun stopLoading() {
            runOnUiThread { activeWebViewOrNull()?.stopLoading() }
        }

        @android.webkit.JavascriptInterface
        fun printPage() {
            runOnUiThread { printActivePage() }
        }

        @android.webkit.JavascriptInterface
        fun savePage() {
            runOnUiThread { saveActivePage() }
        }

        @android.webkit.JavascriptInterface
        fun readerMode() {
            runOnUiThread { enterReaderMode() }
        }

        @android.webkit.JavascriptInterface
        fun clearSiteData(what: String?) {
            runOnUiThread { clearSiteDataNow(what ?: "all") }
        }

        @android.webkit.JavascriptInterface
        fun setTextZoom(percent: Int) {
            runOnUiThread {
                val v = percent.coerceIn(50, 200)
                storePrefs().edit().putInt("rustbrowser-textzoom", v).apply()
                for (wv in tabWebViews.values) wv.settings.textZoom = v
            }
        }

        @android.webkit.JavascriptInterface
        fun setAdblock(enabled: Boolean) {
            runOnUiThread {
                storePrefs().edit().putBoolean("rustbrowser-adblock", enabled).apply()
            }
        }

        @android.webkit.JavascriptInterface
        fun setDarkening(enabled: Boolean) {
            runOnUiThread {
                storePrefs().edit().putBoolean("rustbrowser-darkening", enabled).apply()
                for (wv in tabWebViews.values) applyDarkening(wv, enabled)
                if (externalActive) activeWebViewOrNull()?.reload()
            }
        }

        @android.webkit.JavascriptInterface
        fun openFile(path: String?) {
            runOnUiThread { openDownloadFile(path) }
        }

        @android.webkit.JavascriptInterface
        fun shareFile(path: String?) {
            runOnUiThread { shareDownloadFile(path) }
        }

        @android.webkit.JavascriptInterface
        fun deleteFile(path: String?) {
            runOnUiThread { deleteDownloadFile(path) }
        }

        @android.webkit.JavascriptInterface
        fun cancelDownload(url: String?) {
            runOnUiThread { cancelDownloadNow(url) }
        }

        @android.webkit.JavascriptInterface
        fun retryDownload(url: String?) {
            runOnUiThread { retryDownloadNow(url) }
        }

        @android.webkit.JavascriptInterface
        fun requestDefaultBrowser() {
            runOnUiThread {
                try {
                    startActivity(Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, getString(R.string.no_app_for_url), Toast.LENGTH_SHORT).show()
                }
            }
        }

        @android.webkit.JavascriptInterface
        fun sharePage(title: String?, url: String?) {
            if (url.isNullOrBlank()) return
            runOnUiThread {
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, title?.takeIf { it.isNotBlank() } ?: "RustBrowser")
                    putExtra(Intent.EXTRA_TEXT, url)
                }
                this@MainActivity.startActivity(Intent.createChooser(sendIntent, getString(R.string.share_page)))
            }
        }

        @android.webkit.JavascriptInterface
        fun copyText(text: String?, label: String?) {
            if (text.isNullOrBlank()) return
            runOnUiThread {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("RustBrowser", text))
                Toast.makeText(this@MainActivity, label?.takeIf { it.isNotBlank() } ?: getString(R.string.link_copied), Toast.LENGTH_SHORT).show()
            }
        }

        @android.webkit.JavascriptInterface
        fun openExternal(url: String?) {
            if (url.isNullOrBlank()) return
            runOnUiThread {
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    this@MainActivity.startActivity(intent)
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, getString(R.string.no_app_for_url), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    inner class DownloadBridge(private val trustedShell: Boolean) {
        @android.webkit.JavascriptInterface
        fun saveDataUrl(name: String?, dataUrl: String?, sourceUrl: String?) {
            val source = sourceUrl ?: ""
            if (!trustedShell) {
                // Situs eksternal: wajib ada pending blob dari DownloadListener
                // untuk URL ini (sekali pakai). Tanpa itu panggilan ditolak.
                val pending = pendingBlobs.remove(source)
                if (pending == null || pending.expiresAtMs < System.currentTimeMillis()) {
                    return
                }
                if (dataUrl.isNullOrBlank() || dataUrl.length > MAX_DATA_URL_CHARS) {
                    notifyHostDownload(source, "", false)
                    return
                }
                // Nama file otoritatif dari DownloadListener, bukan dari JS situs.
                Thread {
                    saveDataUrlInBackground(pending.filename, dataUrl, source)
                }.start()
                return
            }
            if (name.isNullOrBlank() || dataUrl.isNullOrBlank()) return
            if (dataUrl.length > MAX_DATA_URL_CHARS) {
                notifyHostDownload(source.ifBlank { name }, "", false)
                return
            }
            Thread {
                saveDataUrlInBackground(name, dataUrl, source)
            }.start()
        }
    }

    private fun storePrefs() = getSharedPreferences("rustbrowser_state", Context.MODE_PRIVATE)

    inner class StoreBridge {
        @android.webkit.JavascriptInterface
        fun getItem(key: String?): String? {
            if (key.isNullOrBlank()) return null
            return storePrefs().getString(key, null)
        }

        @android.webkit.JavascriptInterface
        fun setItem(key: String?, value: String?) {
            if (key.isNullOrBlank() || value == null) return
            storePrefs().edit().putString(key, value).apply()
        }

        @android.webkit.JavascriptInterface
        fun removeItem(key: String?) {
            if (key.isNullOrBlank()) return
            storePrefs().edit().remove(key).apply()
        }
    }

    private val shellClient = object : WebViewClient() {
        // Shell browser.html dilayani dari assets lewat origin HTTPS virtual
        // (https://appassets.androidplatform.net/assets/...) supaya WebView
        // shell tidak perlu allowFileAccessFromFileURLs /
        // allowUniversalAccessFromFileURLs. Hanya host & path persis ini
        // yang dilayani; selain itu diteruskan ke jaringan seperti biasa.
        override fun shouldInterceptRequest(
            view: WebView?,
            request: WebResourceRequest?
        ): WebResourceResponse? {
            val url = request?.url ?: return null
            if (url.host != SHELL_HOST) return null
            return assetLoader.shouldInterceptRequest(url)
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            if (view === shellWebView) flushPendingIntent()
        }

        override fun onRenderProcessGone(
            view: WebView?,
            detail: RenderProcessGoneDetail?
        ): Boolean {
            // Renderer shell mati (mis. OOM): WebView lama tidak bisa dipakai
            // lagi, buat instance baru dan muat ulang shell.
            runOnUiThread {
                if (::shellWebView.isInitialized && view === shellWebView) {
                    recreateShellWebView()
                }
            }
            return true
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?
        ) {
            if (request?.isForMainFrame == true) {
                Toast.makeText(
                    this@MainActivity,
                    getString(R.string.shell_load_failed),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    // contentClient & chromeClient lama digantikan TabWebViewClients (Clients.kt),
    // dipakai sebagai client per tab lewat tabClients di bawah.

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        density = resources.displayMetrics.density

        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }

        requestInitialPermissions()

        setContentView(R.layout.activity_main)
        rootLayout = findViewById(R.id.rootLayout)
        shellWebView = findViewById(R.id.shellWebView)
        contentWebView = findViewById(R.id.contentWebView)

        // Padding untuk status bar / navigation bar / cutout (edge-to-edge).
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val cutout = insets.displayCutout
            val top = maxOf(bars.top, cutout?.safeInsetTop ?: 0)
            val bottom = maxOf(bars.bottom, cutout?.safeInsetBottom ?: 0)
            val left = maxOf(bars.left, cutout?.safeInsetLeft ?: 0)
            val right = maxOf(bars.right, cutout?.safeInsetRight ?: 0)
            v.setPadding(left, top, right, bottom)
            WindowInsetsCompat.CONSUMED
        }

        configureShellWebView(shellWebView)
        // WebView placeholder dari layout XML menjadi tab default (id 0,
        // dipakai popup/unduhan sebelum tab pertama memilih WebView-nya).
        tabWebViews[0] = contentWebView
        tabRecency.add(0)
        configureContentWebView(contentWebView, 0)
        contentWebView.visibility = View.GONE
        registerDownloadReceiver()

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    handleBack()
                }
            }
        )

        handleIntentUrl(intent)
        shellWebView.loadUrl(SHELL_URL)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentUrl(intent)
        flushPendingIntent()
    }

    // URL dari VIEW/BROWSABLE atau teks dari SEND diteruskan ke shell
    // sebagai navigasi tab aktif setelah shell selesai dimuat.
    private fun handleIntentUrl(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val url = intent.data?.toString()
                if (!url.isNullOrBlank()) pendingIntentUrl = url
            }
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
                if (!text.isNullOrBlank()) pendingIntentUrl = text
            }
        }
    }

    internal fun flushPendingIntent() {
        val url = pendingIntentUrl ?: return
        if (!::shellWebView.isInitialized) return
        pendingIntentUrl = null
        evalShell("window.__hostOpenUrl && window.__hostOpenUrl(${JSONObject.quote(url)});")
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        density = resources.displayMetrics.density
        applyLayout()
    }

    override fun onPause() {
        super.onPause()
        if (::shellWebView.isInitialized) shellWebView.onPause()
        for (wv in tabWebViews.values.distinct()) wv.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::shellWebView.isInitialized) shellWebView.onResume()
        for (wv in tabWebViews.values.distinct()) wv.onResume()
    }

    override fun onDestroy() {
        progressHandler.removeCallbacks(progressRunnable)
        try {
            unregisterReceiver(downloadCompleteReceiver)
        } catch (e: Exception) {
            // Receiver memang belum terdaftar.
        }
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        for (wv in tabWebViews.values.distinct()) {
            try { wv.destroy() } catch (e: Exception) { }
        }
        tabWebViews.clear()
        tabRecency.clear()
        if (::shellWebView.isInitialized) shellWebView.destroy()
        super.onDestroy()
    }

    private fun handleBack() {
        if (!::shellWebView.isInitialized) {
            finish()
            return
        }
        shellWebView.evaluateJavascript(
            "window.__androidBack ? window.__androidBack().toString() : 'false'"
        ) { result ->
            val handledByShell = result != null && result.contains("true")
            if (handledByShell) return@evaluateJavascript
            val wv = activeWebViewOrNull()
            if (externalActive && wv != null && wv.canGoBack()) {
                wv.goBack()
                return@evaluateJavascript
            }
            finish()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.isCtrlPressed) {
            val handled = when (event.keyCode) {
                KeyEvent.KEYCODE_R -> {
                    evalShell("window.reloadPage && window.reloadPage();")
                    true
                }
                KeyEvent.KEYCODE_T -> {
                    if (event.isShiftPressed) {
                        evalShell("window.reopenClosedTab && window.reopenClosedTab();")
                    } else {
                        evalShell(
                            "if (window.newTab) { window.newTab(); " +
                                "if (window.renderActive) window.renderActive(); " +
                                "var i = document.getElementById('urlInput'); " +
                                "if (i) { i.focus(); i.select(); } }"
                        )
                    }
                    true
                }
                KeyEvent.KEYCODE_L -> {
                    evalShell(
                        "var i = document.getElementById('urlInput'); " +
                            "if (i) { i.focus(); i.select(); }"
                    )
                    true
                }
                KeyEvent.KEYCODE_F -> {
                    val wv = activeWebViewOrNull()
                    if (wv != null && externalActive) {
                        wv.showFindDialog("", true)
                    }
                    true
                }
                KeyEvent.KEYCODE_EQUALS -> {
                    activeWebViewOrNull()?.zoomIn()
                    true
                }
                KeyEvent.KEYCODE_MINUS -> {
                    activeWebViewOrNull()?.zoomOut()
                    true
                }
                KeyEvent.KEYCODE_W -> {
                    evalShell("if (window.closeTab) window.closeTab(window.activeTabId);")
                    true
                }
                KeyEvent.KEYCODE_D -> {
                    evalShell("if (window.toggleBookmark) window.toggleBookmark();")
                    true
                }
                KeyEvent.KEYCODE_TAB -> {
                    evalShell("if (window.nextTab) window.nextTab(" +
                        (if (event.isShiftPressed) "-1" else "1") + ");")
                    true
                }
                else -> false
            }
            if (handled) return true
        }
        return super.dispatchKeyEvent(event)
    }

    internal fun launchFileChooser(
        callback: ValueCallback<Array<Uri>>,
        params: WebChromeClient.FileChooserParams
    ): Boolean {
        filePathCallback?.onReceiveValue(null)
        filePathCallback = callback
        return try {
            fileChooserLauncher.launch(params.createIntent())
            true
        } catch (e: Exception) {
            filePathCallback = null
            callback.onReceiveValue(null)
            false
        }
    }

    private fun deliverFileChooserResult(resultCode: Int, data: Intent?) {
        val callback = filePathCallback
        filePathCallback = null
        if (callback == null) return

        var results: Array<Uri>? = null
        if (resultCode == RESULT_OK && data != null) {
            val clipData = data.clipData
            if (clipData != null) {
                val uris = mutableListOf<Uri>()
                for (i in 0 until clipData.itemCount) {
                    clipData.getItemAt(i).uri?.let { uris.add(it) }
                }
                if (uris.isNotEmpty()) results = uris.toTypedArray()
            } else {
                data.data?.let { results = arrayOf(it) }
            }
        }
        callback.onReceiveValue(results)
    }

    // Hasil izin runtime ditangani runtimePermLauncher (lihat atas); override
    // onRequestPermissionsResult tidak tersedia di ComponentActivity.

    @Suppress("DEPRECATION")
    private fun configureShellWebView(webView: WebView) {
        // Transparan: shell melayang sebagai overlay di atas konten.
        // Saat situs eksternal aktif body browser.html juga transparan
        // (class ext), jadi halaman terlihat menembus area kosong shell
        // di sekeliling panel yang terbuka. Mode internal tidak berubah
        // karena body-nya sendiri #202124.
        webView.setBackgroundColor(0x00000000)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            // Shell dilayani dari origin HTTPS virtual lewat
            // WebViewAssetLoader, jadi akses file universal dimatikan.
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            setSupportZoom(false)
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            userAgentString = "$userAgentString RustBrowser/1.2.0"
        }
        webView.webViewClient = shellClient
        webView.webChromeClient = tabClients.chromeClient(-1)
        webView.addJavascriptInterface(IpcBridge(), "ipc")
        webView.addJavascriptInterface(DownloadBridge(true), "hostDl")
        webView.addJavascriptInterface(StoreBridge(), "hostStore")
        webView.setDownloadListener(downloadListenerFor(webView))
    }

    private fun configureContentWebView(webView: WebView, hostTabId: Int) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = true
            loadsImagesAutomatically = true
            mediaPlaybackRequiresUserGesture = false
            setSupportZoom(true)
            builtInZoomControls = true
            setDisplayZoomControls(false)
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            // Konten campuran tidak pernah diizinkan; cleartext publik juga
            // diblokir oleh network_security_config (hanya localhost/dev).
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            if (isAndroid26OrNewer()) {
                safeBrowsingEnabled = true
            }
            userAgentString = "$userAgentString RustBrowser/1.2.0"
        }
        // Zoom teks & darkening algoritmik dari pengaturan tersimpan.
        webView.settings.textZoom =
            storePrefs().getInt("rustbrowser-textzoom", 100).coerceIn(50, 200)
        applyDarkening(webView, storePrefs().getBoolean("rustbrowser-darkening", false))
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        if (mobileUserAgent.isBlank()) {
            mobileUserAgent = webView.settings.userAgentString
        }
        desktopMode = storePrefs().getString("rustbrowser-desktop", null) == "true"
        if (desktopMode) {
            webView.settings.userAgentString = DESKTOP_USER_AGENT
        }
        webView.webViewClient = tabClients.contentClient(hostTabId)
        webView.webChromeClient = tabClients.chromeClient(hostTabId)
        // Situs eksternal hanya diberi hostDl (unduhan blob tergerbang
        // pending di DownloadBridge), tanpa ipc/hostStore.
        webView.addJavascriptInterface(DownloadBridge(false), "hostDl")
        webView.setDownloadListener(downloadListenerFor(webView))
    }

    internal fun applyDarkening(webView: WebView, enabled: Boolean) {
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, enabled)
            }
        } catch (e: Exception) {
            // WebView lama: abaikan.
        }
    }

    internal fun activeContentTabIdValue(): Int = activeContentTabId

    internal fun activeWebViewOrNull(): WebView? = tabWebViews[activeContentTabId]

    private fun touchTab(tabId: Int) {
        tabRecency.remove(tabId)
        tabRecency.add(tabId)
    }

    // Ambil (atau buat) WebView untuk tab tertentu, lalu jadikan aktif.
    // Mempertahankan maksimal 6 WebView hidup (LRU dihancurkan).
    private fun obtainTabWebView(tabId: Int, activate: Boolean): WebView {
        val existing = tabWebViews[tabId]
        if (existing != null) {
            touchTab(tabId)
            if (activate) {
                activeContentTabId = tabId
                contentWebView = existing
            }
            return existing
        }
        val fresh = WebView(this)
        fresh.setBackgroundColor(0xFFFFFFFF.toInt())
        fresh.contentDescription = "Halaman web"
        rootLayout.addView(
            fresh, 0,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        tabWebViews[tabId] = fresh
        touchTab(tabId)
        configureContentWebView(fresh, tabId)
        if (activate) {
            activeContentTabId = tabId
            contentWebView = fresh
        }
        evictTabWebViewsIfNeeded(keepTabId = tabId)
        return fresh
    }

    private fun evictTabWebViewsIfNeeded(keepTabId: Int) {
        while (tabWebViews.size > 6) {
            val victim = tabRecency.firstOrNull { it != keepTabId && it != activeContentTabId }
                ?: break
            destroyTabWebView(victim)
        }
    }

    private fun destroyTabWebView(tabId: Int) {
        val wv = tabWebViews.remove(tabId) ?: return
        tabRecency.remove(tabId)
        tabDirty.remove(tabId)
        try {
            (wv.parent as? ViewGroup)?.removeView(wv)
        } catch (e: Exception) { }
        try { wv.destroy() } catch (e: Exception) { }
        if (tabId == 0 && contentWebView === wv) {
            // Tab default hancur; contentWebView akan diarahkan ulang saat
            // tab berikutnya diambil.
        }
    }

    // Dipanggil Clients.kt saat navigasi halaman tab ini dimulai/diupdate.
    internal fun noteTabStartedLoading(tabId: Int, url: String, view: WebView?) {
        tabLastUrl[tabId] = url
        if (tabId == 0) lastExternalUrl = url
        notifyHostLoading(tabId, true)
        notifyHostNav(tabId, view, url)
    }

    internal fun noteTabNavigated(tabId: Int, url: String, view: WebView?) {
        tabLastUrl[tabId] = url
        if (tabId == 0) lastExternalUrl = url
        notifyHostNav(tabId, view, url)
    }

    internal fun noteTabFinishedLoading(tabId: Int, view: WebView?) {
        notifyHostLoading(tabId, false)
        if (view != null) {
            // Sinkronkan status back/forward terakhir.
            notifyHostNav(tabId, view, view.url ?: tabLastUrl[tabId] ?: "")
        }
    }

    internal fun notifyHostNav(tabId: Int, view: WebView?, url: String) {
        if (url.isBlank()) return
        val canBack = view?.canGoBack() ?: false
        val canFwd = view?.canGoForward() ?: false
        evalShell(
            "window.__hostNav && window.__hostNav(" +
                "$tabId,${JSONObject.quote(url)},$canBack,$canFwd);"
        )
    }

    internal fun notifyHostTitle(tabId: Int, title: String) {
        evalShell(
            "window.__hostTitle && window.__hostTitle($tabId,${JSONObject.quote(title)});"
        )
    }

    internal fun notifyHostFavicon(tabId: Int, dataUrl: String) {
        evalShell(
            "window.__hostFavicon && window.__hostFavicon($tabId,${JSONObject.quote(dataUrl)});"
        )
    }

    internal fun notifyHostLoading(tabId: Int, loading: Boolean) {
        evalShell(
            "window.__hostLoading && window.__hostLoading($tabId,${if (loading) "true" else "false"});"
        )
    }

    private fun downloadListenerFor(source: WebView): DownloadListener {
        return DownloadListener { url, userAgent, contentDisposition, mimeType, contentLength ->
            handleDownload(source, url, userAgent, contentDisposition, mimeType, contentLength)
        }
    }

    // fullUrlFromHostless() dan isHttpUrl() ada di Urls.kt (di-unit-test).

    private fun handleHostMessage(message: String) {
        when {
            message.startsWith("rust-maker-load:") -> {
                // Format: <tabId>|<url>|<top>|<width>|<height>. URL boleh
                // mengandung '|', jadi empat field terakhir diambil.
                val rest = message.removePrefix("rust-maker-load:")
                val parts = rest.split("|")
                if (parts.size >= 5) {
                    val tabId = parts[parts.size - 4].toIntOrNull() ?: 0
                    val top = parts[parts.size - 3].toDoubleOrNull()
                    val url = parts.dropLast(4).joinToString("|")
                    if (!url.isBlank()) {
                        if (top != null) {
                            externalTopCss = top
                            toolbarTopCss = top
                        }
                        externalActive = true
                        val fullUrl = fullUrlFromHostless(url)
                        val wv = obtainTabWebView(tabId, activate = true)
                        applyLayout()
                        // Jangan muat ulang bila WebView tab ini sudah berada
                        // di URL yang sama (pindah tab biasa).
                        val dirty = tabDirty.remove(tabId)
                        val alreadyThere = !dirty &&
                            (tabLastUrl[tabId] == fullUrl || wv.url == fullUrl)
                        if (!alreadyThere) {
                            tabLastUrl[tabId] = fullUrl
                            if (tabId == 0) lastExternalUrl = fullUrl
                            wv.loadUrl(fullUrl)
                        } else {
                            notifyHostLoading(tabId, false)
                            notifyHostNav(tabId, wv, tabLastUrl[tabId] ?: fullUrl)
                        }
                    }
                }
            }
            message.startsWith("rust-maker-close-tab:") -> {
                val tabId = message.removePrefix("rust-maker-close-tab:")
                    .trim().toIntOrNull() ?: -1
                if (tabId >= 0) {
                    destroyTabWebView(tabId)
                    if (activeContentTabId == tabId) {
                        activeContentTabId = 0
                        val fallback = tabWebViews[0]
                        if (fallback != null) contentWebView = fallback
                    }
                    applyLayout()
                }
            }
            message.startsWith("rust-maker-hide:") -> {
                val rest = message.removePrefix("rust-maker-hide:")
                val top = rest.split("|").firstOrNull()?.toDoubleOrNull()
                if (top != null) {
                    externalTopCss = top
                    toolbarTopCss = top
                }
                externalActive = false
                applyLayout()
            }
            message.startsWith("rust-maker-shell:") -> {
                // Shell mengatur tingginya sendiri (mis. diperluas sementara
                // saat menu titik tiga / panel unduhan / overlay omnibox
                // dibuka di atas situs eksternal). Konten eksternal hanya
                // berganti bounds, tidak dimuat ulang.
                if (externalActive) {
                    val top = message.removePrefix("rust-maker-shell:").toDoubleOrNull()
                    if (top != null) {
                        val maxCss = (resources.displayMetrics.heightPixels / density)
                            .toDouble().coerceAtLeast(48.0)
                        externalTopCss = top.coerceIn(48.0, maxCss)
                        applyLayout()
                    }
                }
            }
            message == "rust-maker-back" -> {
                activeWebViewOrNull()?.goBack()
            }
            message == "rust-maker-forward" -> {
                activeWebViewOrNull()?.goForward()
            }
            message == "rust-maker-reload" -> {
                if (externalActive) activeWebViewOrNull()?.reload()
            }
            message == "rust-maker-stop" -> {
                activeWebViewOrNull()?.stopLoading()
            }
        }
    }

    internal fun loadExternalUrl(url: String) {
        if (url.isBlank()) return
        externalActive = true
        val fullUrl = fullUrlFromHostless(url)
        val wv = obtainTabWebView(activeContentTabId, activate = true)
        applyLayout()
        if (tabLastUrl[activeContentTabId] != fullUrl || wv.url != fullUrl) {
            tabLastUrl[activeContentTabId] = fullUrl
            if (activeContentTabId == 0) lastExternalUrl = fullUrl
            wv.loadUrl(fullUrl)
        }
    }

    private fun applyLayout() {
        if (!::rootLayout.isInitialized || !::shellWebView.isInitialized) return
        // FrameLayout: konten di lapisan bawah selalu dimulai tepat di
        // bawah tab strip + toolbar (margin atas tetap toolbarTopCss,
        // ditambah padding atas root untuk edge-to-edge). Mengubah tinggi
        // shell hanya menimpa konten sebagai overlay.
        val shellHeight = if (externalActive) {
            (externalTopCss * density)
                .toInt()
                .coerceAtLeast((48 * density).toInt())
        } else {
            ViewGroup.LayoutParams.MATCH_PARENT
        }
        shellWebView.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            shellHeight
        )
        val contentTopPx = (toolbarTopCss * density).toInt() + rootLayout.paddingTop
        for ((id, wv) in tabWebViews) {
            val isActive = externalActive && id == activeContentTabId
            wv.visibility = if (isActive) View.VISIBLE else View.GONE
            if (isActive) {
                wv.layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                ).apply { topMargin = contentTopPx }
            }
        }
        rootLayout.requestLayout()
    }

    // Dipanggil dari onRenderProcessGone untuk tab tertentu: instance
    // WebView yang renderer-nya mati tidak bisa dipakai lagi dan harus
    // dihancurkan lalu diganti baru.
    internal fun recreateContentWebView(tabId: Int) {
        if (!::rootLayout.isInitialized) return
        val old = tabWebViews[tabId]
        if (old != null) {
            rootLayout.removeView(old)
            try { old.destroy() } catch (e: Exception) { }
        }
        val fresh = WebView(this)
        fresh.setBackgroundColor(0xFFFFFFFF.toInt())
        fresh.contentDescription = "Halaman web"
        rootLayout.addView(
            fresh, 0,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        tabWebViews[tabId] = fresh
        touchTab(tabId)
        if (tabId == activeContentTabId) contentWebView = fresh
        configureContentWebView(fresh, tabId)
        applyLayout()
        val url = tabLastUrl[tabId]
        if (tabId == activeContentTabId && externalActive && !url.isNullOrBlank()) {
            fresh.loadUrl(url)
        }
    }

    private fun recreateShellWebView() {
        if (!::rootLayout.isInitialized || !::shellWebView.isInitialized) return
        val old = shellWebView
        rootLayout.removeView(old)
        old.destroy()
        val fresh = WebView(this)
        fresh.setBackgroundColor(0x00000000)
        fresh.contentDescription = "Toolbar browser"
        rootLayout.addView(
            fresh,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        shellWebView = fresh
        configureShellWebView(fresh)
        applyLayout()
        fresh.loadUrl(SHELL_URL)
    }

    internal fun evalShell(script: String) {
        if (!::shellWebView.isInitialized) return
        runOnUiThread {
            shellWebView.evaluateJavascript(script, null)
        }
    }

    internal fun notifyHostDownload(url: String, path: String, ok: Boolean) {
        if (ok) downloadUrlsById.values.remove(url)
        val okText = if (ok) "true" else "false"
        evalShell(
            "window.__hostDownload && window.__hostDownload(" +
                "${JSONObject.quote(url)},${JSONObject.quote(path)},$okText);"
        )
    }

    internal fun notifyHostDownloadStart(url: String, name: String) {
        evalShell(
            "window.__hostDownloadStart && window.__hostDownloadStart(" +
                "${JSONObject.quote(url)},${JSONObject.quote(name)});"
        )
    }

    internal fun notifyHostDownloadProgress(url: String, percent: Int, done: Long, total: Long) {
        evalShell(
            "window.__hostDownloadProgress && window.__hostDownloadProgress(" +
                "${JSONObject.quote(url)},$percent,$done,$total);"
        )
    }

    // ---- Izin situs & HTTP auth (dipanggil Clients.kt) ----

    private var pendingWebPermission: PermissionRequest? = null
    private var pendingRuntimeCallback: ((Boolean) -> Unit)? = null
    private var pendingGeoOrigin: String? = null
    private var pendingGeoCallback: android.webkit.GeolocationPermissions.Callback? = null

    private fun showConfirmDialog(
        title: String,
        message: String,
        onAllow: () -> Unit,
        onDeny: () -> Unit
    ) {
        if (isFinishing || isDestroyed) {
            onDeny()
            return
        }
        var decided = false
        fun denyOnce() {
            if (!decided) {
                decided = true
                onDeny()
            }
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(R.string.allow) { _, _ ->
                if (!decided) {
                    decided = true
                    onAllow()
                }
            }
            .setNegativeButton(R.string.deny) { _, _ -> denyOnce() }
            .setOnCancelListener { denyOnce() }
            .show()
    }

    internal fun askSitePermission(request: PermissionRequest) {
        val wantsCamera = request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
        val wantsMic = request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
        val message = when {
            wantsCamera && wantsMic -> getString(R.string.site_permission_camera_microphone)
            wantsCamera -> getString(R.string.site_permission_camera)
            wantsMic -> getString(R.string.site_permission_microphone)
            else -> getString(R.string.site_permission_title)
        }
        showConfirmDialog(
            getString(R.string.site_permission_title),
            message,
            onAllow = {
                val needed = mutableListOf<String>()
                if (wantsCamera && checkSelfPermission(Manifest.permission.CAMERA) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    needed.add(Manifest.permission.CAMERA)
                }
                if (wantsMic && checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    needed.add(Manifest.permission.RECORD_AUDIO)
                }
                if (needed.isEmpty()) {
                    request.grant(request.resources)
                } else {
                    pendingWebPermission = request
                    pendingPermKind = "web"
                    runtimePermLauncher.launch(needed.toTypedArray())
                }
            },
            onDeny = { request.deny() }
        )
    }

    internal fun askGeolocation(
        origin: String,
        callback: android.webkit.GeolocationPermissions.Callback
    ) {
        showConfirmDialog(
            getString(R.string.site_permission_title),
            getString(R.string.site_permission_location),
            onAllow = {
                val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
                val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
                if (fine || coarse) {
                    callback.invoke(origin, true, true)
                } else {
                    pendingGeoOrigin = origin
                    pendingGeoCallback = callback
                    pendingPermKind = "geo"
                    runtimePermLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            },
            onDeny = { callback.invoke(origin, false, false) }
        )
    }

    internal fun askHttpAuth(
        handler: android.webkit.HttpAuthHandler,
        host: String?,
        realm: String?
    ) {
        if (isFinishing || isDestroyed) {
            handler.cancel()
            return
        }
        val userInput = EditText(this).apply {
            hint = getString(R.string.username)
            setSingleLine(true)
        }
        val passInput = EditText(this).apply {
            hint = getString(R.string.password)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * density).toInt()
            setPadding(pad, pad, pad, pad)
            addView(userInput)
            addView(passInput)
        }
        val title = listOfNotNull(host, realm?.takeIf { it.isNotBlank() })
            .joinToString(" — ")
            .ifBlank { getString(R.string.http_auth_title) }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(layout)
            .setPositiveButton(R.string.allow) { _, _ ->
                handler.proceed(userInput.text.toString(), passInput.text.toString())
            }
            .setNegativeButton(R.string.cancel) { _, _ -> handler.cancel() }
            .setOnCancelListener { handler.cancel() }
            .show()
    }

    // ---- Pemblokir iklan/pelacak (daftar statis konservatif) ----

    private val adHosts = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "amazon-adsystem.com",
        "adnxs.com",
        "rubiconproject.com",
        "pubmatic.com",
        "casalemedia.com",
        "scorecardresearch.com",
        "criteo.com",
        "taboola.com",
        "outbrain.com",
        "smartadserver.com",
        "adsrvr.org",
        "moatads.com"
    )

    internal fun shouldBlockAd(uri: Uri): Boolean {
        if (!storePrefs().getBoolean("rustbrowser-adblock", true)) return false
        val host = uri.host?.lowercase() ?: return false
        return adHosts.any { host == it || host.endsWith("." + it) }
    }

    // ---- Data situs, cetak, simpan halaman, mode baca ----

    private fun clearSiteDataNow(what: String) {
        when (what) {
            "cookies" -> {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
            }
            "cache" -> {
                for (wv in tabWebViews.values) wv.clearCache(true)
            }
            "storage" -> {
                WebStorage.getInstance().deleteAllData()
            }
            "history" -> {
                for (wv in tabWebViews.values) wv.clearHistory()
            }
            else -> {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                for (wv in tabWebViews.values) {
                    wv.clearCache(true)
                    wv.clearHistory()
                }
                WebStorage.getInstance().deleteAllData()
            }
        }
    }

    private fun printActivePage() {
        val wv = if (externalActive) activeWebViewOrNull() else shellWebView
        if (wv == null) {
            Toast.makeText(this, getString(R.string.print_failed), Toast.LENGTH_SHORT).show()
            return
        }
        val jobName = sanitizeFilename(wv.title?.takeIf { it.isNotBlank() } ?: (wv.url ?: "RustBrowser"))
        try {
            val manager = getSystemService(PRINT_SERVICE) as PrintManager
            manager.print(
                jobName,
                wv.createPrintDocumentAdapter(jobName),
                PrintAttributes.Builder().build()
            )
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.print_failed), Toast.LENGTH_SHORT).show()
        }
    }

    private fun saveActivePage() {
        val wv = activeWebViewOrNull()
        if (!externalActive || wv == null) {
            Toast.makeText(this, getString(R.string.save_page_only_web), Toast.LENGTH_SHORT).show()
            return
        }
        val sourceUrl = wv.url ?: ""
        val baseName = sanitizeFilename(wv.title?.takeIf { it.isNotBlank() } ?: "halaman")
        val filename = if (baseName.endsWith(".html", ignoreCase = true)) {
            baseName
        } else {
            "$baseName.html"
        }
        wv.evaluateJavascript("document.documentElement.outerHTML") { result ->
            val html = try {
                if (result == null) "" else JSONTokener(result).nextValue() as? String ?: ""
            } catch (e: Exception) {
                ""
            }
            if (html.isBlank()) {
                notifyHostDownload(sourceUrl, "", false)
                return@evaluateJavascript
            }
            Thread {
                val path = try {
                    saveBytesToDownloads(filename, html.toByteArray(Charsets.UTF_8), "text/html")
                } catch (e: Exception) {
                    ""
                }
                notifyHostDownload(sourceUrl, path, path.isNotBlank())
            }.start()
        }
    }

    private fun enterReaderMode() {
        val wv = activeWebViewOrNull()
        if (!externalActive || wv == null) {
            Toast.makeText(this, getString(R.string.reader_only_web), Toast.LENGTH_SHORT).show()
            return
        }
        val sourceUrl = wv.url ?: ""
        val script = """(function(){try{var c=document.cloneNode(true);c.querySelectorAll('script,style,noscript,nav,header,footer,aside,form,button,iframe,svg,img,video').forEach(function(e){e.remove()});var paras=[];c.querySelectorAll('p').forEach(function(p){var t=(p.textContent||'').replace(/\s+/g,' ').trim();if(t.length>60)paras.push(t)});paras=paras.slice(0,120);if(paras.length<2){var chunk=((c.body&&c.body.textContent)||'').replace(/\s+/g,' ').trim();if(chunk.length>0)paras=[chunk.slice(0,12000)]}return JSON.stringify({title:document.title||'',paras:paras})}catch(e){return JSON.stringify({title:document.title||'',paras:[]})}})()"""
        wv.evaluateJavascript(script) { result ->
            val parsed = try {
                val inner = if (result == null) "" else JSONTokener(result).nextValue() as? String ?: ""
                if (inner.isBlank()) null else JSONObject(inner)
            } catch (e: Exception) {
                null
            }
            val paras = parsed?.optJSONArray("paras")
            if (parsed == null || paras == null || paras.length() == 0) {
                Toast.makeText(this, getString(R.string.reader_empty), Toast.LENGTH_SHORT).show()
                return@evaluateJavascript
            }
            val title = parsed.optString("title").ifBlank { "Mode baca" }
            val sb = StringBuilder()
            sb.append("<!DOCTYPE html><html lang=\"id\"><head><meta charset=\"utf-8\">")
            sb.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
            sb.append("<title>").append(escapeHtml(title)).append("</title><style>")
            sb.append("body{font-family:Georgia,serif;margin:0;background:#faf7f0;color:#222}")
            sb.append(".wrap{max-width:680px;margin:0 auto;padding:28px 20px 60px}")
            sb.append("h1{font-size:24px;line-height:1.3}p{font-size:17px;line-height:1.75;margin:0 0 18px}</style></head><body><div class=\"wrap\">")
            sb.append("<h1>").append(escapeHtml(title)).append("</h1>")
            for (i in 0 until paras.length()) {
                sb.append("<p>").append(escapeHtml(paras.optString(i))).append("</p>")
            }
            sb.append("</div></body></html>")
            wv.loadDataWithBaseURL(sourceUrl.ifBlank { null }, sb.toString(), "text/html", "UTF-8", null)
        }
    }

    // ---- Unduhan: progres, batal, retry, berkas ----

    private fun pollDownloadProgress() {
        if (downloadProgressIds.isEmpty()) return
        try {
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            for ((id, url) in downloadProgressIds.toMap()) {
                val cursor = manager.query(DownloadManager.Query().setFilterById(id))
                cursor?.use {
                    if (!it.moveToFirst()) return@use
                    val doneIdx = it.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    val totalIdx = it.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                    val done = if (doneIdx >= 0) it.getLong(doneIdx) else -1L
                    val total = if (totalIdx >= 0) it.getLong(totalIdx) else -1L
                    val pct = if (total > 0 && done >= 0) {
                        ((done * 100L) / total).toInt().coerceIn(0, 100)
                    } else {
                        -1
                    }
                    notifyHostDownloadProgress(url, pct, done, total)
                }
            }
        } catch (e: Exception) {
            // Polling opsional; kegagalan query tidak fatal.
        }
    }

    private fun cancelDownloadNow(url: String?) {
        if (url.isNullOrBlank()) return
        val id = downloadProgressIds.entries.firstOrNull { it.value == url }?.key
            ?: downloadUrlsById.entries.firstOrNull { it.value == url }?.key
            ?: return
        try {
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            manager.remove(id)
        } catch (e: Exception) { }
        downloadProgressIds.remove(id)
        downloadUrlsById.remove(id)
        if (downloadProgressIds.isEmpty()) {
            progressHandler.removeCallbacks(progressRunnable)
        }
        notifyHostDownload(url, "", false)
    }

    private fun retryDownloadNow(url: String?) {
        if (url.isNullOrBlank()) return
        if (downloadProgressIds.values.contains(url)) return
        val filename = ensureExtension(
            sanitizeFilename(URLUtil.guessFileName(url, null, null) ?: "download"), null
        )
        try {
            val request = DownloadManager.Request(Uri.parse(url))
            val ua = activeWebViewOrNull()?.settings?.userAgentString
            if (!ua.isNullOrBlank()) request.addRequestHeader("User-Agent", ua)
            val cookie = CookieManager.getInstance().getCookie(url)
            if (!cookie.isNullOrBlank()) request.addRequestHeader("Cookie", cookie)
            request.setTitle(filename)
            request.setDescription(url)
            request.setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
            )
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            val downloadId = manager.enqueue(request)
            downloadUrlsById[downloadId] = url
            val wasEmpty = downloadProgressIds.isEmpty()
            downloadProgressIds[downloadId] = url
            if (wasEmpty) {
                progressHandler.removeCallbacks(progressRunnable)
                progressHandler.post(progressRunnable)
            }
            notifyHostDownloadStart(url, filename)
            Toast.makeText(this, getString(R.string.download_started, filename), Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.download_failed_start), Toast.LENGTH_SHORT).show()
            notifyHostDownload(url, "", false)
        }
    }

    private fun downloadFileOrNull(path: String?): File? {
        if (path.isNullOrBlank()) return null
        return try {
            val downloadsDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS
            ).canonicalFile
            val file = File(path).canonicalFile
            if (file.parentFile != downloadsDir || !file.isFile) null else file
        } catch (e: Exception) {
            null
        }
    }

    private fun fileUriForDownload(file: File): Uri {
        return FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
    }

    private fun mimeForFile(file: File): String {
        val ext = file.extension.lowercase()
        return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }

    private fun openDownloadFile(path: String?) {
        val file = downloadFileOrNull(path)
        if (file == null) {
            Toast.makeText(this, getString(R.string.file_not_found), Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val uri = fileUriForDownload(file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeForFile(file))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(Intent.createChooser(intent, getString(R.string.open_with)))
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.file_not_found), Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareDownloadFile(path: String?) {
        val file = downloadFileOrNull(path)
        if (file == null) {
            Toast.makeText(this, getString(R.string.file_not_found), Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val uri = fileUriForDownload(file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeForFile(file)
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(Intent.createChooser(intent, getString(R.string.share_file)))
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.file_not_found), Toast.LENGTH_SHORT).show()
        }
    }

    private fun deleteDownloadFile(path: String?) {
        val file = downloadFileOrNull(path)
        if (file == null) {
            Toast.makeText(this, getString(R.string.file_not_found), Toast.LENGTH_SHORT).show()
            return
        }
        val ok = try {
            file.delete()
        } catch (e: Exception) {
            false
        }
        if (ok) {
            Toast.makeText(this, getString(R.string.file_deleted), Toast.LENGTH_SHORT).show()
            evalShell(
                "window.__hostDownloadRemoved && window.__hostDownloadRemoved(${JSONObject.quote(path)});"
            )
        } else {
            Toast.makeText(this, getString(R.string.file_not_deleted), Toast.LENGTH_SHORT).show()
        }
    }

    internal fun handleNonHttpScheme(url: String): Boolean {
        if (isHttpUrl(url) || url.startsWith("about:") || url.startsWith("data:") ||
            url.startsWith("blob:") || url.startsWith("file:")
        ) {
            return false
        }
        return try {
            val intent = if (url.startsWith("intent:")) {
                val parsed = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                // Jangan teruskan intent hasil parse mentah-mentah (bisa
                // membawa extras/nested intent = intent redirection).
                // Bangun ulang hanya dari action/data/package/component,
                // tanpa extras apa pun. Komponen milik aplikasi ini sendiri
                // ditolak agar tidak bisa memicu activity internal.
                if (parsed.component?.packageName == packageName) {
                    throw SecurityException("intent ke komponen internal ditolak")
                }
                Intent(parsed.action ?: Intent.ACTION_VIEW, parsed.data).apply {
                    parsed.`package`?.let { setPackage(it) }
                    parsed.component?.let { component = it }
                    parsed.type?.let { type = it }
                }
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            true
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.no_app_for_link), Toast.LENGTH_SHORT).show()
            true
        }
    }

    private fun handleDownload(
        source: WebView,
        url: String?,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        contentLength: Long
    ) {
        if (url.isNullOrBlank()) return

        if (url.startsWith("blob:") || url.startsWith("data:")) {
            val guessed = URLUtil.guessFileName(url, contentDisposition, mimeType) ?: "download"
            val filename = ensureExtension(sanitizeFilename(guessed), mimeType)
            if (url.startsWith("data:")) {
                Thread { saveDataUrlInBackground(filename, url, url) }.start()
            } else {
                // Satu-satunya jalur sah menuju hostDl dari situs eksternal:
                // catat pending untuk URL blob ini (sekali pakai, 60 detik).
                pendingBlobs[url] = PendingBlob(
                    filename,
                    System.currentTimeMillis() + 60_000L
                )
                saveBlobFromWebView(source, url, filename)
            }
            return
        }

        if (!isHttpUrl(url)) {
            Toast.makeText(this, getString(R.string.download_unsupported_type), Toast.LENGTH_SHORT).show()
            return
        }

        val guessed = URLUtil.guessFileName(url, contentDisposition, mimeType) ?: "download"
        val filename = ensureExtension(sanitizeFilename(guessed), mimeType)
        try {
            val request = DownloadManager.Request(Uri.parse(url))
            if (!mimeType.isNullOrBlank()) {
                request.setMimeType(mimeType)
            }
            if (!userAgent.isNullOrBlank()) {
                request.addRequestHeader("User-Agent", userAgent)
            }
            val cookie = CookieManager.getInstance().getCookie(url)
            if (!cookie.isNullOrBlank()) {
                request.addRequestHeader("Cookie", cookie)
            }
            request.setTitle(filename)
            request.setDescription(url)
            request.setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
            )
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            val downloadId = manager.enqueue(request)
            downloadUrlsById[downloadId] = url
            val wasEmpty = downloadProgressIds.isEmpty()
            downloadProgressIds[downloadId] = url
            if (wasEmpty) {
                progressHandler.removeCallbacks(progressRunnable)
                progressHandler.post(progressRunnable)
            }
            notifyHostDownloadStart(url, filename)
            Toast.makeText(this, getString(R.string.download_started, filename), Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.download_failed_start), Toast.LENGTH_SHORT).show()
            notifyHostDownload(url, "", false)
        }
    }

    private fun saveBlobFromWebView(source: WebView, blobUrl: String, filename: String) {
        val script =
            "(function(){try{fetch(${JSONObject.quote(blobUrl)})" +
                ".then(function(r){return r.blob();})" +
                ".then(function(b){var reader=new FileReader();" +
                "reader.onload=function(){if(window.hostDl){window.hostDl.saveDataUrl(" +
                "${JSONObject.quote(filename)},reader.result,${JSONObject.quote(blobUrl)});}};" +
                "reader.readAsDataURL(b);})" +
                ".catch(function(){try{if(window.hostDl){window.hostDl.saveDataUrl(" +
                "${JSONObject.quote(filename)},'',${JSONObject.quote(blobUrl)});}}catch(e){}});}catch(e){}})();"
        runOnUiThread {
            source.evaluateJavascript(script, null)
        }
    }

    private fun saveDataUrlInBackground(filename: String, dataUrl: String, sourceUrl: String) {
        if (dataUrl.length > MAX_DATA_URL_CHARS) {
            notifyHostDownload(sourceUrl.ifBlank { filename }, "", false)
            return
        }
        val commaIndex = dataUrl.indexOf(',')
        if (commaIndex < 0) {
            notifyHostDownload(sourceUrl.ifBlank { filename }, "", false)
            return
        }
        val header = dataUrl.substring(0, commaIndex)
        val mimeType = header.removePrefix("data:").substringBefore(';')
            .ifBlank { "application/octet-stream" }
        val cleanName = ensureExtension(sanitizeFilename(filename), mimeType)
        val bytes = try {
            Base64.decode(dataUrl.substring(commaIndex + 1), Base64.DEFAULT)
        } catch (e: IllegalArgumentException) {
            notifyHostDownload(sourceUrl.ifBlank { cleanName }, "", false)
            return
        }

        val savedPath = try {
            saveBytesToDownloads(cleanName, bytes, mimeType)
        } catch (e: Exception) {
            ""
        }
        if (savedPath.isBlank()) {
            notifyHostDownload(sourceUrl.ifBlank { cleanName }, "", false)
        } else {
            notifyHostDownload(sourceUrl.ifBlank { cleanName }, savedPath, true)
            runOnUiThread {
                Toast.makeText(this, getString(R.string.saved_to_downloads), Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun saveBytesToDownloads(filename: String, bytes: ByteArray, mimeType: String): String {
        if (isAndroid29OrNewer()) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("insert gagal")
            try {
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    ?: throw IllegalStateException("output stream gagal")
            } catch (e: Exception) {
                // Jangan tinggalkan baris IS_PENDING yatim.
                try { contentResolver.delete(uri, null, null) } catch (e: Exception) { }
                throw e
            }

            val updateValues = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            contentResolver.update(uri, updateValues, null, null)

            var displayName = filename
            contentResolver.query(
                uri,
                arrayOf(MediaStore.Downloads.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
                    if (nameIndex >= 0) {
                        displayName = cursor.getString(nameIndex) ?: displayName
                    }
                }
            }
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            return File(dir, displayName).absolutePath
        }

        if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw SecurityException("izin tulis storage belum diberikan")
        }
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        dir.mkdirs()
        var candidate = File(dir, filename)
        if (candidate.exists()) {
            val stem = candidate.nameWithoutExtension.ifBlank { "download" }
            val extension = candidate.extension
            var i = 1
            do {
                val nextName = if (extension.isBlank()) "$stem ($i)" else "$stem ($i).$extension"
                candidate = File(dir, nextName)
                i++
            } while (candidate.exists() && i < 1000)
        }
        FileOutputStream(candidate).use { it.write(bytes) }
        return candidate.absolutePath
    }

    private fun registerDownloadReceiver() {
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (isAndroid13OrNewer()) {
            // ACTION_DOWNLOAD_COMPLETE adalah broadcast sistem; NOT_EXPORTED
            // tetap menerimanya dari sistem, tapi aplikasi lain tidak bisa
            // memalsukannya.
            registerReceiver(downloadCompleteReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(downloadCompleteReceiver, filter)
        }
    }

    private fun requestInitialPermissions() {
        if (isAndroid13OrNewer() &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingPermKind = "init"
            runtimePermLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        }
        if (!isAndroid29OrNewer() &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingPermKind = "init"
            runtimePermLauncher.launch(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE))
        }
    }

    internal fun errorHtml(url: String, message: String): String {
        return "<!DOCTYPE html><html lang=\"id\"><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<title>$url</title>" +
            "<style>body{font-family:Arial,sans-serif;margin:0;background:#fff;color:#202124}" +
            ".wrap{max-width:520px;margin:70px auto;padding:0 24px}" +
            ".wrap h1{font-size:23px;font-weight:500}.wrap p{color:#5f6368;line-height:1.6}" +
            ".url{color:#80868b;font-size:12px;word-break:break-all}button{background:#1a73e8;color:#fff;border:0;border-radius:8px;padding:9px 18px;font-size:14px;cursor:pointer;margin-top:10px}</style></head><body>" +
            "<div class=\"wrap\"><h1>Situs ini tidak dapat dijangkau</h1><p>$message</p>" +
            "<p class=\"url\">$url</p><button onclick=\"location.reload()\">Muat ulang</button></div></body></html>"
    }

    internal fun escapeHtml(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }

    // sanitizeFilename()/ensureExtension() ada di FileNames.kt (di-unit-test).

    private fun isAndroid26OrNewer(): Boolean = android.os.Build.VERSION.SDK_INT >= 26
    private fun isAndroid29OrNewer(): Boolean = android.os.Build.VERSION.SDK_INT >= 29
    private fun isAndroid13OrNewer(): Boolean = android.os.Build.VERSION.SDK_INT >= 33

    companion object {
        private const val REQUEST_FILE_CHOOSER = 1001
        // Origin HTTPS virtual untuk shell (dilayani dari assets).
        private const val SHELL_HOST = "appassets.androidplatform.net"
        private const val SHELL_URL = "https://appassets.androidplatform.net/assets/browser.html"
        // Batas data: URL (base64) untuk unduhan blob/data:; di atas ini
        // ditolak agar tidak OOM saat decode (setara ~25 MB biner).
        private const val MAX_DATA_URL_CHARS = 34_000_000
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
    }
}
