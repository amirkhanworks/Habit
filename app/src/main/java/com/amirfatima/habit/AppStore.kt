package com.amirfatima.habit

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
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
import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/** App state. Each phone owns one person's data and can read the partner's through sync. */
class AppStore(
    private val ctx: Context,
    remote: Remote? = null,
    prefsName: String = PREFS,
    private val pushDelayMs: Long = 800,
) {
    companion object {
        const val PREFS = "habit"
        val PEOPLE = listOf("amir" to "Amir", "fatima" to "Fatima")
        private val CODE = Regex("[a-z0-9]{4}(-[a-z0-9]{4}){4}")

        /** Finds a sharing code anywhere in pasted text, e.g. the whole "My Habits sharing code: ..." message. */
        fun extractCode(input: String): String? =
            CODE.find(input.lowercase().replace(Regex("[\\s\\u00a0]"), ""))?.value

        @Volatile private var shared: AppStore? = null

        /**
         * One store for the whole app. The screen is rebuilt on rotation or a dark-mode change; a new
         * store each time would leave old copies running in the background, syncing stale data.
         */
        fun get(ctx: Context): AppStore = shared ?: synchronized(this) {
            shared ?: AppStore(ctx.applicationContext).also { shared = it }
        }

        /** Tests only: forget the shared store after clearing its storage. */
        fun resetShared() = synchronized(this) { shared?.close(); shared = null }
    }

    private val prefs = ctx.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val sync: Remote = remote ?: Sync(prefs)

    /** Random id for this install, used to spot two phones set up as the same person. */
    private val deviceId: String = prefs.getString("device", null)
        ?: UUID.randomUUID().toString().also { prefs.edit().putString("device", it).apply() }

    /** Firebase is built into this APK. Sharing also needs the household code. */
    val syncAvailable get() = sync.enabled
    var household by mutableStateOf(prefs.getString("household", "") ?: "")
        private set
    val syncEnabled get() = sync.enabled && household.length >= 20

    /**
     * Bumped whenever the sharing code or this phone's name changes. A sync that started before
     * the change sees it and stops, so it never uploads under the old name or shows a stale partner.
     */
    private var epoch = 0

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

    var syncStatus by mutableStateOf(if (syncEnabled) "Not synced yet" else "Not set up yet")
        private set
    var syncing by mutableStateOf(false)
        private set
    /** True when another phone is already using this person's name in the same household. */
    var nameConflict by mutableStateOf(false)
        private set

    /** Kept current on resume and at midnight, so "today" rolls over. */
    var today by mutableStateOf(LocalDate.now())
        private set

    fun refreshToday() { if (today != LocalDate.now()) today = LocalDate.now() }

    val myName get() = my.name.ifBlank { defaultName(meKey) }
    val partnerName get() = partner?.name?.ifBlank { null } ?: defaultName(partnerKey)

    /** Background checks for nudges, only while sharing is on. Skipped in tests (fake cloud). */
    private val useBackground = remote == null

    private fun backgroundChecks(on: Boolean) {
        if (!useBackground) return
        runCatching { if (on) PartnerAlerts.startBackgroundChecks(ctx) else PartnerAlerts.stopBackgroundChecks(ctx) }
    }

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { scope.launch { syncNow() } }
    }

    init {
        if (syncEnabled) backgroundChecks(true)
        // Upload anything left over from offline use as soon as the phone is back online.
        runCatching { ctx.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(netCallback) }
    }

    /** Stops this store's background work (tests create and drop many stores). */
    fun close() {
        runCatching { ctx.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(netCallback) }
        scope.coroutineContext[Job]?.cancel()
    }

    private fun defaultName(key: String?) = PEOPLE.firstOrNull { it.first == key }?.second ?: ""

    private fun loadData(k: String) =
        prefs.getString(k, null)?.let { runCatching { PersonData.fromJson(JSONObject(it)) }.getOrNull() }

    // ---------- Household (sharing code) ----------

    /** Makes a new random sharing code (about 100 bits), like k3f9-x2m8-....  */
    fun createHousehold(): String {
        val chars = "abcdefghjkmnpqrstuvwxyz23456789"
        val rnd = java.security.SecureRandom()
        val code = (0 until 5).joinToString("-") { (0 until 4).map { chars[rnd.nextInt(chars.length)] }.joinToString("") }
        applyHousehold(code)
        return code
    }

    /** Accepts the bare code or the whole shared message. Returns false if no code is found. */
    fun joinHousehold(input: String): Boolean {
        val code = extractCode(input) ?: return false
        applyHousehold(code)
        return true
    }

    fun leaveHousehold() {
        epoch++
        pushJob?.cancel()
        pendingSync = false
        takeOver = false
        backgroundChecks(false)
        prefs.edit().remove("household").remove("partner_data").apply()
        household = ""
        partner = null
        nameConflict = false
        syncStatus = "Not set up yet"
    }

    private fun applyHousehold(code: String) {
        // Old nudges from before joining shouldn't pop up as new.
        prefs.edit().putString("household", code).remove("partner_data").remove("seen_nudge_at").apply()
        epoch++
        takeOver = false
        household = code
        partner = null
        nameConflict = false
        syncStatus = "Not synced yet"
        if (my.updatedAt == 0L) setMy(my.copy(updatedAt = 1), push = false)
        backgroundChecks(true)
        syncNow()
    }

    // ---------- Identity ----------

    fun chooseIdentity(key: String) {
        prefs.edit().putString("me", key).apply()
        epoch++
        meKey = key
        // A tiny non-zero timestamp: enough to share the starter list with the partner,
        // but older than any real data in the cloud (so a reinstall restores it).
        if (my.name.isBlank()) setMy(my.copy(name = defaultName(key), updatedAt = 1), push = false)
        syncNow()
    }

    /** For a wrong pick at setup: this phone's data moves over to the other person. */
    fun switchIdentity() {
        val newKey = partnerKey
        epoch++
        takeOver = false
        prefs.edit().putString("me", newKey).remove("partner_data").remove("seen_nudge_at").remove("partner_done_day").apply()
        meKey = newKey
        partner = null
        nameConflict = false
        // Push only after checking the cloud, so we never overwrite the other person's real record.
        setMy(my.copy(name = defaultName(newKey), updatedAt = System.currentTimeMillis()), push = false)
        syncNow()
    }

    // ---------- Edits ----------

    private var pushJob: Job? = null

    private fun setMy(d: PersonData, push: Boolean = true) {
        // Every edit is newer than the last one, even if the phone's clock was moved back.
        // Otherwise the older cloud copy could look newer and undo the edit.
        val next = if (push && d.updatedAt <= my.updatedAt) d.copy(updatedAt = my.updatedAt + 1) else d
        my = next
        prefs.edit().putString("my_data", next.toJson().toString()).apply()
        if (push && syncEnabled && meKey != null) {
            // Only the wait is cancelled by the next tap. An upload already under way is left to finish
            // (cancelling it showed a false "Couldn't sync"); the next one carries the newer data.
            pushJob?.cancel()
            pushJob = scope.launch {
                delay(pushDelayMs) // batch quick taps into one upload
                scope.launch { runSync(pullMine = false) }
            }
        }
    }

    fun toggle(habitId: String, date: LocalDate) {
        if (my.habits.none { it.id == habitId }) return
        setMy(my.toggled(habitId, date))
    }

    fun saveHabit(h: Habit) = setMy(my.withHabit(h))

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

    fun rename(newName: String) {
        val n = newName.trim()
        if (n.isEmpty() || n == my.name) return
        setMy(my.copy(name = n, updatedAt = System.currentTimeMillis()))
    }

    /** Count habits: add (or with -1, remove) one. */
    fun addCount(habitId: String, date: LocalDate, delta: Int) {
        val h = my.habits.firstOrNull { it.id == habitId } ?: return
        setMy(my.withCount(h, date, my.count(h, date) + delta))
    }

    /** "nudge" or "cheer" of the last thing sent from the partner tab, for a short confirmation. */
    var lastSent by mutableStateOf<String?>(null)
        private set
    private var lastSentJob: Job? = null

    /** Returns false (and sends nothing) if the same kind was sent in the last 30 seconds. */
    fun sendNudge(kind: String): Boolean {
        if (!syncEnabled) return false
        val now = System.currentTimeMillis()
        if (my.nudges.any { it.kind == kind && now - it.at in 0 until 30_000 }) {
            lastSent = "wait"
            lastSentJob?.cancel()
            lastSentJob = scope.launch { delay(3000); lastSent = null }
            return false
        }
        setMy(my.withNudge(kind, now))
        lastSent = kind
        lastSentJob?.cancel()
        lastSentJob = scope.launch { delay(4000); lastSent = null }
        return true
    }

    fun setReminder(on: Boolean, hour: Int = reminderHour, minute: Int = reminderMinute) {
        reminderOn = on; reminderHour = hour; reminderMinute = minute
        prefs.edit().putBoolean("rem_on", on).putInt("rem_h", hour).putInt("rem_m", minute).apply()
        Reminder.schedule(ctx)
    }

    // ---------- Sync ----------

    /** Set by [useThisPhoneForMe]: the next sync merges the cloud copy into this phone's and takes the name back. */
    private var takeOver = false

    /**
     * For the "Another phone is using this name" message: says this is the right phone. Ticks from
     * both copies are kept; the other phone then gets the warning and can switch names.
     */
    fun useThisPhoneForMe() {
        if (!syncEnabled || meKey == null) return
        takeOver = true
        syncNow()
    }

    private var pendingSync = false

    fun syncNow() {
        if (!syncEnabled || meKey == null) return
        if (syncing) { pendingSync = true; return } // run once more when the current sync ends
        scope.launch { runSync(pullMine = true) }
    }

    private val syncLock = Mutex()

    private suspend fun runSync(pullMine: Boolean) = syncLock.withLock { runSyncLocked(pullMine) }

    private suspend fun runSyncLocked(pullMine: Boolean) {
        val me = meKey ?: return
        if (!syncEnabled) return
        // Fixed for the whole run: if the name or code changes meanwhile, this run stops (see [epoch]).
        val ep = epoch
        val code = household
        syncing = true
        try {
            withContext(Dispatchers.IO) {
                suspend fun <T> onMain(block: () -> T): T = withContext(Dispatchers.Main) {
                    if (epoch != ep) throw Stale()
                    block()
                }
                // Always look at our own cloud record first (cheap, and it protects against overwrites).
                val remote = sync.pull(code, me)
                if (remote != null && remote.device.isNotEmpty() && remote.device != deviceId) {
                    onMain {
                        when {
                            takeOver -> setMy(my.mergedWith(remote).copy(device = deviceId), push = false)
                            // Fresh install on a new phone: restore this person's data and take it over.
                            my.updatedAt <= 1 -> setMy(remote.copy(device = deviceId), push = false)
                            else -> { nameConflict = true; throw NameConflict() }
                        }
                    }
                } else if (pullMine && remote != null && remote.updatedAt > my.updatedAt) {
                    onMain { setMy(remote.copy(device = deviceId), push = false) }
                }
                val upload = onMain {
                    nameConflict = false
                    takeOver = false
                    my.copy(device = deviceId).forUpload(LocalDate.now())
                }
                if (upload.updatedAt > 0) sync.push(code, me, upload)
                val partnerKeyNow = PEOPLE.first { it.first != me }.first
                val p = sync.pull(code, partnerKeyNow)
                onMain {
                    if (p != null) {
                        partner = p
                        prefs.edit().putString("partner_data", p.toJson().toString()).apply()
                        runCatching { PartnerAlerts.check(ctx, p, prefs) }
                    }
                }
            }
            syncStatus = "Synced at " + LocalTime.now().format(DateTimeFormatter.ofPattern("h:mm a"))
        } catch (e: Stale) {
            // The name or code changed while syncing; the new setup syncs on its own.
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: NameConflict) {
            syncStatus = "Another phone is using ${myName}'s name"
        } catch (e: IOException) {
            syncStatus = "Offline. Will sync when you're back online."
        } catch (e: Exception) {
            syncStatus = "Couldn't sync. Will try again."
        } finally {
            syncing = false
            if (pendingSync) { pendingSync = false; scope.launch { runSync(pullMine = true) } }
        }
    }

    private class Stale : Exception()
    private class NameConflict : Exception()
}
