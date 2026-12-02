package com.pullup.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import com.pullup.player.data.Track
import com.pullup.player.ui.screens.LyricsScreenContent
import com.pullup.player.ui.theme.PullUpThemePreview
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h568dp-xxhdpi")
class LyricsScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test
    fun `歌词列表填满剩余高度且封面落在实测目标位置`() {
        setScreen(
            track = Track(id = 501, name = "一首名字比较长的测试歌曲", artist = "测试歌手", cover = ""),
            lyrics = CompletableDeferred(Result.success("[00:01.00]第一句\n[00:02.00]第二句" to "[00:01.10]First line\n[00:02.10]Second line")),
            coverRect = Rect(12f, 120f, 252f, 360f),
            fontScale = 2f,
        )

        rule.onNodeWithText("第一句").assertIsDisplayed()
        rule.onNodeWithText("First line").assertIsDisplayed()
        val root = rule.onNodeWithTag("lyrics-root").getUnclippedBoundsInRoot()
        val target = rule.onNodeWithTag("lyrics-cover-target").getUnclippedBoundsInRoot()
        val cover = rule.onNodeWithTag("lyrics-cover").getUnclippedBoundsInRoot()
        val content = rule.onNodeWithTag("lyrics-content").getUnclippedBoundsInRoot()

        assertWithin(root, target)
        assertWithin(root, cover)
        assertWithin(root, content)
        assertTrue("lyrics should use the available area below the measured header", (content.bottom - content.top).value > 260f)
        rule.runOnIdle {
            assertEquals(target.left.value, cover.left.value, 1f)
            assertEquals(target.top.value, cover.top.value, 1f)
            assertEquals((target.right - target.left).value, (cover.right - cover.left).value, 1f)
            assertEquals((target.bottom - target.top).value, (cover.bottom - cover.top).value, 1f)
        }
    }

    @Test
    fun `歌词行点击保留毫秒 seek 行为`() {
        var seekTo by mutableLongStateOf(-1L)
        setScreen(
            track = Track(id = 502, name = "Seek test", artist = "Artist"),
            lyrics = CompletableDeferred(Result.success("[00:03.25]可定位的歌词" to "")),
            onSeek = { seekTo = it },
        )

        rule.onNodeWithTag("lyric-row-3.25").performClick()
        rule.runOnIdle { assertEquals(3_250L, seekTo) }
    }

    @Test
    fun `手势返回可以中断封面入场并只关闭一次`() {
        var closed by mutableIntStateOf(0)
        rule.mainClock.autoAdvance = false
        setScreen(
            track = null,
            lyrics = CompletableDeferred(Result.success("" to "")),
            coverRect = Rect(20f, 100f, 220f, 300f),
            onClose = { closed++ },
        )
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(100)
        pressBack()
        rule.mainClock.advanceTimeBy(100)
        rule.runOnIdle { assertEquals("close waits for the shared animation", 0, closed) }

        rule.onNodeWithTag("lyrics-cover").performClick()
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        rule.runOnIdle { assertEquals(1, closed) }
    }

    @Test
    fun `封面点击和返回键共用同一条退场且不重复回调`() {
        var closed by mutableIntStateOf(0)
        rule.mainClock.autoAdvance = false
        setScreen(
            track = null,
            lyrics = CompletableDeferred(Result.success("" to "")),
            coverRect = Rect(20f, 100f, 220f, 300f),
            onClose = { closed++ },
        )
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(120)
        rule.onNodeWithContentDescription("返回播放页").assertIsDisplayed()
        rule.onNodeWithTag("lyrics-cover").performClick()
        rule.mainClock.advanceTimeBy(120)
        pressBack()
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        rule.runOnIdle { assertEquals(1, closed) }
    }

    private fun setScreen(
        track: Track?,
        lyrics: CompletableDeferred<Result<Pair<String, String>>>,
        coverRect: Rect? = null,
        fontScale: Float = 1f,
        onClose: () -> Unit = {},
        onSeek: (Long) -> Unit = {},
    ) {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                PullUpThemePreview {
                    Box(Modifier.fillMaxSize()) {
                        LyricsScreenContent(
                            track = track,
                            positionMs = 0L,
                            coverRect = coverRect,
                            onClose = onClose,
                            onSeek = onSeek,
                            loadLyrics = { lyrics.await() },
                        )
                    }
                }
            }
        }
    }

    private fun pressBack() {
        rule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
    }

    private fun assertWithin(frame: DpRect, child: DpRect) {
        assertTrue("left", child.left.value >= frame.left.value - 1f)
        assertTrue("right", child.right.value <= frame.right.value + 1f)
        assertTrue("top", child.top.value >= frame.top.value - 1f)
        assertTrue("bottom", child.bottom.value <= frame.bottom.value + 1f)
    }
}
