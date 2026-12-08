package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.ui.i18n.appStringsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StartupLaunchRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun appLaunchesAndNavigatesCoreScreensWithoutCrash() {
        composeRule.waitForIdle()
        assertNotNull(composeRule.activity)

        // Complete onboarding if shown
        val skipNodes = composeRule.onAllNodesWithTag("onboarding_skip_button").fetchSemanticsNodes()
        if (skipNodes.isNotEmpty()) {
            composeRule.onNodeWithTag("onboarding_next_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("onboarding_next_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("onboarding_next_button").performClick()
            composeRule.waitForIdle()
            repeat(4) {
                composeRule.onNodeWithTag("coachmark_next_button").performClick()
                composeRule.waitForIdle()
            }
        }

        // Chat screen should be interactive
        composeRule.onNodeWithTag("chat_input_field").assertIsDisplayed()

        // Switch to Documents tab
        composeRule.onNodeWithTag("tab_documents").performClick()
        composeRule.waitForIdle()

        // Open Settings screen if settings button is present
        val settingsNodes = composeRule.onAllNodesWithTag("docs_settings_button").fetchSemanticsNodes()
        if (settingsNodes.isNotEmpty()) {
            composeRule.onNodeWithTag("docs_settings_button").performClick()
            composeRule.waitForIdle()
        }

        // Switch back to Chat tab if bottom nav is visible
        val chatTabNodes = composeRule.onAllNodesWithTag("tab_chat").fetchSemanticsNodes()
        if (chatTabNodes.isNotEmpty()) {
            composeRule.onNodeWithTag("tab_chat").performClick()
            composeRule.waitForIdle()
        }
    }

    @Test
    fun appStringsLoadCleanlyInAllLocales() {
        listOf("vi", "en", "id").forEach { code ->
            val s = appStringsFor(code)
            assertEquals(code, s.langCode)
            assertTrue(s.tabChat.isNotBlank())
            assertTrue(s.settingsGroupSecurity.isNotBlank())
            assertTrue(s.permGrantedLabel.isNotBlank())
            assertTrue(s.cacheHitFormat(128).contains("128"))
        }
    }
}
