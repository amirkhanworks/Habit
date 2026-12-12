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

data class Habit(val id: String, val name: String, val emoji: String, val color: Int) {
    fun toJson() = JSONObject().put("id", id).put("name", name).put("emoji", emoji).put("color", color)

    companion object {
        fun new(name: String, emoji: String, color: Int) =
            Habit(UUID.randomUUID().toString().take(8), name, emoji, color)

        fun fromJson(o: JSONObject) = Habit(
            o.getString("id"), o.getString("name"), o.optString("emoji", "🎯"), o.optInt("color", 0),
        )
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
) {
    fun isDone(habitId: String, date: LocalDate) = done[date.toString()]?.contains(habitId) == true

    fun doneCount(date: LocalDate) = habits.count { isDone(it.id, date) }

    /** Consecutive days ending today (or yesterday, if today isn't ticked yet). */
    fun streak(habitId: String, today: LocalDate): Int {
        var d = if (isDone(habitId, today)) today else today.minusDays(1)
        var n = 0
        while (isDone(habitId, d)) { n++; d = d.minusDays(1) }
        return n
    }

    fun bestStreak(habitId: String): Int {
        val dates = done.filterValues { habitId in it }.keys
            .mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }
            .sorted()
        var best = 0; var cur = 0; var prev: LocalDate? = null
        for (d in dates) {
            cur = if (prev != null && prev.plusDays(1) == d) cur + 1 else 1
            if (cur > best) best = cur
            prev = d
        }
        return best
    }

    fun toggled(habitId: String, date: LocalDate): PersonData {
        val key = date.toString()
        val set = done[key].orEmpty()
        val next = if (habitId in set) set - habitId else set + habitId
        val map = done.toMutableMap()
        if (next.isEmpty()) map.remove(key) else map[key] = next
        return copy(done = map, updatedAt = System.currentTimeMillis())
    }

    fun toJson(): JSONObject {
        val d = JSONObject()
        done.forEach { (k, v) -> d.put(k, JSONArray(v.toList())) }
        return JSONObject()
            .put("name", name)
            .put("habits", JSONArray(habits.map { it.toJson() }))
            .put("done", d)
            .put("updatedAt", updatedAt)
            .put("device", device)
    }

    /** What gets uploaded: the last ~13 months of ticks, so the cloud record stays small forever. */
    fun forUpload(today: LocalDate): PersonData {
        val cutoff = today.minusDays(400).toString()
        return copy(done = done.filterKeys { it >= cutoff })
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
            return PersonData(
                o.optString("name", ""),
                (0 until hs.length()).map { Habit.fromJson(hs.getJSONObject(it)) },
                done,
                o.optLong("updatedAt", 0),
                o.optString("device", ""),
            )
        }

        fun starter(name: String) = PersonData(
            name = name,
            habits = listOf(
                Habit.new("Pray 5 times", "🕌", 0),
                Habit.new("Read Quran", "📖", 1),
                Habit.new("Exercise", "🏃", 7),
                Habit.new("Drink 8 glasses of water", "💧", 2),
                Habit.new("Read 10 pages", "📚", 4),
                Habit.new("Sleep by 11 pm", "🌙", 3),
            ),
            done = emptyMap(),
            updatedAt = 0,
        )
    }
}
