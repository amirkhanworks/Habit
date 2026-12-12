package com.amirfatima.habit

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

/** iOS system colours, used for habit accents. */
val HabitColors = listOf(
    0xFF34C759, 0xFF30B0C7, 0xFF007AFF, 0xFF5856D6, 0xFFAF52DE,
    0xFFFF2D55, 0xFFFF3B30, 0xFFFF9500, 0xFFFFCC00, 0xFF00C7BE,
)

val HabitEmojis = listOf(
    "🕌", "📖", "🤲", "🏃", "💧", "📚", "🌙", "🥗", "🧘", "🚶",
    "💪", "🍎", "☀️", "✍️", "🧹", "💊", "📵", "🦷", "🛏️", "❤️",
    "🎯", "🌱", "☕", "🙏",
)

/**
 * A habit. [days] are ISO weekdays (1 = Monday ... 7 = Sunday) it is due on; empty means every day.
 * [target] above 1 makes it a count habit, like 8 glasses of water, with [unit] as the label.
 */
data class Habit(
    val id: String,
    val name: String,
    val emoji: String,
    val color: Int,
    val days: Set<Int> = emptySet(),
    val target: Int = 1,
    val unit: String = "",
) {
    val everyDay get() = days.isEmpty() || days.size == 7
    val isCount get() = target > 1

    fun dueOn(date: LocalDate) = everyDay || date.dayOfWeek.value in days

    /** "Every day", "Weekdays", "Weekends" or "Mon, Wed, Fri". */
    fun scheduleText(): String = when {
        everyDay -> "Every day"
        days == setOf(1, 2, 3, 4, 5) -> "Weekdays"
        days == setOf(6, 7) -> "Weekends"
        days.size == 6 -> "Every day except " + DAY_SHORT[((1..7).first { it !in days }) - 1]
        else -> days.sorted().joinToString(", ") { DAY_SHORT[it - 1] }
    }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("emoji", emoji).put("color", color)
        .apply {
            if (!everyDay) put("days", JSONArray(days.sorted()))
            if (target > 1) { put("target", target); put("unit", unit) }
        }

    companion object {
        val DAY_SHORT = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

        fun new(name: String, emoji: String, color: Int, days: Set<Int> = emptySet(), target: Int = 1, unit: String = "") =
            Habit(UUID.randomUUID().toString().take(8), name, emoji, color, days, target, unit)

        fun fromJson(o: JSONObject): Habit {
            val d = o.optJSONArray("days")
            val days = if (d == null) emptySet() else (0 until d.length()).map { d.getInt(it) }.filter { it in 1..7 }.toSet()
            return Habit(
                o.getString("id"), o.getString("name"), o.optString("emoji", "🎯"), o.optInt("color", 0),
                if (days.size == 7) emptySet() else days,
                o.optInt("target", 1).coerceIn(1, 999),
                o.optString("unit", ""),
            )
        }
    }
}

/** A nudge ("nudge") or a cheer ("cheer") sent to the partner. */
data class Nudge(val at: Long, val kind: String) {
    fun toJson(): JSONObject = JSONObject().put("at", at).put("kind", kind)

    companion object {
        fun fromJson(o: JSONObject) = Nudge(o.optLong("at", 0), o.optString("kind", "nudge"))
    }
}

