package com.pullup.player

import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.hasSetTextAction
import com.pullup.player.data.Album
import com.pullup.player.data.AppContainer
import com.pullup.player.data.Playlists
import com.pullup.player.data.Track
import com.pullup.player.ui.LocalApp
import com.pullup.player.ui.LocalShell
import com.pullup.player.ui.Shell
import com.pullup.player.ui.screens.AddToPlaylistPicker
import com.pullup.player.ui.screens.PlaylistEditorOverlay
import com.pullup.player.ui.screens.SongActionSheet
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi", application = PullUpApp::class)
class PlaylistAddFlowTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var app: AppContainer
    private val song = Track(id = 7281, name = "待添加的歌", artist = "测试歌手")
    private var addedTo = ""
    private var requestedCreate = false

    @Before
    fun setUp() {
        rule.runOnUiThread {
            app = (rule.activity.application as PullUpApp).container
            app.playlists.userPlaylists().forEach { app.playlists.remove(it.id) }
            app.playback.clearQueue()
        }
    }

    private fun showPicker(candidate: Track = song) {
        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                PullUpTheme(app.preferences) {
                    Column {
                        AddToPlaylistPicker(candidate, onBack = {}, onAdded = { addedTo = it }, onCreate = { requestedCreate = true })
                    }
                }
            }
        }
    }

    @Test
    fun `添加到用户歌单不会改变播放队列且不列出日推`() {
        var id = ""
        rule.runOnUiThread {
            id = app.playlists.create("通勤")
            app.playlists.ensureDaily(listOf(song))
        }
        showPicker()
        rule.onNodeWithText(Playlists.DAILY_NAME).assertDoesNotExist()
        rule.onNodeWithText(Playlists.FAVORITES_NAME).assertDoesNotExist()
        rule.onNodeWithTag("playlist-choice-$id").performClick()
        rule.runOnIdle {
            assertEquals(listOf(song.id), app.playlists.find(id)?.songs?.map { it.id })
            assertEquals("通勤", addedTo)
            assertTrue(app.playback.queue.value.isEmpty())
        }
    }

    @Test
    fun `已存在歌曲显示已添加并禁止重复添加`() {
        var id = ""
        rule.runOnUiThread {
            id = app.playlists.create("通勤")
            app.playlists.addSong(id, song)
        }
        showPicker()
        rule.onNodeWithText("已添加").assertIsDisplayed()
        rule.onNodeWithTag("playlist-choice-$id").assertIsNotEnabled()
        rule.runOnIdle { assertEquals(1, app.playlists.find(id)?.songs?.size) }
    }

    @Test
    fun `同名歌单用序号区分并添加到指定目标`() {
        var first = ""
        var second = ""
        rule.runOnUiThread {
            first = app.playlists.create("同名")
            second = app.playlists.create("同名")
        }
        showPicker()
        rule.onNodeWithText("同名（1/2）").assertIsDisplayed()
        rule.onNodeWithText("同名（2/2）").performClick()
        rule.runOnIdle {
            assertTrue(app.playlists.find(first)!!.songs.isEmpty())
            assertEquals(listOf(song.id), app.playlists.find(second)?.songs?.map { it.id })
        }
    }

    @Test
    fun `本地歌曲可加入歌单且按文件路径区分哈希碰撞`() {
        val firstFile = File(rule.activity.cacheDir, "local-playlist-a.mp3").apply { writeText("audio-a") }
        val secondFile = File(rule.activity.cacheDir, "local-playlist-b.mp3").apply { writeText("audio-b") }
        val firstLocal = Track(
            id = -12345,
            name = "同名本地歌曲",
            artist = "本地文件",
            local = true,
            path = firstFile.absolutePath,
        )
        val secondLocal = firstLocal.copy(path = secondFile.absolutePath)
        var id = ""
        rule.runOnUiThread { id = app.playlists.create("本地收藏") }

        showPicker(firstLocal)
        rule.onNodeWithTag("playlist-choice-$id").performClick()
        rule.runOnIdle {
            assertEquals("本地收藏", addedTo)
            assertEquals(listOf(firstLocal.path), app.playlists.find(id)?.songs?.map { it.path })
            assertTrue(app.playback.queue.value.isEmpty())

            // 两份同 ID、同标题的本地曲目仍是不同歌曲；同一路径的重复项则会被阻止。
            assertTrue(app.playlists.addSong(id, secondLocal))
            assertFalse(app.playlists.addSong(id, firstLocal))
            assertEquals(listOf(firstFile.absolutePath, secondFile.absolutePath), app.playlists.find(id)?.songs?.map { it.path })
            assertEquals(2, Playlists(rule.activity, app.favorites).find(id)?.songs?.size)

            app.playlists.removeSong(id, firstLocal)
            assertEquals(listOf(secondFile.absolutePath), app.playlists.find(id)?.songs?.map { it.path })
        }
        firstFile.delete()
        secondFile.delete()
    }

    @Test
    fun `私密歌单输错后留在表单只有正确密码才能添加`() {
        var id = ""
        rule.runOnUiThread {
            id = app.playlists.create("私密", isPrivate = true, password = "1234")
            app.playlists.lock(id)
        }
        showPicker()
        rule.onNodeWithTag("playlist-choice-$id").performClick()
        rule.onNodeWithTag("playlist-password-input").performTextInput("wrong")
        rule.onNodeWithText("解锁并添加").performClick()
        rule.onNodeWithText("密码不正确，请重试").assertIsDisplayed()
        rule.runOnIdle {
            assertFalse(app.playlists.isUnlocked(id))
            assertTrue(app.playlists.find(id)!!.songs.isEmpty())
        }
        rule.onNodeWithTag("playlist-password-input").performTextReplacement("1234")
        rule.onNodeWithText("解锁并添加").performClick()
        rule.runOnIdle {
            assertTrue(app.playlists.isUnlocked(id))
            assertEquals(listOf(song.id), app.playlists.find(id)?.songs?.map { it.id })
        }
    }

    @Test
    fun `没有自建歌单时提供创建并添加入口`() {
        showPicker()
        rule.onNodeWithText("还没有自建歌单").assertIsDisplayed()
        rule.onNodeWithText("新建歌单并添加").performClick()
        rule.runOnIdle { assertTrue(requestedCreate) }
    }

    @Test
    fun `设置PIN时系统返回保留歌单名称并留在编辑器`() {
        var outerBacks = 0
        val shell = object : AddFlowTestShell() {
            override fun handleBack(): Boolean {
                outerBacks++
                return true
            }
        }
        rule.setContent {
            CompositionLocalProvider(LocalApp provides app, LocalShell provides shell) {
                PullUpTheme(app.preferences) { PlaylistEditorOverlay() }
            }
        }
        rule.onNode(hasSetTextAction()).performTextInput("保留的草稿")
        rule.onNodeWithText("设置为私密").performScrollTo().performClick()
        rule.onNodeWithText("输入密码").assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("新建歌单").assertIsDisplayed()
        rule.onNodeWithText("保留的草稿").assertExists()
        rule.runOnIdle { assertEquals(0, outerBacks) }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w432dp-h864dp-xxhdpi", application = PullUpApp::class)
class PlaylistCreateAndAddTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `歌曲菜单新建歌单后自动加入原歌曲`() {
        val song = Track(id = 7282, name = "新歌单的第一首", artist = "测试歌手")
        lateinit var app: AppContainer
        rule.runOnIdle {
            app = (rule.activity.application as PullUpApp).container
            app.playlists.userPlaylists().forEach { app.playlists.remove(it.id) }
            app.history.clear()
            app.history.record(song)
            app.playback.clearQueue()
        }
        rule.onAllNodesWithText("音乐库").onFirst().performClick()
        rule.onNodeWithText("最近播放").performClick()
        rule.onNodeWithText(song.name).performTouchInput { longClick() }
        rule.onNodeWithText("添加到歌单").performScrollTo().performClick()
        rule.onNodeWithText("新建歌单并添加").performScrollTo().performClick()
        rule.onNode(hasSetTextAction()).performTextInput("第一首歌")
        rule.onNodeWithText("创建歌单").performScrollTo().performClick()
        rule.runOnIdle {
            val created = app.playlists.userPlaylists().single { it.name == "第一首歌" }
            assertEquals(listOf(song.id), created.songs.map { it.id })
            assertTrue(app.playback.queue.value.isEmpty())
        }
    }
}

