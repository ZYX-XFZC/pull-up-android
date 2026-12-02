package com.pullup.player.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pullup.player.R

/**
 * 视觉系统单一真源，移植自 Godot 版 scripts/ui/AppTheme.gd。
 *
 * 设计画布 1080x2160（18:9 竖屏），原稿所有数值都按这个尺度写。Android 上我们按 dp 重建：
 * **1080px 宽 = 432dp，即 1dp = 2.5px**，故原稿 px 值 ÷ 2.5 得到 dp/sp
 * （`AppTheme.gd:63-79` 与 `docs/REF_QPLAYER.md` 都是这个口径，不是 412dp / 2.62px ——
 * 早期这里写错过，照着算会让全站几何偏大约 4.8%）。
 *
 * 调色板参考 Godot 早期版本：近黑画布 + 炭灰卡片 + 紫色强调 + 逐曲环境光晕。
 * 面板材质有「亚克力 / 云母 / 纯色」三档，深浅模式两套令牌。
 */

// ---- 模式 ----------------------------------------------------------------

const val MODE_DARK = 0
const val MODE_LIGHT = 1

val MODE_NAMES = listOf("深色", "浅色")

/**
 * 令牌表：所有颜色都由 (模式, 质感) 决定。等价于 AppTheme.refresh_tokens()。
 */
data class PullColors(
    val bg: Color,
    val surface: Color,
    val surfaceHi: Color,
    val card: Color,
    val line: Color,
    val text: Color,
    val textDim: Color,
    val accent: Color,
    val accentHi: Color,
    val accentDim: Color,
    val accent2: Color,
    val violet: Color,
    val onAccent: Color,
    val icon: Color,
    val track: Color,
    val scrim: Color,
    val shade: Color,
    val onAccentContainer: Color,
)

/** Material You semantic colors projected onto Pull Up's existing visual tokens. */
data class DynamicPullPalette(
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val onBackground: Color,
    val onSurfaceVariant: Color,
    val primary: Color,
    val onPrimary: Color,
    val secondary: Color,
    val tertiary: Color,
    val onSurface: Color,
    val outline: Color,
    val outlineVariant: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
)

private val PALETTE_LIGHT = listOf(
    Color(0xFF6750A4), Color(0xFF415F91), Color(0xFF386A20), Color(0xFF8B4957), Color(0xFF7A5900),
)
private val PALETTE_DARK = listOf(
    Color(0xFFD0BCFF), Color(0xFFAAC7FF), Color(0xFFA8D68D), Color(0xFFFFB1C1), Color(0xFFE8C36A),
)

private fun colorsFor(mode: Int, paletteIndex: Int = 0): PullColors {
    val light = mode == MODE_LIGHT
    val index = paletteIndex.coerceIn(PALETTE_LIGHT.indices)
    val base = if (light) lightColorScheme() else darkColorScheme()
    val accent = if (light) PALETTE_LIGHT[index] else PALETTE_DARK[index]
    val accentContainer = if (light) blend(accent, Color.White, 0.82f) else blend(accent, Color.Black, 0.68f)
    val onAccentContainer = if (light) Color(0xFF211A2E) else Color(0xFFF6F0FF)
    val scheme = base.copy(
        primary = accent,
        onPrimary = if (light) Color.White else Color(0xFF332B42),
        primaryContainer = accentContainer,
        onPrimaryContainer = onAccentContainer,
    )
    return PullColors(
        bg = scheme.background,
        surface = scheme.surface,
        surfaceHi = scheme.surfaceVariant,
        card = scheme.surface,
        line = scheme.outlineVariant,
        text = scheme.onSurface,
        textDim = scheme.onSurfaceVariant,
        accent = scheme.primary,
        accentHi = scheme.primary,
        accentDim = scheme.primaryContainer,
        accent2 = scheme.secondary,
        violet = scheme.tertiary,
        onAccent = scheme.onPrimary,
        icon = scheme.onSurface,
        track = scheme.outlineVariant,
        scrim = scheme.scrim,
        shade = scheme.outline.copy(alpha = 0.12f),
        onAccentContainer = scheme.onPrimaryContainer,
    )
}

private fun blend(from: Color, to: Color, amount: Float) = Color(
    red = from.red + (to.red - from.red) * amount,
    green = from.green + (to.green - from.green) * amount,
    blue = from.blue + (to.blue - from.blue) * amount,
    alpha = 1f,
)

/**
 * 主题运行时状态。持有当前模式与质感，任何一处改动都会整体重算令牌，
 * Compose 侧直接重组（等价于 Godot 版「就地换色、不重建场景」）。
 */
