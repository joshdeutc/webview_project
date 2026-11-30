package com.jo.notubeplayer

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.annotation.Keep
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream

object MessengerEngine {

    const val MESSENGER_URL = "https://www.messenger.com/"
    private const val TAG = "NTP_MSG"
    private const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val MESSENGER_DOMAINS = listOf(
        "messenger.com",
        "facebook.com",
        "fbcdn.net",
        "fbsbx.com",
        "meta.com",
        "fb.com",
        "m.me",
        "cloudflare.com"
    )

    private val CAPTCHA_DOMAINS = listOf(
        "hcaptcha.com",
        "recaptcha.net",
        "arkoselabs.com",
        "funcaptcha.com",
        "geetest.com"
    )

    private val EMPTY_1X1_PNG = byteArrayOf(
        0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte(), 0x0D.toByte(), 0x0A.toByte(), 0x1A.toByte(), 0x0A.toByte(),
        0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x0D.toByte(), 0x49.toByte(), 0x48.toByte(), 0x44.toByte(), 0x52.toByte(),
        0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x01.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x01.toByte(),
        0x08.toByte(), 0x06.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x1F.toByte(), 0x15.toByte(), 0xC4.toByte(),
        0x89.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x0A.toByte(), 0x49.toByte(), 0x44.toByte(), 0x41.toByte(),
        0x54.toByte(), 0x78.toByte(), 0x9C.toByte(), 0x63.toByte(), 0x00.toByte(), 0x01.toByte(), 0x00.toByte(), 0x00.toByte(),
        0x05.toByte(), 0x00.toByte(), 0x01.toByte(), 0x0D.toByte(), 0x0A.toByte(), 0x2D.toByte(), 0xB4.toByte(), 0x00.toByte(),
        0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x49.toByte(), 0x45.toByte(), 0x4E.toByte(), 0x44.toByte(), 0xAE.toByte(),
        0x42.toByte(), 0x60.toByte(), 0x82.toByte()
    )

    private val UNREAD_COUNT_REGEX = Regex("""^\((\d+)\)\s*""")

    interface HostCallbacks {
        fun onMessengerPageStarted(url: String)
        fun onMessengerProgress(progress: Int)
        fun onMessengerPageFinished(url: String)
        fun onMessengerMainFrameError()
        fun onMessengerShowFileChooser(
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: WebChromeClient.FileChooserParams?
        ): Boolean
        fun onMessengerPermissionRequest(request: PermissionRequest)
        fun onMessengerDownload(url: String, userAgent: String, contentDisposition: String, mimeType: String)
        fun onExternalLinkClicked(url: String)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var contextWrapper: MutableContextWrapper? = null
    private var webView: WebView? = null
    private var hostCallbacks: HostCallbacks? = null

    @Volatile
    private var isUserVisible: Boolean = false
    private var hasLoadedInitialUrl: Boolean = false
    private var hadMainFrameError: Boolean = false
    private var currentUrl: String = ""

    // Suivi pour les notifications et le fallback titre / DOM
    @Volatile
    private var lastWebNotifRealtimeMs: Long = 0L
    private var baselineReady: Boolean = false
    private var lastUnreadCount: Int = 0
    private var lastFlashTitle: String = ""

    fun isMessengerDomainUrl(url: String): Boolean {
        val host = try {
            Uri.parse(url).host?.lowercase() ?: ""
        } catch (_: Exception) {
            ""
        }
        return host == "messenger.com" || host.endsWith(".messenger.com") ||
               host == "facebook.com" || host.endsWith(".facebook.com") ||
               host == "fb.com" || host.endsWith(".fb.com") ||
               host == "m.me" || host.endsWith(".m.me") ||
               host == "meta.com" || host.endsWith(".meta.com")
    }

    fun ensureInitialized(context: Context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { ensureInitialized(context) }
            return
        }
        val appCtx = context.applicationContext
        appContext = appCtx
        if (webView == null) {
            createMessengerWebView(appCtx)
        }
        if (!hasLoadedInitialUrl) {
            hasLoadedInitialUrl = true
            hadMainFrameError = false
            currentUrl = MESSENGER_URL
            webView?.loadUrl(MESSENGER_URL)
        }
    }

