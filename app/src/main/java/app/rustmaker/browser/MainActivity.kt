// RustBrowser untuk Android.
//
// Pasangan dari src/bin/browser.rs versi desktop (WebView2):
// shell browser.html dimuat di WebView atas, situs eksternal dimuat
// top-level di WebView kedua di bawah toolbar (bukan iframe), supaya
// situs yang menolak embed seperti Google tetap bisa dibuka.
//
// Protokol IPC dari browser.html persis sama seperti versi desktop:
//   window.ipc.postMessage("rust-maker-load:<url>|<top>|<width>|<height>")
//   window.ipc.postMessage("rust-maker-hide:<top>|<width>|<height>")
//   window.ipc.postMessage("rust-maker-back" | "rust-maker-forward" | "rust-maker-reload")
// Host membalas lewat window.__hostNav(url) dan
// window.__hostDownload(url, path, ok) di shell.

package app.rustmaker.browser

import android.Manifest
import android.app.Activity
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
import android.os.Message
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
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject

class MainActivity : Activity() {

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
            val originalUrl = downloadUrlsById.remove(id) ?: ""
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
                if (::contentWebView.isInitialized) {
                    contentWebView.settings.userAgentString = if (enabled) {
                        DESKTOP_USER_AGENT
                    } else if (mobileUserAgent.isNotBlank()) {
                        mobileUserAgent
                    } else {
                        contentWebView.settings.userAgentString
                    }
                    if (externalActive) contentWebView.reload()
                }
            }
        }

        @android.webkit.JavascriptInterface
        fun showFind() {
            runOnUiThread {
                if (::contentWebView.isInitialized && externalActive) {
                    contentWebView.showFindDialog("", true)
                } else {
                    Toast.makeText(this@MainActivity, "Buka halaman web dulu untuk mencari teks", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @android.webkit.JavascriptInterface
        fun zoomIn() {
            runOnUiThread { if (::contentWebView.isInitialized) contentWebView.zoomIn() }
        }

        @android.webkit.JavascriptInterface
        fun zoomOut() {
            runOnUiThread { if (::contentWebView.isInitialized) contentWebView.zoomOut() }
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
                this@MainActivity.startActivity(Intent.createChooser(sendIntent, "Bagikan halaman"))
            }
        }

        @android.webkit.JavascriptInterface
        fun copyText(text: String?, label: String?) {
            if (text.isNullOrBlank()) return
            runOnUiThread {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("RustBrowser", text))
                Toast.makeText(this@MainActivity, label?.takeIf { it.isNotBlank() } ?: "Tersalin", Toast.LENGTH_SHORT).show()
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
                    Toast.makeText(this@MainActivity, "Tidak ada aplikasi untuk membuka URL ini", Toast.LENGTH_SHORT).show()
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
            if (url.host != SHELL_HOST || !url.path.startsWith("/assets/")) return null
            val assetPath = url.path.removePrefix("/assets/")
            if (assetPath.isBlank() || assetPath.contains("..")) {
                return WebResourceResponse("text/plain", "UTF-8", "".byteInputStream())
            }
            return try {
                val stream = this@MainActivity.assets.open(assetPath)
                val mime = when {
                    assetPath.endsWith(".html") -> "text/html"
                    assetPath.endsWith(".js") -> "application/javascript"
                    assetPath.endsWith(".css") -> "text/css"
                    else -> "application/octet-stream"
                }
                WebResourceResponse(mime, "UTF-8", stream)
            } catch (e: Exception) {
                WebResourceResponse("text/plain", "UTF-8", "".byteInputStream())
            }
        }

        override fun onRenderProcessGone(
            view: WebView?,
            detail: WebViewClient.RenderProcessGoneDetail?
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
                    "Gagal memuat tampilan browser",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private val contentClient = object : WebViewClient() {
        override fun onRenderProcessGone(
            view: WebView?,
            detail: WebViewClient.RenderProcessGoneDetail?
        ): Boolean {
            // Renderer konten mati (mis. OOM di situs berat): hancurkan
            // WebView lama, buat baru, lalu muat ulang URL terakhir.
            runOnUiThread {
                if (::contentWebView.isInitialized && view === contentWebView) {
                    recreateContentWebView()
                }
            }
            return true
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            if (!url.isNullOrBlank() && isHttpUrl(url)) {
                lastExternalUrl = url
                this@MainActivity.notifyHostNav(url)
            }
        }

        override fun doUpdateVisitedHistory(
            view: WebView?,
            url: String?,
            isReload: Boolean
        ) {
            if (!url.isNullOrBlank() && isHttpUrl(url)) {
                this@MainActivity.notifyHostNav(url)
            }
        }

        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?
        ): Boolean {
            val url = request?.url?.toString() ?: return false
            return this@MainActivity.handleNonHttpScheme(url)
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?
        ) {
            if (request?.isForMainFrame == true && view != null) {
                val url = request.url?.toString() ?: ""
                val message = error?.description?.toString()?.ifBlank { null }
                    ?: "Situs tidak dapat dijangkau."
                view.loadDataWithBaseURL(
                    null,
                    this@MainActivity.errorHtml(this@MainActivity.escapeHtml(url), this@MainActivity.escapeHtml(message)),
                    "text/html",
                    "UTF-8",
                    null
                )
            }
        }

        override fun onReceivedSslError(
            view: WebView?,
            handler: SslErrorHandler?,
            error: android.net.http.SslError?
        ) {
            handler?.cancel()
            view?.loadDataWithBaseURL(
                null,
                this@MainActivity.errorHtml(
                    this@MainActivity.escapeHtml(error?.url ?: ""),
                    "Sertifikat SSL situs ini tidak valid sehingga halaman diblokir."
                ),
                "text/html",
                "UTF-8",
                null
            )
        }
    }

    private val chromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            if (newProgress >= 100 && ::contentWebView.isInitialized && view === contentWebView) {
                this@MainActivity.evalShell("window.stopLoadProgress && window.stopLoadProgress();")
            }
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: WebChromeClient.FileChooserParams
        ): Boolean {
            this@MainActivity.filePathCallback?.onReceiveValue(null)
            this@MainActivity.filePathCallback = filePathCallback
            return try {
                val intent = fileChooserParams.createIntent()
                this@MainActivity.startActivityForResult(intent, REQUEST_FILE_CHOOSER)
                true
            } catch (e: Exception) {
                this@MainActivity.filePathCallback = null
                filePathCallback.onReceiveValue(null)
                false
            }
        }

        override fun onCreateWindow(
            webView: WebView,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message
        ): Boolean {
            val popupWebView = WebView(this@MainActivity)
            popupWebView.settings.javaScriptEnabled = true
            popupWebView.settings.setSupportMultipleWindows(true)
            popupWebView.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val url = request?.url?.toString() ?: return false
                    if (isHttpUrl(url)) {
                        this@MainActivity.loadExternalUrl(url)
                        popupWebView.post { popupWebView.destroy() }
                        return true
                    }
                    return false
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    if (!url.isNullOrBlank() && isHttpUrl(url)) {
                        this@MainActivity.loadExternalUrl(url)
                        popupWebView.post { popupWebView.destroy() }
                    }
                }
            }
            popupWebView.webChromeClient = object : WebChromeClient() {
                override fun onCloseWindow(window: WebView?) {
                    window?.destroy()
                }
            }

            val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
            transport.webView = popupWebView
            resultMsg.sendToTarget()
            return true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        density = resources.displayMetrics.density

        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }

        requestInitialPermissions()

        setContentView(R.layout.activity_main)
        rootLayout = findViewById(R.id.rootLayout)
        shellWebView = findViewById(R.id.shellWebView)
        contentWebView = findViewById(R.id.contentWebView)

        configureShellWebView(shellWebView)
        configureContentWebView(contentWebView)
        registerDownloadReceiver()

        if (isAndroid13OrNewer()) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                object : OnBackInvokedCallback {
                    override fun onBackInvoked() {
                        handleBack()
                    }
                }
            )
        }

        shellWebView.loadUrl(SHELL_URL)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        density = resources.displayMetrics.density
        applyLayout()
    }

    override fun onPause() {
        super.onPause()
        if (::shellWebView.isInitialized) shellWebView.onPause()
        if (::contentWebView.isInitialized) contentWebView.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::shellWebView.isInitialized) shellWebView.onResume()
        if (::contentWebView.isInitialized) contentWebView.onResume()
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(downloadCompleteReceiver)
        } catch (e: Exception) {
            // Receiver memang belum terdaftar.
        }
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        if (::contentWebView.isInitialized) contentWebView.destroy()
        if (::shellWebView.isInitialized) shellWebView.destroy()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        handleBack()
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
            if (::contentWebView.isInitialized && externalActive && contentWebView.canGoBack()) {
                contentWebView.goBack()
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
                    evalShell(
                        "if (window.newTab) { window.newTab(); " +
                            "if (window.renderActive) window.renderActive(); " +
                            "var i = document.getElementById('urlInput'); " +
                            "if (i) { i.focus(); i.select(); } }"
                    )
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
                    if (::contentWebView.isInitialized && externalActive) {
                        contentWebView.showFindDialog("", true)
                    }
                    true
                }
                KeyEvent.KEYCODE_EQUALS -> {
                    if (::contentWebView.isInitialized) contentWebView.zoomIn()
                    true
                }
                KeyEvent.KEYCODE_MINUS -> {
                    if (::contentWebView.isInitialized) contentWebView.zoomOut()
                    true
                }
                KeyEvent.KEYCODE_W -> {
                    evalShell("if (window.closeTab) window.closeTab(window.activeTabId);")
                    true
                }
                else -> false
            }
            if (handled) return true
        }
        return super.dispatchKeyEvent(event)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_FILE_CHOOSER) return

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

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // Izin ditolak bukan fatal: unduhan network tetap lewat DownloadManager,
        // hanya penyimpanan blob di Android lama yang tidak bisa dilakukan.
    }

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
            // Shell kini dilayani dari origin HTTPS virtual lewat
            // shouldInterceptRequest, jadi akses file universal tidak perlu
            // dan dimatikan.
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            setSupportZoom(false)
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            userAgentString = "$userAgentString RustBrowser/1.1.5"
        }
        webView.webViewClient = shellClient
        webView.webChromeClient = chromeClient
        webView.addJavascriptInterface(IpcBridge(), "ipc")
        webView.addJavascriptInterface(DownloadBridge(true), "hostDl")
        webView.addJavascriptInterface(StoreBridge(), "hostStore")
        webView.setDownloadListener(downloadListenerFor(webView))
    }

    private fun configureContentWebView(webView: WebView) {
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
            userAgentString = "$userAgentString RustBrowser/1.1.5"
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        mobileUserAgent = webView.settings.userAgentString
        desktopMode = storePrefs().getString("rustbrowser-desktop", null) == "true"
        if (desktopMode) {
            webView.settings.userAgentString = DESKTOP_USER_AGENT
        }
        webView.webViewClient = contentClient
        webView.webChromeClient = chromeClient
        // Situs eksternal hanya diberi hostDl (unduhan blob tergerbang
        // pending di DownloadBridge), tanpa ipc/hostStore.
        webView.addJavascriptInterface(DownloadBridge(false), "hostDl")
        webView.setDownloadListener(downloadListenerFor(webView))
    }

    private fun downloadListenerFor(source: WebView): DownloadListener {
        return DownloadListener { url, userAgent, contentDisposition, mimeType, contentLength ->
            handleDownload(source, url, userAgent, contentDisposition, mimeType, contentLength)
        }
    }

    private fun fullUrlFromHostless(url: String): String {
        if (isHttpUrl(url) || url.startsWith("about:") || url.startsWith("data:")) return url
        val first = url.split('/')[0]
        val isLocal = first == "localhost" ||
            first.startsWith("localhost:") ||
            first.startsWith("[::1]") ||
            first.startsWith("127.") ||
            first.startsWith("192.168.") ||
            first.startsWith("10.") ||
            Regex("^172\\.(1[6-9]|2[0-9]|3[0-1])\\.").containsMatchIn(first)
        return if (isLocal) "http://$url" else "https://$url"
    }

    private fun handleHostMessage(message: String) {
        when {
            message.startsWith("rust-maker-load:") -> {
                // Format: <url>|<top>|<width>|<height>. URL boleh mengandung '|',
                // jadi tiga field terakhir yang diambil sebagai angka.
                val rest = message.removePrefix("rust-maker-load:")
                val parts = rest.split("|")
                if (parts.size >= 4) {
                    val top = parts[parts.size - 3].toDoubleOrNull()
                    val url = parts.dropLast(3).joinToString("|")
                    if (!url.isBlank()) {
                        if (top != null) {
                            externalTopCss = top
                            toolbarTopCss = top
                        }
                        externalActive = true
                        applyLayout()
                        val fullUrl = fullUrlFromHostless(url)
                        lastExternalUrl = fullUrl
                        contentWebView.loadUrl(fullUrl)
                    }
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
                if (contentWebView.canGoBack()) contentWebView.goBack()
            }
            message == "rust-maker-forward" -> {
                if (contentWebView.canGoForward()) contentWebView.goForward()
            }
            message == "rust-maker-reload" -> {
                if (externalActive) contentWebView.reload()
            }
        }
    }

    private fun loadExternalUrl(url: String) {
        if (url.isBlank()) return
        externalActive = true
        applyLayout()
        val fullUrl = fullUrlFromHostless(url)
        lastExternalUrl = fullUrl
        contentWebView.loadUrl(fullUrl)
    }

    private fun applyLayout() {
        if (!::rootLayout.isInitialized || !::shellWebView.isInitialized) return
        // FrameLayout: konten di lapisan bawah selalu dimulai tepat di
        // bawah tab strip + toolbar (margin atas tetap toolbarTopCss),
        // shell di lapisan atas. Mengubah tinggi shell (mis. diperluas
        // oleh rust-maker-shell: selagi menu terbuka) hanya menimpa
        // konten sebagai overlay — halaman tidak terpotong di atas dan
        // tidak terdorong/bergeser.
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
        contentWebView.visibility = if (externalActive) View.VISIBLE else View.GONE
        val contentTopPx = (toolbarTopCss * density)
            .toInt()
            .coerceAtLeast((48 * density).toInt())
        contentWebView.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ).apply { topMargin = contentTopPx }
        rootLayout.requestLayout()
    }

    // Dipanggil dari onRenderProcessGone: instance WebView yang renderer-nya
    // mati tidak bisa dipakai lagi dan harus dihancurkan lalu diganti baru.
    private fun recreateContentWebView() {
        if (!::rootLayout.isInitialized || !::contentWebView.isInitialized) return
        val old = contentWebView
        rootLayout.removeView(old)
        old.destroy()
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
        contentWebView = fresh
        configureContentWebView(fresh)
        applyLayout()
        val url = lastExternalUrl
        if (externalActive && url.isNotBlank()) fresh.loadUrl(url)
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

    private fun evalShell(script: String) {
        if (!::shellWebView.isInitialized) return
        runOnUiThread {
            shellWebView.evaluateJavascript(script, null)
        }
    }

    private fun notifyHostNav(url: String) {
        evalShell("window.__hostNav && window.__hostNav(${JSONObject.quote(url)});")
    }

    private fun notifyHostDownload(url: String, path: String, ok: Boolean) {
        val okText = if (ok) "true" else "false"
        evalShell(
            "window.__hostDownload && window.__hostDownload(" +
                "${JSONObject.quote(url)},${JSONObject.quote(path)},$okText);"
        )
    }

    private fun handleNonHttpScheme(url: String): Boolean {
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
            Toast.makeText(this, "Tidak ada aplikasi untuk membuka tautan ini", Toast.LENGTH_SHORT).show()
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
            Toast.makeText(this, "Jenis unduhan tidak didukung", Toast.LENGTH_SHORT).show()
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
            Toast.makeText(this, "Mengunduh $filename", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Unduhan gagal dimulai", Toast.LENGTH_SHORT).show()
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
                Toast.makeText(this, "Tersimpan di folder Downloads", Toast.LENGTH_SHORT).show()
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
            contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: throw IllegalStateException("output stream gagal")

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
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }
        if (!isAndroid29OrNewer() &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQUEST_STORAGE)
        }
    }

    private fun errorHtml(url: String, message: String): String {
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

    private fun escapeHtml(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }

    private fun sanitizeFilename(raw: String?): String {
        var name = (raw ?: "download").trim()
        name = name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_")
        name = name.trim('.', ' ')
        if (name.isBlank()) name = "download"
        if (name.length > 180) name = name.take(180)
        return name
    }

    private fun ensureExtension(name: String, mimeType: String?): String {
        if (File(name).extension.isNotBlank()) return name
        return "$name.${extensionForMime(mimeType)}"
    }

    private fun extensionForMime(mimeType: String?): String {
        val mime = (mimeType ?: "").substringBefore(';').trim().lowercase()
        return when {
            mime.contains("png") -> "png"
            mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
            mime.contains("gif") -> "gif"
            mime.contains("webp") -> "webp"
            mime.contains("svg") -> "svg"
            mime.contains("pdf") -> "pdf"
            mime.contains("zip") -> "zip"
            mime.contains("html") -> "html"
            mime.contains("text/plain") -> "txt"
            mime.contains("json") -> "json"
            mime.contains("mp4") -> "mp4"
            mime.contains("mpeg") || mime.contains("mp3") -> "mp3"
            else -> "bin"
        }
    }

    private fun isHttpUrl(url: String): Boolean {
        return url.startsWith("http://") || url.startsWith("https://")
    }

    private fun isAndroid26OrNewer(): Boolean = android.os.Build.VERSION.SDK_INT >= 26
    private fun isAndroid29OrNewer(): Boolean = android.os.Build.VERSION.SDK_INT >= 29
    private fun isAndroid13OrNewer(): Boolean = android.os.Build.VERSION.SDK_INT >= 33

    companion object {
        private const val REQUEST_FILE_CHOOSER = 1001
        private const val REQUEST_NOTIFICATIONS = 1002
        private const val REQUEST_STORAGE = 1003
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
