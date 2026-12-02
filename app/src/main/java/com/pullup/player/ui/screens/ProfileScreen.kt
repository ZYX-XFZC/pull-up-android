package com.pullup.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pullup.player.data.TextGuard
import com.pullup.player.data.Preferences
import com.pullup.player.ui.LocalApp
import com.pullup.player.ui.LocalShell
import com.pullup.player.ui.components.HairLine
import com.pullup.player.ui.components.SectionHeader
import com.pullup.player.ui.components.SettingRow
import com.pullup.player.ui.theme.Dims
import com.pullup.player.ui.theme.PullTheme
import com.pullup.player.ui.theme.Typo
import com.pullup.player.ui.theme.pullShape

/** 与本模块 `build.gradle.kts` 的 `versionName` 保持一致（未开 buildConfig，不引 BuildConfig）。 */
private const val APP_VERSION = "1.0"

/** 作者主页（原版 ProfileScreen.gd 里的 AUTHOR_HOMEPAGE，逐字照抄）。 */
private const val AUTHOR_HOMEPAGE = "https://space.bilibili.com/1204762748"

/** 设置页标题与内容区的顶部留白。左右走 `Dims.PAD_SCREEN`，
 *  下边距原版是 −366px（给迷你条 + 底栏让位），Kotlin 侧由外壳承担（`PullUpRoot.kt:189-200`）。 */
private const val CONTENT_TOP_DP = 34

/** `Content` 间距 22px（`ProfileScreen.gd:58`）⇒ 9dp。 */
private const val CONTENT_GAP_DP = 9

/** `Sections` 间距 30px（`ProfileScreen.gd:80`）⇒ 12dp。 */
private const val SECTION_GAP_DP = 12

/** 同一个段里两行之间的间距 4px（`_make_group()`，`ProfileScreen.gd:123`）⇒ 2dp。 */
private const val GROUP_GAP_DP = 2

/** 关于卡片内边距：左右 34px / 上下 28px（`ProfileScreen.gd:200-203`）⇒ 14 / 11dp。 */
private const val ABOUT_PAD_H_DP = 14
private const val ABOUT_PAD_V_DP = 11

/** 关于卡片内部间距 14px（`ProfileScreen.gd:207`）⇒ 6dp。 */
private const val ABOUT_GAP_DP = 6

/**
 * 作者主页按钮：高 92px ÷ 2.5 = 36.8dp（`ProfileScreen.gd:236`）。
 *
 * **左右内边距为 0**：原版 `ProfileScreen.gd:238` 用 `AppTheme.button_box()`，而它
 * 明确「只有填充、没有描边、**不带内边距**」（`AppTheme.gd:578-581`）——需要内边距的调用方
 * 自己套 `MarginContainer`，这里没套。于是「作者主页 ›」从按钮左边缘起排。
 * 早先补了 13.6dp，比原版多缩进一整格，和上方「作者：XFZC」也不齐。
 */
private const val AUTHOR_HOME_HEIGHT_DP = 36.8f
private const val AUTHOR_HOME_PAD_H_DP = 0f

/**
 * 设置页（Tab 页，`page = 3`）。移植自 Godot 版 `scripts/ui/ProfileScreen.gd`。
 *
 * 设置入口按日常使用分为个性化、在线音乐、高级播放与关于；页面保持单列滚动，
 * 让常用的主题、偏好和音乐来源容易找到，接口与音质留在高级播放组。
 * 免责声明仍通过 `TextGuard.mask` 后显示。
 */
