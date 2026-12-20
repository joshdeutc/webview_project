package fr.monlycee.kiosk

import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.resume

object WebViewCookieInjector {

    suspend fun clearAllCookies() = withContext(Dispatchers.Main) {
        val cm = CookieManager.getInstance()
        removeAllCookiesAwait(cm)
        cm.flush()
    }

    suspend fun clearAndInject(cookies: List<RemoteCookie>) = withContext(Dispatchers.Main) {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        removeAllCookiesAwait(cm)

        val dateFormat = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("GMT")
        }

        for (cookie in cookies) {
            val cleanHost = cookie.domain.trim().trimStart('.')
            if (cleanHost.isEmpty()) continue
            val cookieUrl = "https://$cleanHost/"
            val header = buildCookieHeader(cookie, dateFormat)
            setCookieAwait(cm, cookieUrl, header)
        }

        cm.flush()
    }

    private fun buildCookieHeader(cookie: RemoteCookie, dateFormat: SimpleDateFormat): String {
        val sb = StringBuilder()
        sb.append(cookie.name).append('=').append(cookie.value)
        sb.append("; Domain=").append(cookie.domain)
        sb.append("; Path=").append(cookie.path.ifBlank { "/" })
        if (cookie.secure) {
            sb.append("; Secure")
        }
        if (cookie.httpOnly) {
            sb.append("; HttpOnly")
        }
        if (!cookie.sameSite.isNullOrBlank()) {
            sb.append("; SameSite=").append(cookie.sameSite)
        }
        val expiresSec = cookie.expires
        if (expiresSec != null && expiresSec > 0) {
            val millis = (expiresSec * 1000.0).toLong()
            sb.append("; Expires=").append(dateFormat.format(Date(millis)))
        }
        return sb.toString()
    }

    private suspend fun removeAllCookiesAwait(cm: CookieManager) {
        suspendCancellableCoroutine<Unit> { cont ->
            cm.removeAllCookies {
                if (cont.isActive) cont.resume(Unit)
            }
        }
    }

    private suspend fun setCookieAwait(cm: CookieManager, url: String, value: String) {
        suspendCancellableCoroutine<Unit> { cont ->
            cm.setCookie(url, value) {
                if (cont.isActive) cont.resume(Unit)
            }
        }
    }
}