    fun attachToActivity(
        activity: Activity,
        container: FrameLayout,
        callbacks: HostCallbacks,
        targetUrl: String? = null
    ) {
        ensureInitialized(activity)
        hostCallbacks = callbacks
        val wv = webView ?: return
        contextWrapper?.baseContext = activity

        val parent = wv.parent as? ViewGroup
        if (parent != null && parent !== container) {
            parent.removeView(wv)
        }
        if (wv.parent !== container) {
            container.addView(
                wv,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        wv.visibility = View.VISIBLE
        wv.onResume()

        if (!targetUrl.isNullOrBlank()) {
            hasLoadedInitialUrl = true
            hadMainFrameError = false
            currentUrl = targetUrl
            wv.loadUrl(targetUrl)
        } else if (hadMainFrameError || currentUrl.isBlank() || currentUrl == "about:blank") {
            hasLoadedInitialUrl = true
            hadMainFrameError = false
            currentUrl = MESSENGER_URL
            wv.loadUrl(MESSENGER_URL)
        }
    }

    fun detachFromContainer(container: FrameLayout) {
        val wv = webView ?: return
        if (wv.parent === container) {
            container.removeView(wv)
        }
        appContext?.let { contextWrapper?.baseContext = it }
        applyVirtualOffscreenBounds(wv)
        wv.onResume()
    }

    fun detachFromActivity(activity: Activity, container: FrameLayout?) {
        hostCallbacks = null
        val wv = webView ?: return
        if (container != null && wv.parent === container) {
            container.removeView(wv)
        } else if (contextWrapper?.baseContext === activity) {
            (wv.parent as? ViewGroup)?.removeView(wv)
        }
        appContext?.let { contextWrapper?.baseContext = it }
        applyVirtualOffscreenBounds(wv)
        wv.onResume()
    }

    fun setUserVisible(visible: Boolean) {
        isUserVisible = visible
        if (visible) {
            appContext?.let { MessengerNotificationHelper.clearMessageNotifications(it) }
        }
        mainHandler.post {
            val bgFlag = if (visible) "false" else "true"
            webView?.evaluateJavascript("window.__ntpIsBackground = $bgFlag;", null)
        }
    }

    fun openMessengerHomeIfOutsideMessages() {
        val wv = webView ?: return
        val url = wv.url ?: currentUrl
        val host = try { Uri.parse(url).host?.lowercase() ?: "" } catch (_: Exception) { "" }
        val path = try { Uri.parse(url).path?.lowercase() ?: "" } catch (_: Exception) { "" }
        val isOnMessengerOrMessages =
            host.endsWith("messenger.com") || path.startsWith("/messages") || path.startsWith("/login")
        if (!isOnMessengerOrMessages || hadMainFrameError) {
            hadMainFrameError = false
            currentUrl = MESSENGER_URL
            wv.loadUrl(MESSENGER_URL)
        }
    }

    fun reload() {
        hadMainFrameError = false
        val wv = webView ?: return
        if (wv.url.isNullOrBlank() || wv.url == "about:blank") {
            wv.loadUrl(MESSENGER_URL)
        } else {
            wv.reload()
        }
    }

    fun canGoBack(): Boolean = webView?.canGoBack() == true

    fun goBack() {
        webView?.goBack()
    }

    fun checkHealthAndReconnect(context: Context, forceReloadIfError: Boolean = true) {
        mainHandler.post {
            ensureInitialized(context)
            val wv = webView ?: return@post
            wv.onResume()
            val url = wv.url ?: ""
            if (hadMainFrameError || url.isBlank() || url == "about:blank") {
                if (forceReloadIfError) {
                    android.util.Log.i(TAG, "Reconnecting Messenger WebView after network/error")
                    hadMainFrameError = false
                    currentUrl = MESSENGER_URL
                    wv.loadUrl(MESSENGER_URL)
                }
            } else {
                injectRuntimeRuntimeHooks(wv)
            }
        }
    }

    private fun applyVirtualOffscreenBounds(wv: WebView) {
        try {
            val wSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
            val hSpec = View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
            wv.measure(wSpec, hSpec)
            wv.layout(0, 0, 1080, 1920)
        } catch (_: Exception) {}
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createMessengerWebView(appCtx: Context) {
        val wrapper = MutableContextWrapper(appCtx)
        val wv = WebView(wrapper)
        contextWrapper = wrapper
        webView = wv

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = true
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            loadWithOverviewMode = true
            useWideViewPort = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            mediaPlaybackRequiresUserGesture = false
            blockNetworkImage = false
            userAgentString = DESKTOP_USER_AGENT
        }

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(wv, true)
        }

        wv.addJavascriptInterface(JsBridge(appCtx), "AndroidMessengerBridge")

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            try {
                WebViewCompat.addDocumentStartJavaScript(wv, DOCUMENT_START_SCRIPT, setOf("*"))
            } catch (e: Exception) {
                android.util.Log.w(TAG, "addDocumentStartJavaScript fallback", e)
            }
        }

        wv.webViewClient = MessengerWebViewClient()
        wv.webChromeClient = MessengerChromeClient()
        wv.setDownloadListener { url, ua, contentDisposition, mimeType, _ ->
            hostCallbacks?.onMessengerDownload(url, ua, contentDisposition, mimeType)
        }

        applyVirtualOffscreenBounds(wv)
        wv.onResume()
    }

