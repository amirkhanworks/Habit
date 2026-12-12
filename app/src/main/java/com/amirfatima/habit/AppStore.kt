package com.amirfatima.habit

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** App state. Each phone owns one person's data and can read the partner's through sync. */
class AppStore(private val ctx: Context) {
    companion object {
        const val PREFS = "habit"
        val PEOPLE = listOf("amir" to "Amir", "fatima" to "Fatima")
    }

    private val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val sync = Sync(prefs)
    /** Firebase is built into this APK. Sharing also needs the household code. */
    val syncAvailable get() = sync.enabled
    var household by mutableStateOf(prefs.getString("household", "") ?: "")
        private set
    val syncEnabled get() = sync.enabled && household.length >= 20

    init { sync.household = household }

    /** Makes a new random sharing code (about 100 bits), like k3f9-x2m8-....  */
    fun createHousehold(): String {
        val chars = "abcdefghjkmnpqrstuvwxyz23456789"
        val rnd = java.security.SecureRandom()
        val code = (0 until 5).joinToString("-") { (0 until 4).map { chars[rnd.nextInt(chars.length)] }.joinToString("") }
        applyHousehold(code)
        return code
    }

    /** Returns false if the code doesn't look right. */
    fun joinHousehold(input: String): Boolean {
        val code = input.trim().lowercase().replace(" ", "")
        if (!Regex("^[a-z0-9]{4}(-[a-z0-9]{4}){4}$").matches(code)) return false
        applyHousehold(code)
        return true
    }

    private fun applyHousehold(code: String) {
        prefs.edit().putString("household", code).remove("partner_data").apply()
        household = code
        sync.household = code
        partner = null
        syncStatus = "Not synced yet"
        if (my.updatedAt == 0L) my = my.copy(updatedAt = 1)
        syncNow()
    }

    /** "amir" or "fatima": who this phone belongs to. Null until onboarding. */
    var meKey by mutableStateOf(prefs.getString("me", null))
        private set
    val partnerKey get() = PEOPLE.first { it.first != meKey }.first

    var my by mutableStateOf(loadData("my_data") ?: PersonData.starter(""))
        private set
    var partner by mutableStateOf(loadData("partner_data"))
        private set

    var reminderOn by mutableStateOf(prefs.getBoolean("rem_on", false))
        private set
    var reminderHour by mutableStateOf(prefs.getInt("rem_h", 21))
        private set
    var reminderMinute by mutableStateOf(prefs.getInt("rem_m", 0))
        private set

    var syncStatus by mutableStateOf(if (sync.enabled && (prefs.getString("household", "") ?: "").length >= 20) "Not synced yet" else "Not set up yet")
        private set
    var syncing by mutableStateOf(false)
        private set

    /** Refreshed whenever the app comes to the front, so "today" rolls over at midnight. */
    var today by mutableStateOf(LocalDate.now())
        private set

    fun refreshToday() { today = LocalDate.now() }

    val myName get() = my.name.ifBlank { defaultName(meKey) }
    val partnerName get() = partner?.name?.ifBlank { null } ?: defaultName(partnerKey)

    private fun defaultName(key: String?) = PEOPLE.firstOrNull { it.first == key }?.second ?: ""

    private fun loadData(k: String) =
        prefs.getString(k, null)?.let { runCatching { PersonData.fromJson(JSONObject(it)) }.getOrNull() }

    fun chooseIdentity(key: String) {
        prefs.edit().putString("me", key).apply()
        meKey = key
        // A tiny non-zero timestamp: enough to share the starter list with the partner,
        // but older than any real data in the cloud (so a reinstall restores it).
        if (my.name.isBlank()) setMy(my.copy(name = defaultName(key), updatedAt = 1), push = false)
        syncNow()
    }

    /** For a wrong pick at setup: this phone's data moves over to the other person. */
    fun switchIdentity() {
        val newKey = partnerKey
        prefs.edit().putString("me", newKey).remove("partner_data").apply()
        meKey = newKey
        partner = null
        setMy(my.copy(name = defaultName(newKey), updatedAt = System.currentTimeMillis()))
    }

    private var pushJob: Job? = null

    private fun setMy(d: PersonData, push: Boolean = true) {
        my = d
        prefs.edit().putString("my_data", d.toJson().toString()).apply()
        if (push && syncEnabled && meKey != null) {
            pushJob?.cancel()
            pushJob = scope.launch {
                delay(800) // batch quick taps into one upload
                runSync(pullMine = false)
            }
        }
    }

    fun toggle(habitId: String, date: LocalDate) = setMy(my.toggled(habitId, date))

    fun saveHabit(h: Habit) {
        val list = my.habits.toMutableList()
        val i = list.indexOfFirst { it.id == h.id }
        if (i >= 0) list[i] = h else list.add(h)
        setMy(my.copy(habits = list, updatedAt = System.currentTimeMillis()))
    }

    fun deleteHabit(id: String) =
        setMy(my.copy(habits = my.habits.filterNot { it.id == id }, updatedAt = System.currentTimeMillis()))

    fun moveHabit(id: String, up: Boolean) {
        val list = my.habits.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in list.indices) return
        list[i] = list[j].also { list[j] = list[i] }
        setMy(my.copy(habits = list, updatedAt = System.currentTimeMillis()))
    }

    fun rename(newName: String) =
        setMy(my.copy(name = newName.trim(), updatedAt = System.currentTimeMillis()))

    fun setReminder(on: Boolean, hour: Int = reminderHour, minute: Int = reminderMinute) {
        reminderOn = on; reminderHour = hour; reminderMinute = minute
        prefs.edit().putBoolean("rem_on", on).putInt("rem_h", hour).putInt("rem_m", minute).apply()
        Reminder.schedule(ctx)
    }

    fun syncNow() {
        if (!syncEnabled || meKey == null || syncing) return
        scope.launch { runSync(pullMine = true) }
    }

    private val syncLock = Mutex()

    private suspend fun runSync(pullMine: Boolean) = syncLock.withLock { runSyncLocked(pullMine) }

    private suspend fun runSyncLocked(pullMine: Boolean) {
        val me = meKey ?: return
        syncing = true
        try {
            withContext(Dispatchers.IO) {
                if (pullMine) {
                    // After a reinstall, restore this person's own data from the cloud.
                    val remote = sync.pull(me)
                    if (remote != null && remote.updatedAt > my.updatedAt) {
                        withContext(Dispatchers.Main) { setMy(remote, push = false) }
                    }
                }
                if (my.updatedAt > 0) sync.push(me, my)
                val p = sync.pull(partnerKey)
                withContext(Dispatchers.Main) {
                    if (p != null) {
                        partner = p
                        prefs.edit().putString("partner_data", p.toJson().toString()).apply()
                    }
                }
            }
            syncStatus = "Synced at " + LocalTime.now().format(DateTimeFormatter.ofPattern("h:mm a"))
        } catch (e: Exception) {
            syncStatus = "Couldn't sync: " + (e.message ?: "no connection")
        } finally {
            syncing = false
        }
    }
}
