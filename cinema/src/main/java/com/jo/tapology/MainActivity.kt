package com.jo.tapology

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.floatingactionbutton.FloatingActionButton
import java.io.ByteArrayInputStream
import java.net.URLDecoder

/**
 * Cinéma — Hub streaming unifié (Anime Sama, Watch Wrestling, Watch Luna, Netflix).
 * Réutilise com.jo.tapology afin de conserver la whitelist Custos existante.
 */
class MainActivity : AppCompatActivity() {

    enum class CinemaTab(val label: String, val homeUrl: String, val bypassAdBlock: Boolean = false) {
        ANIME_SAMA("Anime Sama", "https://anime-sama.tv/"),
        WATCH_WRESTLING("Watch Wrestling", "https://watchwrestling.ae/"),
        WATCH_LUNA("Watch Luna", "https://watchluna.to/"),
        NETFLIX("Netflix", "https://www.netflix.com/", bypassAdBlock = true)
    }

    companion object {
        private const val TAG = "CINEMA"

        private val BLOCKED_DOMAINS = listOf(
            "youtube.com",
            "youtube-nocookie.com",
            "youtu.be"
        )

        private val ALLOWED_DOMAINS = listOf(
            // Anime Sama & hébergeurs vidéo
            "anime-sama.tv", "anime-sama.to", "anime-sama.si",
            "anime-sama.pw", "anime-sama.org", "anime-sama.fr",
            "sibnet.ru", "video.sibnet.ru", "sendvid.com",
            "vidmoly.me", "vidmoly.to", "vidmoly.net",
            "streamtape.com", "streamtape.to", "streamtape.net",
            "myvi.tv", "myvi.ru", "oneupload.to", "movembed.cc",

            // Watch Wrestling & passerelles/hébergeurs vidéo
            "watchwrestling.ae", "watchwrestling.in", "watchwrestling.ai",
            "watchwrestling.so", "watchwrestling.to",
            "afiyukent.one", "fastvid.xyz",
            "dailymotion.com", "dmcdn.net",
            "ok.ru", "odnoklassniki.ru", "vk.com", "userapi.com",
            "streamwish.to", "streamwish.com", "swishsrv.com", "wishembed.pro",
            "netu.tv", "hqq.tv", "hqq.to", "waaw.to",
            "dood.to", "doodstream.com", "dood.so", "dood.ws", "dood.watch",
            "filemoon.sx", "filemoon.to", "filemoon.in",
            "mixdrop.co", "mixdrop.to",

            // Watch Luna & hébergeurs courants
            "watchluna.to", "watchluna.com",
            "vidsrc.to", "vidsrc.me", "vidsrc.xyz", "vidsrc.pm", "vidsrc.in",
            "vidplay.online", "vidplay.site", "megacloud.tv", "rabbitstream.net",
            "2embed.cc", "superembed.stream", "autoembed.cc",

            // Netflix (site, CDN vidéo/images & auth)
            "netflix.com", "nflxvideo.net", "nflximg.net", "nflxext.com", "nflxso.net",

            // CDNs, captcha Cloudflare Turnstile & librairies indispensables
            "cloudflare.com", "cloudflareinsights.com", "cdnjs.cloudflare.com",
            "cloudfront.net", "jquery.com", "bootstrapcdn.com", "jsdelivr.net",
            "gstatic.com", "googleapis.com", "google.com"
        )

        private val AD_KEYWORDS = listOf(
            "llvpn.com", "kingdomparlor.com", "acscdn.com", "a-zzz.com",
            "googleads", "doubleclick.net", "adsystem", "adserver",
            "popads", "popcash", "exoclick", "propellerads", "adsterra",
            "onclickads", "scorecardresearch", "taboola", "outbrain",
            "criteo", "amazon-adsystem", "adnxs", "bidswitch",
            "serving-sys.com", "media.net", "yieldmo.com", "popunder",
            "histats.com", "googlesyndication.com", "trafficjunky",
            "juicyads", "adreactor", "monetag.com", "hilltopads",
            "clickadu.com", "richpush.com", "admaven.com", "mgid.com",
            "tsyndicate.com", "yllix.com", "bet365", "1xbet", "1win",
            "vlitag.com", "alwingulla.com", "highcpmgate.com", "btag.min.js"
        )
    }

    private lateinit var rootLayout: LinearLayout
    private lateinit var tabScroll: HorizontalScrollView
    private lateinit var tabStrip: LinearLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var webContainer: FrameLayout
    private lateinit var fabRefresh: FloatingActionButton
    private lateinit var errorOverlay: LinearLayout
    private lateinit var blockedOverlay: LinearLayout
    private lateinit var txtBlocked: TextView

    private val tabButtons = LinkedHashMap<CinemaTab, MaterialButton>()
    private val tabWebViews = LinkedHashMap<CinemaTab, WebView>()
    private var activeTab: CinemaTab = CinemaTab.ANIME_SAMA

