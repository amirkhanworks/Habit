package com.amirfatima.habit

import android.content.Context
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.hasText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Talks to the real Firebase project: creates a sharing code and checks the upload succeeds. */
@RunWith(AndroidJUnit4::class)
class SyncTest {
    @get:Rule val rule = createEmptyComposeRule()

    @Test fun createCodeAndSync() {
        // Writes to the real Firebase project, so it only runs when asked: -Pandroid.testInstrumentationRunnerArguments.live=true
        assumeTrue(InstrumentationRegistry.getArguments().getString("live") == "true")
        assumeTrue(BuildConfig.FB_API_KEY.isNotEmpty())
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        ctx.getSharedPreferences(AppStore.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        AppStore.resetShared()
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.onNodeWithText("Amir").performClick()
            rule.onNodeWithContentDescription("Settings").performClick()
            rule.onNodeWithText("Create a sharing code").performScrollTo().performClick()
            rule.waitUntil(20_000) {
                rule.onAllNodes(hasText("Synced at", substring = true)).fetchSemanticsNodes().isNotEmpty() ||
                    rule.onAllNodes(hasText("Couldn't sync", substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Synced at", substring = true).performScrollTo()
        }
    }
}
