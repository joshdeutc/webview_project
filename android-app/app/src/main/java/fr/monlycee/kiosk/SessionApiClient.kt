package fr.monlycee.kiosk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class RemoteCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String,
    val secure: Boolean,
    val httpOnly: Boolean,
    val expires: Double?,
    val sameSite: String?
)

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    data object Unauthorized : ApiResult<Nothing>()
    data class Forbidden(val detail: String) : ApiResult<Nothing>()
    data class Error(val message: String) : ApiResult<Nothing>()
}

class SessionApiClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun fetchCookies(
        serverUrl: String,
        apiKey: String,
        force: Boolean
    ): ApiResult<List<RemoteCookie>> = withContext(Dispatchers.IO) {
        if (!serverUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext ApiResult.Error("L'URL du serveur doit utiliser HTTPS.")
        }
        val endpoint = if (force) "$serverUrl/get-cookies?force=true" else "$serverUrl/get-cookies"
        val request = Request.Builder()
            .url(endpoint)
            .get()
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Accept", "application/json")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                when (response.code) {
                    in 200..299 -> parseCookiesResponse(bodyStr)
                    401 -> ApiResult.Unauthorized
                    403 -> ApiResult.Forbidden(extractDetail(bodyStr))
                    else -> ApiResult.Error("Erreur serveur (${response.code}). Veuillez réessayer.")
                }
            }
        } catch (e: IOException) {
            ApiResult.Error("Erreur réseau : ${e.localizedMessage ?: "serveur inaccessible"}")
        } catch (e: Exception) {
            ApiResult.Error("Erreur inattendue : ${e.localizedMessage ?: "inconnue"}")
        }
    }

    suspend fun clearServerCache(
        serverUrl: String,
        apiKey: String
    ): ApiResult<Unit> = withContext(Dispatchers.IO) {
        if (!serverUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext ApiResult.Error("L'URL du serveur doit utiliser HTTPS.")
        }
        val request = Request.Builder()
            .url("$serverUrl/clear-cache")
            .post(ByteArray(0).toRequestBody(null))
            .addHeader("Authorization", "Bearer $apiKey")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    in 200..299 -> ApiResult.Success(Unit)
                    401 -> ApiResult.Unauthorized
                    403 -> ApiResult.Forbidden(extractDetail(response.body?.string().orEmpty()))
                    else -> ApiResult.Error("Erreur serveur (${response.code}).")
                }
            }
        } catch (e: IOException) {
            ApiResult.Error("Erreur réseau : ${e.localizedMessage ?: "serveur inaccessible"}")
        }
    }

    private fun parseCookiesResponse(jsonStr: String): ApiResult<List<RemoteCookie>> {
        return try {
            val root = JSONObject(jsonStr)
            val arr = root.getJSONArray("cookies")
            val cookies = ArrayList<RemoteCookie>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val name = obj.optString("name", "").trim()
                val value = obj.optString("value", "")
                val domain = obj.optString("domain", "").trim()
                if (name.isEmpty() || domain.isEmpty()) continue

                val expiresVal = if (obj.has("expires") && !obj.isNull("expires")) {
                    obj.optDouble("expires", -1.0).takeIf { !it.isNaN() && it > 0 }
                } else null

                val sameSiteVal = if (obj.has("sameSite") && !obj.isNull("sameSite")) {
                    obj.optString("sameSite", "").trim().takeIf { it.isNotEmpty() && it != "null" }
                } else null

                cookies.add(
                    RemoteCookie(
                        name = name,
                        value = value,
                        domain = domain,
                        path = obj.optString("path", "/").ifBlank { "/" },
                        secure = obj.optBoolean("secure", true),
                        httpOnly = obj.optBoolean("httpOnly", false),
                        expires = expiresVal,
                        sameSite = sameSiteVal
                    )
                )
            }
            ApiResult.Success(cookies)
        } catch (e: Exception) {
            ApiResult.Error("Réponse serveur invalide.")
        }
    }

    private fun extractDetail(bodyStr: String): String {
        return try {
            val detail = JSONObject(bodyStr).optString("detail", "").trim()
            detail.ifEmpty { "Accès refusé hors plage horaire (403)." }
        } catch (_: Exception) {
            "Accès refusé hors plage horaire (403)."
        }
    }
}