class PullThemeState(
    mode: Int = MODE_DARK,
    motionScale: Float = 1f,
    paletteIndex: Int = 0,
    reduceMotion: Boolean = false,
) {
    var mode by mutableIntStateOf(mode)
        private set
    var motionScale by mutableStateOf(motionScale)
        private set
    var paletteIndex by mutableIntStateOf(paletteIndex.coerceIn(PALETTE_LIGHT.indices))
        private set
    var reduceMotion by mutableStateOf(reduceMotion)
        private set
    private var dynamicPalette by mutableStateOf<DynamicPullPalette?>(null)

    /** 令牌表。读它就会订阅模式/质感变化。 */
    val colors: PullColors
        get() = colorsFor(mode, paletteIndex).withDynamic(dynamicPalette)

    val isDark: Boolean get() = mode == MODE_DARK
    val modeName: String get() = MODE_NAMES[mode]

    // 注意：不能用 setMode/setPanelStyle/setMotionScale 命名 —— `var x by mutableStateOf`
    // 已经生成了 setX 的 JVM 签名，同名的 fun 会撞成 Platform declaration clash。
    fun applyMode(next: Int) {
        mode = next.coerceIn(0, MODE_NAMES.lastIndex)
    }

    fun applyPalette(next: Int) { paletteIndex = next.coerceIn(PALETTE_LIGHT.indices) }

    fun applyReduceMotion(next: Boolean) { reduceMotion = next }

    fun applyMotionScale(next: Float) {
        motionScale = next.coerceIn(0.25f, 2f)
    }

    fun applyDynamicPalette(next: DynamicPullPalette?) {
        if (dynamicPalette != next) dynamicPalette = next
    }

    /** 把设计时长换算成当前倍率下的实际时长（倍率越大越快）。 */
    fun anim(baseSeconds: Float): Int = if (reduceMotion) 1 else ((baseSeconds / motionScale) * 1000f).toInt().coerceAtLeast(1)

    fun animMillis(baseMillis: Int): Int = if (reduceMotion) 1 else (baseMillis / motionScale).toInt().coerceAtLeast(1)
}

private fun PullColors.withDynamic(palette: DynamicPullPalette?): PullColors {
    if (palette == null) return this
    return copy(
        bg = palette.background,
        surface = palette.surface,
        surfaceHi = palette.surfaceVariant,
        card = palette.surface,
        line = palette.outlineVariant,
        text = palette.onBackground,
        textDim = palette.onSurfaceVariant,
        accent = palette.primary,
        accentHi = palette.primary,
        accentDim = palette.primaryContainer,
        onAccentContainer = palette.onPrimaryContainer,
        accent2 = palette.secondary,
        violet = palette.tertiary,
        onAccent = palette.onPrimary,
        icon = palette.onSurface.copy(alpha = icon.alpha),
        track = palette.outlineVariant,
    )
}

val LocalPullColors = staticCompositionLocalOf { colorsFor(MODE_DARK) }
val LocalPullTheme = staticCompositionLocalOf<PullThemeState> { error("PullTheme 未提供") }

/** 便捷取色：`PullTheme.colors.accent`。 */
object PullTheme {
    val colors: PullColors
        @Composable get() = LocalPullColors.current

    val state: PullThemeState
        @Composable get() = LocalPullTheme.current
}

// ---- 几何（原稿 px ÷ 2.5 → dp） -------------------------------------------

object Dims {
    /** 屏幕左右留白。原稿 PAD_SCREEN = 40px。 */
    const val PAD_SCREEN = 16

    /** 卡片圆角（18px @2.5x）。 */
    const val RADIUS = 16

    /** 内部小格子圆角。 */
    const val RADIUS_SMALL = 12

    /** 胶囊。 */
    const val RADIUS_PILL = 999
}

/** 圆角速写：`pullShape(Dims.RADIUS)`。 */
fun pullShape(radius: Int) = RoundedCornerShape(radius.dp)

// ---- 字号（原稿 px ÷ 2.5 → sp） -------------------------------------------

object Typo {
    /** 首页问候语 / 播放页歌名。原稿 64px。 */
    const val DISPLAY = 32
    /** 二级页标题。原稿 50px。 */
    const val TITLE = 24
    /** 播放页歌词行、正文。原稿 42px。 */
    const val BODY = 16
    /** 按钮、设置行标题。原稿 32px。 */
    const val SUB = 14
    /** 副标题、时间戳。原稿 28px。 */
    const val META = 12
    /** 微型标签。原稿 24px。 */
    const val EYEBROW = 12
}

// ---- 动效时长（秒，原稿常量） ---------------------------------------------

object Motion {
    const val ANIM_AMBIENT = 0.65f
    const val ANIM_VIEW_IN = 0.30f
    const val ANIM_VIEW_OUT = 0.20f
    const val SLIDE_PAGE = 20f
    const val SLIDE_PLAYER = 40f
    const val ANIM_SONG_TITLE = 0.40f
    const val ANIM_SONG_ARTIST = 0.55f
    const val ANIM_SONG_COVER = 0.45f
    const val ANIM_BREATH = 2.6f
    const val PRESS_SCALE = 0.88f
}

// ---- 字体 ----------------------------------------------------------------

/**
 * 梦源黑体 CN W19（usWeightClass 666，中偏粗）——深色背景上偏粗更清晰。
 * 随包走，因为 Android 系统字体不保证有这一款。
 */
val DreamHanSans: FontFamily = FontFamily(
    Font(R.font.dream_han_sans_cn_w19, FontWeight.Normal),
    Font(R.font.dream_han_sans_cn_w19, FontWeight.Medium),
    Font(R.font.dream_han_sans_cn_w19, FontWeight.SemiBold),
    Font(R.font.dream_han_sans_cn_w19, FontWeight.Bold),
)
