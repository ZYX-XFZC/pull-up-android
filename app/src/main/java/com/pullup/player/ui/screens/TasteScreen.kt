package com.pullup.player.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.FilterChip
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pullup.player.data.Preferences
import com.pullup.player.data.TasteModel
import com.pullup.player.ui.LocalApp
import com.pullup.player.ui.LocalShell
import com.pullup.player.ui.components.RoundIconButton
import com.pullup.player.ui.components.IconAsset
import com.pullup.player.ui.components.PullSlider
import com.pullup.player.ui.theme.Dims
import com.pullup.player.ui.theme.PullTheme
import com.pullup.player.ui.theme.Typo
import com.pullup.player.ui.theme.pullShape
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 口味偏好（独立整页）。移植自 Godot 版 `scripts/ui/TasteScreen.gd`（`extends SubScreen`）。
 *
 * 页面结构逐项照抄 `SubScreen.gd:121-183` 的骨架：
 * Backdrop(BG) → Margin（左右 PAD_SCREEN、上 64px、下 PAD_SCREEN）→ Column(separation 22px) →
 * TopBar → subtitle → Scroll(EXPAND_FILL) → content VBox(separation 12px)。
 * 所以 **TopBar 与副标题不跟着内容滚**，只有下面那一段滚。
 *
 * 内容顺序照抄 `TasteScreen.gd:18-49`：三条权重滑杆 → 自定义口味标签小节 → 新增口味标签行 →
 * 标签流 → 标签面板 → 语言偏好小节 → 语言流 → 复制身份码行 → 导入身份码行 → 导入面板。
 *
 * 两处与用户确认过的偏差：
 * - **身份码导出改成一步**：用户要求「复制按钮直接替换导出身份码的位置」——原版是「导出身份码」行
 *   →展开面板→面板里的「复制」按钮两步（`TasteScreen.gd:45-47` + `:157-164`），这里并成一行。
 * - **状态行的剪贴板反馈就地显示**在「复制身份码」行下方（原版写在面板里的 `_code_status`）。
 *
 * 三个承重细节：
 * - **整屏自绘不透明底色**：壳层在下面还活着，不铺底色就会透出首页。
 * - **偏好不是 State**：`Preferences` 是内存镜像 + DataStore，读 `weight()` 不上订阅。
 *   这里订阅 `preferences.changed` 自己记一个 `rev`，用它当 `remember` 的 key 把读数重算一遍
 *   （等价于原版的 `_rebuild_tags()` / `_rebuild_languages()` 手动重铺）。
 * - **文案逐字照抄**：标题、副标题、三条滑杆说明、标签/语种小节说明、全部状态串都对齐 Godot 源。
 *
 * 一处有意的可见性偏差：原版删除标签后把 `已删除「%s」` 写进 `_tag_status`，而那个 Label 长在
 * 默认隐藏的 `TagPanel` 里 —— 面板没展开时这句话用户其实看不见。这里把它显示在标签流下方，
 * 文案本身仍是逐字原文，只是不再让它静默丢掉。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TasteScreen() {
    val app = LocalApp.current
    val shell = LocalShell.current
    val c = PullTheme.colors
    val prefs = app.preferences

    val rev = rememberPreferencesRevision(prefs)

    // 标签面板与身份码面板各自独立展开（原版也是两个互不相干的 PanelContainer）。
    var tagPanelOpen by remember { mutableStateOf(false) }
    // 导出那一半已改成「点一下直接复制」，不再有面板；只剩导入面板需要展开状态。
    var importPanelOpen by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            // SubScreen 骨架 Margin：左右 PAD_SCREEN(40px)、上 64px→25.6dp、下 PAD_SCREEN(40px)→16dp。
            .padding(start = Dims.PAD_SCREEN.dp, end = Dims.PAD_SCREEN.dp, top = 25.6.dp, bottom = 16.dp),
        // SubScreen 骨架 Column separation 22px → 8.8dp。
        verticalArrangement = Arrangement.spacedBy(8.8.dp),
    ) {
        SubTopBar(title = "口味偏好", onClose = { shell.handleBack() })

        // ---- Scroll → content VBox（原版 separation 12px → 4.8dp）----
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.8.dp),
        ) {
            Text(
                text = "只记录在本机、随身份码导出；日推按这里的偏好本地排序——接口不给节奏/旋律/人声数据，用时长、关键词与语种近似判断",
                color = c.textDim,
                fontSize = Typo.META.sp,
            )

            // ---- 三个权重滑杆（`TasteScreen.gd:18-20`）----
            TasteSliderRow(
                kind = "rhythm",
                title = "节奏感",
                hint = "时长偏短的快歌、舞曲/说唱/电子类目更靠前",
                rev = rev,
            )
            TasteSliderRow(
                kind = "melody",
                title = "旋律性",
                hint = "器乐/原声/现场这类靠旋律的、以及更长更完整的更靠前",
                rev = rev,
            )
            TasteSliderRow(
                kind = "vocal",
                title = "人声",
                hint = "高值偏好有人声的歌曲，低值偏好器乐与伴奏",
                rev = rev,
            )
            TasteNote(
                title = "偏好快捷方案",
                hint = "先选一个方向，再用连续滑块细调；应用方案只会替换这三项权重",
            )
            TastePresetFlow(rev)
            TasteRow(
                title = "恢复默认权重",
                hint = "仅将节奏感、旋律性、人声恢复为 50，不会删除标签和语种偏好",
                onClick = { prefs.resetTasteWeights() },
            )

            // ---- 自定义口味标签（`:22-32`）----
            TasteNote(
                title = "自定义口味标签",
                hint = "命中曲名/歌手/专辑就加权；点标签可删掉；最多 ${Preferences.MAX_TAGS} 个、" +
                    "每个 ${Preferences.MAX_TAG_LENGTH} 字以内",
            )

            TasteRow(
                title = "新增口味标签",
                hint = "例如：city pop / 周杰伦 / 80s / 钢琴",
                onClick = { tagPanelOpen = true },
            )

            TagFlow(rev = rev)

            if (tagPanelOpen) {
                TagInputPanel(onCollapse = { tagPanelOpen = false })
            }

            // ---- 语言偏好（`:34-39`）----
            TasteNote(
                title = "语言偏好",
                hint = "勾选＝加权、取消＝降权；按曲名与歌手名的文字判断（汉字/假名/谚文/拉丁），" +
                    "纯汉字写的日文歌可能被判成华语",
            )

            LanguageFlow(rev = rev)

            // ---- 身份码（`:41-49`）----
            // 用户要求：导出那一行的位置直接放「复制」按钮，不再展开显示码的面板
            // （原版 `_show_code(true)` 会把码填进输入框并全选，这行把它换成一次点击就复制）。
            CodeCopyRow()
            TasteRow(
                title = "导入身份码",
                hint = "粘贴备份或别人分享的身份码",
                onClick = { importPanelOpen = true },
            )

            if (importPanelOpen) {
                CodeImportPanel(onCollapse = { importPanelOpen = false })
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 二级页骨架（对齐 Godot `SubScreen.gd` 的 TopBar + subtitle）
// ---------------------------------------------------------------------------

@Composable
private fun SubTopBar(title: String, onClose: () -> Unit) {
    val c = PullTheme.colors
    // 标题留在顶部，较长的说明放进下方滚动区，不占掉窄屏可读区域。
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 本页没有 onClose 形参：壳层的 FullOverlay 负责收起，这里走统一返回逻辑。
            RoundIconButton(
                icon = "chevron_down",
                contentDescription = "收起",
                onClick = onClose,
            )
            Text(
                text = title,
                color = c.text,
                fontSize = Typo.TITLE.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 小节说明：标题 + 灰色补充，不套卡片（原版 `_make_note` 的注释：避免整页都是框）。 */
@Composable
private fun TasteNote(title: String, hint: String) {
    val c = PullTheme.colors
    Column(
        modifier = Modifier.fillMaxWidth(),
        // 原版 `_make_note` 的 VBox separation 6px → 2.4dp。
        verticalArrangement = Arrangement.spacedBy(2.4.dp),
    ) {
        // caption：FONT_SUB / TEXT
        Text(text = title, color = c.text, fontSize = Typo.SUB.sp)
        // sub：FONT_META / TEXT_DIM，可换行
        Text(text = hint, color = c.textDim, fontSize = Typo.META.sp)
    }
}

/**
 * `SubScreen.make_row(title, hint)` 的 Compose 对照（`SubScreen.gd:60-118`）：
 * 最小高 128px→51.2dp；`card_box(RADIUS_SMALL)`；内边距左右 34px→13.6dp；HBox 间距 18px→7.2dp；
 * 左侧标题 `FONT_BODY`/`TEXT` + 提示 `FONT_META`/`TEXT_DIM`；尾部箭头 **`♪`**
 * （注意不是 `Components.SettingRow` 用的 `›`——原版所有二级页行尾都是这个音符）。
 */
@Composable
private fun TasteRow(title: String, hint: String, onClick: () -> Unit) {
    val c = PullTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 51.2.dp)
            .clip(pullShape(Dims.RADIUS_SMALL))
            .background(c.card)
            .border(1.dp, c.line, pullShape(Dims.RADIUS_SMALL))
            .clickable(onClick = onClick)
            .padding(horizontal = 13.6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.2.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.6.dp),
        ) {
            Text(text = title, color = c.text, fontSize = Typo.BODY.sp)
            if (hint.isNotEmpty()) {
                Text(text = hint, color = c.textDim, fontSize = Typo.META.sp)
            }
        }
        Text(text = "♪", color = c.textDim, fontSize = Typo.SUB.sp)
    }
}

// ---------------------------------------------------------------------------
// 权重滑杆
// ---------------------------------------------------------------------------

/**
 * 权重滑杆行（原版 `_make_slider_row`，`TasteScreen.gd:57-112`）。
 *
 * 宽屏使用 **HBox 三格**：`[标题+说明] [滑杆] [固定宽度数值]`；窄屏或大字体模式切成纵向，
 * 把标题与说明放在滑杆上方。数值列固定宽度，避免位数变化时滑杆左右跳动。
 * 滑杆 0..100 使用 Material3 的连续模式（`steps = 0`），拖动时不会被吸附到看不见的刻度。
 * 滑杆语义节点包含维度名称、说明和实时百分比，读屏用户可辨认正在调整的偏好。
 *
 * 本地 `Float` 是为了拖动跟手：拖动过程中只更新画面，松手时才写入偏好，避免连续拖动产生
 * 大量 DataStore 写入。只有外部改动（导入身份码）落差够大时才把本地值拉回来同步。
 */
@Composable
private fun TasteSliderRow(kind: String, title: String, hint: String, rev: Int) {
    val c = PullTheme.colors
    val prefs = LocalApp.current.preferences
    val fontScale = LocalDensity.current.fontScale

    var local by remember { mutableFloatStateOf(prefs.weight(kind).toFloat()) }
    LaunchedEffect(rev) {
        val stored = prefs.weight(kind).toFloat()
        if (abs(stored - local) > 2f) local = stored
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(pullShape(Dims.RADIUS_SMALL))
            .background(c.card)
            .border(1.dp, c.line, pullShape(Dims.RADIUS_SMALL))
            .padding(horizontal = 13.6.dp, vertical = 8.8.dp),
    ) {
        val compact = maxWidth < 400.dp || fontScale >= 1.3f
        if (compact) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TasteSliderLabel(title, hint, Modifier.testTag("taste-slider-label-$kind"))
                TasteSliderControl(
                    kind = kind,
                    title = title,
                    hint = hint,
                    value = local,
                    onValueChange = { local = it },
                    onValueChangeFinished = { prefs.setWeight(kind, local.roundToInt()) },
                    showValue = true,
                )
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.6.dp),
            ) {
                TasteSliderLabel(
                    title, hint,
                    modifier = Modifier.weight(1f).testTag("taste-slider-label-$kind"),
                )
                TasteSliderControl(
                    kind = kind,
                    title = title,
                    hint = hint,
                    value = local,
                    onValueChange = { local = it },
                    onValueChangeFinished = { prefs.setWeight(kind, local.roundToInt()) },
                    modifier = Modifier.weight(1f),
                    showValue = false,
                )
                Text(
                    text = "%d".format(local.roundToInt()),
                    color = c.accentHi,
                    fontSize = Typo.SUB.sp,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(30.4.dp),
                )
            }
        }
    }
}

