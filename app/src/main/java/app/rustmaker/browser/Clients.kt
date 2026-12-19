package app.rustmaker.browser

import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.util.Base64
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayOutputStream

/**
 * Factory WebViewClient/WebChromeClient.
 *
 * Untuk konten, satu instance dibuat per tab (hostTabId = id tab dari shell)
 * agar callback navigasi/judul/favicon/progres bisa dikirim ke tab yang
 * benar. Untuk shell, hostTabId = -1.
 */
internal class TabWebViewClients(private val activity: MainActivity) {

    fun contentClient(hostTabId: Int): WebViewClient = object : WebViewClient() {
        override fun onRenderProcessGone(
            view: WebView?,
            detail: RenderProcessGoneDetail?
        ): Boolean {
            // Renderer tab ini mati: instance lama harus dihancurkan dan
            // diganti baru oleh activity.
            activity.runOnUiThread {
                activity.recreateContentWebView(hostTabId)
            }
            return true
        }

        override fun shouldInterceptRequest(
            view: WebView?,
            request: WebResourceRequest?
        ): WebResourceResponse? {
            if (request == null) return null
            if (!request.isForMainFrame && activity.shouldBlockAd(request.url)) {
                // Respons kosong untuk subresource iklan/pelacak yang diblokir.
                return WebResourceResponse(
                    "application/javascript", "UTF-8", "".byteInputStream()
                )
            }
            return null
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            if (!url.isNullOrBlank() && isHttpUrl(url)) {
                activity.noteTabStartedLoading(hostTabId, url, view)
            }
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            activity.noteTabFinishedLoading(hostTabId, view)
            val t = view?.title
            if (!t.isNullOrBlank()) {
                activity.notifyHostTitle(hostTabId, t)
            }
        }

        override fun doUpdateVisitedHistory(
            view: WebView?,
            url: String?,
            isReload: Boolean
        ) {
            if (!url.isNullOrBlank() && isHttpUrl(url)) {
                activity.noteTabNavigated(hostTabId, url, view)
            }
        }

        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?
        ): Boolean {
            val url = request?.url?.toString() ?: return false
            return activity.handleNonHttpScheme(url)
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?
        ) {
            activity.noteTabFinishedLoading(hostTabId, view)
            if (request?.isForMainFrame == true && view != null) {
                val url = request.url?.toString() ?: ""
                val message = error?.description?.toString()?.ifBlank { null }
                    ?: "Situs tidak dapat dijangkau."
                view.loadDataWithBaseURL(
                    null,
                    activity.errorHtml(activity.escapeHtml(url), activity.escapeHtml(message)),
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
            activity.noteTabFinishedLoading(hostTabId, view)
            handler?.cancel()
            view?.loadDataWithBaseURL(
                null,
                activity.errorHtml(
                    activity.escapeHtml(error?.url ?: ""),
                    "Sertifikat SSL situs ini tidak valid sehingga halaman diblokir."
                ),
                "text/html",
                "UTF-8",
                null
            )
        }

        override fun onReceivedHttpAuthRequest(
            view: WebView?,
            handler: android.webkit.HttpAuthHandler,
            host: String?,
            realm: String?
        ) {
            if (hostTabId == activity.activeContentTabIdValue()) {
                activity.askHttpAuth(handler, host, realm)
            } else {
                handler.cancel()
            }
        }
    }

    fun chromeClient(hostTabId: Int): WebChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            if (newProgress >= 100 && hostTabId >= 0 &&
                hostTabId == activity.activeContentTabIdValue()
            ) {
                activity.evalShell("window.stopLoadProgress && window.stopLoadProgress();")
            }
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
            if (hostTabId >= 0 && !title.isNullOrBlank()) {
                activity.notifyHostTitle(hostTabId, title)
            }
        }

        override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
            if (hostTabId < 0 || icon == null) return
            try {
                val out = ByteArrayOutputStream()
                icon.compress(Bitmap.CompressFormat.PNG, 100, out)
                val bytes = out.toByteArray()
                if (bytes.isNotEmpty() && bytes.size <= 64 * 1024) {
                    val dataUrl = "data:image/png;base64," +
                        Base64.encodeToString(bytes, Base64.NO_WRAP)
                    activity.notifyHostFavicon(hostTabId, dataUrl)
                }
            } catch (e: Exception) {
                // Favicon opsional; abaikan kegagalan encode.
            }
        }

        override fun onPermissionRequest(request: PermissionRequest?) {
            if (request == null || hostTabId < 0 ||
                hostTabId != activity.activeContentTabIdValue()
            ) {
                request?.deny()
                return
            }
            activity.askSitePermission(request)
        }

        override fun onGeolocationPermissionsShowPrompt(
            origin: String?,
            callback: GeolocationPermissions.Callback?
        ) {
            if (hostTabId < 0 || hostTabId != activity.activeContentTabIdValue() ||
                origin == null || callback == null
            ) {
                callback?.invoke(origin ?: "", false, false)
                return
            }
            activity.askGeolocation(origin, callback)
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams
        ): Boolean {
            return activity.launchFileChooser(filePathCallback, fileChooserParams)
        }

        override fun onCreateWindow(
            webView: WebView,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message
        ): Boolean {
            val popupWebView = WebView(activity)
            popupWebView.settings.javaScriptEnabled = true
            popupWebView.settings.setSupportMultipleWindows(true)
            popupWebView.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val url = request?.url?.toString() ?: return false
                    if (isHttpUrl(url)) {
                        activity.loadExternalUrl(url)
                        popupWebView.post { popupWebView.destroy() }
                        return true
                    }
                    return false
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    if (!url.isNullOrBlank() && isHttpUrl(url)) {
                        activity.loadExternalUrl(url)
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
}
