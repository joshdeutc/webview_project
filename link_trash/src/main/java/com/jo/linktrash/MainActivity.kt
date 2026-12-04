package com.jo.linktrash

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.*
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import java.util.UUID

class MainActivity : AppCompatActivity() {

    data class Tab(
        val id: String = UUID.randomUUID().toString(),
        val webView: WebView,
        var title: String = "Nouvel onglet",
        var url: String = "",
        val parentTabId: String? = null,
        var isSearchPage: Boolean = false
    )

    companion object {
        private val BLOCKED_HOSTS = setOf(
            // Plateformes de créateurs & financement
            "patreon.com",
            "throne.com",
            "throne.me",
            "fansly.com",
            "onlyfans.com",
            "loyalfans.com",
            "subscribestar.com",
            "subscribestar.adult",
            "ko-fi.com",
            "buymeacoffee.com",
            "fanvue.com",
            "manyvids.com",
            "clips4sale.com",
            "iwantclips.com",
            "mym.fans",
            "candr.link",
            "allmylinks.com",

            // Réseaux sociaux & plateformes de flux/vidéo
            "x.com",
            "twitter.com",
            "t.co",
            "tumblr.com",
            "bsky.app",
            "bsky.social",
            "reddit.com",
            "redd.it",
            "tiktok.com",
            "instagram.com",
            "threads.net",
            "facebook.com",
            "fb.com",
            "pinterest.com",
            "youtube.com",
            "youtu.be",
            "vimeo.com",
            "dailymotion.com",
            "twitch.tv",
            "kick.com",
            "4chan.org",

            // Sites adultes / hypnose
            "fetlife.com",
            "fetlife.blog",
            "fetimg.com",
            "hypnoporn.net",
            "hypnohub.net",
            "hypno.tube",
            "hypno-fetish.com",
            "hypnotube.com",
            "pornhub.com",
            "xvideos.com",
            "xnxx.com",
            "redtube.com",
            "youporn.com",
            "spankbang.com",
            "xhamster.com",
            "erome.com",
            "chaturbate.com",
            "camsoda.com",
            "stripchat.com",
            "rule34.xxx",
            "e621.net",
            "literotica.com",
            "archiveofourown.org",
            "ao3.org",

            // Moteurs de recherche généraux
            "duckduckgo.com",
            "ecosia.org",
            "qwant.com",

            // Scolaire / ENT bloqué
            "monlycee.net",
            "monlycée.net",
            "xn--monlyce-hya.net"
        )

        private val BLOCKED_KEYWORDS = listOf(
            "fetlife",
            "fetimg",
            "hypno",
            "hypnosis",
            "hypnotic",
            "mindbreak",
            "mindcontrol",
            "brainwash",
            "bimbo",
            "bimbofication",
            "fetish",
            "erotica",
            "hentai",
            "camgirl",
            "nsfw",
            "onlyfans",
            "fansly",
            "patreon",
            "subscribestar",
            "loyalfans"
        )

        // Mots courts nécessitant une frontière de mot pour éviter les faux positifs (ex: "entrance", "outrance", "sclerotic", "enthrone")
        private val BOUNDARY_BLOCKED_KEYWORDS = listOf(
            "trance" to Regex("(?<![a-z])trance(?![a-z])"),
            "kink" to Regex("(?<![a-z])kink(?:y|s|ster)?(?![a-z])"),
            "erotic" to Regex("(?<![a-z])erotic(?:a|s)?(?![a-z])"),
            "throne" to Regex("(?<![a-z])throne(?![a-z])")
        )

        // 1x1 transparent PNG bytes pour remplacer les images bloquées sans casser la page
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
    }

    private lateinit var rootLayout: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var btnBack: ImageButton
    private lateinit var txtHost: TextView
    private lateinit var btnRefresh: ImageButton
    private lateinit var btnNewTab: ImageButton
    private lateinit var inputSearch: EditText
    private lateinit var btnSearch: View
    private lateinit var btnClose: ImageButton
    private lateinit var tabScrollView: HorizontalScrollView
    private lateinit var tabStrip: LinearLayout
    private lateinit var progressContainer: FrameLayout
    private lateinit var progressBar: View
    private lateinit var webContainer: FrameLayout
    private lateinit var emptyState: LinearLayout
    private lateinit var errorOverlay: FrameLayout
    private lateinit var blockedOverlay: FrameLayout
    private lateinit var txtBlockedTitle: TextView
    private lateinit var txtBlockedDesc: TextView
    private lateinit var btnBlockedClose: View

