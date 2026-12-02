package com.pullup.player

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.swipeRight
import com.pullup.player.data.Album
import com.pullup.player.data.AppContainer
import com.pullup.player.data.Track
import com.pullup.player.ui.LocalApp
import com.pullup.player.ui.LocalShell
import com.pullup.player.ui.Shell
import com.pullup.player.ui.screens.TasteScreen
import com.pullup.player.ui.theme.PullUpTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi", application = PullUpApp::class)
class TasteContinuousSliderTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var app: AppContainer

    @Before
    fun setUp() {
        rule.runOnUiThread {
            app = (rule.activity.application as PullUpApp).container
            app.preferences.reset()
        }
        rule.setContent {
            CompositionLocalProvider(
                LocalApp provides app,
                LocalShell provides TasteSliderTestShell,
            ) {
                PullUpTheme(app.preferences) { TasteScreen() }
            }
        }
    }

    @Test
    fun `taste controls expose continuous ranges and clear low high endpoints`() {
        val slider = rule.onNodeWithTag("taste-slider-rhythm")
        // Material3 Slider 保留默认的最小触控目标；Robolectric 的语义节点只报告内部轨道高度。
        slider.assertIsDisplayed()
        val rangeInfo = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(0f, rangeInfo.range.start, 0f)
        assertEquals(100f, rangeInfo.range.endInclusive, 0f)
        assertEquals(0, rangeInfo.steps)
        rule.onNodeWithText("舒缓  ·  中性  ·  强节奏").assertIsDisplayed()
        rule.onNodeWithText("轻快  ·  中性  ·  旋律优先").assertIsDisplayed()
        rule.onNodeWithText("偏器乐  ·  中性  ·  偏人声").assertIsDisplayed()
    }

    @Test
    fun `continuous slider saves an intermediate value`() {
        rule.onNodeWithTag("taste-slider-rhythm").performTouchInput {
            swipeRight(startX = width * 0.5f, endX = width * 0.7f)
        }
        rule.runOnIdle {
            val weight = app.preferences.weight("rhythm")
            assertTrue("Expected a continuous intermediate value, got $weight", weight in 55..85)
        }
    }

    @Test
    fun `compact phone stacks slider below its label and guidance`() {
        val label = rule.onNodeWithTag("taste-slider-label-rhythm").fetchSemanticsNode().boundsInRoot
        val slider = rule.onNodeWithTag("taste-slider-rhythm").fetchSemanticsNode().boundsInRoot

        assertTrue("the label and guidance should be above the slider: label=$label slider=$slider", label.bottom <= slider.top)
    }

    @Test
    fun `taste controls expose names current values and selection states to accessibility`() {
        val sliderConfig = rule.onNodeWithTag("taste-slider-rhythm").fetchSemanticsNode().config
        assertEquals(
            listOf("节奏感，时长偏短的快歌、舞曲/说唱/电子类目更靠前"),
            sliderConfig[SemanticsProperties.ContentDescription],
        )
        assertEquals("50%", sliderConfig[SemanticsProperties.StateDescription])

        val presetConfig = rule.onNodeWithText("均衡").fetchSemanticsNode().config
        assertEquals(Role.RadioButton, presetConfig[SemanticsProperties.Role])
        assertTrue(presetConfig[SemanticsProperties.Selected])

        val languageConfig = rule.onNodeWithText("华语 ✓").fetchSemanticsNode().config
        assertEquals(Role.Checkbox, languageConfig[SemanticsProperties.Role])
        assertTrue(languageConfig[SemanticsProperties.Selected])
    }

    @Test
    fun `tag removal has an explicit accessible action name`() {
        rule.runOnUiThread { assertEquals("", app.preferences.addTag("city pop")) }
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithContentDescription("删除口味标签：city pop")
                .fetchSemanticsNodes().isNotEmpty()
        }

        val chip = rule.onNodeWithContentDescription("删除口味标签：city pop").fetchSemanticsNode().config
        assertEquals(Role.Button, chip[SemanticsProperties.Role])
    }

    @Test
    fun `identity code import submits from keyboard Done`() {
        val prefs = app.preferences
        prefs.setWeight("rhythm", 83)
        val code = prefs.exportCode()
        prefs.setWeight("rhythm", 12)

        rule.onNodeWithText("导入身份码").performScrollTo().performClick()
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithTag("taste-identity-code-field").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("taste-identity-code-field").performTextInput(code)
        rule.onNodeWithTag("taste-identity-code-field").performImeAction()

        rule.onNodeWithText("导入成功，偏好已更新").performScrollTo().assertIsDisplayed()
        rule.runOnIdle { assertEquals(83, prefs.weight("rhythm")) }
    }
}

private object TasteSliderTestShell : Shell {
    override fun switchPage(page: Int, animate: Boolean) = Unit
    override fun goSearch() = Unit
    override fun closeSearch() = Unit
    override fun openPlayer() = Unit
    override fun closePlayer() = Unit
    override fun openArtist(song: Track) = Unit
    override fun closeArtist() = Unit
    override fun openAlbum(album: Album) = Unit
    override fun closeAlbum() = Unit
    override fun openAppearance() = Unit
    override fun openTaste() = Unit
    override fun openLyrics(coverRect: Rect?) = Unit
    override fun openPlaylist(id: String) = Unit
    override fun openEditor() = Unit
    override fun openQueue() = Unit
    override fun showSongActions(song: Track) = Unit
    override fun addToQueue(song: Track) = Unit
    override fun showToast(text: String, accent: Boolean) = Unit
    override fun openEaten() = Unit
    override fun openUrl(url: String) = Unit
    override fun handleBack(): Boolean = false
}
