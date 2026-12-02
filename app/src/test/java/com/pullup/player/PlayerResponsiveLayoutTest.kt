package com.pullup.player

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.pullup.player.data.Album
import com.pullup.player.data.AppContainer
import com.pullup.player.data.Track
import com.pullup.player.ui.LocalApp
import com.pullup.player.ui.LocalShell
import com.pullup.player.ui.Shell
import com.pullup.player.ui.screens.PlayerPage
import com.pullup.player.ui.theme.PullUpTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Exercise the actual player at phone widths, without opening Home or requesting an audio stream. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h568dp-xxhdpi", application = PullUpApp::class)
class PlayerResponsiveLayoutTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var app: AppContainer

    @Before
    fun setUp() {
        rule.runOnUiThread {
            app = (rule.activity.application as PullUpApp).container
            app.playback.clearQueue()
            app.preferences.setBitrateIndex(2)
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi")
    fun `360dp phone keeps all transport controls visible and symmetric`() {
        renderPlayer(fontScale = 1f)
        assertTransportBounds()
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-xxhdpi")
    fun `landscape layout keeps transport controls visible and symmetric`() {
        renderPlayer(fontScale = 1f)
        assertTransportBounds()
        rule.onNodeWithText("所选音质：exhigh").assertIsDisplayed()
    }

    @Test
    fun `320dp phone with double font scale retains transport and quality actions`() {
        renderPlayer(fontScale = 2f)
        assertTransportBounds()
        rule.onNodeWithText("所选音质：exhigh").assertIsDisplayed()
        assertWithinFrame("收藏")
        assertWithinFrame("播放列表")
    }

    @Test
    fun `quality menu can scroll to every option at double font scale`() {
        renderPlayer(fontScale = 2f)
        rule.onNodeWithText("所选音质：exhigh").performClick()
        rule.onNodeWithText("标准").assertIsDisplayed()
        rule.onNodeWithText("✓ exhigh").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("无损（未实现）").assertDoesNotExist()
        rule.onNodeWithContentDescription("播放").assertIsDisplayed()
    }

    @Test
    fun `settings hints and final option remain reachable with double font scale`() {
        renderPlayer(fontScale = 2f)
        rule.onNodeWithContentDescription("播放设置").performClick()
        rule.onNodeWithText("自动（推荐）").assertIsDisplayed()
        rule.onNodeWithText("变速会同时变调").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("到点自动停止播放").performScrollTo().assertIsDisplayed()
    }

    private fun renderPlayer(fontScale: Float) {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalApp provides app,
                LocalShell provides ResponsiveTestShell,
                LocalDensity provides Density(density.density, fontScale),
            ) {
                PullUpTheme(app.preferences) {
                    Box(Modifier.fillMaxSize().testTag("player-frame")) { PlayerPage(onClose = {}) }
                }
            }
        }
    }

    private fun assertTransportBounds() {
        val names = listOf("随机播放", "上一首", "播放", "下一首", "循环模式")
        names.forEach { description ->
            val control = rule.onNodeWithContentDescription(description)
            control.assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            assertWithinFrame(description)
        }
        val frame = rule.onNodeWithTag("player-frame").getUnclippedBoundsInRoot()
        val centerX = (frame.left.value + frame.right.value) / 2
        val bounds = names.map { rule.onNodeWithContentDescription(it).getUnclippedBoundsInRoot() }
        val centers = bounds.map { (it.left.value + it.right.value) / 2 }
        assertEquals("Play must stay centered", centerX, centers[2], 1f)
        assertEquals("Skip buttons must be symmetric", centerX - centers[1], centers[3] - centerX, 1f)
        assertEquals("Mode buttons must be symmetric", centerX - centers[0], centers[4] - centerX, 1f)
        bounds.zipWithNext().forEach { (left, right) ->
            assertTrue("Control layout must not overlap", left.right.value <= right.left.value + 1f)
        }
        rule.onNodeWithContentDescription("播放进度").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        assertWithinFrame("播放进度")
    }

    private fun assertWithinFrame(description: String) {
        val frame = rule.onNodeWithTag("player-frame").getUnclippedBoundsInRoot()
        val control = rule.onNodeWithContentDescription(description).getUnclippedBoundsInRoot()
        assertTrue("$description left", control.left.value >= frame.left.value - 1f)
        assertTrue("$description right", control.right.value <= frame.right.value + 1f)
        assertTrue("$description top", control.top.value >= frame.top.value - 1f)
        assertTrue("$description bottom", control.bottom.value <= frame.bottom.value + 1f)
    }
}

private object ResponsiveTestShell : Shell {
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
