package com.pullup.player

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import com.pullup.player.ui.LocalApp
import com.pullup.player.ui.screens.PasswordOverlay
import com.pullup.player.ui.theme.PullUpTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xxhdpi", application = PullUpApp::class)
class PlaylistPasswordRetryTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `私密歌单密码错误留在输入页并可更正重试`() {
        val app = (rule.activity.application as PullUpApp).container
        val id = app.playlists.create("解锁重试", isPrivate = true, password = "1234")
        app.playlists.lock(id)
        var unlocked = 0
        var dismissed = 0
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalApp provides app, LocalDensity provides Density(density.density, 2f)) {
                PullUpTheme(app.preferences) {
                    PasswordOverlay(id, onUnlocked = { unlocked++ }, onClose = { dismissed++ })
                }
            }
        }
        rule.onNode(hasSetTextAction()).performTextInput("wrong")
        rule.onNodeWithText("进入歌单").performClick()
        rule.onNodeWithText("密码不正确，请重试").assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(0, unlocked)
            assertEquals(0, dismissed)
            assertFalse(app.playlists.isUnlocked(id))
        }
        rule.onNode(hasSetTextAction()).performTextReplacement("1234")
        rule.onNodeWithText("密码不正确，请重试").assertDoesNotExist()
        rule.onNodeWithText("进入歌单").performClick()
        rule.runOnIdle {
            assertEquals(1, unlocked)
            assertEquals(0, dismissed)
            assertTrue(app.playlists.isUnlocked(id))
        }
    }
}
