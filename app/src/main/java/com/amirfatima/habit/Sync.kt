package com.amirfatima.habit

import android.content.SharedPreferences
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Tiny Firebase client over REST: anonymous sign-in plus one Firestore document per person
 * at households/{code}/people/{key}. Keeps the APK free of the Firebase SDK. Runs on a background thread.
 */
class Sync(private val prefs: SharedPreferences) {
    private val apiKey = BuildConfig.FB_API_KEY
    private val project = BuildConfig.FB_PROJECT_ID
    val enabled get() = apiKey.isNotEmpty() && project.isNotEmpty()

    private fun http(method: String, url: String, body: String?, token: String?, form: Boolean = false): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15000
        c.readTimeout = 15000
        if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", if (form) "application/x-www-form-urlencoded" else "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        return code to text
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
    var household: String = ""

    private fun docUrl(key: String): String {
        require(household.length >= 20) { "No sharing code yet" }
        return "https://firestore.googleapis.com/v1/projects/$project/databases/(default)/documents/households/$household/people/$key"
    }

    fun push(key: String, data: PersonData) {
        val body = JSONObject().put(
            "fields", JSONObject().put("data", JSONObject().put("stringValue", data.toJson().toString())),
        ).toString()
        val (code, text) = http("PATCH", docUrl(key), body, token())
        if (code !in 200..299) throw RuntimeException("Upload failed ($code): ${text.take(120)}")
    }

    fun pull(key: String): PersonData? {
        val (code, text) = http("GET", docUrl(key), null, token())
        if (code == 404) return null
        if (code !in 200..299) throw RuntimeException("Download failed ($code): ${text.take(120)}")
        val s = JSONObject(text).optJSONObject("fields")?.optJSONObject("data")?.optString("stringValue") ?: return null
        return PersonData.fromJson(JSONObject(s))
    }
}
