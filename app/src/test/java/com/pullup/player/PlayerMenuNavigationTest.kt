package com.pullup.player

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w432dp-h864dp-xxhdpi", application = PullUpApp::class)
class PlayerMenuNavigationTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun openPlayer() {
        rule.runOnIdle {
            val app = (rule.activity.application as PullUpApp).container
            app.playback.clearQueue()
            app.preferences.setBitrateIndex(2)
            app.preferences.setMotionScale(1f)
            app.preferences.setReduceMotion(false)
        }
        rule.onAllNodesWithText("未在播放").onFirst().performClick()
        rule.onNodeWithText("正在播放").assertExists()
    }

    @Test
    fun `系统返回先关闭播放设置 再关闭播放页`() {
        rule.onNodeWithContentDescription("播放设置").performClick()
        rule.onNodeWithText("播放速度").assertExists()

        pressBack()
        rule.onNodeWithText("播放速度").assertDoesNotExist()
        rule.onNodeWithText("正在播放").assertExists()

        pressBack()
        rule.onNodeWithText("想听点什么？").assertExists()
    }

    @Test
    fun `系统返回先关闭音质菜单并保留播放页`() {
        rule.onNodeWithText("所选音质：exhigh").performClick()
        rule.onNodeWithText("标准").assertExists()

        pressBack()
        rule.onNodeWithText("标准").assertDoesNotExist()
        rule.onNodeWithText("正在播放").assertExists()
    }

    @Test
    fun `播放页返回时保留退场画面直到转场结束`() {
        val clock = rule.mainClock
        val wasAutoAdvancing = clock.autoAdvance
        clock.autoAdvance = false
        try {
            rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            clock.advanceTimeBy(60)
            rule.onNodeWithText("正在播放").assertExists()

            // The exit target is applied from LaunchedEffect after the back event is composed;
            // allow that frame plus the 180 ms animation to settle before checking removal.
            clock.advanceTimeBy(360)
            rule.onNodeWithText("正在播放").assertDoesNotExist()
            rule.onNodeWithText("想听点什么？").assertExists()
        } finally {
            clock.autoAdvance = wasAutoAdvancing
        }
    }

    private fun pressBack() {
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }
}
