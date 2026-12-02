package com.pullup.player.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pullup.player.data.CustomArt
import com.pullup.player.data.Preferences
import com.pullup.player.ui.LocalApp
import com.pullup.player.ui.LocalShell
import com.pullup.player.ui.components.RoundIconButton
import com.pullup.player.ui.theme.Dims
import com.pullup.player.ui.theme.PullTheme
import com.pullup.player.ui.theme.Typo
import java.io.File

@Composable
fun AppearanceScreen() {
    val c = PullTheme.colors
    val shell = LocalShell.current
    val app = LocalApp.current
    val prefs = app.preferences
    val context = LocalContext.current
    val revision = rememberPreferencesRevision(prefs)
    val customCover by app.customArt.cover.collectAsStateWithLifecycle()
    val customBackground by app.customArt.background.collectAsStateWithLifecycle()
    var status by remember { mutableStateOf("") }
    var pickingCover by remember { mutableStateOf(true) }
    var motionValue by remember(revision) { mutableFloatStateOf(prefs.motionScale().coerceIn(0.5f, 2f)) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val dest = File(context.cacheDir, "appearance_pick.png")
        val copied = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            } ?: error("打不开这张图")
        }.isSuccess
        if (!copied || dest.length() == 0L) {
            status = "设置失败：${CustomArt.ERR_NOT_FOUND}"
            return@rememberLauncherForActivityResult
        }
        val reason = if (pickingCover) app.customArt.setCoverFromPath(dest.absolutePath)
        else app.customArt.setBackgroundFromPath(dest.absolutePath)
        status = if (reason.isEmpty()) {
            if (pickingCover) "已设为自定义封面" else "已设为自定义背景"
        } else "设置失败：$reason"
    }

    Column(
        modifier = Modifier.fillMaxSize().background(c.bg).padding(
            start = Dims.PAD_SCREEN.dp,
            end = Dims.PAD_SCREEN.dp,
            top = 24.dp,
            bottom = 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RoundIconButton(icon = "chevron_down", contentDescription = "返回", onClick = { shell.handleBack() })
            Text(
                text = "外观与动效",
                color = c.text,
                fontSize = Typo.TITLE.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "主题、强调色、动效与播放页面装饰都可以调整。",
            color = c.textDim,
            style = MaterialTheme.typography.bodyMedium,
        )

        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PreferenceSection("主题", "选择界面明暗，并使用壁纸或品牌配色") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    Preferences.THEME_MODE_LABELS.forEachIndexed { index, label ->
                        SegmentedButton(
                            selected = prefs.themeMode() == index,
                            onClick = { prefs.setThemeMode(index) },
                            shape = SegmentedButtonDefaults.itemShape(index, Preferences.THEME_MODE_LABELS.size),
                        ) { Text(label, maxLines = 1) }
                    }
                }
                PreferenceSwitchRow(
                    title = "动态取色",
                    description = if (android.os.Build.VERSION.SDK_INT >= 31) "使用系统壁纸生成的配色" else "需要 Android 12 或更高版本",
                    checked = prefs.dynamicColor(),
                    enabled = android.os.Build.VERSION.SDK_INT >= 31,
                    onCheckedChange = prefs::setDynamicColor,
                )
                Text("品牌强调色", style = MaterialTheme.typography.titleSmall, color = c.text)
                val brandPaletteEnabled = android.os.Build.VERSION.SDK_INT < 31 || !prefs.dynamicColor()
                Preferences.COLOR_PALETTES.chunked(3).forEach { rowItems ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowItems.forEach { name ->
                            val index = Preferences.COLOR_PALETTES.indexOf(name)
                            FilterChip(
                                modifier = Modifier.weight(1f),
                                selected = prefs.colorPalette() == index,
                                onClick = { prefs.setColorPalette(index) },
                                enabled = brandPaletteEnabled,
                                label = { Text(name, maxLines = 1) },
                            )
                        }
                        repeat(3 - rowItems.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
                    }
                }
                Text(
                    if (brandPaletteEnabled) "品牌强调色会用于主按钮、选择状态和进度控件。"
                    else "先关闭动态取色，再选择品牌强调色。",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textDim,
                )
            }

            PreferenceSection("动效", "调节动画速度，也可以减少动态效果") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("动画速度", style = MaterialTheme.typography.titleSmall, color = c.text, modifier = Modifier.weight(1f))
                    Text("${"%.1f".format(motionValue)}×", style = MaterialTheme.typography.labelLarge, color = c.accent)
                }
                Slider(
                    value = motionValue,
                    onValueChange = { motionValue = it },
                    onValueChangeFinished = { prefs.setMotionScale(motionValue) },
                    valueRange = 0.5f..2f,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("较慢", style = MaterialTheme.typography.labelSmall, color = c.textDim)
                    Text("较快", style = MaterialTheme.typography.labelSmall, color = c.textDim)
                }
                PreferenceSwitchRow(
                    title = "减少动态效果",
                    description = "减少页面切换和装饰动画",
                    checked = prefs.reduceMotion(),
                    onCheckedChange = prefs::setReduceMotion,
                )
                PreferenceSwitchRow(
                    title = "启动动画",
                    description = "启动时显示简短的入场效果",
                    checked = prefs.bootAnimation(),
                    onCheckedChange = prefs::setBootAnimation,
                )
            }

            PreferenceSection("封面与背景", "自定义播放页面的封面和背景图片") {
                AppearanceActionRow(
                    "自定义封面",
                    if (customCover != null || app.customArt.hasCover()) "已设置自定义图片" else "选择一张图片替换播放页封面",
                ) { pickingCover = true; pickImage.launch("image/*") }
                AppearanceActionRow(
                    "自定义背景",
                    if (customBackground != null || app.customArt.hasBackground()) "已设置自定义图片" else "选择一张图片作为播放背景",
                ) { pickingCover = false; pickImage.launch("image/*") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = { app.customArt.resetCover(); status = "已恢复默认封面" },
                    ) { Text("恢复封面") }
                    androidx.compose.material3.OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = { app.customArt.resetBackground(); status = "已恢复默认背景" },
                    ) { Text("恢复背景") }
                }
            }
            if (status.isNotEmpty()) {
                Text(status, color = c.accent, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun PreferenceSection(
    title: String,
    description: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

@Composable
private fun PreferenceSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    ListItem(
        modifier = Modifier.clickable(enabled = enabled) { onCheckedChange(!checked) },
        headlineContent = { Text(title) },
        supportingContent = { Text(description) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled) },
    )
}

@Composable
private fun AppearanceActionRow(title: String, description: String, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        headlineContent = { Text(title) },
        supportingContent = { Text(description) },
        trailingContent = {
            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        },
    )
}
