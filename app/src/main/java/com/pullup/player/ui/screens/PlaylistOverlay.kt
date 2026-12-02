package com.pullup.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pullup.player.data.PlaylistKind
import com.pullup.player.data.Playlists
import com.pullup.player.data.TextGuard
import com.pullup.player.data.Track
import com.pullup.player.ui.LocalApp
import com.pullup.player.ui.LocalShell
import com.pullup.player.ui.components.ActionButton
import com.pullup.player.ui.components.DetailQueueBar
import com.pullup.player.ui.components.EmptyState
import com.pullup.player.ui.components.MessageCard
import com.pullup.player.ui.components.RoundIconButton
import com.pullup.player.ui.components.SongRow
import com.pullup.player.ui.theme.Dims
import com.pullup.player.ui.theme.PullTheme
import com.pullup.player.ui.theme.Typo
import com.pullup.player.ui.theme.pullShape

// ---------------------------------------------------------------------------
// 与 `SubScreen.gd` / `PlaylistScreen.gd` 对齐的几何（画布 1080px = 432dp，
// 即 1dp = 2.5px，原值见 `scripts/ui/AppTheme.gd:64`；下列数值都是 px ÷ 2.5 的**精确值**，
// 不要再除一次 2.5，也不要取整成整数 dp）。
// ---------------------------------------------------------------------------

/** `SubScreen.gd:134` `Margin.margin_top = 64` → 25.6dp。 */
private const val TOP_GAP_DP = 25.6

/** `SubScreen.gd:140` `Column.separation = 22` → 8.8dp（顶栏与副标题之间）。 */
private const val BLOCK_GAP_DP = 8.8

/** `SubScreen.gd:145` `TopBar.separation = 20` → 8dp（返回钮与标题之间）。 */
private const val TOPBAR_GAP_DP = 8.0

/** `SubScreen.gd:182` `content.separation = 12` → 4.8dp（副标题、播放全部、空态、曲目列表之间）。 */
private const val ROW_GAP_DP = 4.8

/** `PlaylistScreen.gd:46` `_list.separation = 6` → 2.4dp（曲目行之间）。 */
private const val LIST_GAP_DP = 2.4

/** `PlaylistScreen.gd:29` `_play_all.custom_minimum_size = Vector2(0, 120)` → 48dp。 */
private const val BUTTON_HEIGHT_DP = 48

