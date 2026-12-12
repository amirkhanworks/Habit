package com.amirfatima.habit

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onFirst
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/** Walks through the whole app like a person would, saving a screenshot at each step. */
@RunWith(AndroidJUnit4::class)
class AppFlowTest {
    @get:Rule val rule = createEmptyComposeRule()
    private lateinit var scenario: ActivityScenario<MainActivity>
    private val ctx: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private var shot = 0

    private fun screenshot(name: String) {
        rule.waitForIdle()
        Thread.sleep(900) // let animations and window changes settle
        val bmp = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        val dir = File(ctx.getExternalFilesDir(null), "qa").apply { mkdirs() }
        File(dir, "%02d-%s.png".format(++shot, name)).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        Log.i("QA", "screenshot $name")
    }

    private fun checkbox(name: String) = rule.onNode(isToggleable() and hasContentDescription(name))

    @Before fun fresh() {
        ctx.getSharedPreferences(AppStore.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        AppStore.resetShared()
        File(ctx.getExternalFilesDir(null), "qa").deleteRecursively()
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After fun close() = scenario.close()

    @Test fun fullJourney() {
        // Onboarding
        rule.onNodeWithText("Welcome").assertIsDisplayed()
        screenshot("onboarding")
        rule.onNodeWithText("Fatima").performClick()

        // Today with starter habits
        rule.onAllNodesWithText("Today").onFirst().assertIsDisplayed()
        rule.onNodeWithText("0 of 6 done").assertIsDisplayed()
        screenshot("today-empty")

        // Tick two habits, untick one
        checkbox("Read Quran").performClick().assertIsOn()
        checkbox("Exercise").performClick()
        rule.onNodeWithText("2 of 6 done").assertIsDisplayed()
        checkbox("Exercise").performClick().assertIsOff()
        rule.onNodeWithText("1 of 6 done").assertIsDisplayed()
        rule.onNodeWithText("🔥 1 day streak").assertIsDisplayed()
        // Count habit: two glasses of water, then one back, then one more
        rule.onNodeWithContentDescription("Drink water, 0 of 8").performClick()
        rule.onNodeWithContentDescription("Drink water, 1 of 8").performClick()
        rule.onNodeWithText("2 of 8 glasses", substring = true).assertIsDisplayed()
        rule.onNodeWithContentDescription("Remove one from Drink water").performClick()
        rule.onNodeWithText("1 of 8 glasses", substring = true).assertIsDisplayed()
        rule.onNodeWithContentDescription("Drink water, 1 of 8").performClick()
        rule.onNodeWithText("1 of 6 done").assertIsDisplayed()
        screenshot("today-ticked")

        // Survives an app restart
        scenario.recreate()
        rule.onNodeWithText("1 of 6 done").assertIsDisplayed()
        checkbox("Read Quran").assertIsOn()

        // Yesterday
        val y = LocalDate.now().minusDays(1).dayOfMonth.toString()
        rule.onAllNodesWithText(y).onFirst().performClick()
        rule.onNodeWithText("Yesterday").assertIsDisplayed()
        rule.onNodeWithText("0 of 6 done").assertIsDisplayed()
        checkbox("Read Quran").performClick()
        screenshot("yesterday")
        rule.onAllNodesWithText(LocalDate.now().dayOfMonth.toString()).onFirst().performClick()
        rule.onNodeWithText("🔥 2 day streak").assertIsDisplayed()

        // Add a habit
        rule.onNodeWithContentDescription("Add habit").performClick()
        rule.onNodeWithText("New Habit").assertIsDisplayed()
        screenshot("add-sheet")
        rule.onNode(hasSetTextAction()).performTextInput("Call parents")
        // Schedule it for every day except today, and give it a goal of 2 calls
        val todayShort = Habit.DAY_SHORT[LocalDate.now().dayOfWeek.value - 1]
        rule.onNodeWithContentDescription(todayShort).performScrollTo().performClick()
        rule.onNodeWithContentDescription("Raise goal").performScrollTo().performClick()
        rule.onNodeWithText("2 times a day").assertExists()
        rule.onNodeWithContentDescription("Unit").performScrollTo().performTextInput("calls")
        rule.onNodeWithText("2 calls a day").assertExists()
        screenshot("add-sheet-schedule")
        rule.onNodeWithText("Add Habit").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("1 of 6 done").assertIsDisplayed() // not due today, so not counted
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Call parents"))
        rule.onNodeWithText("Not scheduled today", ignoreCase = true).assertIsDisplayed()
        screenshot("habit-added")
        rule.onNode(hasScrollAction()).performScrollToIndex(0)

        // Habit details, edit and delete
        rule.onNodeWithText("Read Quran").performClick()
        rule.onNodeWithText("Best streak").assertIsDisplayed()
        rule.onNodeWithText("Last 5 weeks", substring = true, ignoreCase = true).assertIsDisplayed()
        screenshot("habit-detail")
        rule.onNodeWithText("Edit Habit").performClick()
        rule.onNodeWithText("Save").assertExists()
        screenshot("edit-sheet")
        rule.onNodeWithText("Delete Habit").performScrollTo().performClick()
        rule.onNodeWithText("Tap again to delete").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Read Quran").assertDoesNotExist()
        rule.onNodeWithText("0 of 5 done").assertIsDisplayed()

        // Partner tab
        rule.onNodeWithText("Amir").performClick()
        rule.onNode(hasText("Sharing isn't switched on yet") or hasText("Connect with Amir")).assertIsDisplayed()
        screenshot("partner-tab")
        rule.onNodeWithText("Fatima").performClick()

        // Progress tab: week and month dashboards
        rule.onNodeWithText("Progress").performClick()
        rule.onNodeWithText("This week").assertIsDisplayed()
        screenshot("progress-week")
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Habits", ignoreCase = true))
        screenshot("progress-week-habits")
        rule.onNode(hasScrollAction()).performScrollToIndex(0)
        rule.onNodeWithContentDescription("Previous").performClick()
        rule.onNodeWithText("Last week").assertIsDisplayed()
        rule.onNodeWithContentDescription("Next").performClick()
        rule.onNodeWithText("Month").performClick()
        rule.onNodeWithContentDescription("Day 1").assertIsDisplayed()
        screenshot("progress-month")
        rule.onNodeWithText("Amir").performClick()
        screenshot("progress-partner")
        rule.onNodeWithText("Fatima").performClick()
        // Tapping a day in the calendar opens it on Today for ticking
        rule.onNodeWithContentDescription("Day 1").performClick()
        rule.waitForIdle()
        if (LocalDate.now().dayOfMonth != 1) {
            rule.onNodeWithText("Back to Today").assertIsDisplayed()
            screenshot("opened-past-day")
            rule.onNodeWithText("Back to Today").performClick()
        }
        rule.onNodeWithText("0 of 5 done").assertIsDisplayed()

        // Settings: rename, reminder
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNodeWithText("Settings").assertIsDisplayed()
        rule.onNode(hasText("Fatima") and hasSetTextAction()).performTextReplacement("Fatima K")
        rule.onNodeWithText("Daily reminder").assertIsDisplayed()
        screenshot("settings")
        rule.onNodeWithText("Today").performClick()
        rule.onNodeWithText("Fatima K").assertIsDisplayed()
        screenshot("renamed")
    }

    private fun hasSetTextAction() = SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.SetText)
}
