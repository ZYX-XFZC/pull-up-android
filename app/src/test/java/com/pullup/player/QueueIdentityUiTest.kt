package com.pullup.player

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.pullup.player.data.Album
import com.pullup.player.data.AppContainer
import com.pullup.player.data.Track
import com.pullup.player.ui.LocalApp
import com.pullup.player.ui.LocalShell
import com.pullup.player.ui.Shell
import com.pullup.player.ui.screens.QueueScreen
import com.pullup.player.ui.theme.PullUpTheme
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Queue mutations stay offline: local fixtures are prepared with autoplay disabled. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi", application = PullUpApp::class)
class QueueIdentityUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var app: AppContainer
    private lateinit var shell: IdentityQueueShell
    private var closeRequests = 0

    @Before
    fun setUp() {
        // 当前行的 SongRow 使用无限循环律动动画；冻结 Compose 时钟避免
        // Espresso 把正常的视觉动画误判为界面未 idle。
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            app = (rule.activity.application as PullUpApp).container
            app.playback.clearQueue()
            shell = IdentityQueueShell()
        }
    }

    @After
    fun tearDown() {
        rule.mainClock.autoAdvance = true
        rule.runOnUiThread { app.playback.clearQueue() }
    }

    @Test
    fun `same negative id with different paths keeps the second row current while removing the first`() {
        val first = localTrack("可移出的第一首", "queue-collision-first.wav", id = -101_001)
        val second = localTrack("正在选中的第二首", "queue-collision-second.wav", id = first.id)
        val tail = localTrack("队尾歌曲", "queue-collision-tail.wav", id = -101_002)
        showQueue(listOf(first, second, tail), selectedIndex = 1)

        rule.onNodeWithText(first.name).assertIsDisplayed()
        rule.onNodeWithText(second.name).assertIsDisplayed()
        rule.onAllNodesWithContentDescription(REMOVE).assertCountEquals(2)
        assertCurrent(second, expectedIndex = 1)

        // The first removable button must belong to row 0; row 1 is the protected current item.
        rule.onAllNodesWithContentDescription(REMOVE).onFirst().performClick()
        rule.mainClock.advanceTimeBy(1)
        rule.onNodeWithText(first.name).assertDoesNotExist()
        rule.onNodeWithText(second.name).assertIsDisplayed()
        rule.onAllNodesWithContentDescription(REMOVE).assertCountEquals(1)
        rule.runOnIdle {
            assertEquals(listOf(second.path, tail.path), app.playback.queue.value.map { it.path })
            assertTrue(File(first.path).exists())
            assertTrue(File(second.path).exists())
        }
        assertCurrent(second, expectedIndex = 0)

        // With two rows left, the sole remove control must target the tail, never the current row.
        rule.onNodeWithContentDescription(REMOVE).performClick()
        rule.mainClock.advanceTimeBy(1)
        rule.runOnIdle { assertEquals(listOf(second.path), app.playback.queue.value.map { it.path }) }
        rule.onNodeWithText(tail.name).assertDoesNotExist()
        rule.onAllNodesWithContentDescription(REMOVE).assertCountEquals(0)
        assertCurrent(second, expectedIndex = 0)
    }

    @Test
    fun `repeated track at index one protects that occurrence and allows index zero to be removed`() {
        val repeated = localTrack("重复的同一首歌", "queue-repeated.wav", id = -101_010)
        val tail = localTrack("保留在后面的歌", "queue-repeated-tail.wav", id = -101_011)
        showQueue(listOf(repeated, repeated, tail), selectedIndex = 1)

        rule.onAllNodesWithText(repeated.name).assertCountEquals(2)
        rule.onAllNodesWithContentDescription(REMOVE).assertCountEquals(2)
        assertCurrent(repeated, expectedIndex = 1)

        // Equal Track values and playback keys cannot be used to locate the selected occurrence.
        rule.onAllNodesWithContentDescription(REMOVE).onFirst().performClick()
        rule.mainClock.advanceTimeBy(1)
        rule.onAllNodesWithText(repeated.name).assertCountEquals(1)
        rule.onAllNodesWithContentDescription(REMOVE).assertCountEquals(1)
        rule.runOnIdle { assertEquals(listOf(repeated, tail), app.playback.queue.value) }
        assertCurrent(repeated, expectedIndex = 0)

        rule.onNodeWithContentDescription(REMOVE).performClick()
        rule.mainClock.advanceTimeBy(1)
        rule.onAllNodesWithContentDescription(REMOVE).assertCountEquals(0)
        rule.onNodeWithText(repeated.name).assertIsDisplayed()
        rule.runOnIdle { assertEquals(listOf(repeated), app.playback.queue.value) }
        assertCurrent(repeated, expectedIndex = 0)
    }

    private fun localTrack(name: String, fileName: String, id: Long): Track {
        val audio = File(rule.activity.cacheDir, fileName).apply { writeText("offline queue fixture: $fileName") }
        return Track(id = id, name = name, artist = "测试歌手", local = true, path = audio.absolutePath)
    }

    private fun showQueue(songs: List<Track>, selectedIndex: Int) {
        rule.setContent {
            CompositionLocalProvider(LocalApp provides app, LocalShell provides shell) {
                PullUpTheme(app.preferences) { QueueScreen(onClose = { closeRequests++ }) }
            }
        }
        // Render the empty queue first; preparing ExoPlayer before setContent can keep
        // Espresso's initial composition non-idle even though this screen has no animation.
        rule.runOnUiThread { app.playback.setQueue(songs, selectedIndex, autoplay = false) }
        rule.mainClock.advanceTimeBy(1)
    }

    private fun assertCurrent(expected: Track, expectedIndex: Int) {
        rule.runOnIdle {
            assertEquals(expected, app.playback.current.value)
            assertEquals(expectedIndex, app.playback.currentQueueIndex.value)
            assertEquals(expectedIndex, app.playback.player.currentMediaItemIndex)
            assertFalse(app.playback.playWhenReady.value)
            assertEquals(0, closeRequests)
            assertFalse(shell.playerOpened)
        }
    }

    private companion object {
        const val REMOVE = "从播放列表移除"
    }
}

private class IdentityQueueShell : Shell {
    var playerOpened = false
    override fun switchPage(page: Int, animate: Boolean) = Unit
    override fun goSearch() = Unit
    override fun closeSearch() = Unit
    override fun openPlayer() { playerOpened = true }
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
