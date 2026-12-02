package com.pullup.player.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.pullup.player.R

/** Official Google Material Symbols Rounded VectorDrawables, mapped to stable UI semantics. */
private const val DEFAULT_RATIO = 0.52f

/** 保持稳定的语义名称，页面可在不依赖外部图标库的情况下按需换肤。 */
private fun iconRes(name: String): Int? = when (name) {
    "add" -> R.drawable.symbol_add
    "album" -> R.drawable.symbol_album
    "chevron_down" -> R.drawable.symbol_chevron_down
    "heart" -> R.drawable.symbol_heart
    "heart_filled" -> R.drawable.symbol_heart_filled
    "home" -> R.drawable.symbol_home
    "library" -> R.drawable.symbol_library
    "more" -> R.drawable.symbol_more
    "next" -> R.drawable.symbol_next
    "pause" -> R.drawable.symbol_pause
    "play" -> R.drawable.symbol_play
    "prev" -> R.drawable.symbol_prev
    "repeat" -> R.drawable.symbol_repeat
    "repeat_off" -> R.drawable.symbol_repeat_off
    "repeat_one" -> R.drawable.symbol_repeat_one
    "search" -> R.drawable.symbol_search
    "settings" -> R.drawable.symbol_settings
    "shuffle" -> R.drawable.symbol_shuffle
    "shuffle_off" -> R.drawable.symbol_shuffle_off
    "timer" -> R.drawable.symbol_timer
    else -> null
}

/** 这套图标是否存在（对应 `IconSet.gd:26` 的 `has`）。 */
fun hasIconAsset(name: String): Boolean = iconRes(name) != null

/**
 * 绘制官方 Google Material Symbols Rounded 图标，并按 [color] 染色。
 *
 * 找不到 [name] 对应的图时画一个半透明圆点，保证任何情况下都不是白块。
 *
 * [modifier] 决定图标占据的方框；图标在其中按短边的 [ratio] 居中。
 */
@Composable
fun IconAsset(
    name: String,
    color: Color,
    modifier: Modifier = Modifier,
    ratio: Float = DEFAULT_RATIO,
) {
    val res = iconRes(name)
    if (res != null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Image(
                painter = painterResource(res),
                contentDescription = null,
                colorFilter = ColorFilter.tint(color),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
        return
    }
    // 兜底：画一个圆点，至少不是空白（`IconView.gd:36-37`）。
    Canvas(modifier = modifier) {
        val side = minOf(size.width, size.height) * ratio
        drawCircle(
            color = color.copy(alpha = 0.5f),
            radius = side * 0.18f,
            center = androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.5f),
        )
    }
}
