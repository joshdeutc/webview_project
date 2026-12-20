package fr.monlycee.kiosk

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MonLyceeViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val MAX_FORCE_REFRESH_ATTEMPTS = 2
    }

    sealed class UiState {
        data class Loading(val message: String) : UiState()
        data class Ready(val targetUrl: String, val loadToken: Long) : UiState()
        data class Error(val message: String) : UiState()
        data class LoggedOut(val message: String) : UiState()
    }

    val configStore = KioskConfigStore(application)
    private val apiClient = SessionApiClient()

    private val _uiState = MutableStateFlow<UiState>(
        UiState.Loading(application.getString(R.string.connecting))
    )
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private var forceRefreshAttempts = 0
    private var loadCounter = 0L
    private var sessionInitialized = false

    fun startInitialSessionIfNeeded() {
        if (sessionInitialized) return
        sessionInitialized = true
        forceRefreshAttempts = 0
        loadSession(force = false, loadingText = getApplication<Application>().getString(R.string.connecting))
    }

    fun retryConnection() {
        forceRefreshAttempts = 0
        loadSession(force = false, loadingText = getApplication<Application>().getString(R.string.connecting))
    }

    fun refreshSessionForced() {
        forceRefreshAttempts = 0
        loadSession(force = true, loadingText = getApplication<Application>().getString(R.string.renewing_session))
    }

    fun onLoginRedirectDetected() {
        val app = getApplication<Application>()
        if (forceRefreshAttempts >= MAX_FORCE_REFRESH_ATTEMPTS) {
            _uiState.value = UiState.Error(app.getString(R.string.error_session_expired_max))
            return
        }
        forceRefreshAttempts++
        loadSession(force = true, loadingText = app.getString(R.string.renewing_session))
    }

    fun onPageLoadedCleanly() {
        forceRefreshAttempts = 0
    }

    fun logout() {
        val app = getApplication<Application>()
        _uiState.value = UiState.Loading(app.getString(R.string.connecting))
        viewModelScope.launch {
            WebViewCookieInjector.clearAllCookies()
            val serverUrl = configStore.getServerUrl()
            val apiKey = configStore.getApiKey()
            if (serverUrl.isNotEmpty() && apiKey.isNotEmpty()) {
                apiClient.clearServerCache(serverUrl, apiKey)
            }
            forceRefreshAttempts = 0
            _uiState.value = UiState.LoggedOut(app.getString(R.string.logged_out_message))
        }
    }

    private fun loadSession(force: Boolean, loadingText: String) {
        val app = getApplication<Application>()
        val serverUrl = configStore.getServerUrl()
        val apiKey = configStore.getApiKey()

        if (serverUrl.isEmpty() || apiKey.isEmpty()) {
            _uiState.value = UiState.Error(app.getString(R.string.error_missing_config))
            return
        }
        if (!serverUrl.startsWith("https://", ignoreCase = true)) {
            _uiState.value = UiState.Error(app.getString(R.string.error_https_required))
            return
        }

        _uiState.value = UiState.Loading(loadingText)
        viewModelScope.launch {
            when (val result = apiClient.fetchCookies(serverUrl, apiKey, force)) {
                is ApiResult.Success -> {
                    WebViewCookieInjector.clearAndInject(result.data)
                    loadCounter++
                    _uiState.value = UiState.Ready(KioskConfigStore.HOME_URL, loadCounter)
                }
                is ApiResult.Unauthorized -> {
                    _uiState.value = UiState.Error(app.getString(R.string.error_invalid_key))
                }
                is ApiResult.Forbidden -> {
                    // Affiche tel quel le champ "detail" renvoyé par le serveur (hors plage horaire)
                    _uiState.value = UiState.Error(result.detail)
                }
                is ApiResult.Error -> {
                    _uiState.value = UiState.Error(result.message)
                }
            }
        }
    }
}