    @Keep
    private class JsBridge(private val appCtx: Context) {

        @Keep
        @JavascriptInterface
        fun onWebNotification(title: String?, body: String?, tag: String?) {
            val cleanTitle = (title ?: "").trim()
            val cleanBody = (body ?: "").trim()
            if (cleanTitle.isEmpty() && cleanBody.isEmpty()) return

            lastWebNotifRealtimeMs = SystemClock.elapsedRealtime()
            android.util.Log.i(TAG, "WebNotification received from=${cleanTitle.take(30)}")

            if (isUserVisible) return
            MessengerNotificationHelper.notifyIncomingMessage(
                context = appCtx,
                rawTitle = cleanTitle.ifEmpty { "Messenger" },
                rawBody = cleanBody,
                rawTag = tag ?: ""
            )
        }

        @Keep
        @JavascriptInterface
        fun onFallbackUnread(sender: String?, preview: String?, count: Int) {
            if (isUserVisible) return
            val elapsedSincePrimary = SystemClock.elapsedRealtime() - lastWebNotifRealtimeMs
            if (elapsedSincePrimary < 4_500L) return

            val cleanSender = (sender ?: "").trim().ifEmpty { "Messenger" }
            val cleanPreview = (preview ?: "").trim().ifEmpty {
                if (count > 1) "Vous avez $count messages non lus" else "Vous avez un nouveau message"
            }
            android.util.Log.i(TAG, "Fallback notification from=${cleanSender.take(30)} count=$count")
            MessengerNotificationHelper.notifyIncomingMessage(
                context = appCtx,
                rawTitle = cleanSender,
                rawBody = cleanPreview,
                rawTag = cleanSender
            )
        }
    }

    private fun isAllowedInsideMessengerWebView(url: String): Boolean {
        return try {
            val uri = Uri.parse(url)
            val scheme = uri.scheme?.lowercase()
            if (scheme == "about" || scheme == "data" || scheme == "javascript" || scheme == "blob") {
                return true
            }
            val host = uri.host?.lowercase() ?: return false
            MESSENGER_DOMAINS.any { d -> host == d || host.endsWith(".$d") } ||
                CAPTCHA_DOMAINS.any { d -> host == d || host.endsWith(".$d") }
        } catch (_: Exception) {
            false
        }
    }

    private fun getHeaderIgnoreCase(request: WebResourceRequest, name: String): String {
        val headers = request.requestHeaders ?: return ""
        return headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value ?: ""
    }