@Composable
fun ProfileScreen() {
    val shell = LocalShell.current
    val app = LocalApp.current
    val prefs = app.preferences
    val c = PullTheme.colors
    val rev = rememberPreferencesRevision(prefs)
    var platformDialogOpen by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = Dims.PAD_SCREEN.dp, end = Dims.PAD_SCREEN.dp, top = CONTENT_TOP_DP.dp),
        verticalArrangement = Arrangement.spacedBy(CONTENT_GAP_DP.dp),
    ) {
        Text(
            text = "设置",
            color = c.text,
            fontSize = Typo.DISPLAY.sp,
            fontWeight = FontWeight.SemiBold,
        )

        // ---- Sections：只有这一段滚动（原版 Scroll.expand_fill + Sections 间距 30px）----
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(SECTION_GAP_DP.dp),
        ) {
            SectionHeader("个性化", "主题与推荐偏好")
            Column(verticalArrangement = Arrangement.spacedBy(GROUP_GAP_DP.dp)) {
                SettingRow(
                    title = "外观设置",
                    hint = "主题颜色、动画、封面与背景",
                    onClick = { shell.openAppearance() },
                )
                SettingRow(
                    title = "口味偏好",
                    hint = "调整推荐倾向、标签和语言偏好",
                    onClick = { shell.openTaste() },
                )
            }

            SectionHeader("高级播放", "播放接口与默认音质")
            Column(verticalArrangement = Arrangement.spacedBy(GROUP_GAP_DP.dp)) {
                SettingRow(
                    title = "播放接口",
                    hint = "选择在线播放时使用的接口",
                    value = remember(rev) { prefs.apiProviderLabel() },
                    onClick = { shell.openPlaybackSettings() },
                )
                SettingRow(
                    title = "默认音质",
                    hint = "可选音质会随播放接口变化",
                    value = remember(rev) { prefs.bitrateLabel() },
                    onClick = { shell.openPlaybackSettings(openQuality = true) },
                )
            }

            SectionHeader("在线音乐", "选择搜索和播放时使用的平台")
            SettingRow(
                title = "在线音乐源",
                hint = "切换后，新搜索和新加入的歌曲会使用此平台",
                value = remember(rev) { prefs.onlinePlatformLabel() },
                onClick = { platformDialogOpen = true },
            )

            // ---- 关于 ----------------------------------------------------------
            SectionHeader("关于")
            AboutCard()
        }
    }

    if (platformDialogOpen) {
        AlertDialog(
            onDismissRequest = { platformDialogOpen = false },
            shape = pullShape(Dims.RADIUS),
            containerColor = c.bg,
            titleContentColor = c.text,
            textContentColor = c.textDim,
            title = { Text("在线音乐源", color = c.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Preferences.ONLINE_PLATFORM_LEVELS.forEach { (label, key) ->
                        val selected = prefs.onlinePlatformKey() == key
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(pullShape(Dims.RADIUS_SMALL))
                                .clickable {
                                    prefs.setOnlinePlatform(key)
                                    platformDialogOpen = false
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = {
                                    prefs.setOnlinePlatform(key)
                                    platformDialogOpen = false
                                },
                            )
                            Text(label, color = c.text, fontSize = Typo.BODY.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { platformDialogOpen = false }) {
                    Text("完成", color = c.accentHi)
                }
            },
        )
    }
}

/**
 * 关于卡片：照抄 Godot 版 `ProfileScreen.gd:194-268` 的文案与顺序 —— `Pull Up` → 副标题 →
 * 分隔线 → `作者：XFZC` → 「作者主页  ›」按钮 → 免责声明（过 `TextGuard.mask`）→ 版本行。
 *
 * 唯一的适配差异：原版版本行是 `版本 %s · %s` % [VERSION, Integrity.status_text()]，
 * Kotlin 侧**没有 Integrity（字节码 / 着色器指纹自检）这套设施**（`Integrity.gd` 校验的是
 * Godot 的 .gd 字节码与 .gdshader，Android 工程里没有对应物），所以只留版本号，
 * 不编造状态文案。
 */
@Composable
private fun AboutCard() {
    val c = PullTheme.colors
    val shell = LocalShell.current
    val shape = pullShape(Dims.RADIUS_SMALL)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.card)
            .border(1.dp, c.line, shape)
            .padding(horizontal = ABOUT_PAD_H_DP.dp, vertical = ABOUT_PAD_V_DP.dp),
        verticalArrangement = Arrangement.spacedBy(ABOUT_GAP_DP.dp),
    ) {
        Text("Pull Up", color = c.text, fontSize = Typo.TITLE.sp)
        Text(
            "本地优先的私人播放器 · 无账号 · 不上传数据",
            color = c.textDim,
            fontSize = Typo.META.sp,
        )
        HairLine()
        Text("作者：XFZC", color = c.text, fontSize = Typo.SUB.sp)
        AuthorHomeButton(onClick = { shell.openUrl(AUTHOR_HOMEPAGE) })
        Text(
            // 免责声明的措辞必须过 TextGuard：原版的硬要求，别绕过。
            text = TextGuard.mask(
                "免责声明：本应用仅供个人学习与自用，不提供、不存储任何音频内容；" +
                    "所有歌曲、封面与歌词均来自第三方公开接口，版权归原作者与版权方所有。" +
                    "请勿用于商业用途，如喜欢请支持正版。\n\n" +
                    "本项目由作者自费 40 元制作（接口/调试等开销），免费分享，禁止倒卖。",
            ),
            color = c.textDim,
            fontSize = Typo.META.sp,
        )
        Text("版本 $APP_VERSION", color = c.textDim, fontSize = Typo.META.sp)
    }
}

/**
 * 「作者主页  ›」按钮。移植自 `ProfileScreen.gd:231-247` 的 `home_button`：`button_box(SURFACE)`
 * （纯填充、无描边、`RADIUS_SMALL`）、左对齐、高 92px、字号 `FONT_SUB`、字色 `ACCENT_2`。
 * 之前用 `ActionButton` 把它画成了「居中 + 14sp + 次按钮描边」，与原版不符。
 */
@Composable
private fun AuthorHomeButton(onClick: () -> Unit) {
    val c = PullTheme.colors
    val shape = pullShape(Dims.RADIUS_SMALL)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = AUTHOR_HOME_HEIGHT_DP.dp)
            .clip(shape)
            .background(c.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = AUTHOR_HOME_PAD_H_DP.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "作者主页  ›",
            color = c.accent2,
            fontSize = Typo.SUB.sp,
        )
    }
}
