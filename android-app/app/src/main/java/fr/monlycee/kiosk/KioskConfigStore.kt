package fr.monlycee.kiosk

import android.content.Context
import android.net.Uri

class KioskConfigStore(context: Context) {

    companion object {
        const val HOME_URL = "https://psn.monlycee.net/"
        private const val PREFS_NAME = "monlycee_kiosk_prefs"
        private const val KEY_SERVER_URL = "server_url_override"
        private const val KEY_API_KEY = "api_key_override"
        private const val KEY_ALLOWED_DOMAINS = "allowed_domains_override"

        val DEFAULT_ALLOWED_DOMAINS = listOf(
            "monlycee.net",
            "*.monlycee.net",
            "iledefrance.fr",
            "*.iledefrance.fr",
            "index-education.net",
            "*.index-education.net"
        )
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getServerUrl(): String {
        val override = prefs.getString(KEY_SERVER_URL, null)?.trim()
        val raw = if (!override.isNullOrEmpty()) override else BuildConfig.SERVER_URL
        return raw.trim().trimEnd('/')
    }

    fun getApiKey(): String {
        val override = prefs.getString(KEY_API_KEY, null)?.trim()
        val raw = if (!override.isNullOrEmpty()) override else BuildConfig.API_KEY
        return raw.trim()
    }

    fun getParentPin(): String = BuildConfig.PARENT_PIN.ifBlank { "0000" }

    fun getAllowedDomains(): List<String> {
        val raw = prefs.getString(KEY_ALLOWED_DOMAINS, null)?.trim()
        if (raw.isNullOrEmpty()) return DEFAULT_ALLOWED_DOMAINS
        val parsed = raw.split(',', '\n', ';')
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        return parsed.ifEmpty { DEFAULT_ALLOWED_DOMAINS }
    }

    fun saveParentSettings(serverUrl: String, apiKey: String, allowedDomainsRaw: String) {
        prefs.edit()
            .putString(KEY_SERVER_URL, serverUrl.trim().trimEnd('/'))
            .putString(KEY_API_KEY, apiKey.trim())
            .putString(KEY_ALLOWED_DOMAINS, allowedDomainsRaw.trim())
            .apply()
    }

    fun resetParentSettings() {
        prefs.edit()
            .remove(KEY_SERVER_URL)
            .remove(KEY_API_KEY)
            .remove(KEY_ALLOWED_DOMAINS)
            .apply()
    }

    fun isUrlAllowed(url: String): Boolean {
        val uri = try {
            Uri.parse(url)
        } catch (_: Exception) {
            return false
        }
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme == "about" || scheme == "data" || scheme == "blob") {
            return true
        }
        if (scheme != "https") {
            return false
        }
        val host = uri.host?.lowercase() ?: return false
        return getAllowedDomains().any { pattern -> matchesDomain(host, pattern) }
    }

    fun isLoginRedirectUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("keycloak") ||
            lower.contains("login-actions") ||
            lower.contains("/auth/")
    }

    private fun matchesDomain(host: String, rawPattern: String): Boolean {
        val pattern = rawPattern.trim().lowercase()
        if (pattern.isEmpty()) return false
        return if (pattern.startsWith("*.")) {
            val base = pattern.removePrefix("*.")
            host == base || host.endsWith(".$base")
        } else {
            host == pattern
        }
    }
}
