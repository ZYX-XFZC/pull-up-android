package com.pullup.player

import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.pullup.player.data.Album
import com.pullup.player.data.AppContainer
import com.pullup.player.data.BlacklistKind
import com.pullup.player.data.Playlists
import com.pullup.player.data.Track
import com.pullup.player.ui.LocalApp
import com.pullup.player.ui.LocalShell
import com.pullup.player.ui.Shell
import com.pullup.player.ui.screens.PlaylistOverlay
import com.pullup.player.ui.theme.PullUpTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** Exercises playlist references independently from Home, network search and audio decoding. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi", application = PullUpApp::class)
class PlaylistManagementTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var app: AppContainer
    private lateinit var shell: PlaylistManagementShell
    private lateinit var id: String
    private lateinit var original: File
    private lateinit var first: Track
    private val second = Track(id = 204, name = "保留的歌", artist = "测试歌手")

    @Before
    fun setUp() {
        rule.runOnUiThread {
            app = (rule.activity.application as PullUpApp).container
            app.playback.clearQueue()
            app.blacklist.clear()
            app.favorites.clear()
            app.playlists.userPlaylists().forEach { app.playlists.remove(it.id) }
            shell = PlaylistManagementShell()
            original = File(rule.activity.cacheDir, "playlist-reference.wav").apply { writeText("original audio") }
            first = Track(id = 203, name = "待移出的歌", artist = "测试歌手", path = original.absolutePath)
            id = app.playlists.create("测试管理歌单")
            app.playlists.addSong(id, first)
            app.playlists.addSong(id, second)
        }
    }

    @Test
    fun `cancelling or pressing back keeps the playlist unchanged`() {
        showPlaylist(id)
        rule.onNodeWithText("管理歌曲").performClick()
        rule.onNodeWithContentDescription("移出歌单：${first.name}").performClick()
        rule.onNodeWithText("移出歌单？").assertIsDisplayed()
        rule.onNodeWithText("取消").performClick()
        assertPlaylistSongs(listOf(first.id, second.id))

        rule.onNodeWithContentDescription("移出歌单：${first.name}").performClick()
        rule.runOnIdle {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        rule.onNodeWithText("移出歌单？").assertDoesNotExist()
        assertPlaylistSongs(listOf(first.id, second.id))
    }

    @Test
    fun `confirming removes only the reference and preserves audio and playback queue`() {
        rule.runOnUiThread {
            // Preparing a local fixture keeps this test offline; it is never played.
            app.playback.setQueue(listOf(Track(id = -700, name = "独立队列", local = true, path = original.absolutePath)), 0, false)
        }
        showPlaylist(id)
        rule.onNodeWithText("管理歌曲").performClick()
        rule.onNodeWithContentDescription("移出歌单：${first.name}").performClick()
        rule.onNodeWithContentDescription("确认移出歌单").performClick()

        rule.onNodeWithText(first.name).assertDoesNotExist()
        rule.onNodeWithText(second.name).assertIsDisplayed()
        assertPlaylistSongs(listOf(second.id))
        rule.runOnIdle {
            assertTrue(original.exists())
            assertEquals(listOf(-700L), app.playback.queue.value.map { it.id })
            assertEquals(-700L, app.playback.current.value?.id)
            assertEquals(listOf(second.id), Playlists(rule.activity, app.favorites).find(id)?.songs?.map { it.id })
            assertEquals("已从歌单移出", shell.lastToast)
        }
    }

    @Test
    fun `empty user playlist explains how to add songs and opens search`() {
        rule.runOnUiThread {
            app.playlists.removeSong(id, first.id)
            app.playlists.removeSong(id, second.id)
        }
        showPlaylist(id)
        rule.onNodeWithText("这个歌单还没有歌").assertIsDisplayed()
        rule.onNodeWithText("搜索歌曲后长按，选择「添加到歌单」").assertIsDisplayed()
        rule.onNodeWithText("管理歌曲").assertDoesNotExist()
        rule.onNodeWithText("搜索歌曲").performClick()
        rule.runOnIdle { assertEquals(1, shell.searchRequests) }
    }

    @Test
    fun `daily playlist cannot enter user playlist management`() {
        rule.runOnUiThread { app.playlists.ensureDaily(listOf(first, second)) }
        showPlaylist(Playlists.DAILY_ID)
        rule.onNodeWithText(first.name).assertIsDisplayed()
        rule.onNodeWithText("管理歌曲").assertDoesNotExist()
        rule.onNodeWithText("移出歌单").assertDoesNotExist()
    }

    @Test
    fun `favorites projection cannot enter user playlist management`() {
        rule.runOnUiThread { app.favorites.toggle(first) }
        showPlaylist(Playlists.FAVORITES_ID)
        rule.onNodeWithText(first.name).assertIsDisplayed()
        rule.onNodeWithText("管理歌曲").assertDoesNotExist()
        rule.onNodeWithText("移出歌单").assertDoesNotExist()
    }

    @Test
    fun `locked private playlist cannot expose management actions`() {
        rule.runOnUiThread {
            app.playlists.setPrivate(id, true, "1234")
            app.playlists.lock(id)
        }
        showPlaylist(id)
        rule.onNodeWithText("管理歌曲").assertDoesNotExist()
        rule.onNodeWithText("移出歌单").assertDoesNotExist()
        assertPlaylistSongs(listOf(first.id, second.id))
    }

    @Test
    fun `the plus button continues to route to the playback queue`() {
        rule.runOnUiThread { app.playlists.removeSong(id, second.id) }
        showPlaylist(id)
        rule.onNodeWithContentDescription("加入播放列表").performClick()
        rule.runOnIdle {
            assertEquals(listOf(first.id), shell.queuedSongs.map { it.id })
            assertEquals(listOf(first.id), app.playlists.find(id)?.songs?.map { it.id })
            assertFalse(shell.playerOpened)
        }
    }

    @Test
    fun `blocked songs remain removable in management without becoming playable`() {
        rule.runOnUiThread {
            app.blacklist.add(BlacklistKind.SONG, "id:${first.id}")
            app.blacklist.add(BlacklistKind.SONG, "id:${second.id}")
        }
        showPlaylist(id)
        rule.onNodeWithText("当前没有可显示的歌曲").assertIsDisplayed()
        rule.onNodeWithText("管理歌曲").performClick()
        rule.onNodeWithContentDescription("移出歌单：${first.name}").performClick()
        rule.onNodeWithContentDescription("确认移出歌单").performClick()
        assertPlaylistSongs(listOf(second.id))
        rule.runOnIdle {
            assertFalse(shell.playerOpened)
            assertTrue(shell.queuedSongs.isEmpty())
        }
    }

    private fun showPlaylist(playlistId: String) {
        rule.setContent {
            CompositionLocalProvider(LocalApp provides app, LocalShell provides shell) {
                PullUpTheme(app.preferences) { PlaylistOverlay(playlistId) }
            }
        }
    }

    private fun assertPlaylistSongs(expected: List<Long>) {
        rule.runOnIdle { assertEquals(expected, app.playlists.find(id)?.songs?.map { it.id }) }
    }
}

private class PlaylistManagementShell : Shell {
    var searchRequests = 0
    var playerOpened = false
    var lastToast = ""
    val queuedSongs = mutableListOf<Track>()

    override fun switchPage(page: Int, animate: Boolean) = Unit
    override fun goSearch() { searchRequests++ }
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
    override fun addToQueue(song: Track) { queuedSongs += song }
    override fun showToast(text: String, accent: Boolean) { lastToast = text }
    override fun openEaten() = Unit
    override fun openUrl(url: String) = Unit
    override fun handleBack(): Boolean = false
}
