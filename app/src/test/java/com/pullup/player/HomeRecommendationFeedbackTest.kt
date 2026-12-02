package com.pullup.player

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.pullup.player.data.Album
import com.pullup.player.data.AppContainer
import com.pullup.player.data.Playlists
import com.pullup.player.data.RecommendationCoordinator
import com.pullup.player.data.Track
import com.pullup.player.ui.LocalApp
import com.pullup.player.ui.LocalShell
import com.pullup.player.ui.Shell
import com.pullup.player.ui.screens.HomeScreen
import com.pullup.player.ui.theme.PullUpTheme
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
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
class HomeRecommendationFeedbackTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var app: AppContainer
    private lateinit var coordinator: RecommendationCoordinator
    private val previous = Track(id = 301, name = "上次推荐")
    private val fresh = Track(id = 302, name = "新的推荐")
    private val initialAnswer = CompletableDeferred<Result<List<Track>>>()
    private val retryAnswer = CompletableDeferred<Result<List<Track>>>()
    private var requests = 0
    private var testFontScale by mutableStateOf(1f)
    private var testWidthDp by mutableStateOf(360)

    @Before
    fun setUp() {
        testFontScale = 1f
        testWidthDp = 360
        rule.runOnUiThread {
            app = (rule.activity.application as PullUpApp).container
            app.blacklist.clear()
            app.playlists.ensureDaily(listOf(previous))
            coordinator = RecommendationCoordinator(rule.activity.lifecycleScope) {
                requests++
                if (requests == 1) initialAnswer.await() else retryAnswer.await()
            }
        }
        rule.setContent {
            CompositionLocalProvider(LocalApp provides app, LocalShell provides HomeFeedbackShell) {
                PullUpTheme(app.preferences) { HomeScreen(coordinator) }
            }
        }
    }

    @Test
    fun `cached recommendation remains visible through failure and retry and is replaced on success`() {
        rule.onNodeWithText("今日推荐歌单").assertIsDisplayed()
        rule.onNodeWithText("刷新中…").performScrollTo().assertIsNotEnabled()
        rule.runOnIdle {
            assertEquals(1, requests)
            initialAnswer.complete(Result.failure(IOException("连接失败")))
        }

        val failure = "每日推荐加载失败：连接失败\n已保留上次歌单，可重试刷新"
        rule.onNodeWithText(failure).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("今日推荐歌单").performScrollTo().assertIsDisplayed()
        rule.runOnIdle { assertEquals(listOf(previous), app.playlists.find(Playlists.DAILY_ID)?.songs) }

        rule.onNodeWithText("重试刷新").performScrollTo().performClick()
        rule.onNodeWithText(failure).assertDoesNotExist()
        rule.onNodeWithText("刷新中…").assertIsNotEnabled()
        rule.runOnIdle {
            assertEquals(2, requests)
            assertEquals(listOf(previous), app.playlists.find(Playlists.DAILY_ID)?.songs)
            retryAnswer.complete(Result.success(listOf(fresh)))
        }

        rule.onNodeWithText("换一组推荐").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(failure).assertDoesNotExist()
        rule.runOnIdle { assertEquals(listOf(fresh), app.playlists.find(Playlists.DAILY_ID)?.songs) }
    }

    @Test
    fun `窄屏大字体下首页文字单行可读 点击区达标 且推荐卡随内容增高`() {
        rule.runOnIdle {
            testFontScale = 1.5f
            testWidthDp = 320
        }
        rule.waitForIdle()

        assertSingleLine("home-search-hint")
        rule.onNodeWithTag("home-quick-access-title-继续播放", useUnmergedTree = true).performScrollTo()
        assertSingleLine("home-quick-access-title-继续播放")

        rule.onNodeWithTag("home-recommendation-card", useUnmergedTree = true).performScrollTo()
        val hero = rule.onNodeWithTag("home-recommendation-card", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("大字体推荐卡应随内容增高，实际高度=${hero.bottom.value - hero.top.value}dp", hero.bottom.value - hero.top.value >= 175f)

        rule.onNodeWithTag("home-create-playlist", useUnmergedTree = true).performScrollTo()
        val createPlaylist = rule.onNodeWithTag("home-create-playlist", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("新建歌单触控区至少48dp", createPlaylist.bottom.value - createPlaylist.top.value >= 48f)
    }

    private fun assertSingleLine(tag: String) {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNodeWithTag(tag, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        assertTrue("$tag 应提供文字布局", results.isNotEmpty())
        assertEquals("$tag 在大字体下仍保持单行", 1, results.first().lineCount)
    }
}

private object HomeFeedbackShell : Shell {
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