    private var customVideoView: View? = null
    private var customVideoCallback: WebChromeClient.CustomViewCallback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        bindViews()
        setupInsets()
        buildTabBar()
        setupControls()
        setupBackNavigation()

        selectTab(CinemaTab.ANIME_SAMA)
    }

    private fun bindViews() {
        rootLayout = findViewById(R.id.rootLayout)
        tabScroll = findViewById(R.id.tabScroll)
        tabStrip = findViewById(R.id.tabStrip)
        progressBar = findViewById(R.id.progressBar)
        webContainer = findViewById(R.id.webContainer)
        fabRefresh = findViewById(R.id.fabRefresh)
        errorOverlay = findViewById(R.id.errorOverlay)
        blockedOverlay = findViewById(R.id.blockedOverlay)
        txtBlocked = findViewById(R.id.txtBlocked)
    }

    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private fun buildTabBar() {
        val dp = resources.displayMetrics.density
        for (tab in CinemaTab.entries) {
            val btn = MaterialButton(this).apply {
                text = tab.label
                isAllCaps = false
                textSize = 12.5f
                cornerRadius = (18 * dp).toInt()
                insetTop = 0
                insetBottom = 0
                minimumHeight = (34 * dp).toInt()
                minHeight = (34 * dp).toInt()
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = (6 * dp).toInt()
                }
                setOnClickListener { selectTab(tab) }
            }
            tabButtons[tab] = btn
            tabStrip.addView(btn)
        }
    }

    private fun setupControls() {
        fabRefresh.setOnClickListener {
            tabWebViews[activeTab]?.reload()
        }
        findViewById<View>(R.id.btnRetry).setOnClickListener {
            if (isNetworkAvailable()) {
                errorOverlay.visibility = View.GONE
                val wv = tabWebViews[activeTab]
                if (wv?.url.isNullOrBlank()) {
                    wv?.loadUrl(activeTab.homeUrl)
                } else {
                    wv?.reload()
                }
            } else {
                Toast.makeText(this, R.string.no_internet, Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<View>(R.id.btnGoHome).setOnClickListener {
            blockedOverlay.visibility = View.GONE
            tabWebViews[activeTab]?.loadUrl(activeTab.homeUrl)
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customVideoView != null -> hideCustomVideo()
                    blockedOverlay.visibility == View.VISIBLE -> blockedOverlay.visibility = View.GONE
                    tabWebViews[activeTab]?.canGoBack() == true -> tabWebViews[activeTab]?.goBack()
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    private fun selectTab(tab: CinemaTab) {
        activeTab = tab
        blockedOverlay.visibility = View.GONE
        errorOverlay.visibility = View.GONE
        updateTabVisuals()

        val wv = tabWebViews.getOrPut(tab) {
            createConfiguredWebView(tab).also { created ->
                webContainer.addView(
                    created,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
                if (isNetworkAvailable()) {
                    created.loadUrl(tab.homeUrl)
                } else {
                    errorOverlay.visibility = View.VISIBLE
                }
            }
        }

        for ((t, v) in tabWebViews) {
            if (t == tab) {
                v.visibility = View.VISIBLE
                v.onResume()
            } else {
                v.visibility = View.GONE
                v.onPause()
            }
        }

        progressBar.visibility = if (wv.progress in 1..99) View.VISIBLE else View.GONE
    }

    private fun updateTabVisuals() {
        val activeColor = ContextCompat.getColor(this, R.color.accent_red)
        val inactiveColor = Color.parseColor("#1E2433")
        for ((t, btn) in tabButtons) {
            val isActive = t == activeTab
            btn.backgroundTintList = ColorStateList.valueOf(if (isActive) activeColor else inactiveColor)
            btn.setTextColor(if (isActive) Color.WHITE else Color.parseColor("#CBD5E1"))
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(tab: CinemaTab): WebView {
        val wv = WebView(this)
        wv.setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.background_dark))
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(wv, true)
        }
        return wv.apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                @Suppress("DEPRECATION")
                databaseEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                setSupportMultipleWindows(false)
                javaScriptCanOpenWindowsAutomatically = false
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                loadWithOverviewMode = true
                useWideViewPort = true
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                cacheMode = WebSettings.LOAD_DEFAULT
                mediaPlaybackRequiresUserGesture = false
                userAgentString = (userAgentString ?: "").replace("; wv", "")
            }
            webViewClient = CinemaWebViewClient(tab)
            webChromeClient = CinemaChromeClient()
        }
    }

    private fun isUrlAllowed(url: String): Boolean {
        return try {
            val uri = Uri.parse(url)
            val scheme = uri.scheme?.lowercase()
            if (scheme == "about" || scheme == "data" || scheme == "javascript" || scheme == "blob") {
                return true
            }
            if (scheme != "http" && scheme != "https") return false
            val host = uri.host?.lowercase() ?: return false
            if (BLOCKED_DOMAINS.any { blocked -> host == blocked || host.endsWith(".$blocked") }) {
                return false
            }
            ALLOWED_DOMAINS.any { domain -> host == domain || host.endsWith(".$domain") }
        } catch (_: Exception) {
            false
        }
    }

    private fun resolveDirectVideoUrl(url: String): String? {
        if (!url.contains("away.php?to=")) return null
        return try {
            val target = Uri.parse(url).getQueryParameter("to")
            if (!target.isNullOrBlank()) URLDecoder.decode(target, "UTF-8") else null
        } catch (_: Exception) {
            null
        }
    }

    private inner class CinemaWebViewClient(private val tab: CinemaTab) : WebViewClient() {

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (!tab.bypassAdBlock && !request.isForMainFrame) {
                val url = request.url.toString()
                if (AD_KEYWORDS.any { url.contains(it, ignoreCase = true) }) {
                    return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                }
            }
            return super.shouldInterceptRequest(view, request)
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val rawUrl = request.url.toString()
            val direct = resolveDirectVideoUrl(rawUrl)
            if (direct != null && isUrlAllowed(direct)) {
                view.loadUrl(direct)
                return true
            }
            if (isUrlAllowed(rawUrl)) {
                return false
            }
            Log.w(TAG, "BLOCKED [${tab.label}] $rawUrl")
            if (request.isForMainFrame) {
                val host = try { Uri.parse(rawUrl).host } catch (_: Exception) { null }
                Toast.makeText(
                    this@MainActivity,
                    getString(R.string.blocked_message, host ?: rawUrl),
                    Toast.LENGTH_SHORT
                ).show()
            }
            return true
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            if (tab == activeTab) {
                errorOverlay.visibility = View.GONE
                progressBar.visibility = View.VISIBLE
            }
        }

        override fun onPageFinished(view: WebView, url: String) {
            super.onPageFinished(view, url)
            if (tab == activeTab) {
                progressBar.visibility = View.GONE
            }
            if (!tab.bypassAdBlock) {
                injectAntiAdScript(view)
            }
            CookieManager.getInstance().flush()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            super.onReceivedError(view, request, error)
            if (request.isForMainFrame && tab == activeTab && !isNetworkAvailable()) {
                errorOverlay.visibility = View.VISIBLE
            }
        }
    }

    private fun injectAntiAdScript(view: WebView) {
        view.evaluateJavascript(
            """
            (function() {
                try {
                    window.open = function() { return null; };
                    var sel = 'iframe[src*="doubleclick"], iframe[src*="googlesyndication"], ins.adsbygoogle, [id*="popunder"], .popunder';
                    document.querySelectorAll(sel).forEach(function(el) { el.remove(); });
                } catch(e) {}
            })();
            """.trimIndent(),
            null
        )
    }

    private inner class CinemaChromeClient : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (activeTab == tabForWebView(view)) {
                if (newProgress in 1..99) {
                    progressBar.visibility = View.VISIBLE
                    progressBar.progress = newProgress
                } else {
                    progressBar.visibility = View.GONE
                }
            }
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            val resources = request.resources
            if (resources.contains(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID)) {
                // Indispensable pour la lecture DRM Widevine (Netflix)
                request.grant(arrayOf(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID))
            } else {
                request.deny()
            }
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (customVideoView != null) {
                callback.onCustomViewHidden()
                return
            }
            customVideoView = view
            customVideoCallback = callback
            tabScroll.visibility = View.GONE
            fabRefresh.visibility = View.GONE
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            WindowInsetsControllerCompat(window, window.decorView).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
            (window.decorView as ViewGroup).addView(
                view,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }

        override fun onHideCustomView() {
            hideCustomVideo()
        }
    }

    private fun hideCustomVideo() {
        val view = customVideoView ?: return
        (window.decorView as ViewGroup).removeView(view)
        customVideoView = null
        customVideoCallback?.onCustomViewHidden()
        customVideoCallback = null
        tabScroll.visibility = View.VISIBLE
        fabRefresh.visibility = View.VISIBLE
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        WindowInsetsControllerCompat(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
    }

    private fun tabForWebView(view: WebView): CinemaTab? {
        return tabWebViews.entries.firstOrNull { it.value == view }?.key
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val cap = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun onResume() {
        super.onResume()
        tabWebViews[activeTab]?.onResume()
    }

    override fun onPause() {
        super.onPause()
        tabWebViews[activeTab]?.onPause()
    }

    override fun onDestroy() {
        for (wv in tabWebViews.values) {
            wv.stopLoading()
            wv.destroy()
        }
        tabWebViews.clear()
        super.onDestroy()
    }
}