    private fun isCaptchaRequest(url: String, request: WebResourceRequest): Boolean {
        val lowerUrl = url.lowercase()
        val host = try { Uri.parse(url).host?.lowercase() ?: "" } catch (_: Exception) { "" }
        val path = try { Uri.parse(url).path?.lowercase() ?: "" } catch (_: Exception) { "" }
        if (CAPTCHA_DOMAINS.any { d -> host == d || host.endsWith(".$d") }) return true
        if (path.contains("captcha") || path.contains("recaptcha") ||
            path.contains("hcaptcha") || path.contains("turnstile") ||
            path.contains("challenge-platform") || lowerUrl.contains("captcha")
        ) {
            return true
        }
        val lowerRef = getHeaderIgnoreCase(request, "Referer").lowercase()
        return lowerRef.contains("captcha") || lowerRef.contains("arkoselabs") || lowerRef.contains("turnstile")
    }

    private fun isMessengerStaticUiAsset(url: String): Boolean {
        return try {
            val uri = Uri.parse(url)
            val host = uri.host?.lowercase() ?: return false
            val path = uri.path?.lowercase() ?: return false
            host.startsWith("static.") && host.endsWith(".fbcdn.net") &&
                (path.startsWith("/rsrc.php/") || path.startsWith("/images/emoji.php/"))
        } catch (_: Exception) {
            false
        }
    }

    private fun isAudioRequest(request: WebResourceRequest): Boolean {
        val secFetchDest = getHeaderIgnoreCase(request, "Sec-Fetch-Dest").lowercase()
        if (secFetchDest == "audio") return true
        val accept = getHeaderIgnoreCase(request, "Accept").lowercase()
        if (accept.contains("audio")) return true
        val url = request.url.toString().lowercase()
        return url.contains("audioclip") ||
               url.contains("audio_clip") ||
               url.contains("/audio") ||
               url.contains("audio") ||
               url.contains(".m4a") ||
               url.contains(".aac") ||
               url.contains(".mp3") ||
               url.contains(".wav") ||
               url.contains(".ogg") ||
               url.contains(".opus") ||
               url.contains("voice_message") ||
               url.contains("voicenote")
    }

    private fun isImageRequest(request: WebResourceRequest): Boolean {
        if (request.isForMainFrame) return false
        val secFetchDest = getHeaderIgnoreCase(request, "Sec-Fetch-Dest").lowercase()
        if (secFetchDest == "image") return true
        if (secFetchDest == "document" || secFetchDest == "iframe" ||
            secFetchDest == "script" || secFetchDest == "style" ||
            secFetchDest == "font" || secFetchDest == "worker" ||
            secFetchDest == "sharedworker" || secFetchDest == "serviceworker"
        ) {
            return false
        }
        val accept = getHeaderIgnoreCase(request, "Accept").lowercase()
        if (accept.startsWith("text/html")) return false
        return accept.startsWith("image/")
    }

    private fun isVideoRequest(request: WebResourceRequest): Boolean {
        val secFetchDest = getHeaderIgnoreCase(request, "Sec-Fetch-Dest").lowercase()
        if (secFetchDest == "video") return true
        val accept = getHeaderIgnoreCase(request, "Accept").lowercase()
        return accept.contains("video/")
    }

    private fun isVideoUrlOrHost(url: String): Boolean {
        val host = try { Uri.parse(url).host?.lowercase() ?: "" } catch (_: Exception) { "" }
        if (host.startsWith("video")) return true
        val path = try { Uri.parse(url).path?.lowercase() ?: "" } catch (_: Exception) { "" }
        return path.endsWith(".mp4") || path.endsWith(".webm") ||
               path.endsWith(".mov") || path.endsWith(".m4v") ||
               path.endsWith(".m3u8") || path.endsWith(".mpd")
    }

    private fun isMediaResourceOrPreviewHost(url: String): Boolean {
        val host = try { Uri.parse(url).host?.lowercase() ?: "" } catch (_: Exception) { "" }
        if (host.startsWith("external") || host == "lookaside.fbsbx.com") return true
        val path = try { Uri.parse(url).path?.lowercase() ?: "" } catch (_: Exception) { "" }
        val exts = listOf(".png", ".jpg", ".jpeg", ".gif", ".webp", ".avif", ".bmp")
        return exts.any { path.endsWith(it) }
    }

    private class MessengerWebViewClient : WebViewClient() {

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url.toString()

