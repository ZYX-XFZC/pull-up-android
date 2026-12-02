package com.pullup.player

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.pullup.player.data.Preferences
import com.pullup.player.ui.SafeContentHost
import com.pullup.player.ui.components.PullNavBar
import com.pullup.player.ui.theme.PullUpTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xxhdpi", application = Application::class)
class WindowInsetsLayoutTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `系统栏和刘海缩小交互内容而背景仍铺满`() {
        var density = 1f
        rule.setContent {
            density = LocalDensity.current.density
            Box(Modifier.fillMaxSize().testTag("background")) {
                SafeContentHost(insets = WindowInsets(24, 90, 30, 60)) {
                    Box(Modifier.fillMaxSize().testTag("content"))
                }
            }
        }
        val bg = rule.onNodeWithTag("background").getUnclippedBoundsInRoot()
        val content = rule.onNodeWithTag("content").getUnclippedBoundsInRoot()
        assertEquals(bg.left.value + 24 / density, content.left.value, 0.5f)
        assertEquals(bg.top.value + 90 / density, content.top.value, 0.5f)
        assertEquals(bg.right.value - 30 / density, content.right.value, 0.5f)
        assertEquals(bg.bottom.value - 60 / density, content.bottom.value, 0.5f)
    }

    @Test
    fun `键盘占位变化时内容随之调整且子容器不会重复扣除`() {
        var bottom by mutableStateOf(60)
        var density = 1f
        rule.setContent {
            density = LocalDensity.current.density
            val insets = WindowInsets(0, 90, 0, bottom)
            Box(Modifier.fillMaxSize().testTag("window")) {
                SafeContentHost(insets = insets) {
                    Box(Modifier.fillMaxSize().testTag("outer")) {
                        SafeContentHost(insets = insets) {
                            Box(Modifier.fillMaxSize().testTag("inner"))
                        }
                    }
                }
            }
        }
        val initial = rule.onNodeWithTag("inner").getUnclippedBoundsInRoot()
        rule.runOnIdle { bottom = 660 }
        val outer = rule.onNodeWithTag("outer").getUnclippedBoundsInRoot()
        val inner = rule.onNodeWithTag("inner").getUnclippedBoundsInRoot()
        assertEquals(outer, inner)
        assertEquals(initial.bottom.value - 600 / density, inner.bottom.value, 0.5f)
        assertTrue(inner.bottom > inner.top)
    }

    @Test
    fun `大字体底栏目的可交互且选中状态可被读屏识别`() {
        var selected by mutableStateOf(0)
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                PullUpTheme(Preferences(RuntimeEnvironment.getApplication())) {
                    PullNavBar(selected) { selected = it }
                }
            }
        }
        rule.onNodeWithText("首页").assertIsSelected()
        rule.onNodeWithText("搜索").performClick()
        rule.onNodeWithText("搜索").assertIsSelected()
        rule.onNodeWithText("音乐库").performClick()
        rule.onNodeWithText("音乐库").assertIsSelected()
        val labels = listOf("首页", "搜索", "音乐库", "设置").map {
            rule.onNodeWithText(it).getUnclippedBoundsInRoot()
        }
        val root = rule.onRoot().getUnclippedBoundsInRoot()
        assertTrue(labels.all { it.bottom > it.top && it.top >= root.top && it.bottom <= root.bottom })
        assertTrue(labels.all { it.left >= root.left && it.right <= root.right })
        assertTrue(rule.onNodeWithText("音乐库").fetchSemanticsNode().config.contains(SemanticsProperties.Selected))
    }
}