/** Everything one person tracks: their habit list and which habits were done on which day. */
data class PersonData(
    val name: String,
    val habits: List<Habit>,
    val done: Map<String, Set<String>>,
    val updatedAt: Long,
    /** Random id of the phone that owns this record, to catch two phones using the same name. */
    val device: String = "",
    /** Count habits: date -> habit id -> number done that day. */
    val counts: Map<String, Map<String, Int>> = emptyMap(),
    /** Nudges and cheers this person sent to their partner, newest last. */
    val nudges: List<Nudge> = emptyList(),
) {
    fun isDone(habitId: String, date: LocalDate) = done[date.toString()]?.contains(habitId) == true

    /** Habits due on this day (schedules respected). */
    fun habitsOn(date: LocalDate) = habits.filter { it.dueOn(date) }

    fun totalOn(date: LocalDate) = habits.count { it.dueOn(date) }

    fun doneCount(date: LocalDate) = habits.count { it.dueOn(date) && isDone(it.id, date) }

    fun ratio(date: LocalDate): Float = totalOn(date).let { if (it == 0) 0f else doneCount(date).toFloat() / it }

    /** How far a count habit got on a day (a ticked plain habit counts as its target). */
    fun count(h: Habit, date: LocalDate): Int =
        counts[date.toString()]?.get(h.id) ?: if (isDone(h.id, date)) h.target else 0

    /**
     * Consecutive due days that were done, ending today (or the last due day, if today isn't done yet).
     * Days a habit isn't scheduled on are skipped, so they never break a streak.
     */
    fun streak(habitId: String, today: LocalDate): Int {
        val h = habits.firstOrNull { it.id == habitId } ?: Habit(habitId, "", "", 0)
        var d = today
        if (!h.dueOn(d) || !isDone(habitId, d)) d = d.minusDays(1)
        var n = 0
        var guard = 0
        while (guard++ < 800) {
            if (h.dueOn(d)) { if (isDone(habitId, d)) n++ else break }
            d = d.minusDays(1)
        }
        return n
    }

    fun bestStreak(habitId: String): Int {
        val h = habits.firstOrNull { it.id == habitId } ?: Habit(habitId, "", "", 0)
        val dates = done.filterValues { habitId in it }.keys
            .mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }
            .sorted()
        if (dates.isEmpty()) return 0
        var best = 0; var cur = 0
        var d = dates.first()
        val last = dates.last()
        while (!d.isAfter(last)) {
            if (h.dueOn(d) || isDone(habitId, d)) {
                cur = if (isDone(habitId, d)) cur + 1 else 0
                if (cur > best) best = cur
            }
            d = d.plusDays(1)
        }
        return best
    }

    private fun withDone(habitId: String, key: String, on: Boolean): Map<String, Set<String>> {
        val set = done[key].orEmpty()
        val next = if (on) set + habitId else set - habitId
        val map = done.toMutableMap()
        if (next.isEmpty()) map.remove(key) else map[key] = next
        return map
    }

    fun toggled(habitId: String, date: LocalDate): PersonData {
        val key = date.toString()
        val on = !isDone(habitId, date)
        val c = counts.toMutableMap()
        c[key]?.let { day -> (day - habitId).let { if (it.isEmpty()) c.remove(key) else c[key] = it } }
        return copy(done = withDone(habitId, key, on), counts = c, updatedAt = System.currentTimeMillis())
    }

    /** Sets a count habit's number for a day; it counts as done once it reaches the target. */
    fun withCount(h: Habit, date: LocalDate, value: Int): PersonData {
        val key = date.toString()
        val v = value.coerceIn(0, 999)
        val c = counts.toMutableMap()
        val day = c[key].orEmpty().toMutableMap()
        if (v == 0) day.remove(h.id) else day[h.id] = v
        if (day.isEmpty()) c.remove(key) else c[key] = day
        return copy(done = withDone(h.id, key, v >= h.target), counts = c, updatedAt = System.currentTimeMillis())
    }

    /**
     * Saves an edited habit. If a count habit's goal changed, days already logged are re-checked
     * against the new goal, so the tick and the totals always agree.
     */
    fun withHabit(h: Habit, at: Long = System.currentTimeMillis()): PersonData {
        val list = habits.toMutableList()
        val i = list.indexOfFirst { it.id == h.id }
        val old = list.getOrNull(i)
        if (i >= 0) list[i] = h else list.add(h)
        var d = done
        if (old != null && old.target != h.target) {
            counts.forEach { (key, day) ->
                val n = day[h.id] ?: return@forEach
                val set = d[key].orEmpty()
                val next = if (n >= h.target) set + h.id else set - h.id
                d = d.toMutableMap().also { m -> if (next.isEmpty()) m.remove(key) else m[key] = next }
            }
        }
        return copy(habits = list, done = d, updatedAt = at)
    }

    /** Adds a nudge or cheer, keeping only the latest few. */
    fun withNudge(kind: String, at: Long = System.currentTimeMillis()) =
        copy(nudges = (nudges + Nudge(at, kind)).takeLast(10), updatedAt = at)

    fun toJson(): JSONObject {
        val d = JSONObject()
        done.forEach { (k, v) -> d.put(k, JSONArray(v.toList())) }
        return JSONObject()
            .put("name", name)
            .put("habits", JSONArray(habits.map { it.toJson() }))
            .put("done", d)
            .put("updatedAt", updatedAt)
            .put("device", device)
            .apply {
                if (counts.isNotEmpty()) {
                    val c = JSONObject()
                    counts.forEach { (k, v) -> c.put(k, JSONObject(v as Map<*, *>)) }
                    put("counts", c)
                }
                if (nudges.isNotEmpty()) put("nudges", JSONArray(nudges.map { it.toJson() }))
            }
    }

    /**
     * Combines this phone's record with another copy of the same person's record (used when this phone
     * takes its name back). Keeps this phone's habits and name, adds the other copy's extra habits,
     * and keeps every tick from both. Nothing is lost.
     */
    fun mergedWith(other: PersonData): PersonData {
        val ids = habits.map { it.id }.toSet()
        val names = habits.map { it.name.trim().lowercase() }.toSet()
        val extra = other.habits.filter { it.id !in ids && it.name.trim().lowercase() !in names }
        val d = done.toMutableMap()
        other.done.forEach { (k, v) -> d[k] = d[k].orEmpty() + v }
        val c = counts.toMutableMap()
        other.counts.forEach { (k, v) ->
            val day = c[k].orEmpty().toMutableMap()
            v.forEach { (id, n) -> day[id] = maxOf(day[id] ?: 0, n) }
            c[k] = day
        }
        val ns = (nudges + other.nudges).distinct().sortedBy { it.at }.takeLast(10)
        return copy(habits = habits + extra, done = d, counts = c, nudges = ns, updatedAt = maxOf(updatedAt, other.updatedAt) + 1)
    }

    /** What gets uploaded: the last ~13 months of ticks, so the cloud record stays small forever. */
    fun forUpload(today: LocalDate): PersonData {
        val cutoff = today.minusDays(400).toString()
        return copy(done = done.filterKeys { it >= cutoff }, counts = counts.filterKeys { it >= cutoff })
    }

    companion object {
        fun fromJson(o: JSONObject): PersonData {
            val hs = o.optJSONArray("habits") ?: JSONArray()
            val d = o.optJSONObject("done") ?: JSONObject()
            val done = mutableMapOf<String, Set<String>>()
            d.keys().forEach { k ->
                val arr = d.getJSONArray(k)
                done[k] = (0 until arr.length()).map { arr.getString(it) }.toSet()
            }
            val counts = mutableMapOf<String, Map<String, Int>>()
            o.optJSONObject("counts")?.let { c ->
                c.keys().forEach { k ->
                    val day = c.optJSONObject(k) ?: return@forEach
                    counts[k] = day.keys().asSequence().associateWith { day.optInt(it, 0) }.filterValues { it > 0 }
                }
            }
            val ns = o.optJSONArray("nudges")
            val nudges = if (ns == null) emptyList() else (0 until ns.length()).mapNotNull { ns.optJSONObject(it)?.let(Nudge::fromJson) }
            return PersonData(
                o.optString("name", ""),
                (0 until hs.length()).map { Habit.fromJson(hs.getJSONObject(it)) },
                done,
                o.optLong("updatedAt", 0),
                o.optString("device", ""),
                counts,
                nudges,
            )
        }

        fun starter(name: String) = PersonData(
            name = name,
            habits = listOf(
                Habit.new("Pray 5 times", "🕌", 0),
                Habit.new("Read Quran", "📖", 1),
                Habit.new("Exercise", "🏃", 7),
                Habit.new("Drink water", "💧", 2, target = 8, unit = "glasses"),
                Habit.new("Read 10 pages", "📚", 4),
                Habit.new("Sleep by 11 pm", "🌙", 3),
            ),
            done = emptyMap(),
            updatedAt = 0,
        )
    }
}