            if (!request.isForMainFrame) {
                if (isCaptchaRequest(url, request)) {
                    return super.shouldInterceptRequest(view, request)
                }
                if (isAudioRequest(request)) {
                    return super.shouldInterceptRequest(view, request)
                }
                if (isMessengerStaticUiAsset(url)) {
                    return super.shouldInterceptRequest(view, request)
                }
                if (isVideoRequest(request) || isVideoUrlOrHost(url)) {
                    return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                }
                if (isImageRequest(request) || isMediaResourceOrPreviewHost(url)) {
                    return WebResourceResponse("image/png", "UTF-8", ByteArrayInputStream(EMPTY_1X1_PNG))
                }
            }

            return super.shouldInterceptRequest(view, request)
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            if (isAllowedInsideMessengerWebView(url)) {
                if (request.isForMainFrame) {
                    currentUrl = url
                }
                return false
            }
            if (request.isForMainFrame) {
                hostCallbacks?.onExternalLinkClicked(url)
            }
            return true
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            currentUrl = url
            hadMainFrameError = false
            injectRuntimeRuntimeHooks(view)
            hostCallbacks?.onMessengerPageStarted(url)
        }

        override fun onPageFinished(view: WebView, url: String) {
            super.onPageFinished(view, url)
            currentUrl = url
            injectRuntimeRuntimeHooks(view)
            CookieManager.getInstance().flush()
            hostCallbacks?.onMessengerPageFinished(url)

            if (!baselineReady && url != "about:blank") {
                mainHandler.postDelayed({
                    val title = view.title ?: ""
                    val m = UNREAD_COUNT_REGEX.find(title)
                    if (m != null) {
                        lastUnreadCount = m.groupValues[1].toIntOrNull() ?: 0
                    }
                    baselineReady = true
                }, 6_000L)
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            super.onReceivedError(view, request, error)
            if (request.isForMainFrame) {
                hadMainFrameError = true
                android.util.Log.w(TAG, "Main frame error code=${error.errorCode} desc=${error.description}")
                hostCallbacks?.onMessengerMainFrameError()
            }
        }
    }

