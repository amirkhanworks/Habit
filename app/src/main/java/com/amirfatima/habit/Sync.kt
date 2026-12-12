package com.amirfatima.habit

import android.content.SharedPreferences
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** The cloud side of sharing. A fake one is used in tests so real data is never touched. */
interface Remote {
    val enabled: Boolean
    var household: String
    fun push(key: String, data: PersonData)
    fun pull(key: String): PersonData?
}

/**
 * Tiny Firebase client over REST: anonymous sign-in plus one Firestore document per person
 * at households/{code}/people/{key}. Keeps the APK free of the Firebase SDK. Runs on a background thread.
 */
class Sync(private val prefs: SharedPreferences) : Remote {
    private val apiKey = BuildConfig.FB_API_KEY
    private val project = BuildConfig.FB_PROJECT_ID
    override val enabled get() = apiKey.isNotEmpty() && project.isNotEmpty()

    /**
     * One request, retried on network errors. Android's built-in HTTP stack can reuse a pooled
     * keep-alive connection the server (or a phone network/VPN) has already closed, which fails with
     * "unexpected end of stream". We ask for a fresh connection each time and retry a few times.
     */
    private fun http(method: String, url: String, body: String?, token: String?, form: Boolean = false): Pair<Int, String> {
        var last: IOException? = null
        repeat(4) { attempt ->
            if (attempt > 0) Thread.sleep(600L * attempt)
            try {
                return httpOnce(method, url, body, token, form)
            } catch (e: IOException) {
                last = e
            }
        }
        throw IOException("No connection to the sync server. Check your internet and try again.", last)
    }

    private fun httpOnce(method: String, url: String, body: String?, token: String?, form: Boolean): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 20000
            c.readTimeout = 20000
            c.useCaches = false
            c.setRequestProperty("Connection", "close")
            c.setRequestProperty("Accept", "application/json")
            if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                val bytes = body.toByteArray(Charsets.UTF_8)
                c.doOutput = true
                c.setFixedLengthStreamingMode(bytes.size)
                c.setRequestProperty("Content-Type", if (form) "application/x-www-form-urlencoded" else "application/json; charset=utf-8")
                c.outputStream.use { it.write(bytes) }
            }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            return code to text
        } finally {
            c.disconnect()
        }
    }

    private fun token(): String {
        val exp = prefs.getLong("fb_exp", 0)
        val cached = prefs.getString("fb_id", null)
        if (cached != null && System.currentTimeMillis() < exp) return cached
        val refresh = prefs.getString("fb_refresh", null)
        if (refresh != null) {
            val (code, text) = http(
                "POST", "https://securetoken.googleapis.com/v1/token?key=$apiKey",
                "grant_type=refresh_token&refresh_token=" + URLEncoder.encode(refresh, "UTF-8"), null, form = true,
            )
            if (code == 200) {
                val o = JSONObject(text)
                return save(o.getString("id_token"), o.getString("refresh_token"), o.getString("expires_in"))
            }
        }
        val (code, text) = http(
            "POST", "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=$apiKey",
            "{\"returnSecureToken\":true}", null,
        )
        if (code != 200) throw RuntimeException("Sign-in failed ($code). Is Anonymous sign-in enabled?")
        val o = JSONObject(text)
        return save(o.getString("idToken"), o.getString("refreshToken"), o.getString("expiresIn"))
    }

    private fun save(id: String, refresh: String, expiresIn: String): String {
        val ms = (expiresIn.toLongOrNull() ?: 3600) * 1000 - 120_000
        prefs.edit().putString("fb_id", id).putString("fb_refresh", refresh)
            .putLong("fb_exp", System.currentTimeMillis() + ms).apply()
        return id
    }

    /** The household code is a long random secret both phones share; it is part of the path. */
    override var household: String = ""

    private fun docUrl(key: String): String {
        require(household.length >= 20) { "No sharing code yet" }
        return "https://firestore.googleapis.com/v1/projects/$project/databases/(default)/documents/households/$household/people/$key"
    }

    override fun push(key: String, data: PersonData) {
        val body = JSONObject().put(
            "fields", JSONObject().put("data", JSONObject().put("stringValue", data.toJson().toString())),
        ).toString()
        val (code, text) = http("PATCH", docUrl(key), body, token())
        if (code !in 200..299) throw RuntimeException("Upload failed ($code): ${text.take(120)}")
    }

    override fun pull(key: String): PersonData? {
        val (code, text) = http("GET", docUrl(key), null, token())
        if (code == 404) return null
        if (code !in 200..299) throw RuntimeException("Download failed ($code): ${text.take(120)}")
        val s = JSONObject(text).optJSONObject("fields")?.optJSONObject("data")?.optString("stringValue") ?: return null
        return PersonData.fromJson(JSONObject(s))
    }
}
