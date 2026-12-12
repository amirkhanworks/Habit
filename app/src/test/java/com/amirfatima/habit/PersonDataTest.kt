package com.amirfatima.habit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PersonDataTest {
    private val today = LocalDate.of(2026, 12, 12)
    private val h = Habit("h1", "Read", "📖", 0)
    private fun person(vararg daysAgo: Long) = daysAgo.fold(PersonData("A", listOf(h), emptyMap(), 0)) { p, d ->
        p.toggled("h1", today.minusDays(d))
    }

    @Test fun streakCountsBackFromToday() = assertEquals(3, person(0, 1, 2).streak("h1", today))
    @Test fun streakKeepsYesterdayRunIfTodayNotDoneYet() = assertEquals(2, person(1, 2).streak("h1", today))
    @Test fun streakBreaksOnGap() = assertEquals(1, person(0, 2, 3).streak("h1", today))
    @Test fun noStreak() = assertEquals(0, person(2).streak("h1", today))
    @Test fun bestStreak() = assertEquals(3, person(0, 2, 3, 4, 6).bestStreak("h1"))
    @Test fun bestStreakAcrossMonthEnd() {
        val p = PersonData("A", listOf(h), mapOf("2026-11-30" to setOf("h1"), "2026-12-01" to setOf("h1")), 0)
        assertEquals(2, p.bestStreak("h1"))
    }

    @Test fun toggleTwiceUndoes() {
        val p = person(0).toggled("h1", today)
        assertFalse(p.isDone("h1", today))
        assertTrue(p.done.isEmpty())
    }

    @Test fun doneCountIgnoresDeletedHabits() {
        val p = person(0).copy(habits = emptyList())
        assertEquals(0, p.doneCount(today))
    }

    @Test fun jsonRoundTrip() {
        val p = person(0, 1).copy(name = "Fatima", updatedAt = 42)
        val back = PersonData.fromJson(org.json.JSONObject(p.toJson().toString()))
        assertEquals(p, back)
    }
}
