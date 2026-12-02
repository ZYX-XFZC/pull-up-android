package com.pullup.player

import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.pullup.player.data.Album
import com.pullup.player.data.AppContainer
import com.pullup.player.data.Track
import com.pullup.player.ui.LocalApp
import com.pullup.player.ui.LocalShell
import com.pullup.player.ui.Shell
import com.pullup.player.ui.screens.LibraryScreen
import com.pullup.player.ui.theme.PullUpTheme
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
import java.io.File

/** Exercises the actual library controls and copied files without opening Home or making API requests. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi", application = PullUpApp::class)
class LibraryClearSafetyTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var app: AppContainer
    private lateinit var originals: List<File>
    private lateinit var copies: List<File>

    @Before
    fun setUp() {
        rule.runOnUiThread {
            app = (rule.activity.application as PullUpApp).container
            app.localLibrary.clear()
            app.blacklist.clear()
            app.history.clear()
            app.favorites.clear()
            app.playback.clearQueue()
            LibraryTestShell.searchOpened = false
            originals = listOf("clear-one.mp3", "clear-two.mp3").map { name ->
                File(rule.activity.cacheDir, name).apply { writeText("test audio fixture: $name") }
            }
            assertEquals(2, app.localLibrary.import(originals.map { it.absolutePath }).imported)
            copies = originals.map { File(app.localLibrary.directory(), it.name) }
        }
        rule.setContent {
            CompositionLocalProvider(LocalApp provides app, LocalShell provides LibraryTestShell) {
                PullUpTheme(app.preferences) { LibraryScreen() }
            }
        }
    }

    @Test
    fun `favorites is the default selected library tab and saved songs are visible`() {
        rule.onAllNodesWithText("我的收藏").onFirst().assertIsSelected()
        rule.onAllNodesWithText("最近播放").onFirst().assertIsNotSelected()

        rule.runOnUiThread {
            app.favorites.add(Track(id = 901L, name = "library-favorite"))
        }
        rule.onNodeWithText("library-favorite").assertIsDisplayed()
    }

    @Test
    fun `library tabs expose a selected tab inside a selectable group`() {
        val favoriteTab = rule.onAllNodesWithText("我的收藏").onFirst().fetchSemanticsNode()
        assertEquals(Role.Tab, favoriteTab.config[SemanticsProperties.Role])
        assertTrue(favoriteTab.config[SemanticsProperties.Selected])

        var node: SemanticsNode? = favoriteTab
        var inSelectableGroup = false
        while (node != null) {
            if (node.config.contains(SemanticsProperties.SelectableGroup)) inSelectableGroup = true
            node = node.parent
        }
        assertTrue("library tabs should be announced as one selectable group", inSelectableGroup)
    }

    @Test
    fun `empty favorites offers a working search action`() {
        rule.onNodeWithText("还没有收藏的歌曲").assertIsDisplayed()
        rule.onNodeWithText("搜索歌曲").performClick()
        assertTrue(LibraryTestShell.searchOpened)
    }

    @Test
    fun `clearing recent history asks for confirmation and cancel preserves records`() {
        rule.runOnUiThread {
            app.history.record(Track(id = 902L, name = "history-kept"))
        }
        rule.onAllNodesWithText("最近播放").onFirst().performClick()
        rule.onNodeWithText("history-kept").assertIsDisplayed()

        rule.onNodeWithText("清空").performClick()
        rule.onNodeWithText("清空最近播放？").assertIsDisplayed()
        rule.runOnUiThread { assertEquals(1, app.history.count()) }

        rule.onNodeWithText("取消").performClick()
        rule.onNodeWithText("清空最近播放？").assertDoesNotExist()
        rule.onNodeWithText("history-kept").assertIsDisplayed()
    }

    @Test
    fun `confirming recent history clear removes only listening records`() {
        rule.runOnUiThread {
            app.history.record(Track(id = 903L, name = "history-to-clear"))
            app.favorites.add(Track(id = 904L, name = "favorite-to-keep"))
        }
        rule.onAllNodesWithText("最近播放").onFirst().performClick()
        rule.onNodeWithText("清空").performClick()
        rule.onNodeWithText("清空记录").performClick()

        rule.runOnUiThread {
            assertEquals(0, app.history.count())
            assertTrue(app.favorites.list().any { it.name == "favorite-to-keep" })
        }
    }

    @Test
    fun `opening clear and cancelling preserves all copied files`() {
        openLocalTab()
        rule.onNodeWithText("清空").performClick()
        rule.onNodeWithText("清空本地音乐？").assertIsDisplayed()
        rule.onNodeWithText("将删除应用内的 2 首导入副本，此操作无法撤销。\n原始音乐文件不会受到影响。")
            .assertIsDisplayed()
        assertCopiesPreserved()

        rule.onNodeWithText("取消").performClick()
        rule.onNodeWithText("清空本地音乐？").assertDoesNotExist()
        assertCopiesPreserved()
    }

    @Test
    fun `system back dismisses clear without deleting files`() {
        openLocalTab()
        rule.onNodeWithText("清空").performClick()
        rule.runOnIdle {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        rule.onNodeWithText("清空本地音乐？").assertDoesNotExist()
        assertCopiesPreserved()
    }

    @Test
    fun `confirming clear deletes imported copies and keeps original files`() {
        openLocalTab()
        rule.onNodeWithText("清空").performClick()
        rule.onNodeWithText("删除导入副本").performClick()

        rule.onNodeWithText("清空本地音乐？").assertDoesNotExist()
        rule.onNodeWithText("还没有本地音乐").assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(0, app.localLibrary.count())
            copies.forEach { assertFalse("Imported copy must be removed: ${it.name}", it.exists()) }
            originals.forEach { assertTrue("Original file must remain: ${it.name}", it.exists()) }
        }
    }

    @Test
    fun `an empty library cannot request another clear`() {
        openLocalTab()
        rule.runOnIdle { app.localLibrary.clear() }
        rule.onNodeWithText("清空").assertIsNotEnabled()
        rule.onNodeWithText("清空本地音乐？").assertDoesNotExist()
    }

    private fun openLocalTab() {
        rule.onAllNodesWithText("本地音乐").onFirst().performClick()
    }

    private fun assertCopiesPreserved() {
        rule.runOnIdle {
            assertEquals(2, app.localLibrary.count())
            copies.forEach { assertTrue("Imported copy must remain: ${it.name}", it.exists()) }
            originals.forEach { assertTrue("Original file must remain: ${it.name}", it.exists()) }
        }
    }
}

private object LibraryTestShell : Shell {
    var searchOpened = false

    override fun switchPage(page: Int, animate: Boolean) = Unit
    override fun goSearch() { searchOpened = true }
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
