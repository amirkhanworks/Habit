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
import kotlinx.coroutines.withContext
import org.json.JSONObject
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
    val syncEnabled get() = sync.enabled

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

    var syncStatus by mutableStateOf(if (sync.enabled) "Not synced yet" else "Not set up yet")
        private set
    var syncing by mutableStateOf(false)
        private set

    val myName get() = my.name.ifBlank { defaultName(meKey) }
    val partnerName get() = partner?.name?.ifBlank { null } ?: defaultName(partnerKey)

    private fun defaultName(key: String?) = PEOPLE.firstOrNull { it.first == key }?.second ?: ""

    private fun loadData(k: String) =
        prefs.getString(k, null)?.let { runCatching { PersonData.fromJson(JSONObject(it)) }.getOrNull() }

    fun chooseIdentity(key: String) {
        prefs.edit().putString("me", key).apply()
        meKey = key
        if (my.name.isBlank()) setMy(my.copy(name = defaultName(key)), push = false)
        syncNow()
    }

    private var pushJob: Job? = null

    private fun setMy(d: PersonData, push: Boolean = true) {
        my = d
        prefs.edit().putString("my_data", d.toJson().toString()).apply()
        if (push && sync.enabled && meKey != null) {
            pushJob?.cancel()
            pushJob = scope.launch {
                delay(800) // batch quick taps into one upload
                runSync(pullMine = false)
            }
        }
    }

    fun toggle(habitId: String, date: java.time.LocalDate) = setMy(my.toggled(habitId, date))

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
        if (!sync.enabled || meKey == null || syncing) return
        scope.launch { runSync(pullMine = true) }
    }

    private suspend fun runSync(pullMine: Boolean) {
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