/** Uses the real Material dialog dispatcher: testing picker callbacks alone misses hide-before-back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi", application = PullUpApp::class)
class SongActionBackNavigationTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var app: AppContainer
    private var playlistId = ""
    private var showing by mutableStateOf(true)
    private val song = Track(id = 7283, name = "返回测试歌曲", artist = "测试歌手")

    @Before
    fun showSheet() {
        rule.runOnUiThread {
            app = (rule.activity.application as PullUpApp).container
            app.playlists.userPlaylists().forEach { app.playlists.remove(it.id) }
            playlistId = app.playlists.create("锁住的歌单", isPrivate = true, password = "1234")
            app.playlists.lock(playlistId)
            app.playback.clearQueue()
        }
        rule.setContent {
            CompositionLocalProvider(LocalApp provides app, LocalShell provides AddFlowTestShell()) {
                PullUpTheme(app.preferences) {
                    if (showing) SongActionSheet(song = song, onDismiss = { showing = false })
                }
            }
        }
    }

    @Test
    fun `真实弹层系统返回依次经过密码列表主菜单最后关闭`() {
        openPasswordStep()
        pressDialogBack()
        rule.onNodeWithTag("playlist-password-input").assertDoesNotExist()
        rule.onNodeWithTag("playlist-choice-$playlistId").assertIsDisplayed()
        rule.runOnIdle { assertTrue(showing) }

        pressDialogBack()
        rule.onNodeWithText("下一首播放").assertIsDisplayed()
        rule.onNodeWithTag("playlist-choice-$playlistId").assertDoesNotExist()
        rule.runOnIdle { assertTrue(showing) }

        pressDialogBack()
        rule.runOnIdle {
            assertFalse(showing)
            assertFalse(app.playlists.isUnlocked(playlistId))
            assertTrue(app.playlists.find(playlistId)!!.songs.isEmpty())
        }
    }

    @Test
    fun `可见返回按钮与系统返回经过同样的子流程`() {
        openPasswordStep()
        rule.onNodeWithText("返回歌单列表").performScrollTo().performClick()
        rule.onNodeWithTag("playlist-choice-$playlistId").assertIsDisplayed()
        rule.onNodeWithText("返回").performScrollTo().performClick()
        rule.onNodeWithText("下一首播放").assertIsDisplayed()
        rule.onNodeWithText("取消").performScrollTo().performClick()
        rule.runOnIdle { assertFalse(showing) }
    }

    @Test
    fun `黑名单子菜单系统返回先回主菜单`() {
        rule.onNodeWithText("加入黑名单").performScrollTo().performClick()
        rule.onNodeWithText("加入黑名单 · 点一下屏蔽或取消").assertIsDisplayed()
        pressDialogBack()
        rule.onNodeWithText("下一首播放").assertIsDisplayed()
        rule.runOnIdle { assertTrue(showing) }
        pressDialogBack()
        rule.runOnIdle { assertFalse(showing) }
    }

    private fun openPasswordStep() {
        rule.onNodeWithText("添加到歌单").performScrollTo().performClick()
        rule.onNodeWithTag("playlist-choice-$playlistId").performScrollTo().performClick()
        rule.onNodeWithTag("playlist-password-input").assertIsDisplayed()
    }

    private fun pressDialogBack() {
        rule.runOnIdle {
            val dialog = ShadowDialog.getLatestDialog() as ComponentDialog
            dialog.onBackPressedDispatcher.onBackPressed()
        }
        rule.waitForIdle()
    }
}

private open class AddFlowTestShell : Shell {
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
