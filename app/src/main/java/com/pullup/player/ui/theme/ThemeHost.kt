package com.pullup.player.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.core.view.WindowCompat
import com.pullup.player.data.Preferences

/**
 * 把 [Preferences] 里的外观设置接到 Compose 主题上。
 *
 * 等价于 Godot 版的「就地换色」：设置一变就整体重算令牌并重组，**不重建 Activity**。
 * 主题令牌按模式、动态取色与品牌调色板即时计算。
 */
@Composable
fun PullUpTheme(prefs: Preferences, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    fun resolveThemeMode() = when (prefs.themeMode()) {
        Preferences.THEME_DARK -> MODE_DARK
        Preferences.THEME_LIGHT -> MODE_LIGHT
        else -> if (systemDark) MODE_DARK else MODE_LIGHT
    }
    val state = remember {
        PullThemeState(
            mode = resolveThemeMode(),
            motionScale = prefs.motionScale(),
            paletteIndex = prefs.colorPalette(),
            reduceMotion = prefs.reduceMotion(),
        )
    }
    var dynamicColorEnabled by remember { mutableStateOf(prefs.dynamicColor()) }

    LaunchedEffect(prefs, systemDark) {
        fun refreshThemePreferences() {
            state.applyMode(resolveThemeMode())
            state.applyPalette(prefs.colorPalette())
            state.applyMotionScale(prefs.motionScale())
            state.applyReduceMotion(prefs.reduceMotion())
            dynamicColorEnabled = prefs.dynamicColor()
        }
        refreshThemePreferences()
        prefs.changed.collect {
            refreshThemePreferences()
        }
    }

    val context = LocalContext.current
    // Android 12+ supplies the wallpaper palette. Older devices keep the stable brand fallback.
    val dynamicScheme = remember(context, state.isDark, dynamicColorEnabled) {
        if (dynamicColorEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (state.isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            null
        }
    }
    val dynamicPalette = dynamicScheme?.toPullDynamicPalette()
    SideEffect { state.applyDynamicPalette(dynamicPalette) }

    // 读一次 colors 就订阅了 mode/palette 变化，两者一变本函数重组并重新下发。
    val colors = state.colors
    SideEffect {
        context.findActivity()?.window?.let { window ->
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = !state.isDark
            controller.isAppearanceLightNavigationBars = !state.isDark
        }
    }
    // Use the complete wallpaper palette as the base when dynamic color is active. Copying only
    // primary/surface tokens over a stock scheme left native Material 3 containers (notably the
    // navigation indicator) on unrelated stock purple/teal colors.
    val materialBase = dynamicScheme ?: if (state.isDark) darkColorScheme() else lightColorScheme()
    val materialColors = materialBase.copy(
        primary = colors.accent,
        onPrimary = colors.onAccent,
        primaryContainer = colors.accentDim,
        onPrimaryContainer = colors.onAccentContainer,
        secondary = colors.accent2,
        secondaryContainer = dynamicScheme?.secondaryContainer ?: colors.accentDim,
        onSecondaryContainer = dynamicScheme?.onSecondaryContainer ?: colors.onAccentContainer,
        background = colors.bg,
        onBackground = colors.text,
        surface = colors.surface.compositeOver(colors.bg),
        onSurface = colors.text,
        surfaceVariant = colors.surfaceHi.compositeOver(colors.bg),
        onSurfaceVariant = colors.textDim,
        outline = colors.textDim,
    )
    val materialTypography = Typography().let { base ->
        base.copy(
            displayLarge = base.displayLarge.copy(fontFamily = DreamHanSans, fontWeight = FontWeight.SemiBold),
            headlineLarge = base.headlineLarge.copy(fontFamily = DreamHanSans, fontWeight = FontWeight.SemiBold),
            titleLarge = base.titleLarge.copy(fontFamily = DreamHanSans, fontWeight = FontWeight.SemiBold),
            titleMedium = base.titleMedium.copy(fontFamily = DreamHanSans, fontWeight = FontWeight.Medium),
            bodyLarge = base.bodyLarge.copy(fontFamily = DreamHanSans, fontSize = Typo.BODY.sp),
            bodyMedium = base.bodyMedium.copy(fontFamily = DreamHanSans, fontSize = Typo.SUB.sp),
            bodySmall = base.bodySmall.copy(fontFamily = DreamHanSans, fontSize = Typo.META.sp),
            labelLarge = base.labelLarge.copy(fontFamily = DreamHanSans, fontWeight = FontWeight.Medium),
            labelMedium = base.labelMedium.copy(fontFamily = DreamHanSans),
            labelSmall = base.labelSmall.copy(fontFamily = DreamHanSans),
        )
    }
    val materialShapes = Shapes(
        extraSmall = pullShape(4),
        small = pullShape(8),
        medium = pullShape(12),
        large = pullShape(Dims.RADIUS),
        extraLarge = pullShape(28),
    )
    CompositionLocalProvider(
        LocalPullTheme provides state,
        LocalPullColors provides colors,
    ) {
        MaterialTheme(
            colorScheme = materialColors,
            typography = materialTypography,
            shapes = materialShapes,
            content = {
                // 全局默认字体：梦源黑体 CN W19。
                // 原版是 `theme.default_font = font`（`AppTheme.gd:114`，字体文件
                // `assets/fonts/DreamHanSansCN-W19.ttf`，usWeightClass 666 中偏粗），
                // 即**整个 App 的默认字体**，不是某几处的点缀。这里在 MaterialTheme
                // 之内再下发一层：继承它给的 bodyLarge 字号，只把字体族换掉。
                //
                // 字号也跟着原版走：`AppTheme.gd:115` 还设了
                // `theme.default_font_size = AppTheme.FONT_BODY`（42px ⇒ 16.8sp）。
                // 不设这一条的话，漏写 `fontSize` 的 `Text` 会落到 Material 的 16sp，
                // 比原版小 0.8sp —— 全站所有「没显式指定字号」的文本都受影响。
                ProvideTextStyle(
                    value = LocalTextStyle.current.copy(
                        fontFamily = DreamHanSans,
                        fontSize = Typo.BODY.sp,
                    ),
                    content = content,
                )
            },
        )
    }
}

private fun ColorScheme.toPullDynamicPalette() = DynamicPullPalette(
    background = background,
    surface = surface,
    surfaceVariant = surfaceVariant,
    onBackground = onBackground,
    onSurfaceVariant = onSurfaceVariant,
    primary = primary,
    onPrimary = onPrimary,
    secondary = secondary,
    tertiary = tertiary,
    onSurface = onSurface,
    outline = outline,
    outlineVariant = outlineVariant,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
)

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** 未接设置时的兜底主题（预览 / 测试用）。 */
@Composable
fun PullUpThemePreview(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val state = remember(dark) { PullThemeState(mode = if (dark) MODE_DARK else MODE_LIGHT) }
    CompositionLocalProvider(
        LocalPullTheme provides state,
        LocalPullColors provides previewColors(dark),
    ) {
        MaterialTheme(
            colorScheme = if (dark) darkColorScheme() else lightColorScheme(),
            content = {
                ProvideTextStyle(
                    value = LocalTextStyle.current.copy(fontFamily = DreamHanSans),
                    content = content,
                )
            },
        )
    }
}

private fun previewColors(dark: Boolean): PullColors {
    val scheme = if (dark) darkColorScheme() else lightColorScheme()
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