/** 歌单详情。自建歌单支持管理曲目；播放队列与歌单内容独立。 */
@Composable
fun PlaylistOverlay(playlistId: String) {
    val app = LocalApp.current
    val shell = LocalShell.current
    val c = PullTheme.colors

    // 歌单内容会变（加歌/删歌/收藏变化），三个源都要订：歌单库、收藏投影、黑名单。
    val playlists by app.playlists.playlists.collectAsStateWithLifecycle()
    val favorites by app.favorites.songs.collectAsStateWithLifecycle()
    val blacklist by app.blacklist.entries.collectAsStateWithLifecycle()
    val current by app.playback.current.collectAsStateWithLifecycle()

    // 「我的收藏」永不落盘、是 Favorites 的投影，所以要用收藏流现算；
    // 「今日推荐」在 all() 里；自建歌单在 all() 里。找不到就回落到 find()。
    val playlist = when (playlistId) {
        Playlists.FAVORITES_ID -> app.playlists.favoritesPlaylist()
            .copy(songs = favorites, trackCount = favorites.size)
        else -> playlists.firstOrNull { it.id == playlistId } ?: app.playlists.find(playlistId)
    }
    // 黑名单变化不改歌单内容，但过滤结果会变：把 blacklist 并进 key，两者任一变了才重算。
    val songs = remember(playlist, blacklist) {
        app.blacklist.filterSongs(playlist?.songs ?: emptyList())
    }
    val canManage = playlist?.kind == PlaylistKind.USER &&
        (!app.playlists.needsPassword(playlistId) || app.playlists.isUnlocked(playlistId))
    var managing by remember(playlistId) { mutableStateOf(false) }
    var pendingRemoval by remember(playlistId) { mutableStateOf<Track?>(null) }
    val editing = managing && canManage
    val displayedSongs = if (editing) playlist?.songs.orEmpty() else songs
    BackHandler(enabled = editing && pendingRemoval == null) { managing = false }

    // 重复接口条目使用出现次数补足 key；移除其它歌曲时，其余行仍保留自身状态。
    val keyedSongs = remember(displayedSongs) {
        val occurrences = mutableMapOf<String, Int>()
        displayedSongs.map { song ->
            val occurrence = occurrences.getOrDefault(song.identity, 0)
            occurrences[song.identity] = occurrence + 1
            "${song.identity}#$occurrence" to song
        }
    }

    val title = TextGuard.mask(playlist?.name ?: "歌单")
    val subtitle = buildString {
        append(displayedSongs.size).append(" 首")
        if (playlist?.isPrivate == true) append(" · 私密")
        append(if (editing) " · 移出歌曲只会更改歌单" else " · 点「播放全部」把整个歌单排进队列")
    }

    // 点歌/播放全部都是同一条链：排进队列 → 收掉本层 → 开播放页（原版 play_song/close/open_player）。
    fun playAndOpen(song: Track, list: List<Track>) {
        app.playback.playSong(song, list)
        shell.handleBack()
        shell.openPlayer()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            // 原版 Margin：左右 PAD_SCREEN、上 64px→25.6dp、下 PAD_SCREEN→16dp（`SubScreen.gd:132-135`）。
            .padding(
                start = Dims.PAD_SCREEN.dp,
                end = Dims.PAD_SCREEN.dp,
                top = TOP_GAP_DP.dp,
                bottom = Dims.PAD_SCREEN.dp,
            ),
        // 原版 Column separation 22px → 8.8dp（`SubScreen.gd:140`）。
        verticalArrangement = Arrangement.spacedBy(BLOCK_GAP_DP.dp),
    ) {
        // ---- TopBar：返回圆钮 + 标题（原版 `title_label`：FONT_TITLE/TEXT、EXPAND_FILL）----
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            // 原版 TopBar HBox separation 20px → 8dp（`SubScreen.gd:145`）。
            horizontalArrangement = Arrangement.spacedBy(TOPBAR_GAP_DP.dp),
        ) {
            // 壳层的 FullOverlay 只负责淡出，返回钮得自己叫一次 handleBack()，否则用户没有可见的退路。
            RoundIconButton(
                icon = "chevron_down",
                contentDescription = "返回",
                onClick = { if (editing) managing = false else shell.handleBack() },
            )
            Text(
                text = title,
                color = c.text,
                fontSize = Typo.TITLE.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (canManage && !playlist?.songs.isNullOrEmpty()) {
                TextButton(onClick = { managing = !managing }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (editing) "完成" else "管理歌曲", color = c.accentHi, fontSize = Typo.SUB.sp)
                }
            }
        }

        // ---- 副标题（原版 `subtitle_label`：FONT_META/TEXT_DIM、AUTOWRAP_WORD_SMART）----
        Text(text = subtitle, color = c.textDim, fontSize = Typo.META.sp)

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(top = ROW_GAP_DP.dp, bottom = ROW_GAP_DP.dp),
            verticalArrangement = Arrangement.spacedBy(LIST_GAP_DP.dp),
        ) {
            if (displayedSongs.isEmpty()) {
                item(key = "empty") {
                    if (canManage) {
                        EmptyState(
                            icon = "add",
                            title = if (playlist?.songs.isNullOrEmpty()) "这个歌单还没有歌" else "当前没有可显示的歌曲",
                            hint = "搜索歌曲后长按，选择「添加到歌单」",
                            actionText = "搜索歌曲",
                            onAction = { shell.goSearch() },
                        )
                    } else {
                        MessageCard(if (playlist == null) "找不到这个歌单" else "这个歌单还没有歌")
                    }
                }
            } else {
                item(key = "actions") {
                    if (editing) {
                        Text(
                            "管理时包含已屏蔽歌曲。移出只更改歌单，不影响音频文件和当前播放队列。",
                            color = c.textDim,
                            fontSize = Typo.SUB.sp,
                            modifier = Modifier.padding(vertical = ROW_GAP_DP.dp),
                        )
                    } else {
                        ActionButton(
                            text = "▶  播放全部",
                            primary = true,
                            modifier = Modifier.fillMaxWidth().heightIn(min = BUTTON_HEIGHT_DP.dp),
                            onClick = { playAndOpen(songs.first(), songs) },
                        )
                    }
                }
                items(keyedSongs, key = { it.first }) { (_, song) ->
                    Column(Modifier.fillMaxWidth()) {
                        SongRow(
                            track = song,
                            playing = !editing && current?.playbackKey == song.playbackKey && song.hasRemoteIdentity,
                            onClick = { if (editing) pendingRemoval = song else playAndOpen(song, songs) },
                            onLongClick = if (editing) null else ({ shell.showSongActions(song) }),
                            onAdd = if (editing) null else ({ shell.addToQueue(song) }),
                        )
                        if (editing) {
                            TextButton(
                                onClick = { pendingRemoval = song },
                                modifier = Modifier
                                    .align(Alignment.End)
                                    .heightIn(min = 48.dp)
                                    .semantics { contentDescription = "移出歌单：${song.name}" },
                            ) {
                                Text("移出歌单", color = c.accentHi, fontSize = Typo.SUB.sp)
                            }
                        }
                    }
                }
            }
        }

        // ---- 贴底入口条：播放队列（原版 `UIFactory.gd:438-480 _build_detail_bar()`）----
        // 歌单详情页是原版那条「大片空白」的发现现场（用户 m06483/m06486 的截图就停在这一页）。
        DetailQueueBar(onClick = {
            managing = false
            shell.openQueue()
        })
    }

    pendingRemoval?.let { song ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            shape = pullShape(Dims.RADIUS),
            containerColor = c.bg,
            titleContentColor = c.text,
            textContentColor = c.textDim,
            title = { Text("移出歌单？", color = c.text) },
            text = {
                Text(
                    "将「${TextGuard.mask(song.name)}」从「$title」移出。\n只会更改歌单，不会删除音频文件，也不会影响当前播放队列。",
                    color = c.textDim,
                )
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoval = null }) { Text("取消", color = c.text) }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val latest = app.playlists.find(playlistId)
                        if (latest?.kind == PlaylistKind.USER &&
                            (!app.playlists.needsPassword(playlistId) || app.playlists.isUnlocked(playlistId))
                        ) {
                            app.playlists.removeSong(playlistId, song)
                            shell.showToast("已从歌单移出", accent = true)
                            if (latest.songs.size <= 1) managing = false
                        }
                        pendingRemoval = null
                    },
                    modifier = Modifier.semantics { contentDescription = "确认移出歌单" },
                ) { Text("移出歌单", color = c.accentHi) }
            },
        )
    }
}