    private val tabs = mutableListOf<Tab>()
    private var activeTab: Tab? = null
    private val currentWebView: WebView? get() = activeTab?.webView

    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val filePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val intentData = result.data
            val uris = when {
                intentData?.clipData != null -> {
                    val count = intentData.clipData!!.itemCount
                    Array(count) { i -> intentData.clipData!!.getItemAt(i).uri }
                }
                intentData?.data != null -> arrayOf(intentData.data!!)
                else -> null
            }
            filePathCallback?.onReceiveValue(uris)
        } else {
            filePathCallback?.onReceiveValue(null)
        }
        filePathCallback = null
    }

    private var pendingPermissionRequest: PermissionRequest? = null
    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            pendingPermissionRequest?.grant(pendingPermissionRequest?.resources)
        } else {
            pendingPermissionRequest?.deny()
        }
        pendingPermissionRequest = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        initViews()
        setupInsets()
        setupActions()

        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun initViews() {
        rootLayout = findViewById(R.id.rootLayout)
        topBar = findViewById(R.id.topBar)
        btnBack = findViewById(R.id.btnBack)
        txtHost = findViewById(R.id.txtHost)
        btnRefresh = findViewById(R.id.btnRefresh)
        btnNewTab = findViewById(R.id.btnNewTab)
        inputSearch = findViewById(R.id.inputSearch)
        btnSearch = findViewById(R.id.btnSearch)
        btnClose = findViewById(R.id.btnClose)
        tabScrollView = findViewById(R.id.tabScrollView)
        tabStrip = findViewById(R.id.tabStrip)
        progressContainer = findViewById(R.id.progressContainer)
        progressBar = findViewById(R.id.progressBar)
        webContainer = findViewById(R.id.webContainer)
        emptyState = findViewById(R.id.emptyState)
        errorOverlay = findViewById(R.id.errorOverlay)
        blockedOverlay = findViewById(R.id.blockedOverlay)
        txtBlockedTitle = findViewById(R.id.txtBlockedTitle)
        txtBlockedDesc = findViewById(R.id.txtBlockedDesc)
        btnBlockedClose = findViewById(R.id.btnBlockedClose)
    }

    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val imeInsets = insets.getInsets(WindowInsetsCompat.Type.ime())
            topBar.setPadding(
                topBar.paddingLeft,
                systemBars.top,
                topBar.paddingRight,
                topBar.paddingBottom
            )
            topBar.layoutParams.height = resources.getDimensionPixelSize(android.R.dimen.app_icon_size) + systemBars.top
            rootLayout.setPadding(0, 0, 0, maxOf(systemBars.bottom, imeInsets.bottom))
            insets
        }
    }

    private fun createNewTab(parentTab: Tab? = null): Tab {
        val newWebView = WebView(this)
        val tab = Tab(
            id = UUID.randomUUID().toString(),
            webView = newWebView,
            title = "Nouvel onglet",
            url = "",
            parentTabId = parentTab?.id
        )

        configureWebView(newWebView, tab)

        webContainer.addView(
            newWebView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        tabs.add(tab)
        renderTabs()
        return tab
    }

    private fun selectTab(tab: Tab) {
        activeTab = tab

        for (t in tabs) {
            t.webView.visibility = if (t == tab) View.VISIBLE else View.GONE
        }

        emptyState.visibility = if (tab.isSearchPage) View.VISIBLE else View.GONE
        hideBlockedOverlay()
        errorOverlay.visibility = View.GONE

        val host = try { Uri.parse(tab.url).host } catch (_: Exception) { null }
        txtHost.text = host ?: tab.title.ifEmpty { "Link Trash" }

        val progress = tab.webView.progress
        if (progress in 1..99) {
            updateProgress(progress)
        } else {
            hideProgress()
        }

        renderTabs()
    }

    private fun closeTab(tab: Tab) {
        val index = tabs.indexOf(tab)
        if (index == -1) return

        webContainer.removeView(tab.webView)
        tab.webView.stopLoading()
        tab.webView.loadUrl("about:blank")
        tab.webView.clearHistory()
        tab.webView.removeAllViews()
        tab.webView.destroy()

        tabs.removeAt(index)

        if (tabs.isEmpty()) {
            activeTab = null
            emptyState.visibility = View.VISIBLE
            txtHost.text = getString(R.string.app_name)
            hideProgress()
            renderTabs()
            finish()
        } else {
            if (activeTab == tab) {
                val parentTab = tabs.find { it.id == tab.parentTabId }
                val nextTab = parentTab ?: if (index < tabs.size) tabs[index] else tabs.last()
                selectTab(nextTab)
            } else {
                renderTabs()
            }
        }
    }

    private fun renderTabs() {
        tabStrip.removeAllViews()

        if (tabs.size <= 1) {
            tabScrollView.visibility = View.GONE
            return
        }

        tabScrollView.visibility = View.VISIBLE

        for (tab in tabs) {
            val tabView = layoutInflater.inflate(R.layout.item_tab, tabStrip, false)
            val txtTabTitle = tabView.findViewById<TextView>(R.id.txtTabTitle)
            val btnTabClose = tabView.findViewById<ImageButton>(R.id.btnTabClose)

            val isActive = (tab == activeTab)
            tabView.setBackgroundResource(if (isActive) R.drawable.bg_tab_active else R.drawable.bg_tab_inactive)
            txtTabTitle.text = tab.title.ifEmpty {
                try {
                    Uri.parse(tab.url).host ?: "Onglet"
                } catch (_: Exception) {
                    "Onglet"
                }
            }
            txtTabTitle.setTextColor(
                ContextCompat.getColor(this, if (isActive) R.color.text_primary else R.color.text_secondary)
            )

            tabView.setOnClickListener {
                selectTab(tab)
            }

            btnTabClose.setOnClickListener {
                closeTab(tab)
            }

            tabStrip.addView(tabView)
        }

        val activeIndex = tabs.indexOf(activeTab)
        if (activeIndex >= 0) {
            tabScrollView.post {
                val child = tabStrip.getChildAt(activeIndex)
                if (child != null) {
                    tabScrollView.smoothScrollTo(child.left, 0)
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(wv: WebView, tab: Tab) {
        // Fond blanc standard navigateur : les sites en mode clair (sans background-color explicite sur body)
        // gardent un texte noir parfaitement lisible, et les sites en mode sombre peignent leur propre fond.
        wv.setBackgroundColor(Color.WHITE)

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true

            val currentAgent = userAgentString ?: ""
            userAgentString = currentAgent.replace("; wv", "")
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(wv.settings, false)
        }

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(wv, true)
        }

        wv.setOnLongClickListener {
            val result = wv.hitTestResult
            val type = result.type
            if (type == WebView.HitTestResult.SRC_ANCHOR_TYPE || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                val extra = result.extra
                if (!extra.isNullOrEmpty()) {
                    val popup = PopupMenu(this@MainActivity, wv)
                    popup.menu.add("Ouvrir dans un nouvel onglet")
                    popup.setOnMenuItemClickListener { menuItem ->
                        if (menuItem.title == "Ouvrir dans un nouvel onglet") {
                            val newTab = createNewTab(parentTab = tab)
                            selectTab(newTab)
                            newTab.webView.loadUrl(extra)
                            true
                        } else false
                    }
                    popup.show()
                    return@setOnLongClickListener true
                }
            }
            false
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                val scheme = request.url.scheme?.lowercase() ?: ""

                if (scheme != "http" && scheme != "https") {
                    return try {
                        val parsedIntent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME).apply {
                            addCategory(Intent.CATEGORY_BROWSABLE)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        startActivity(parsedIntent)
                        if (scheme == "com.fabernovel.idfsubventionjeunes" || scheme == "labaz") {
                            finish()
                        }
                        true
                    } catch (_: Exception) {
                        try {
                            val parsedIntent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                            val fallbackUrl = parsedIntent.getStringExtra("browser_fallback_url")
                            if (!fallbackUrl.isNullOrEmpty()) {
                                view.loadUrl(fallbackUrl)
                                return true
                            }
                        } catch (_: Exception) {}

                        try {
                            val fallbackIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                addCategory(Intent.CATEGORY_BROWSABLE)
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                            }
                            startActivity(fallbackIntent)
                            if (scheme == "com.fabernovel.idfsubventionjeunes" || scheme == "labaz") {
                                finish()
                            }
                            true
                        } catch (_: Exception) {
                            true
                        }
                    }
                }

                val (isBlocked, reason) = isUrlBlocked(url)
                if (isBlocked) {
                    if (activeTab == tab) {
                        showBlockedOverlay(reason)
                    }
                    return true
                }

                if (request.isForMainFrame) {
                    tab.url = url
                    if (activeTab == tab) {
                        txtHost.text = request.url.host ?: url
                    }
                }
                return false
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url.toString()

                // 1. Sous-requête vers un domaine ou mot-clé interdit
                val (isBlocked, _) = isUrlBlocked(url)
                if (isBlocked) {
                    return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                }

                // 2. Exception Captcha : Laisser passer les captchas et contrôles de sécurité
                if (isCaptchaRequest(url, request)) {
                    return super.shouldInterceptRequest(view, request)
                }

                // 3. Bloquer les images matricielles (photos/GIFs) tout en laissant passer les icônes vectorielles (.svg/.ico)
                if (isImageResource(url, request)) {
                    return WebResourceResponse(
                        "image/png",
                        "UTF-8",
                        200,
                        "OK",
                        mapOf("Access-Control-Allow-Origin" to "*"),
                        ByteArrayInputStream(EMPTY_1X1_PNG)
                    )
                }

                // 4. Bloquer les médias audio et vidéo
                if (isMediaResource(url, request)) {
                    return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                }

                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                val (isBlocked, reason) = isUrlBlocked(url)
                if (isBlocked) {
                    view.stopLoading()
                    if (activeTab == tab) {
                        showBlockedOverlay(reason)
                    }
                    return
                }

                tab.url = url
                try {
                    val host = Uri.parse(url).host
                    if (!host.isNullOrEmpty()) {
                        tab.title = host
                    }
                } catch (_: Exception) {}

                if (activeTab == tab) {
                    hideBlockedOverlay()
                    txtHost.text = tab.title
                    showProgress()
                    errorOverlay.visibility = View.GONE
                }
                renderTabs()
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                if (activeTab == tab) {
                    hideProgress()
                }

                // Neutralisation dynamique des médias (vidéo, audio, images matricielles)
                // tout en préservant les icônes vectorielles (.svg/.ico), les dégradés CSS et la lisibilité du texte
                view.evaluateJavascript(
                    """
                    (function() {
                        try {
                            if (!document.getElementById('lt-media-shield')) {
                                var style = document.createElement('style');
                                style.id = 'lt-media-shield';
                                style.textContent =
                                    'video, audio, object[type*="video"], embed[type*="video"] { display: none !important; visibility: hidden !important; width: 0 !important; height: 0 !important; pointer-events: none !important; } ' +
                                    'svg image:not([href^="data:image/svg" i]):not([href$=".svg" i]) { display: none !important; } ' +
                                    'img:not([class*="captcha" i]):not([id*="captcha" i]):not([alt*="captcha" i]):not([src*="captcha" i]):not([src$=".svg" i]):not([src*=".svg?" i]):not([src*=".svg#" i]):not([src^="data:image/svg+xml" i]):not([src$=".ico" i]):not([src*=".ico?" i]):not([data-lt-allow="1"]) { opacity: 0 !important; } ' +
                                    '[style*="data:image/" i]:not([style*="data:image/svg" i]):not([class*="captcha" i]):not([id*="captcha" i]) { background-image: none !important; }';
                                (document.head || document.documentElement).appendChild(style);
                            }

                            function isCaptchaEl(el) {
                                var s = ((el.className && typeof el.className === 'string' ? el.className : '') + ' ' +
                                    (el.id || '') + ' ' +
                                    (el.getAttribute && (el.getAttribute('alt') || '') || '') + ' ' +
                                    (el.getAttribute && (el.getAttribute('src') || '') || '')).toLowerCase();
                                return s.indexOf('captcha') !== -1;
                            }

                            function isAllowedUrl(u) {
                                var s = (u || '').trim().toLowerCase();
                                return s.indexOf('data:image/svg+xml') === 0 ||
                                    /\.svgz?(?:\?|#|$)/.test(s) ||
                                    /\.ico(?:\?|#|$)/.test(s) ||
                                    s.indexOf('captcha') !== -1;
                            }

                            function parseColor(str) {
                                if (!str) return null;
                                var m = str.match(/rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)(?:\s*,\s*([\d.]+))?\s*\)/i);
                                if (!m) return null;
                                return { r: +m[1], g: +m[2], b: +m[3], a: m[4] === undefined ? 1 : parseFloat(m[4]) };
                            }

                            function lum(c) {
                                return (0.2126 * c.r + 0.7152 * c.g + 0.0722 * c.b) / 255;
                            }

                            function effectiveBgLum(el) {
                                var cur = el;
                                while (cur && cur.nodeType === 1) {
                                    var c = parseColor(getComputedStyle(cur).backgroundColor);
                                    if (c && c.a > 0.35) return lum(c);
                                    cur = cur.parentElement;
                                }
                                return 1.0;
                            }

                            function hasInvisibleLightText(box) {
                                var list = [box];
                                var desc = box.querySelectorAll('h1,h2,h3,h4,h5,p,span,a,li,strong,div');
                                for (var k = 0; k < desc.length && list.length < 30; k++) list.push(desc[k]);
                                var checked = 0;
                                for (var i = 0; i < list.length && checked < 20; i++) {
                                    var n = list[i];
                                    var hasDirectText = false;
                                    for (var j = 0; j < n.childNodes.length; j++) {
                                        if (n.childNodes[j].nodeType === 3 && n.childNodes[j].nodeValue.trim().length > 0) {
                                            hasDirectText = true;
                                            break;
                                        }
                                    }
                                    if (!hasDirectText) continue;
                                    var r = n.getBoundingClientRect();
                                    if (r.width < 4 || r.height < 4) continue;
                                    checked++;
                                    var ns = getComputedStyle(n);
                                    if (ns.visibility === 'hidden' || parseFloat(ns.opacity) < 0.2) continue;
                                    var nc = parseColor(ns.color);
                                    if (nc && nc.a > 0.5 && lum(nc) > 0.78 && effectiveBgLum(n) > 0.72) {
                                        return true;
                                    }
                                }
                                return false;
                            }

                            function rescueContainer(box) {
                                if (!box || box.nodeType !== 1 || box.hasAttribute('data-lt-rescued')) return;
                                if (box === document.body || box === document.documentElement) return;
                                var cs = getComputedStyle(box);
                                var ownBg = parseColor(cs.backgroundColor);
                                if (ownBg && ownBg.a > 0.5 && lum(ownBg) <= 0.72) return;
                                if (effectiveBgLum(box) <= 0.72) return;
                                if (hasInvisibleLightText(box)) {
                                    box.style.setProperty('background-color', '#1e293b', 'important');
                                    box.setAttribute('data-lt-rescued', '1');
                                }
                            }

                            function hasRasterBgUrl(bgVal) {
                                if (!bgVal || bgVal.indexOf('url(') === -1) return false;
                                var found = false;
                                bgVal.replace(/url\(\s*(?:"([^"]*)"|'([^']*)'|([^)\s]+))\s*\)/gi, function(m, d, s, u) {
                                    if (!isAllowedUrl(d || s || u || '')) found = true;
                                    return m;
                                });
                                return found;
                            }

                            function neutralize() {
                                document.querySelectorAll('video, audio').forEach(function(v) {
                                    try {
                                        v.pause();
                                        v.removeAttribute('src');
                                        v.src = '';
                                        v.load();
                                    } catch(e) {}
                                });

                                document.querySelectorAll('img').forEach(function(img) {
                                    try {
                                        if (isCaptchaEl(img)) {
                                            img.setAttribute('data-lt-allow', '1');
                                            return;
                                        }
                                        var src = img.currentSrc || img.getAttribute('src') || '';
                                        if (isAllowedUrl(src)) {
                                            img.setAttribute('data-lt-allow', '1');
                                            return;
                                        }
                                        img.removeAttribute('data-lt-allow');
                                        var cs = getComputedStyle(img);
                                        if (cs.position === 'absolute' || cs.position === 'fixed') {
                                            var r = img.getBoundingClientRect();
                                            if (r.width >= 120 && r.height >= 60 && img.parentElement) {
                                                rescueContainer(img.parentElement);
                                            }
                                        }
                                    } catch(e) {}
                                });

                                document.querySelectorAll('[style*="background"]').forEach(function(el) {
                                    try {
                                        if (isCaptchaEl(el)) return;
                                        var bg = el.style && el.style.backgroundImage;
                                        if (!bg || bg.indexOf('url(') === -1) return;
                                        var stripped = false;
                                        var next = bg.replace(/url\(\s*(?:"([^"]*)"|'([^']*)'|([^)\s]+))\s*\)/gi, function(m, d, s, u) {
                                            if (isAllowedUrl(d || s || u || '')) return m;
                                            stripped = true;
                                            return 'none';
                                        });
                                        if (stripped) {
                                            el.style.setProperty('background-image', next, 'important');
                                            el.setAttribute('data-lt-stripped-bg', '1');
                                            rescueContainer(el);
                                        }
                                    } catch(e) {}
                                });

                                document.querySelectorAll('header, section, [class*="hero" i], [class*="banner" i], [class*="cover" i], [data-lt-stripped-bg]').forEach(function(el) {
                                    try {
                                        if (el.hasAttribute('data-lt-rescued')) return;
                                        if (el.hasAttribute('data-lt-stripped-bg') || hasRasterBgUrl(getComputedStyle(el).backgroundImage)) {
                                            rescueContainer(el);
                                        }
                                    } catch(e) {}
                                });
                            }

                            window.__ltNeutralize = neutralize;
                            neutralize();

                            if (!window.__ltShieldObserved) {
                                window.__ltShieldObserved = true;
                                var timer = null;
                                var observer = new MutationObserver(function() {
                                    if (timer) return;
                                    timer = setTimeout(function() {
                                        timer = null;
                                        neutralize();
                                    }, 150);
                                });
                                observer.observe(document.documentElement, { childList: true, subtree: true });
                            }
                        } catch(e) {}
                    })();
                    """.trimIndent(),
                    null
                )
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                super.onReceivedError(view, request, error)
                if (request.isForMainFrame && activeTab == tab) {
                    hideProgress()
                    if (!isNetworkAvailable()) {
                        errorOverlay.visibility = View.VISIBLE
                    }
                }
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (activeTab == tab) {
                    updateProgress(newProgress)
                }
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                super.onReceivedTitle(view, title)
                if (!title.isNullOrEmpty() && title != "about:blank") {
                    tab.title = title
                    if (activeTab == tab) {
                        txtHost.text = title
                    }
                    renderTabs()
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message?
            ): Boolean {
                val newTab = createNewTab(parentTab = tab)
                selectTab(newTab)
                val transport = resultMsg?.obj as? WebView.WebViewTransport
                transport?.webView = newTab.webView
                resultMsg?.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView?) {
                super.onCloseWindow(window)
                closeTab(tab)
            }

            override fun onShowFileChooser(
                view: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback

                val intent = fileChooserParams.createIntent()
                try {
                    filePickerLauncher.launch(intent)
                } catch (e: Exception) {
                    this@MainActivity.filePathCallback = null
                    return false
                }
                return true
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                val audioRequested = request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                if (audioRequested) {
                    if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        request.grant(request.resources)
                    } else {
                        pendingPermissionRequest = request
                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                } else {
                    request.grant(request.resources)
                }
            }
        }

        wv.setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            // Même politique que NoTube : aucun téléchargement de vidéo
            if (isVideoDownload(url, contentDisposition, mimetype)) {
                Toast.makeText(this@MainActivity, R.string.video_download_blocked, Toast.LENGTH_LONG).show()
                return@setDownloadListener
            }
            try {
                val request = DownloadManager.Request(Uri.parse(url)).apply {
                    setMimeType(mimetype)
                    val cookies = CookieManager.getInstance().getCookie(url)
                    addRequestHeader("cookie", cookies)
                    addRequestHeader("User-Agent", userAgent)
                    setDescription("Téléchargement...")
                    val filename = URLUtil.guessFileName(url, contentDisposition, mimetype)
                    setTitle(filename)
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
                }
                val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                dm.enqueue(request)
                Toast.makeText(this@MainActivity, "Téléchargement lancé...", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Erreur téléchargement: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setupActions() {
        btnBack.setOnClickListener {
            handleBackPress()
        }

        btnRefresh.setOnClickListener {
            currentWebView?.reload()
        }

        btnNewTab.setOnClickListener {
            openSearchTab()
        }

        btnSearch.setOnClickListener {
            submitSearch()
        }

        inputSearch.setOnEditorActionListener { _, actionId, event ->
            val isEnter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_GO || isEnter) {
                submitSearch()
                true
            } else false
        }

        btnClose.setOnClickListener {
            val tab = activeTab
            if (tabs.size > 1 && tab != null) {
                closeTab(tab)
            } else {
                finish()
            }
        }

        btnBlockedClose.setOnClickListener {
            val tab = activeTab
            if (tabs.size > 1 && tab != null) {
                closeTab(tab)
            } else {
                finish()
            }
        }

        findViewById<View>(R.id.btnRetry).setOnClickListener {
            val tab = activeTab
            if (tab != null && tab.url.isNotEmpty()) {
                errorOverlay.visibility = View.GONE
                tab.webView.loadUrl(tab.url)
            }
        }
    }

    private fun handleIntent(intent: Intent?) {
        val uri = intent?.data
        if (uri != null && (uri.scheme == "http" || uri.scheme == "https")) {
            val targetUrl = uri.toString()
            val (isBlocked, reason) = isUrlBlocked(targetUrl)
            if (isBlocked) {
                showBlockedOverlay(reason)
                return
            }

            hideBlockedOverlay()
            emptyState.visibility = View.GONE

            if (tabs.isNotEmpty() && activeTab != null && activeTab!!.url.isNotEmpty() && activeTab!!.url != "about:blank") {
                val newTab = createNewTab()
                selectTab(newTab)
                newTab.webView.loadUrl(targetUrl)
            } else {
                val tab = if (tabs.isEmpty()) createNewTab().also { selectTab(it) } else activeTab!!
                tab.isSearchPage = false
                tab.webView.loadUrl(targetUrl)
            }
        } else {
            if (tabs.isEmpty()) {
                hideBlockedOverlay()
                openSearchTab()
            }
        }
    }

    private fun openSearchTab() {
        val tab = createNewTab()
        tab.isSearchPage = true
        selectTab(tab)
        inputSearch.setText("")
        inputSearch.requestFocus()
        inputSearch.post {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(inputSearch, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun submitSearch() {
        val tab = activeTab ?: return
        val target = buildTargetFromInput(inputSearch.text.toString()) ?: return

        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(inputSearch.windowToken, 0)

        // Même filtre que pour n'importe quel lien : sites et mots-clés bloqués restent inaccessibles
        val (isBlocked, reason) = isUrlBlocked(target)
        if (isBlocked) {
            showBlockedOverlay(reason)
            return
        }

        tab.isSearchPage = false
        emptyState.visibility = View.GONE
        tab.webView.visibility = View.VISIBLE
        tab.webView.loadUrl(target)
    }

    private fun buildTargetFromInput(raw: String): String? {
        val q = raw.trim()
        if (q.isEmpty()) return null
        val hasScheme = q.startsWith("http://", ignoreCase = true) || q.startsWith("https://", ignoreCase = true)
        val looksLikeAddress = !q.contains(' ') && q.contains('.') && !q.endsWith(".")
        return when {
            hasScheme -> q
            looksLikeAddress -> "https://$q"
            else -> "https://www.google.com/search?q=${Uri.encode(q)}&safe=active"
        }
    }

    private fun isVideoDownload(url: String, contentDisposition: String?, mimeType: String?): Boolean {
        val mime = mimeType?.lowercase() ?: ""
        if (mime.startsWith("video/") ||
            mime == "application/vnd.apple.mpegurl" ||
            mime == "application/x-mpegurl"
        ) return true

        val videoExtensions = listOf(
            ".mp4", ".webm", ".mkv", ".mov", ".m4v", ".avi", ".flv", ".ogv", ".wmv", ".3gp", ".m3u8"
        )
        val urlPath = try { Uri.parse(url).path?.lowercase() ?: "" } catch (_: Exception) { "" }
        val disposition = contentDisposition?.lowercase() ?: ""
        val guessedName = URLUtil.guessFileName(url, contentDisposition, mimeType).lowercase()
        return videoExtensions.any { ext ->
            urlPath.endsWith(ext) || guessedName.endsWith(ext) || disposition.contains("$ext\"") ||
                disposition.contains("$ext;") || disposition.endsWith(ext)
        }
    }

    private fun isUrlBlocked(url: String): Pair<Boolean, String> {
        val uri = try { Uri.parse(url) } catch (_: Exception) { return Pair(false, "") }
        val scheme = uri.scheme?.lowercase() ?: ""
        if (scheme != "http" && scheme != "https") {
            return Pair(false, "")
        }
        val host = uri.host?.lowercase() ?: ""
        val path = uri.path?.lowercase() ?: ""
        val query = uri.query?.lowercase() ?: ""

        // Exception vitale : comptes Google, FranceConnect et connexion Labaz / IdP
        if (host == "accounts.google.com" || host == "myaccount.google.com" ||
            host == "franceconnect.gouv.fr" || host.endsWith(".franceconnect.gouv.fr") ||
            host == "iledefrance.fr" || host.endsWith(".iledefrance.fr")
        ) {
            return Pair(false, "")
        }

        // 1. Moteurs de recherche : Google est autorisé (recherche intégrée à l'app, filtrée par mots-clés),
        //    les autres moteurs restent bloqués.
        if (host.endsWith("bing.com") && path.startsWith("/search")) {
            return Pair(true, "Moteur de recherche non autorisé")
        }
        if (host.endsWith("yahoo.com") && path.startsWith("/search")) {
            return Pair(true, "Moteur de recherche non autorisé")
        }

        // 2. Vérification des domaines bloqués
        if (host.contains("monlycee") || host.contains("monlycée") || host.contains("xn--monlyce")) {
            return Pair(true, "Site bloqué : monlycée.net")
        }
        for (blocked in BLOCKED_HOSTS) {
            if (host == blocked || host.endsWith(".$blocked")) {
                return Pair(true, "Site bloqué : $blocked")
            }
        }

        // 3. Vérification des mots-clés dans l'hôte, le chemin ou la requête
        val fullTarget = "$host$path?$query"
        for (kw in BLOCKED_KEYWORDS) {
            if (fullTarget.contains(kw)) {
                return Pair(true, "Contenu bloqué (mot-clé '$kw')")
            }
        }
        for ((kw, regex) in BOUNDARY_BLOCKED_KEYWORDS) {
            if (regex.containsMatchIn(fullTarget)) {
                return Pair(true, "Contenu bloqué (mot-clé '$kw')")
            }
        }

        return Pair(false, "")
    }

    private fun isCaptchaRequest(url: String, request: WebResourceRequest): Boolean {
        val lowerUrl = url.lowercase()
        val host = try { Uri.parse(url).host?.lowercase() ?: "" } catch (_: Exception) { "" }
        val path = try { Uri.parse(url).path?.lowercase() ?: "" } catch (_: Exception) { "" }

        // 1. Domaines dédiés aux captchas et défis de sécurité
        if (host.contains("recaptcha") ||
            host.contains("hcaptcha") ||
            host.contains("arkoselabs") ||
            host.contains("funcaptcha") ||
            host.contains("geetest") ||
            host.contains("turnstile") ||
            (host.endsWith("cloudflare.com") && (path.contains("turnstile") || path.contains("challenge"))) ||
            ((host.endsWith("google.com") || host.endsWith("gstatic.com")) && path.contains("recaptcha"))
        ) {
            return true
        }

        // 2. Mots-clés Captcha dans le chemin ou l'URL
        if (path.contains("captcha") ||
            path.contains("recaptcha") ||
            path.contains("hcaptcha") ||
            path.contains("turnstile") ||
            path.contains("challenge-platform") ||
            lowerUrl.contains("captcha") ||
            lowerUrl.contains("recaptcha")
        ) {
            return true
        }

        // 3. Header Referer
        val referer = request.requestHeaders?.get("Referer")
            ?: request.requestHeaders?.get("referer")
            ?: ""
        val lowerReferer = referer.lowercase()
        if (lowerReferer.contains("recaptcha") ||
            lowerReferer.contains("hcaptcha") ||
            lowerReferer.contains("turnstile") ||
            lowerReferer.contains("arkoselabs") ||
            lowerReferer.contains("captcha")
        ) {
            return true
        }

        return false
    }

    private fun isSvgOrIconResource(path: String, accept: String): Boolean {
        if (path.endsWith(".svg") || path.endsWith(".svgz") || path.endsWith(".ico")) {
            return true
        }
        if (accept == "image/svg+xml" || accept.startsWith("image/svg+xml")) {
            return true
        }
        return false
    }

    private fun isImageResource(url: String, request: WebResourceRequest): Boolean {
        if (request.isForMainFrame) return false

        val headers = request.requestHeaders ?: emptyMap()
        val secFetchDest = (headers["Sec-Fetch-Dest"] ?: headers["sec-fetch-dest"] ?: "").lowercase()
        val accept = (headers["Accept"] ?: headers["accept"] ?: "").lowercase()
        val uri = try { Uri.parse(url) } catch (_: Exception) { null }
        val host = uri?.host?.lowercase() ?: ""
        val path = uri?.path?.lowercase() ?: ""

        // 1. Ne jamais bloquer les ressources non-images (JS, CSS, polices, documents, iframes, workers)
        val nonImageDestinations = setOf(
            "document", "iframe", "frame", "script", "style", "font",
            "worker", "sharedworker", "serviceworker", "manifest", "xslt", "track"
        )
        if (secFetchDest in nonImageDestinations) {
            return false
        }

        val nonImageExtensions = listOf(
            ".js", ".mjs", ".cjs", ".css", ".json", ".woff", ".woff2", ".ttf",
            ".otf", ".eot", ".map", ".wasm", ".xml", ".txt", ".html", ".htm"
        )
        if (nonImageExtensions.any { path.endsWith(it) }) {
            return false
        }

        if (accept.startsWith("text/css") ||
            accept.contains("application/json") ||
            accept.contains("text/javascript") ||
            accept.contains("application/javascript")
        ) {
            return false
        }

        // 2. Autoriser les icônes vectorielles (.svg/.svgz) et favicons (.ico) pour garder l'UI propre et lisible
        if (isSvgOrIconResource(path, accept)) {
            return false
        }

        // 3. Headers explicites d'image (matricielle)
        if (secFetchDest == "image") return true

        if (accept.startsWith("image/") || (accept.contains("image/") && !accept.contains("text/html"))) {
            return true
        }

        // 4. CDN photos connus (sans bloquer les CDN JS/CSS comme static.licdn.com ni les téléchargements Drive)
        if (host.contains("media.licdn.com") || host.contains("fetimg.com") || host.contains("pinimg.com") ||
            host.contains("i.imgur.com") || host.contains("pbs.twimg.com") || host.contains("gravatar.com") ||
            host.contains("fbcdn.net") || host.contains("cdninstagram.com") ||
            ((host.startsWith("lh3.") || host.startsWith("lh4.") || host.startsWith("lh5.") || host.startsWith("lh6.")) &&
                host.endsWith("googleusercontent.com") && !url.contains("recaptcha"))
        ) {
            return true
        }

        val lowerUrl = url.lowercase()

        // 5. Extensions d'images matricielles (photos/GIFs)
        val imageExtensions = listOf(
            ".png", ".jpg", ".jpeg", ".gif", ".webp", ".bmp", ".avif", ".tif", ".tiff", ".heic", ".heif", ".jfif"
        )
        if (imageExtensions.any { ext ->
                path.endsWith(ext) || lowerUrl.contains("$ext?") || lowerUrl.contains("$ext/") || lowerUrl.contains("$ext&")
            }) {
            return true
        }

        // 6. Motifs d'URL typiques des serveurs de photos CDN (hors pages HTML)
        if (!accept.contains("text/html") && (
                path.contains("/dms/image") || path.contains("/images/") || path.contains("/img/") ||
                path.contains("/photos/") || path.contains("/photo/") || path.contains("/avatars/") ||
                path.contains("/avatar/") || path.contains("/profile-displayphoto") ||
                lowerUrl.contains("format=jpg") || lowerUrl.contains("format=jpeg") ||
                lowerUrl.contains("format=png") || lowerUrl.contains("format=webp") ||
                lowerUrl.contains("format=avif") || lowerUrl.contains("format=gif")
            )) {
            return true
        }

        return false
    }

    private fun isMediaResource(url: String, request: WebResourceRequest): Boolean {
        if (request.isForMainFrame) return false

        val headers = request.requestHeaders ?: emptyMap()
        val secFetchDest = (headers["Sec-Fetch-Dest"] ?: headers["sec-fetch-dest"] ?: "").lowercase()
        if (secFetchDest == "video" || secFetchDest == "audio") return true

        val nonMediaDestinations = setOf(
            "document", "iframe", "frame", "script", "style", "font",
            "image", "worker", "sharedworker", "serviceworker", "manifest", "xslt"
        )
        if (secFetchDest in nonMediaDestinations) return false

        val accept = (headers["Accept"] ?: headers["accept"] ?: "").lowercase()
        if (accept.startsWith("video/") || accept.startsWith("audio/")) return true

        val path = try { Uri.parse(url).path?.lowercase() ?: "" } catch (_: Exception) { "" }
        val mediaExtensions = listOf(
            ".mp4", ".webm", ".mov", ".m4v", ".m3u8", ".ts", ".flv", ".avi", ".mkv", ".ogv",
            ".mp3", ".wav", ".m4a", ".aac", ".ogg", ".flac", ".opus"
        )
        return mediaExtensions.any { path.endsWith(it) }
    }

    private fun showBlockedOverlay(reason: String) {
        txtBlockedDesc.text = reason.ifEmpty { getString(R.string.blocked_site_desc) }
        blockedOverlay.visibility = View.VISIBLE
        activeTab?.webView?.visibility = View.GONE
        emptyState.visibility = View.GONE
        hideProgress()
    }

    private fun hideBlockedOverlay() {
        blockedOverlay.visibility = View.GONE
        activeTab?.webView?.visibility = View.VISIBLE
    }

    private fun showProgress() {
        progressContainer.visibility = View.VISIBLE
    }

    private fun hideProgress() {
        progressContainer.visibility = View.GONE
    }

    private fun updateProgress(progress: Int) {
        if (progress >= 100) {
            hideProgress()
            return
        }
        showProgress()
        val totalWidth = progressContainer.width
        if (totalWidth > 0) {
            val params = progressBar.layoutParams
            params.width = (totalWidth * (progress / 100f)).toInt()
            progressBar.layoutParams = params
        }
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val capabilities = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun handleBackPress() {
        when {
            blockedOverlay.visibility == View.VISIBLE -> {
                val tab = activeTab
                if (tabs.size > 1 && tab != null) {
                    closeTab(tab)
                } else {
                    finish()
                }
            }
            errorOverlay.visibility == View.VISIBLE -> {
                errorOverlay.visibility = View.GONE
                val tab = activeTab
                if (tab != null && tab.url.isNotEmpty()) {
                    tab.webView.loadUrl(tab.url)
                } else if (tabs.isEmpty()) {
                    emptyState.visibility = View.VISIBLE
                }
            }
            emptyState.visibility == View.VISIBLE && activeTab?.isSearchPage == true -> {
                val tab = activeTab
                if (tabs.size > 1 && tab != null) {
                    closeTab(tab)
                } else {
                    finish()
                }
            }
            currentWebView?.canGoBack() == true -> {
                currentWebView?.goBack()
            }
            tabs.size > 1 && activeTab != null -> {
                activeTab?.let { closeTab(it) }
            }
            else -> {
                @Suppress("DEPRECATION")
                super.onBackPressed()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        handleBackPress()
    }

    override fun onResume() {
        super.onResume()
        tabs.forEach { it.webView.onResume() }
    }

    override fun onPause() {
        super.onPause()
        tabs.forEach { it.webView.onPause() }
    }

    override fun onDestroy() {
        super.onDestroy()
        for (tab in tabs) {
            tab.webView.stopLoading()
            tab.webView.removeAllViews()
            tab.webView.destroy()
        }
        tabs.clear()
    }
}
