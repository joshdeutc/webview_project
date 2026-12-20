package fr.monlycee.kiosk

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.text.InputType
import android.view.View
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private val viewModel: MonLyceeViewModel by viewModels()

    private lateinit var rootLayout: LinearLayout
    private lateinit var btnHome: ImageButton
    private lateinit var btnMenu: ImageButton
    private lateinit var progressBar: ProgressBar
    private lateinit var webView: WebView
    private lateinit var loadingOverlay: LinearLayout
    private lateinit var txtLoadingMessage: TextView
    private lateinit var errorOverlay: LinearLayout
    private lateinit var txtErrorMessage: TextView
    private lateinit var btnRetry: MaterialButton
    private lateinit var blockedOverlay: LinearLayout
    private lateinit var txtBlockedUrl: TextView
    private lateinit var btnBackHome: MaterialButton

    private var lastLoadedToken: Long = -1L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        bindViews()
        setupInsets()
        configureWebView()
        setupControls()
        setupBackNavigation()
        observeViewModel()

        viewModel.startInitialSessionIfNeeded()
    }

    private fun bindViews() {
        rootLayout = findViewById(R.id.rootLayout)
        btnHome = findViewById(R.id.btnHome)
        btnMenu = findViewById(R.id.btnMenu)
        progressBar = findViewById(R.id.progressBar)
        webView = findViewById(R.id.webView)
        loadingOverlay = findViewById(R.id.loadingOverlay)
        txtLoadingMessage = findViewById(R.id.txtLoadingMessage)
        errorOverlay = findViewById(R.id.errorOverlay)
        txtErrorMessage = findViewById(R.id.txtErrorMessage)
        btnRetry = findViewById(R.id.btnRetry)
        blockedOverlay = findViewById(R.id.blockedOverlay)
        txtBlockedUrl = findViewById(R.id.txtBlockedUrl)
        btnBackHome = findViewById(R.id.btnBackHome)
    }

    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
        }

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.webViewClient = KioskWebViewClient()
        webView.webChromeClient = KioskWebChromeClient()
        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            handleDownload(url, userAgent, contentDisposition, mimeType)
        }
    }

    private fun setupControls() {
        btnHome.setOnClickListener {
            goHome()
        }

        btnRetry.setOnClickListener {
            viewModel.retryConnection()
        }

        btnBackHome.setOnClickListener {
            blockedOverlay.visibility = View.GONE
            if (webView.url.isNullOrBlank() || !viewModel.configStore.isUrlAllowed(webView.url!!)) {
                goHome()
            } else {
                webView.visibility = View.VISIBLE
            }
        }

        btnMenu.setOnClickListener { anchor ->
            val popup = PopupMenu(this, anchor)
            popup.menu.add(0, 1, 0, R.string.menu_refresh_session)
            popup.menu.add(0, 2, 1, R.string.menu_logout)
            popup.menu.add(0, 3, 2, R.string.menu_home)
            popup.menu.add(0, 4, 3, R.string.menu_pin_screen)
            popup.menu.add(0, 5, 4, R.string.menu_parent_settings)
            popup.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> {
                        viewModel.refreshSessionForced()
                        true
                    }
                    2 -> {
                        webView.stopLoading()
                        webView.loadUrl("about:blank")
                        viewModel.logout()
                        true
                    }
                    3 -> {
                        goHome()
                        true
                    }
                    4 -> {
                        try {
                            startLockTask()
                        } catch (_: Exception) {
                            Toast.makeText(
                                this,
                                "Activez l'épinglage d'écran dans Paramètres > Sécurité",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        true
                    }
                    5 -> {
                        promptParentPin()
                        true
                    }
                    else -> false
                }
            }
            popup.show()
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    blockedOverlay.visibility == View.VISIBLE -> {
                        blockedOverlay.visibility = View.GONE
                        webView.visibility = View.VISIBLE
                    }
                    webView.canGoBack() -> webView.goBack()
                    // Mode kiosque : le bouton Retour ne ferme jamais l'application
                }
            }
        })
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    renderState(state)
                }
            }
        }
    }

    private fun renderState(state: MonLyceeViewModel.UiState) {
        when (state) {
            is MonLyceeViewModel.UiState.Loading -> {
                txtLoadingMessage.text = state.message
                loadingOverlay.visibility = View.VISIBLE
                errorOverlay.visibility = View.GONE
                blockedOverlay.visibility = View.GONE
                webView.visibility = View.INVISIBLE
            }
            is MonLyceeViewModel.UiState.Ready -> {
                errorOverlay.visibility = View.GONE
                blockedOverlay.visibility = View.GONE
                if (state.loadToken != lastLoadedToken) {
                    lastLoadedToken = state.loadToken
                    webView.stopLoading()
                    webView.loadUrl(state.targetUrl)
                } else {
                    loadingOverlay.visibility = View.GONE
                    webView.visibility = View.VISIBLE
                }
            }
            is MonLyceeViewModel.UiState.Error -> {
                loadingOverlay.visibility = View.GONE
                blockedOverlay.visibility = View.GONE
                webView.visibility = View.INVISIBLE
                txtErrorMessage.text = state.message
                btnRetry.setText(R.string.retry)
                errorOverlay.visibility = View.VISIBLE
            }
            is MonLyceeViewModel.UiState.LoggedOut -> {
                loadingOverlay.visibility = View.GONE
                blockedOverlay.visibility = View.GONE
                webView.visibility = View.INVISIBLE
                txtErrorMessage.text = state.message
                btnRetry.setText(R.string.reconnect)
                errorOverlay.visibility = View.VISIBLE
            }
        }
    }

    private fun goHome() {
        blockedOverlay.visibility = View.GONE
        if (viewModel.uiState.value is MonLyceeViewModel.UiState.Ready) {
            webView.visibility = View.VISIBLE
            webView.loadUrl(KioskConfigStore.HOME_URL)
        } else {
            viewModel.retryConnection()
        }
    }

    private fun showBlockedOverlay(url: String) {
        val host = try { Uri.parse(url).host } catch (_: Exception) { null }
        txtBlockedUrl.text = if (!host.isNullOrBlank()) {
            "${getString(R.string.blocked_desc)}\n($host)"
        } else {
            getString(R.string.blocked_desc)
        }
        blockedOverlay.visibility = View.VISIBLE
        webView.visibility = View.INVISIBLE
    }

    private fun handleDownload(
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String
    ) {
        if (!viewModel.configStore.isUrlAllowed(url)) {
            showBlockedOverlay(url)
            return
        }
        try {
            val filename = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(mimeType)
                val cookies = CookieManager.getInstance().getCookie(url)
                if (!cookies.isNullOrEmpty()) {
                    addRequestHeader("Cookie", cookies)
                }
                addRequestHeader("User-Agent", userAgent)
                setTitle(filename)
                setDescription(getString(R.string.app_name))
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
            }
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            Toast.makeText(this, R.string.download_started, Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, R.string.download_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun promptParentPin() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "Code PIN parent"
        }
        AlertDialog.Builder(this)
            .setTitle("Accès parent")
            .setView(input)
            .setPositiveButton("Valider") { _, _ ->
                if (input.text.toString() == viewModel.configStore.getParentPin()) {
                    showParentSettingsDialog()
                } else {
                    Toast.makeText(this, "Code PIN incorrect", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun showParentSettingsDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
        }
        val inputServer = EditText(this).apply {
            hint = "SERVER_URL (https://...)"
            setText(viewModel.configStore.getServerUrl())
        }
        val inputApiKey = EditText(this).apply {
            hint = "API_KEY (laisser vide pour garder l'actuelle)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(viewModel.configStore.getApiKey())
        }
        val inputDomains = EditText(this).apply {
            hint = "Domaines autorisés (séparés par virgule)"
            minLines = 3
            setText(viewModel.configStore.getAllowedDomains().joinToString(", "))
        }
        container.addView(inputServer)
        container.addView(inputApiKey)
        container.addView(inputDomains)

        AlertDialog.Builder(this)
            .setTitle("Paramètres parent")
            .setView(container)
            .setPositiveButton("Enregistrer") { _, _ ->
                viewModel.configStore.saveParentSettings(
                    inputServer.text.toString(),
                    inputApiKey.text.toString(),
                    inputDomains.text.toString()
                )
                viewModel.refreshSessionForced()
            }
            .setNeutralButton("Réinitialiser") { _, _ ->
                viewModel.configStore.resetParentSettings()
                viewModel.refreshSessionForced()
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private inner class KioskWebViewClient : WebViewClient() {

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            if (request.isForMainFrame && viewModel.configStore.isLoginRedirectUrl(url)) {
                view.stopLoading()
                viewModel.onLoginRedirectDetected()
                return true
            }
            if (!viewModel.configStore.isUrlAllowed(url)) {
                if (request.isForMainFrame) {
                    showBlockedOverlay(url)
                }
                return true
            }
            return false
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            if (viewModel.configStore.isLoginRedirectUrl(url)) {
                view.stopLoading()
                viewModel.onLoginRedirectDetected()
                return
            }
            if (!viewModel.configStore.isUrlAllowed(url)) {
                view.stopLoading()
                showBlockedOverlay(url)
            }
        }

        override fun onPageFinished(view: WebView, url: String) {
            super.onPageFinished(view, url)
            progressBar.visibility = View.GONE
            if (viewModel.configStore.isLoginRedirectUrl(url)) {
                viewModel.onLoginRedirectDetected()
                return
            }
            if (viewModel.configStore.isUrlAllowed(url) &&
                viewModel.uiState.value is MonLyceeViewModel.UiState.Ready
            ) {
                loadingOverlay.visibility = View.GONE
                webView.visibility = View.VISIBLE
                viewModel.onPageLoadedCleanly()
            }
        }
    }

    private inner class KioskWebChromeClient : WebChromeClient() {

        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (newProgress in 1..99) {
                progressBar.visibility = View.VISIBLE
                progressBar.progress = newProgress
            } else {
                progressBar.visibility = View.GONE
            }
        }

        override fun onCreateWindow(
            view: WebView?,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: android.os.Message?
        ): Boolean {
            // Gère window.open dans la même WebView (en appliquant la liste blanche)
            val tempWebView = WebView(this@MainActivity).apply {
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                        val targetUrl = request.url.toString()
                        if (viewModel.configStore.isLoginRedirectUrl(targetUrl)) {
                            viewModel.onLoginRedirectDetected()
                        } else if (viewModel.configStore.isUrlAllowed(targetUrl)) {
                            webView.loadUrl(targetUrl)
                        } else {
                            showBlockedOverlay(targetUrl)
                        }
                        v.destroy()
                        return true
                    }
                }
            }
            val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
            transport.webView = tempWebView
            resultMsg.sendToTarget()
            return true
        }
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onPause() {
        super.onPause()
        webView.onPause()
    }

    override fun onDestroy() {
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }
}