    private class MessengerChromeClient : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            super.onProgressChanged(view, newProgress)
            hostCallbacks?.onMessengerProgress(newProgress)
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            super.onReceivedTitle(view, title)
            val clean = title?.trim() ?: return
            handleTitleChange(view, clean)
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            // Pas de vidéo plein écran sur Messenger/Facebook
            callback.onCustomViewHidden()
        }

        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: FileChooserParams?
        ): Boolean {
            val cb = hostCallbacks
            if (cb != null) {
                return cb.onMessengerShowFileChooser(filePathCallback, fileChooserParams)
            }
            filePathCallback?.onReceiveValue(null)
            return false
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            val cb = hostCallbacks
            if (cb != null) {
                cb.onMessengerPermissionRequest(request)
            } else {
                request.deny()
            }
        }
    }

    private fun handleTitleChange(view: WebView, newTitle: String) {
        val countMatch = UNREAD_COUNT_REGEX.find(newTitle)
        if (countMatch != null) {
            val count = countMatch.groupValues[1].toIntOrNull() ?: 0
            if (!baselineReady) {
                lastUnreadCount = count
                return
            }
            val previous = lastUnreadCount
            lastUnreadCount = count
            if (count > previous && !isUserVisible) {
                scheduleFallbackUnreadExtraction(view, count, fallbackHint = "")
            }
            return
        }

        if (newTitle.equals("Messenger", ignoreCase = true) ||
            newTitle.equals("Facebook", ignoreCase = true)
        ) {
            lastUnreadCount = 0
            lastFlashTitle = ""
            return
        }

        // Titre clignotant type "Jean Dupont vous a envoyé un message"
        val low = newTitle.lowercase()
        val looksLikeFlashNotification =
            (low.contains("envoyé") || low.contains("sent") || low.contains("message")) &&
            !low.contains("connecter") && !low.contains("log in")
        if (baselineReady && looksLikeFlashNotification && newTitle != lastFlashTitle && !isUserVisible) {
            lastFlashTitle = newTitle
            scheduleFallbackUnreadExtraction(view, maxOf(1, lastUnreadCount), fallbackHint = newTitle)
        }
    }

    private fun scheduleFallbackUnreadExtraction(view: WebView, count: Int, fallbackHint: String) {
        mainHandler.postDelayed({
            if (isUserVisible) return@postDelayed
            if ((SystemClock.elapsedRealtime() - lastWebNotifRealtimeMs) < 4_500L) return@postDelayed
            val escapedHint = fallbackHint.replace("\\", "\\\\").replace("'", "\\'")
            view.evaluateJavascript(
                "if (window.__ntpTriggerFallbackExtract) window.__ntpTriggerFallbackExtract($count, '$escapedHint');",
                null
            )
        }, 2_000L)
    }

    private fun injectRuntimeRuntimeHooks(view: WebView) {
        val bgFlag = if (isUserVisible) "false" else "true"
        view.evaluateJavascript(DOCUMENT_START_SCRIPT, null)
        view.evaluateJavascript("window.__ntpIsBackground = $bgFlag;", null)
        view.evaluateJavascript(DOM_MEDIA_AND_EXTRACTOR_SCRIPT, null)
    }

    private val DOCUMENT_START_SCRIPT = """
        (function() {
            try {
                if (typeof window.__ntpIsBackground === 'undefined') {
                    window.__ntpIsBackground = true;
                }
                if (!window.__ntpDocStartInstalled) {
                    window.__ntpDocStartInstalled = true;

                    // 1. Forcer hasFocus() = false en arrière-plan pour que Messenger émette toujours les notifications
                    if (window.Document && Document.prototype && Document.prototype.hasFocus) {
                        var origHasFocus = Document.prototype.hasFocus;
                        Document.prototype.hasFocus = function() {
                            if (window.__ntpIsBackground) return false;
                            return origHasFocus.call(this);
                        };
                    }

                    // 2. Polyfill complet window.Notification -> pont Android temps réel
                    function CustomNotification(title, options) {
                        options = options || {};
                        this.title = String(title || 'Messenger');
                        this.body = String(options.body || '');
                        this.tag = String(options.tag || '');
                        this.onclick = null;
                        this.onclose = null;
                        this.onerror = null;
                        this.onshow = null;
                        try {
                            if (window.AndroidMessengerBridge && typeof window.AndroidMessengerBridge.onWebNotification === 'function') {
                                window.AndroidMessengerBridge.onWebNotification(this.title, this.body, this.tag);
                            }
                        } catch (e) {}
                        var self = this;
                        setTimeout(function() {
                            if (typeof self.onshow === 'function') {
                                try { self.onshow(new Event('show')); } catch (e) {}
                            }
                        }, 0);
                    }
                    CustomNotification.permission = 'granted';
                    CustomNotification.maxActions = 2;
                    CustomNotification.requestPermission = function(cb) {
                        if (typeof cb === 'function') {
                            try { cb('granted'); } catch (e) {}
                        }
                        return Promise.resolve('granted');
                    };
                    CustomNotification.prototype.close = function() {
                        if (typeof this.onclose === 'function') {
                            try { this.onclose(new Event('close')); } catch (e) {}
                        }
                    };
                    CustomNotification.prototype.addEventListener = function(type, fn) {
                        if (type === 'click') this.onclick = fn;
                        else if (type === 'show') this.onshow = fn;
                        else if (type === 'close') this.onclose = fn;
                        else if (type === 'error') this.onerror = fn;
                    };
                    CustomNotification.prototype.removeEventListener = function() {};
                    CustomNotification.prototype.dispatchEvent = function() { return true; };

                    try {
                        Object.defineProperty(window, 'Notification', {
                            value: CustomNotification,
                            writable: true,
                            configurable: true
                        });
                    } catch (e) {
                        window.Notification = CustomNotification;
                    }

                    // 3. Hook ServiceWorkerRegistration.showNotification
                    if (window.ServiceWorkerRegistration && ServiceWorkerRegistration.prototype) {
                        ServiceWorkerRegistration.prototype.showNotification = function(title, options) {
                            options = options || {};
                            try {
                                if (window.AndroidMessengerBridge && typeof window.AndroidMessengerBridge.onWebNotification === 'function') {
                                    window.AndroidMessengerBridge.onWebNotification(
                                        String(title || 'Messenger'),
                                        String(options.body || ''),
                                        String(options.tag || '')
                                    );
                                }
                            } catch (e) {}
                            return Promise.resolve();
                        };
                    }

                    // 4. Intercepter les Blobs image/* déchiffrés en E2EE avant création d'URL blob:
                    var BLANK_IMG = 'data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7';
                    if (window.URL && typeof window.URL.createObjectURL === 'function') {
                        var origCreateObjectURL = window.URL.createObjectURL;
                        window.URL.createObjectURL = function(obj) {
                            try {
                                if (obj && typeof obj.type === 'string' && obj.type.toLowerCase().indexOf('image/') === 0) {
                                    return BLANK_IMG;
                                }
                            } catch (e) {}
                            return origCreateObjectURL.apply(this, arguments);
                        };
                    }

                    // 5. Bloquer <video>.play() sans jamais impacter <audio> (messages vocaux)
                    if (window.HTMLVideoElement && HTMLVideoElement.prototype) {
                        HTMLVideoElement.prototype.play = function() {
                            try {
                                this.pause();
                                this.muted = true;
                                this.removeAttribute('src');
                                this.src = '';
                                this.srcObject = null;
                            } catch (e) {}
                            return Promise.resolve();
                        };
                    }
                }
            } catch (e) {}
        })();
    """.trimIndent()

    private val DOM_MEDIA_AND_EXTRACTOR_SCRIPT = """
        (function() {
            try {
                // Thème sombre barre système
                var meta = document.querySelector('meta[name="theme-color"]');
                if (!meta && document.head) {
                    meta = document.createElement('meta');
                    meta.name = 'theme-color';
                    document.head.appendChild(meta);
                }
                if (meta) meta.content = '#0D0D1A';

                var styleId = 'messenger-media-blocker-css';
                if (!document.getElementById(styleId) && (document.head || document.documentElement)) {
                    var style = document.createElement('style');
                    style.id = styleId;
                    style.textContent = `
                        video, [role="presentation"] video {
                            display: none !important;
                            visibility: hidden !important;
                            width: 0 !important;
                            height: 0 !important;
                            max-height: 0 !important;
                            pointer-events: none !important;
                        }
                        img:not([src*="captcha" i]):not([alt*="captcha" i]):not([class*="captcha" i]):not([id*="captcha" i]):not([src*="rsrc.php"]):not([src*="emoji.php"]),
                        picture,
                        svg image {
                            display: none !important;
                            visibility: hidden !important;
                            opacity: 0 !important;
                            width: 0 !important;
                            height: 0 !important;
                            pointer-events: none !important;
                        }
                    `;
                    (document.head || document.documentElement).appendChild(style);
                }

                if (!window.__ntpDomSanitizerInstalled) {
                    window.__ntpDomSanitizerInstalled = true;
                    var BLANK_IMG = 'data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7';

                    function isExemptImage(el) {
                        var src = (el.getAttribute('src') || el.currentSrc || '').toLowerCase();
                        var alt = (el.getAttribute('alt') || '').toLowerCase();
                        var cls = (el.className || '').toString().toLowerCase();
                        var id = (el.id || '').toLowerCase();
                        return src.indexOf('captcha') !== -1 ||
                               alt.indexOf('captcha') !== -1 ||
                               cls.indexOf('captcha') !== -1 ||
                               id.indexOf('captcha') !== -1 ||
                               src.indexOf('rsrc.php') !== -1 ||
                               src.indexOf('emoji.php') !== -1;
                    }

                    function neutralizeMedia() {
                        var vids = document.querySelectorAll('video');
                        for (var v = 0; v < vids.length; v++) {
                            var vid = vids[v];
                            try {
                                if (!vid.paused) vid.pause();
                                if (!vid.muted) vid.muted = true;
                                if (vid.getAttribute('src')) {
                                    vid.removeAttribute('src');
                                    vid.src = '';
                                }
                                if (vid.srcObject) vid.srcObject = null;
                                if (vid.style.display !== 'none') vid.style.setProperty('display', 'none', 'important');
                            } catch (e) {}
                        }

                        var imgs = document.querySelectorAll('img');
                        for (var i = 0; i < imgs.length; i++) {
                            var img = imgs[i];
                            if (isExemptImage(img)) continue;
                            try {
                                var cur = img.getAttribute('src') || '';
                                if (img.hasAttribute('srcset')) img.removeAttribute('srcset');
                                if (cur && cur !== BLANK_IMG) img.setAttribute('src', BLANK_IMG);
                                if (img.style.display !== 'none') img.style.setProperty('display', 'none', 'important');
                            } catch (e) {}
                        }

                        var svgImgs = document.querySelectorAll('svg image');
                        for (var s = 0; s < svgImgs.length; s++) {
                            var simg = svgImgs[s];
                            try {
                                if (simg.hasAttribute('href')) simg.removeAttribute('href');
                                if (simg.hasAttribute('xlink:href')) simg.removeAttribute('xlink:href');
                                if (simg.style.display !== 'none') simg.style.setProperty('display', 'none', 'important');
                            } catch (e) {}
                        }

                        var bgEls = document.querySelectorAll('[style*="background-image"]');
                        for (var b = 0; b < bgEls.length; b++) {
                            var el = bgEls[b];
                            var bg = el.style.backgroundImage || '';
                            if (!bg || bg === 'none') continue;
                            var lowBg = bg.toLowerCase();
                            if (lowBg.indexOf('rsrc.php') !== -1 ||
                                lowBg.indexOf('emoji.php') !== -1 ||
                                lowBg.indexOf('captcha') !== -1) {
                                continue;
                            }
                            el.style.setProperty('background-image', 'none', 'important');
                        }
                    }

                    var scheduled = false;
                    function scheduleNeutralize() {
                        if (scheduled) return;
                        scheduled = true;
                        setTimeout(function() {
                            scheduled = false;
                            neutralizeMedia();
                        }, 60);
                    }

                    neutralizeMedia();
                    var observer = new MutationObserver(scheduleNeutralize);
                    if (document.documentElement) {
                        observer.observe(document.documentElement, { childList: true, subtree: true });
                    }
                    setInterval(neutralizeMedia, 500);

                    // Extracteur DOM de secours si window.Notification n'a pas été émis par Messenger
                    window.__ntpTriggerFallbackExtract = function(count, hint) {
                        try {
                            var sender = '';
                            var preview = '';
                            var links = document.querySelectorAll('a[href*="/t/"], a[href*="/e2ee/t/"], [role="row"]');
                            for (var i = 0; i < links.length && i < 15; i++) {
                                var row = links[i];
                                var hasUnreadBadge = row.querySelector('[aria-label*="Non lu" i], [aria-label*="Unread" i], [aria-label*="non lu" i]');
                                var spans = row.querySelectorAll('span[dir="auto"]');
                                if (spans.length >= 2) {
                                    var candSender = (spans[0].textContent || '').trim();
                                    var candMsg = (spans[1].textContent || '').trim();
                                    var lowMsg = candMsg.toLowerCase();
                                    if (!candSender || !candMsg) continue;
                                    if (lowMsg.indexOf('vous :') === 0 || lowMsg.indexOf('vous:') === 0 || lowMsg.indexOf('you:') === 0) continue;

                                    var fw = '';
                                    try { fw = window.getComputedStyle(spans[1]).fontWeight || ''; } catch (e) {}
                                    var isBold = (fw === 'bold' || fw === '600' || fw === '700' || fw === '800');
                                    if (hasUnreadBadge || isBold) {
                                        sender = candSender;
                                        preview = candMsg;
                                        break;
                                    }
                                }
                            }
                            if (!sender && hint) {
                                preview = hint;
                            }
                            if (window.AndroidMessengerBridge && typeof window.AndroidMessengerBridge.onFallbackUnread === 'function') {
                                window.AndroidMessengerBridge.onFallbackUnread(sender, preview, count || 1);
                            }
                        } catch (e) {}
                    };
                }
            } catch (e) {}
        })();
    """.trimIndent()
}
