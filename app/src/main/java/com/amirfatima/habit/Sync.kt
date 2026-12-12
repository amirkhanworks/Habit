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
    /** [code] is the sharing code, passed on every call so a sync never mixes up two households. */
    fun push(code: String, key: String, data: PersonData)
    fun pull(code: String, key: String): PersonData?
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
        var busy: Pair<Int, String>? = null
        repeat(4) { attempt ->
            if (attempt > 0) Thread.sleep(600L * attempt)
            try {
                val r = httpOnce(method, url, body, token, form)
                // Firebase busy or briefly down: wait and try again.
                if (r.first == 429 || r.first in 500..599) { busy = r; return@repeat }
                return r
            } catch (e: IOException) {
                last = e
            }
        }
        busy?.let { return it }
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

    /** Forgets the sign-in token so the next call gets a fresh one (after the server rejects it). */
    private fun dropToken() {
        prefs.edit().remove("fb_id").remove("fb_exp").apply()
    }

    /** Runs a Firestore call; if the token was rejected (expired, revoked, wrong phone clock), signs in again once. */
    private fun authed(method: String, url: String, body: String?): Pair<Int, String> {
        val r = http(method, url, body, token())
        if (r.first != 401) return r
        dropToken()
        return http(method, url, body, token())
    }

    private fun docUrl(code: String, key: String): String {
        require(code.length >= 20) { "No sharing code yet" }
        return "https://firestore.googleapis.com/v1/projects/$project/databases/(default)/documents/households/$code/people/$key"
    }

    override fun push(code: String, key: String, data: PersonData) {
        val body = JSONObject().put(
            "fields", JSONObject().put("data", JSONObject().put("stringValue", data.toJson().toString())),
        ).toString()
        val (status, text) = authed("PATCH", docUrl(code, key), body)
        if (status !in 200..299) throw RuntimeException("Upload failed ($status): ${text.take(120)}")
    }

    override fun pull(code: String, key: String): PersonData? {
        val (status, text) = authed("GET", docUrl(code, key), null)
        if (status == 404) return null
        if (status !in 200..299) throw RuntimeException("Download failed ($status): ${text.take(120)}")
        val s = JSONObject(text).optJSONObject("fields")?.optJSONObject("data")?.optString("stringValue") ?: return null
        return PersonData.fromJson(JSONObject(s))
    }
}
