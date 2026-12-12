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

    // ---- Schedules ----
    private val mwf = Habit("g", "Gym", "💪", 0, days = setOf(1, 3, 5)) // 2026-12-12 is a Saturday

    @Test fun scheduleSkipsRestDaysInStreak() {
        // Done Mon 7, Wed 9, Fri 11. Sat 12 is a rest day: the streak stays 3.
        val p = listOf(7, 9, 11).fold(PersonData("A", listOf(mwf), emptyMap(), 0)) { acc, d -> acc.toggled("g", LocalDate.of(2026, 12, d)) }
        assertEquals(3, p.streak("g", today))
        assertEquals(3, p.bestStreak("g"))
    }

    @Test fun missedDueDayBreaksStreak() {
        val p = listOf(7, 11).fold(PersonData("A", listOf(mwf), emptyMap(), 0)) { acc, d -> acc.toggled("g", LocalDate.of(2026, 12, d)) }
        assertEquals(1, p.streak("g", today))
    }

    @Test fun restDayIsNotCountedInTotals() {
        val p = PersonData("A", listOf(h, mwf), emptyMap(), 0).toggled("h1", today)
        assertEquals(1, p.totalOn(today))
        assertEquals(1f, p.ratio(today))
        assertEquals(2, p.totalOn(LocalDate.of(2026, 12, 11)))
    }

    // ---- Counts ----
    private val water = Habit("w", "Water", "💧", 0, target = 8, unit = "glasses")

    @Test fun countReachesTargetAndBack() {
        var p = PersonData("A", listOf(water), emptyMap(), 0)
        repeat(7) { p = p.withCount(water, today, p.count(water, today) + 1) }
        assertEquals(7, p.count(water, today)); assertFalse(p.isDone("w", today))
        p = p.withCount(water, today, 8)
        assertTrue(p.isDone("w", today))
        p = p.withCount(water, today, 7)
        assertFalse(p.isDone("w", today))
        p = p.withCount(water, today, 0)
        assertTrue(p.counts.isEmpty()); assertTrue(p.done.isEmpty())
    }

    @Test fun newFieldsSurviveJson() {
        val p = PersonData("A", listOf(water, mwf), emptyMap(), 5).withCount(water, today, 3).withNudge("cheer", 99)
        val back = PersonData.fromJson(org.json.JSONObject(p.toJson().toString()))
        assertEquals(p, back)
    }

    @Test fun oldRecordsStillLoad() {
        val old = """{"name":"A","habits":[{"id":"x","name":"Read","emoji":"📖","color":1}],"done":{"2026-12-12":["x"]},"updatedAt":3}"""
        val p = PersonData.fromJson(org.json.JSONObject(old))
        assertTrue(p.habits[0].everyDay); assertEquals(1, p.habits[0].target); assertTrue(p.isDone("x", today))
    }

    // ---- Nudges ----
    @Test fun firstSyncDoesNotReplayOldNudges() {
        val partner = PersonData("F", listOf(h), emptyMap(), 0).withNudge("nudge", 50)
        val d = PartnerAlerts.decide(partner, "F", null, today, 0, "")
        assertTrue(d.messages.isEmpty()); assertEquals(50, d.seenNudgeAt)
    }

    @Test fun newNudgeShowsOnceWithHabitsLeft() {
        val me = PersonData("A", listOf(h, water), emptyMap(), 0)
        val partner = PersonData("F", listOf(h), emptyMap(), 0).withNudge("nudge", 50).withNudge("nudge", 60)
        val d = PartnerAlerts.decide(partner, "Fatima", me, today, 40, "")
        assertEquals(listOf("Fatima nudged you 👋 2 habits left today."), d.messages)
        assertTrue(PartnerAlerts.decide(partner, "Fatima", me, today, d.seenNudgeAt, "").messages.isEmpty())
    }

    @Test fun partnerFinishingTheDayNotifiesOnce() {
        val partner = PersonData("F", listOf(h, mwf), emptyMap(), 0).toggled("h1", today) // Gym rests on Saturday
        val d = PartnerAlerts.decide(partner, "Fatima", null, today, 1, "")
        assertEquals(1, d.messages.size); assertTrue(d.messages[0].contains("finished"))
        assertTrue(PartnerAlerts.decide(partner, "Fatima", null, today, 1, d.doneDay).messages.isEmpty())
    }

    // ---- Final QA fixes ----
    @Test fun loweringGoalRechecksLoggedDays() {
        var p = PersonData("A", listOf(water), emptyMap(), 0).withCount(water, today, 5)
        assertFalse(p.isDone("w", today))
        p = p.withHabit(water.copy(target = 4))
        assertTrue(p.isDone("w", today))
        p = p.withHabit(water.copy(target = 10))
        assertFalse(p.isDone("w", today))
        assertEquals(5, p.count(p.habits[0], today))
    }

    @Test fun turningCountHabitIntoPlainKeepsLoggedDaysDone() {
        val p = PersonData("A", listOf(water), emptyMap(), 0).withCount(water, today, 2).withHabit(water.copy(target = 1, unit = ""))
        assertTrue(p.isDone("w", today))
    }

    @Test fun scheduleTexts() {
        assertEquals("Every day", h.scheduleText())
        assertEquals("Mon, Wed, Fri", mwf.scheduleText())
        assertEquals("Every day except Sat", h.copy(days = setOf(1, 2, 3, 4, 5, 7)).scheduleText())
        assertEquals("Weekdays", h.copy(days = setOf(1, 2, 3, 4, 5)).scheduleText())
    }

    @Test fun nudgeListStaysSmall() {
        var p = PersonData("A", listOf(h), emptyMap(), 0)
        repeat(50) { p = p.withNudge("nudge", it.toLong() + 1) }
        assertEquals(10, p.nudges.size); assertEquals(50L, p.nudges.last().at)
    }

    @Test fun streakSurvivesLongGapsWithoutHanging() {
        val p = PersonData("A", listOf(mwf), emptyMap(), 0)
        assertEquals(0, p.streak("g", today))
        assertEquals(0, p.streak("missing", today))
    }

    @Test fun mergeKeepsEveryTickAndNoDuplicateHabits() {
        val d = java.time.LocalDate.of(2027, 2, 10)
        val a = Habit("a", "Pray", "🕌", 0); val b = Habit("b", "Read", "📖", 1)
        val b2 = Habit("zz", "read ", "📖", 1) // same habit made on another phone
        val c = Habit("c", "Walk", "🚶", 2)
        val water = Habit("w", "Water", "💧", 2, target = 8)
        val mine = PersonData("Amir", listOf(a, b, water), emptyMap(), 10).toggled("a", d).withCount(water, d, 3)
        val other = PersonData("Amir", listOf(a, b2, c, water), emptyMap(), 20)
            .toggled("c", d.minusDays(1)).toggled("a", d.minusDays(2)).withCount(water, d, 5).withNudge("cheer", 5)
        val m = mine.mergedWith(other)
        assertEquals(listOf("a", "b", "w", "c"), m.habits.map { it.id })
        assertTrue(m.isDone("a", d)); assertTrue(m.isDone("a", d.minusDays(2))); assertTrue(m.isDone("c", d.minusDays(1)))
        assertEquals(5, m.count(water, d))
        assertEquals(1, m.nudges.size)
        assertTrue(m.updatedAt > maxOf(mine.updatedAt, other.updatedAt))
        assertEquals("Amir", m.name)
    }
}
