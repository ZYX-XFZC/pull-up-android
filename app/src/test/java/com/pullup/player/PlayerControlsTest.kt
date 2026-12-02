package com.pullup.player

import android.app.Application
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.click
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.pullup.player.ui.screens.PlayerSlider
import com.pullup.player.ui.components.PlayerBar
import com.pullup.player.ui.theme.PullUpThemePreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerControlsTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `mini player controls have accessible hit targets without enlarging their icons`() {
        val clicks = mutableListOf<String>()
        rule.setContent {
            PullUpThemePreview {
                Box(Modifier.width(360.dp)) {
                    PlayerBar(
                        title = "Song",
                        subtitle = "Artist",
                        cover = "",
                        playing = false,
                        progress = 0f,
                        onClick = {},
                        onPrev = { clicks += "prev" },
                        onToggle = { clicks += "toggle" },
                        onNext = { clicks += "next" },
                    )
                }
            }
        }

        listOf("上一首", "播放", "下一首").forEach { description ->
            rule.onNodeWithContentDescription(description)
                .assertIsDisplayed()
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
        }
        rule.onNodeWithContentDescription("上一首").performClick()
        rule.onNodeWithContentDescription("播放").performClick()
        rule.onNodeWithContentDescription("下一首").performClick()
        rule.runOnIdle { assertEquals(listOf("prev", "toggle", "next"), clicks) }
    }

    @Test
    fun `时长更新后 点击和拖动按新时长跳转`() {
        var duration by mutableLongStateOf(10_000L)
        var value by mutableFloatStateOf(0f)
        var committed = -1L
        rule.setContent {
            PullUpThemePreview {
                PlayerSlider(
                    value = value,
                    onChange = { value = it },
                    onCommit = { committed = (it * duration).toLong() },
                    modifier = Modifier.width(300.dp).height(48.dp),
                )
            }
        }

        rule.runOnIdle { duration = 240_000L }
        val slider = rule.onNodeWithContentDescription("播放进度")
        slider.performTouchInput { click(Offset(width * 0.75f, center.y)) }
        rule.runOnIdle { assertEquals(180_000L, committed) }

        slider.performTouchInput {
            down(Offset(width * 0.1f, center.y))
            moveTo(Offset(width * 0.5f, center.y))
            moveTo(Offset(width * 0.8f, center.y))
            up()
        }
        rule.runOnIdle { assertEquals(192_000L, committed) }
    }

    @Test
    fun `拖动取消后退出预览且不提交跳转`() {
        var previewing = false
        var commits = 0
        rule.setContent {
            PullUpThemePreview {
                PlayerSlider(
                    value = 0f,
                    onChange = { previewing = true },
                    onCommit = { commits++ },
                    onCancel = { previewing = false },
                    modifier = Modifier.width(300.dp).height(48.dp),
                )
            }
        }
        val slider = rule.onNodeWithContentDescription("播放进度")
        slider.performTouchInput {
            down(Offset(width * 0.1f, center.y))
            moveTo(Offset(width * 0.5f, center.y))
        }
        rule.runOnIdle { assertTrue(previewing) }
        slider.performTouchInput { cancel() }
        rule.runOnIdle {
            assertFalse(previewing)
            assertEquals(0, commits)
        }
    }

    @Test
    fun `拖动中切歌会取消预览且不向新歌提交旧手势`() {
        var songId by mutableIntStateOf(1)
        var previewing = false
        var commits = 0
        rule.setContent {
            PullUpThemePreview {
                PlayerSlider(
                    value = 0f,
                    gestureKey = songId,
                    onChange = { previewing = true },
                    onCommit = { commits++ },
                    onCancel = { previewing = false },
                    modifier = Modifier.width(300.dp).height(48.dp),
                )
            }
        }
        val slider = rule.onNodeWithContentDescription("播放进度")
        slider.performTouchInput {
            down(Offset(width * 0.1f, center.y))
            moveTo(Offset(width * 0.5f, center.y))
        }
        rule.runOnIdle {
            assertTrue(previewing)
            songId = 2
        }
        rule.runOnIdle { assertFalse(previewing) }
        slider.performTouchInput { cancel() }
        rule.runOnIdle { assertEquals(0, commits) }
    }

    @Test
    fun `读屏可调整进度并读到更新后的范围值`() {
        var value by mutableFloatStateOf(0.2f)
        var duration by mutableLongStateOf(10_000L)
        var committed = -1L
        rule.setContent {
            PullUpThemePreview {
                PlayerSlider(
                    value = value,
                    onChange = { value = it },
                    onCommit = { committed = (it * duration).toLong() },
                    modifier = Modifier.width(300.dp).height(48.dp),
                )
            }
        }
        rule.runOnIdle { duration = 120_000L }
        val slider = rule.onNodeWithContentDescription("播放进度")
        slider.performSemanticsAction(SemanticsActions.SetProgress) { action ->
            assertTrue(action(0.75f))
        }
        rule.runOnIdle { assertEquals(90_000L, committed) }
        assertEquals(
            ProgressBarRangeInfo(0.75f, 0f..1f),
            slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo],
        )
    }

    @Test
    fun `没有可用时长时不能通过触摸或读屏跳转`() {
        var commits = 0
        rule.setContent {
            PullUpThemePreview {
                PlayerSlider(
                    value = 0f,
                    enabled = false,
                    onChange = {},
                    onCommit = { commits++ },
                    modifier = Modifier.width(300.dp).height(48.dp),
                )
            }
        }
        val slider = rule.onNodeWithContentDescription("播放进度")
        slider.performTouchInput { click(center) }
        rule.runOnIdle { assertEquals(0, commits) }
        val semantics = slider.fetchSemanticsNode().config
        assertTrue(semantics.contains(SemanticsProperties.Disabled))
        assertFalse(semantics.contains(SemanticsActions.SetProgress))
    }
}
