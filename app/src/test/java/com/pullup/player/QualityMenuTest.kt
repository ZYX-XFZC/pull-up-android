package com.pullup.player

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.pullup.player.data.Quality
import com.pullup.player.ui.screens.QualityMenu
import com.pullup.player.ui.theme.PullUpThemePreview
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class QualityMenuTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `只显示当前 API 可用音质并可选择`() {
        val levels = listOf(
            Quality.Level(Quality.STANDARD, "标准", 128_000, true),
            Quality.Level(Quality.HIGHER, "较高", 192_000, true),
            Quality.Level(Quality.EXHIGH, "exhigh", 320_000, true),
        )
        var picked = ""
        rule.setContent {
            PullUpThemePreview {
                QualityMenu(
                    currentKey = Quality.EXHIGH,
                    levels = levels,
                    modifier = Modifier.width(260.dp).height(240.dp),
                    onPick = { picked = Quality.LEVELS[it].key },
                )
            }
        }

        rule.onNodeWithText("标准").assertIsDisplayed()
        rule.onNodeWithText("较高").assertIsDisplayed()
        rule.onNodeWithText("✓ exhigh").assertIsDisplayed().assertIsSelected()
        rule.onAllNodesWithText("无损").assertCountEquals(0)
        rule.onAllNodesWithText("高清母带（未实现）").assertCountEquals(0)

        rule.onNodeWithText("较高").performClick()
        rule.runOnIdle { assertEquals(Quality.HIGHER, picked) }
    }
}