@Composable
private fun TasteSliderLabel(title: String, hint: String, modifier: Modifier = Modifier) {
    val c = PullTheme.colors
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(1.6.dp)) {
        Text(text = title, color = c.text, fontSize = Typo.BODY.sp)
        Text(text = hint, color = c.textDim, fontSize = Typo.META.sp)
    }
}

@Composable
private fun TasteSliderControl(
    kind: String,
    title: String,
    hint: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    showValue: Boolean,
) {
    val c = PullTheme.colors
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            PullSlider(
                value = value,
                onValueChange = onValueChange,
                onValueChangeFinished = onValueChangeFinished,
                valueRange = 0f..100f,
                steps = 0,
                modifier = Modifier
                    .weight(1f)
                    .height(56.dp)
                    .semantics {
                        contentDescription = "$title，$hint"
                        stateDescription = "${value.roundToInt()}%"
                    }
                    .testTag("taste-slider-$kind"),
            )
            if (showValue) {
                Text(
                    text = "%d".format(value.roundToInt()),
                    color = c.accentHi,
                    fontSize = Typo.SUB.sp,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(30.4.dp),
                )
            }
        }
        val endpoints = when (kind) {
            "rhythm" -> "舒缓  ·  中性  ·  强节奏"
            "melody" -> "轻快  ·  中性  ·  旋律优先"
            else -> "偏器乐  ·  中性  ·  偏人声"
        }
        Text(text = endpoints, color = c.textDim, fontSize = Typo.META.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TastePresetFlow(rev: Int) {
    val prefs = LocalApp.current.preferences
    val current = remember(rev) { prefs.weights() }
    FlowRow(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.8.dp),
        verticalArrangement = Arrangement.spacedBy(4.8.dp),
    ) {
        TasteModel.PRESETS.forEach { preset ->
            val selected = current == preset.weights
            Chip(
                text = preset.label,
                active = selected,
                onClick = { prefs.setWeights(preset.weights) },
                role = Role.RadioButton,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 标签
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagFlow(rev: Int) {
    val c = PullTheme.colors
    val prefs = LocalApp.current.preferences
    val tags = remember(rev) { prefs.tags() }
    var status by remember { mutableStateOf("") }

    if (tags.isEmpty()) {
        // 空态：原版往流里塞一行灰字（`_rebuild_tags`，`:298-302`）。
        Text(
            text = "还没有标签：日推先按上面的权重和语种排序",
            color = c.textDim,
            fontSize = Typo.META.sp,
        )
        return
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        // HFlowContainer h/v_separation 12px → 4.8dp。
        horizontalArrangement = Arrangement.spacedBy(4.8.dp),
        verticalArrangement = Arrangement.spacedBy(4.8.dp),
    ) {
        tags.forEach { tag ->
            // Chip 主体显示标签，关闭图标作为独立的可读删除提示。
            AssistChip(
                onClick = {
                    prefs.removeTag(tag)
                    status = "已删除「$tag」"
                },
                label = { Text(tag, fontSize = Typo.SUB.sp) },
                trailingIcon = {
                    IconAsset(
                        name = "close",
                        color = c.textDim,
                        modifier = Modifier.size(18.dp).semantics {
                            contentDescription = "删除口味标签：$tag"
                        },
                    )
                },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
    // 删除后的状态串沿用原版文案；只在有内容时占位，避免空行。
    if (status.isNotEmpty()) {
        Text(text = status, color = c.textDim, fontSize = Typo.META.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanguageFlow(rev: Int) {
    val prefs = LocalApp.current.preferences
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        // HFlowContainer h/v_separation 12px → 4.8dp。
        horizontalArrangement = Arrangement.spacedBy(4.8.dp),
        verticalArrangement = Arrangement.spacedBy(4.8.dp),
    ) {
        Preferences.LANGUAGE_CODES.forEach { code ->
            val on = remember(rev) { prefs.languageEnabled(code) }
            val label = Preferences.LANGUAGE_LABELS[code] ?: code
            // chip 文本按原版：`"%s %s" % [label, "✓" if on else "✕"]`。
            Chip(
                text = "$label ${if (on) "✓" else "✕"}",
                active = on,
                onClick = { prefs.setLanguageEnabled(code, !on) },
            )
        }
    }
}

/**
 * 通用小胶囊（原版 `_make_chip`，`:333-344`）：选中＝`ACCENT` 实底 + `ON_ACCENT` 字色，
 * 未选＝`SURFACE_HI` + `TEXT_DIM` 字色；两者都是 `RADIUS_SMALL` 圆角矩形、**不是胶囊**，
 * 内边距取 `panel_box(..., 30)` 的 30px → 12dp。调用方按用途提供单选、勾选或删除按钮语义。
 */
@Composable
private fun Chip(
    text: String,
    active: Boolean,
    onClick: () -> Unit,
    role: Role? = null,
) {
    FilterChip(
        selected = active,
        onClick = onClick,
        label = {
            Text(
                text = text,
                fontSize = Typo.SUB.sp,
                modifier = Modifier,
            )
        },
        modifier = Modifier
            .heightIn(min = 48.dp)
            .then(if (role != null) Modifier.semantics {
                this.role = role
                selected = active
            } else Modifier)
    )
}

/**
 * 标签输入面板（原版 `_make_tag_panel`，`:224-273`）：无标题行内面板，
 * 结构是 `card_box(RADIUS_SMALL)` → Margin(34/34/22/22 → 13.6/13.6/8.8/8.8) → VBox(separation 14px→5.6dp)
 * → 输入框（min 高 96px→38.4dp）+ 按钮行（separation 14px→5.6dp，两枚按钮 min 高 88px→35.2dp）+ 状态行。
 *
 * `addTag` 返回空串＝成功，否则就是给用户看的原因，直接当状态文案用（不加工）。
 */
@Composable
private fun TagInputPanel(onCollapse: () -> Unit) {
    val c = PullTheme.colors
    val prefs = LocalApp.current.preferences
    var text by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("输入一个词：日推里曲名/歌手/专辑命中它就算一次加权") }
    var statusAccent by remember { mutableStateOf(false) }

    fun submit() {
        val raw = text.trim()
        val reason = prefs.addTag(raw)
        if (reason.isEmpty()) {
            text = ""
            status = "已添加「$raw」：日推里命中它的歌会靠前"
            statusAccent = true
        } else {
            status = reason
            statusAccent = false
        }
    }

    PanelCard {
        TasteField(
            value = text,
            onValueChange = { if (it.length <= Preferences.MAX_TAG_LENGTH) text = it },
            placeholder = "例如：city pop",
            imeAction = ImeAction.Done,
            onSubmit = { submit() },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(5.6.dp)) {
            PanelButton(text = "添加", primary = true, onClick = { submit() })
            PanelButton(text = "收起", primary = false, onClick = onCollapse)
        }
        Text(
            text = status,
            color = if (statusAccent) c.accentHi else c.textDim,
            fontSize = Typo.META.sp,
        )
    }
}

// ---------------------------------------------------------------------------
// 身份码
// ---------------------------------------------------------------------------

/**
 * 「复制身份码」行（用户要求：复制按钮直接替换「导出身份码」那一行的位置，不再展开面板）。
 *
 * 原版是两步：`TasteScreen.gd:45-47` 的「导出身份码」行 → `_show_code(true)`（`:182-196`）
 * 展开面板、把码填进 `LineEdit` 并 `select_all()` → 面板里的 `CodeCopyButton`（`:157-164`）
 * → `_do_copy()`（`:199-215`）真正写剪贴板。这里把前两步并成一步：**点这一行就直接复制**。
 *
 * `_do_copy()` 的两个承重细节照抄：
 * - 码是**点的时候现取**（`Preferences.exportCode()`），不是进页面时算好存着 —— 权重/标签改过
 *   就得是新码（原版 `_do_copy` 在输入框为空时也是现取 `Preferences.export_code()`）。
 * - **写完回读校验**：原版 `DisplayServer.clipboard_get() == code` 才算成功；这里读
 *   `primaryClip` 比对，成功才报「已复制到剪贴板，去粘贴吧」并染强调色。
 *   失败时原版退回「全选让用户手动复制」—— 本版没有导出输入框了，改成**把码就地铺出来**
 *   并保持全选（复用 `TasteField` 的 `selectAllOnStart`），用户仍能手动带走，不至于丢码。
 */
@Composable
private fun CodeCopyRow() {
    val c = PullTheme.colors
    val prefs = LocalApp.current.preferences
    val context = LocalContext.current

    var status by remember { mutableStateOf("") }
    var statusAccent by remember { mutableStateOf(false) }
    // 剪贴板不可用时的兜底：把码铺在下边让用户手动复制（原版是退回输入框全选）。
    var fallbackCode by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TasteRow(
            title = "复制身份码",
            hint = "把当前权重、标签、语种编码成一串可复制的文本",
        ) {
            val code = prefs.exportCode()
            // 写剪贴板不需要任何权限：Android 根本没有剪贴板权限（原版 `TasteScreen.gd:152-156`
            // 已就此写过一段注释，结论一致）。`getSystemService` 在极少数机型上可能返回 null，
            // 用 `as?` 接住，当剪贴板不可用处理。
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            manager?.setPrimaryClip(ClipData.newPlainText("PullUp 身份码", code))
            // 回读校验（原版 `DisplayServer.clipboard_get() == code`）。
            val ok = manager?.primaryClip?.getItemAt(0)?.text?.toString() == code
            if (ok) {
                status = "已复制到剪贴板，去粘贴吧"
                statusAccent = true
                fallbackCode = ""
            } else {
                status = "这台设备剪贴板不可用，已全选，请手动复制"
                statusAccent = false
                fallbackCode = code
            }
        }
        if (status.isNotEmpty()) {
            Text(
                text = status,
                color = if (statusAccent) c.accentHi else c.textDim,
                fontSize = Typo.META.sp,
            )
        }
        if (fallbackCode.isNotEmpty()) {
            TasteField(
                value = fallbackCode,
                onValueChange = {},
                placeholder = "",
                imeAction = ImeAction.Done,
                onSubmit = {},
                selectAllOnStart = true,
                readOnly = true,
            )
        }
    }
}

/**
 * 导入身份码面板（原版 `_make_code_panel` / `_show_code(false)` / `_do_import`，`:119-179`、`:192-196`、`:218-225`）。
 * 清空输入框、给焦点，点 `导入` 把 `importCode` 返回的原因原样当状态。
 * `导出` 那一半已经并进 `CodeCopyRow()`，这里只剩导入。
 *
 * 面板自己订阅 `Preferences.changed`（`rev`）：导入成功会改掉权重/标签/语种，
 * 而 TasteScreen 外层的滑块/标签流用的是同一个令牌 —— 原版导入后也是靠 `_rebuild_tags()` /
 * `_rebuild_languages()` 重铺，等价。
 */
@Composable
private fun CodeImportPanel(onCollapse: () -> Unit) {
    val c = PullTheme.colors
    val prefs = LocalApp.current.preferences
    var text by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("粘贴身份码后点「导入」") }
    var statusAccent by remember { mutableStateOf(false) }
    val submitImport = {
        // 原版 `_do_import`（`TasteScreen.gd:218-225`）不清输入框，只更新状态。
        // 键盘「完成」和可见按钮共用同一提交动作，避免两种提交方式行为不一致。
        val reason = prefs.importCode(text)
        if (reason.isEmpty()) {
            status = "导入成功，偏好已更新"
            statusAccent = true
        } else {
            status = "导入失败：$reason"
            statusAccent = false
        }
    }

    PanelCard {
        TasteField(
            value = text,
            onValueChange = { text = it },
            placeholder = "把身份码粘贴到这里",
            imeAction = ImeAction.Done,
            onSubmit = submitImport,
            modifier = Modifier.testTag("taste-identity-code-field"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(5.6.dp)) {
            PanelButton(text = "导入", primary = true, onClick = submitImport)
            PanelButton(text = "收起", primary = false, onClick = onCollapse)
        }
        Text(
            text = status,
            color = if (statusAccent) c.accentHi else c.textDim,
            fontSize = Typo.META.sp,
        )
    }
}

// ---------------------------------------------------------------------------
// 局部小组件
// ---------------------------------------------------------------------------

/** 面板底：`card_box(RADIUS_SMALL)` + Margin(34/34/22/22 → 13.6/13.6/8.8/8.8) + VBox(separation 14px→5.6dp)。 */
@Composable
private fun PanelCard(content: @Composable () -> Unit) {
    val c = PullTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(pullShape(Dims.RADIUS_SMALL))
            .background(c.card)
            .border(1.dp, c.line, pullShape(Dims.RADIUS_SMALL))
            .padding(horizontal = 13.6.dp, vertical = 8.8.dp),
        verticalArrangement = Arrangement.spacedBy(5.6.dp),
    ) { content() }
}

/** 矩形圆角输入框：`field_box` 同款（SURFACE 底 + 发丝边 + `RADIUS_SMALL`），**不用胶囊**；min 高 96px→38.4dp。 */
@Composable
private fun TasteField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    imeAction: ImeAction,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 进场即全选（原版 `_code_input.select_all()`，`TasteScreen.gd:189`）。
     *
     * 只在一种情况下还用得上：`CodeCopyRow()` 里剪贴板写失败时，把码铺出来并全选，
     * 让用户按系统的「复制」手动带走（原版 `_do_copy` 失败分支就是这么退回的，`:213-215`）。
     */
    selectAllOnStart: Boolean = false,
    readOnly: Boolean = false,
) {
    val focusRequester = remember { FocusRequester() }
    // 文本仍以外部传入的 value 为准（长度上限之类的拦截在调用方），这里只额外记住光标/选区。
    // 必须把光标夹回文本长度内：调用方可能拒绝这次输入（如标签超过 16 字），
    // 此时 value 没变而输入法给的光标位置已经越界，直接用会踩到非法 TextRange。
    var selection by remember { mutableStateOf(TextRange.Zero) }
    val safeSelection = run {
        val start = selection.start.coerceIn(0, value.length)
        val end = selection.end.coerceIn(0, value.length)
        TextRange(start, end)
    }
    if (selectAllOnStart) {
        // 进场即全选（原版 `_code_input.select_all()`，`TasteScreen.gd:162`）：先拿焦点，再全选。
        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
            selection = TextRange(0, value.length)
        }
    }
    OutlinedTextField(
        value = TextFieldValue(text = value, selection = safeSelection),
        onValueChange = {
            selection = it.selection
            onValueChange(it.text)
        },
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (selectAllOnStart) Modifier.focusRequester(focusRequester) else Modifier),
        singleLine = true,
        readOnly = readOnly,
        textStyle = TextStyle(fontSize = Typo.BODY.sp),
        keyboardOptions = KeyboardOptions(imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onSubmit() }, onGo = { onSubmit() }),
        placeholder = { Text(placeholder, fontSize = Typo.BODY.sp) },
        shape = MaterialTheme.shapes.small,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            cursorColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

/**
 * 面板内按钮（原版 Button：`_button_box(SURFACE)` 内边距 30/18 → 12/7.2dp，
 * primary 走 `primary_button_box()` 的 ACCENT 实底 + `ON_ACCENT` 字色）。
 * 原版 `custom_minimum_size = Vector2(0, 88)` → 最小高 35.2dp。
 */
@Composable
private fun PanelButton(text: String, primary: Boolean, onClick: () -> Unit) {
    val modifier = Modifier.heightIn(min = 48.dp)
    if (primary) {
        Button(onClick = onClick, modifier = modifier) {
            Text(text = text, fontSize = Typo.SUB.sp)
        }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier) {
            Text(text = text, fontSize = Typo.SUB.sp)
        }
    }
}

/**
 * 订阅 `Preferences.changed` 并返回一个自增的版本号，用来当 `remember` 的 key。
 * DataStore 的 data 流订阅即刻发一次当前值，之后每次写入再发一次 —— 正好当重算令牌用。
 */
@Composable
internal fun rememberPreferencesRevision(prefs: Preferences): Int {
    var rev by remember { mutableIntStateOf(0) }
    LaunchedEffect(prefs) { prefs.changed.collect { rev++ } }
    return rev
}
