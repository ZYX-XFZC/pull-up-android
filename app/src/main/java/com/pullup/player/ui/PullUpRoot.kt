package com.pullup.player.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pullup.player.data.AppContainer
import com.pullup.player.data.Track
import com.pullup.player.ui.components.AmbientBackground
import com.pullup.player.ui.components.BootSplash
import com.pullup.player.ui.components.BootSplashState
import com.pullup.player.ui.components.PullNavBar
import com.pullup.player.ui.screens.AlbumScreen
import com.pullup.player.ui.screens.AppearanceScreen
import com.pullup.player.ui.screens.ArtistScreen
import com.pullup.player.ui.screens.EatenScreen
import com.pullup.player.ui.screens.HomeScreen
import com.pullup.player.ui.screens.LibraryScreen
import com.pullup.player.ui.screens.LyricsScreen
import com.pullup.player.ui.screens.PasswordOverlay
import com.pullup.player.ui.screens.PlayerPage
import com.pullup.player.ui.screens.PlaylistEditorOverlay
import com.pullup.player.ui.screens.PlaylistOverlay
import com.pullup.player.ui.screens.ProfileScreen
import com.pullup.player.ui.screens.QueueScreen
import com.pullup.player.ui.screens.SearchScreen
import com.pullup.player.ui.screens.SongActionSheet
import com.pullup.player.ui.screens.TasteScreen
import com.pullup.player.ui.theme.Dims
import com.pullup.player.ui.theme.Motion
import com.pullup.player.ui.theme.PullTheme
import com.pullup.player.ui.theme.Typo
import com.pullup.player.ui.theme.pullShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * 界面根与导航外壳，等价于 Godot 版 `scripts/ui/MainUI.gd`。
 *
 * 结构自上而下：
 * - `AmbientBackground` 常驻底层（播放页透明、要靠它透出环境光）；
 * - 4 个主页面互斥显示（首页 / 搜索 / 音乐库 / 设置）；
 * - 常驻迷你播放条 + 底部导航（播放页打开时两者隐藏）；
 * - 一摞整页浮层，后压前，返回键按叠放倒序逐层收。
 */
@Composable
fun PullUpRoot(app: AppContainer) {
    // 用 MutableState 对象而不是 `var page by`：外层是函数不是类，匿名 Shell 里写不了
    // `this@PullUpRoot.page`（函数名不是合法的 this 标签），而捕获这个 state 就没问题。
    val pageState = remember { mutableStateOf(Shell.PAGE_HOME) }
    var playerOverlaySerial by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val page = pageState.value
    val stack = remember { mutableStateListOf<Overlay>() }
    val closingOverlays = remember { mutableStateListOf<Overlay>() }
    var exitArmed by remember { mutableStateOf(false) }
    var exitHint by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var contentOrigin by remember { mutableStateOf(Offset.Zero) }
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    // 底部短提示（原版 `AddToQueue.gd:169-204 _show_toast()`）。
    // 每次弹都把 [toastSeq] 加一：同一条文案连点两次也能重新计时，
    // 因为 `LaunchedEffect` 的键变了会重启（对应原版「同屏只留一条，新的顶掉旧的」）。
    var toastText by remember { mutableStateOf("") }
    var toastAccent by remember { mutableStateOf(false) }
    var toastSeq by remember { mutableStateOf(0) }

    fun dismissOverlay(overlay: Overlay) {
        if (overlay !in stack) return
        if (overlay is Overlay.Lyrics) {
            // Lyrics owns an interruptible shared-cover transition and calls this only after it
            // has completed. External page changes still remove it immediately to avoid stacking
            // a second transition timeline around that specialized animation.
            stack.remove(overlay)
            closingOverlays.remove(overlay)
        } else if (overlay !in closingOverlays) {
            closingOverlays.add(overlay)
        }
    }

    fun clearOverlays() {
        stack.toList().forEach(::dismissOverlay)
    }

    // 启动初始化动画（原版 `scripts/ui/BootSplash.gd` + `main.gd:54` 的 `_should_show_boot()`）。
    // `shouldShow` 有副作用（置「本进程已播过」），所以必须包在 `remember` 里只求值一次，
    // 否则每次重组都会重新判定、把开关烧掉。
    val showBoot = remember { BootSplashState.shouldShow(app.preferences.bootAnimation()) }
    var bootDone by remember { mutableStateOf(!showBoot) }

    // 冷启动：把上次的队列与曲目恢复出来（**不自动播放**）。
    LaunchedEffect(Unit) { app.playback.restoreSession() }

    val shellImpl = remember(app) {
        object : Shell {
            override fun switchPage(target: Int, animate: Boolean) {
                clearOverlays()
                pageState.value = target
            }

            override fun goSearch() {
                clearOverlays()
                pageState.value = Shell.PAGE_SEARCH
            }

            override fun closeSearch() {
                pageState.value = Shell.PAGE_HOME
            }

            override fun openPlayer() {
                playerOverlaySerial++
                push(Overlay.Player(playerOverlaySerial, openSettingsInitially = false, openQualityInitially = false))
            }
            override fun openPlaybackSettings(openQuality: Boolean) {
                playerOverlaySerial++
                push(
                    Overlay.Player(
                        playerOverlaySerial,
                        openSettingsInitially = !openQuality,
                        openQualityInitially = openQuality,
                    ),
                )
            }
            override fun closePlayer() = popTo { it is Overlay.Player }

            override fun openArtist(song: Track) = push(Overlay.Artist(song))
            override fun closeArtist() = popTo { it is Overlay.Artist }

            override fun openAlbum(album: com.pullup.player.data.Album) = push(Overlay.Album(album))
            override fun closeAlbum() = popTo { it is Overlay.Album }

            override fun openAppearance() = push(Overlay.Appearance)
            override fun openTaste() = push(Overlay.Taste)
            override fun openLyrics(coverRect: androidx.compose.ui.geometry.Rect?) =
                push(Overlay.Lyrics(coverRect?.translate(-contentOrigin)))

            override fun openPlaylist(id: String) {
                // 私密且本次会话未解锁 → 先要密码（原版 `_on_playlist_activated`）。
                popTo { it is Overlay.Password }
                if (app.playlists.needsPassword(id) && !app.playlists.isUnlocked(id)) {
                    push(Overlay.Password(id))
                } else {
                    push(Overlay.Playlist(id))
                }
            }

            override fun openEditor() = push(Overlay.Editor())
            override fun openEditorForSong(song: Track) = push(Overlay.Editor(song))
            override fun openQueue() = push(Overlay.Queue)
            override fun showSongActions(song: Track) = push(Overlay.Actions(song))
            override fun addToQueue(song: Track) {
                // 原版 `AddToQueue.gd:133-143 add()`：先拒没有接口 id 的本地曲目，
                // 再交给 `PlayerManager.add_to_queue()`，按返回值决定提示文案与颜色。
                val added = if (!song.hasRemoteIdentity) {
                    false
                } else {
                    app.playback.addToQueue(song)
                }
                val local = !song.hasRemoteIdentity
                showToast(
                    text = when {
                        local -> "本地歌曲加不进去"
                        added -> "已加入播放列表"
                        else -> "播放列表里已经有了"
                    },
                    accent = added,
                )
            }

            override fun showToast(text: String, accent: Boolean) {
                toastText = text
                toastAccent = accent
                toastSeq++
            }
            override fun openEaten() = push(Overlay.Eaten)

            override fun openUrl(url: String) {
                openInBrowser(context, url)
            }

            override fun handleBack(): Boolean {
                if (stack.isNotEmpty()) {
                    val top = stack.last()
                    if (top !in closingOverlays) dismissOverlay(top)
                    return true
                }
                // 必须现读 pageState.value，不能读外层那个 `val page`：
                // 这个匿名对象是 remember(app) 出来的、只建一次，捕获的 `page` 会永远停在
                // 首次组合时的值（PAGE_HOME），于是「非首页 → 回首页」这一层永远不触发。
                if (pageState.value != Shell.PAGE_HOME) {
                    pageState.value = Shell.PAGE_HOME
                    return true
                }
                // 已在首页：两秒内再按一次才退出（DOUBLE_BACK_MS）。
                if (exitArmed) {
                    (context as? Activity)?.finish()
                    return true
                }
                exitArmed = true
                exitHint = true
                return true
            }

            private fun push(o: Overlay) {
                // 同类浮层只留最上面一张，避免连点堆出一摞。
                val replaced = stack.filter { it::class == o::class }
                stack.removeAll(replaced.toSet())
                closingOverlays.removeAll(replaced.toSet())
                stack.add(o)
            }

            private fun popTo(predicate: (Overlay) -> Boolean) {
                val i = stack.indexOfLast(predicate)
                if (i >= 0) dismissOverlay(stack[i])
            }
        }
    }

    LaunchedEffect(exitArmed, exitHint) {
        if (exitArmed) {
            delay(2000)
            exitArmed = false
        }
        if (exitHint) {
            delay(1200)
            exitHint = false
        }
    }

    // 提示浮层：1.6 秒后自己消失（原版 `TOAST_SECONDS := 1.6`，`AddToQueue.gd:30`）。
    LaunchedEffect(toastSeq) {
        if (toastSeq == 0) return@LaunchedEffect
        delay(1600)
        toastText = ""
    }

    BackHandler { shellImpl.handleBack() }

    CompositionLocalProvider(LocalShell provides shellImpl) {
        Box(Modifier.fillMaxSize()) {
            AmbientBackground(app)

            SafeContentHost(onOriginChanged = { contentOrigin = it }) {

                // ---- Tab 页 / 搜索页：按目的地与方向做可逆转场 ----
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) {
                        val pageAnimationDuration = PullTheme.state.animMillis(220)
                        AnimatedContent(
                            targetState = page,
                            transitionSpec = {
                                val forward = targetState >= initialState
                                val duration = pageAnimationDuration
                                val easing = FastOutSlowInEasing
                                val enterOffset: (Int) -> Int = { width -> if (forward) width / 5 else -width / 5 }
                                val exitOffset: (Int) -> Int = { width -> if (forward) -width / 10 else width / 10 }
                                (
                                    slideInHorizontally(tween(duration, easing = easing), initialOffsetX = enterOffset) +
                                        fadeIn(tween(duration, easing = easing))
                                    ) togetherWith (
                                    slideOutHorizontally(tween(duration, easing = easing), targetOffsetX = exitOffset) +
                                        fadeOut(tween(duration, easing = easing))
                                    )
                            },
                            label = "primaryDestination",
                            modifier = Modifier.fillMaxSize(),
                        ) { targetPage ->
                            when (targetPage) {
                                Shell.PAGE_SEARCH -> SearchScreen()
                                Shell.PAGE_LIBRARY -> LibraryScreen()
                                Shell.PAGE_SETTINGS -> ProfileScreen()
                                else -> HomeScreen()
                            }
                        }
                    }

                    val playerOpen = stack.any { it is Overlay.Player }
                    if (!playerOpen && !keyboardVisible) {
                        val track by app.playback.current.collectAsStateWithLifecycle()
                        val playWhenReady by app.playback.playWhenReady.collectAsStateWithLifecycle()
                        val position by app.playback.position.collectAsStateWithLifecycle()
                        val duration by app.playback.duration.collectAsStateWithLifecycle()
                        val loading by app.playback.loading.collectAsStateWithLifecycle()
                        val error by app.playback.error.collectAsStateWithLifecycle()

                        val subtitle = when {
                            error != null -> error.orEmpty()
                            loading -> "加载中…"
                            track != null -> track!!.artist
                            else -> "选一首歌开始播放"
                        }
                        Column(Modifier.fillMaxWidth().padding(horizontal = Dims.PAD_SCREEN.dp, vertical = 6.dp)) {
                            com.pullup.player.ui.components.PlayerBar(
                                title = track?.name ?: "未在播放",
                                subtitle = subtitle,
                                cover = track?.cover.orEmpty(),
                                playing = playWhenReady && error == null,
                                progress = if (duration > 0) position.toFloat() / duration.toFloat() else 0f,
                                onClick = { shellImpl.openPlayer() },
                                onPrev = { app.playback.playPrevious() },
                                onToggle = { app.playback.togglePlayPause() },
                                onNext = { app.playback.playNext() },
                            )
                        }
                        PullNavBar(current = page) { shellImpl.switchPage(it) }
                    }
                }

                // ---- 整页浮层（后压前；关闭动画结束后才真正移出导航栈）----
                stack.forEach { overlay ->
                    key(overlay) {
                    val isVisible = overlay !in closingOverlays
                    val closeWhenFinished: () -> Unit = {
                        stack.remove(overlay)
                        closingOverlays.remove(overlay)
                        Unit
                    }
                    when (overlay) {
                        // LyricsScreen owns the single interruptible cover/backdrop transition.
                        // Wrapping it in FullOverlay would add a competing fade/slide timeline.
                        is Overlay.Lyrics -> LyricsScreen(
                            coverRect = overlay.coverRect,
                            onClose = closeWhenFinished,
                        )
                        is Overlay.Taste -> FullOverlay(visible = isVisible, onDismissed = closeWhenFinished) { TasteScreen() }
                        is Overlay.Appearance -> FullOverlay(visible = isVisible, onDismissed = closeWhenFinished) { AppearanceScreen() }
                        is Overlay.Album -> FullOverlay(visible = isVisible, onDismissed = closeWhenFinished) { AlbumScreen(album = overlay.album) }
                        is Overlay.Actions -> {
                            // 操作面板是底部弹层：点遮罩关掉，不参与整页淡入。
                            FullOverlay(visible = isVisible, onDismissed = closeWhenFinished) {
                                SongActionSheet(song = overlay.song, onDismiss = { dismissOverlay(overlay) })
                            }
                        }
                        is Overlay.Artist -> FullOverlay(visible = isVisible, onDismissed = closeWhenFinished) { ArtistScreen(song = overlay.song) }
                        is Overlay.Player -> {
                            // 播放页打开时透明盖住壳层，靠 AmbientBackground 透出环境光。
                            FullOverlay(visible = isVisible, onDismissed = closeWhenFinished) {
                                androidx.compose.runtime.key(overlay.serial) {
                                    PlayerPage(
                                        onClose = { shellImpl.closePlayer() },
                                        openSettingsInitially = overlay.openSettingsInitially,
                                        openQualityInitially = overlay.openQualityInitially,
                                    )
                                }
                            }
                        }
                        is Overlay.Playlist -> FullOverlay(visible = isVisible, onDismissed = closeWhenFinished) { PlaylistOverlay(playlistId = overlay.id) }
                        is Overlay.Editor -> FullOverlay(visible = isVisible, onDismissed = closeWhenFinished) {
                            PlaylistEditorOverlay(onCreated = { id ->
                                overlay.song?.let { song ->
                                    val added = app.playlists.addSong(id, song)
                                    shellImpl.showToast(
                                        if (added) "已创建歌单并添加歌曲" else app.playlists.lastError,
                                        accent = added,
                                    )
                                }
                            })
                        }
                        is Overlay.Queue -> FullOverlay(visible = isVisible, onDismissed = closeWhenFinished) {
                            QueueScreen(onClose = { dismissOverlay(overlay) })
                        }
                        is Overlay.Password -> FullOverlay(visible = isVisible, onDismissed = closeWhenFinished) {
                            PasswordOverlay(
                                playlistId = overlay.id,
                                onUnlocked = {
                                    dismissOverlay(overlay)
                                    stack.add(Overlay.Playlist(overlay.id))
                                },
                                onClose = { dismissOverlay(overlay) },
                            )
                        }
                        is Overlay.Eaten -> FullOverlay(visible = isVisible, onDismissed = closeWhenFinished) {
                            EatenScreen(onClose = { dismissOverlay(overlay) })
                        }
                    }
                    }
                }

                // ---- 退出提示胶囊 ----
                androidx.compose.animation.AnimatedVisibility(
                    visible = exitHint,
                    enter = fadeIn(tween(PullTheme.state.animMillis(160))),
                    exit = fadeOut(tween(PullTheme.state.animMillis(200))),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 160.dp),
                ) {
                    Text(
                        text = "再按一次返回键退出",
                        color = PullTheme.colors.text,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .clip(pullShape(Dims.RADIUS_PILL))
                            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.72f))
                            .padding(horizontal = 22.dp, vertical = 12.dp),
                    )
                }

                // ---- 加入播放列表的短提示（原版 `AddToQueue.gd:169-204 _show_toast()`）----
                // 贴底居中：`TOAST_BOTTOM := 420.0` px = 168dp（抬到底部导航与迷你播放条之上），
                // 高 `TOAST_HEIGHT := 104.0` px = 41.6dp，圆角用 RADIUS_SMALL（原版
                // `AppTheme.panel_box(SURFACE, RADIUS_SMALL, 26)`，**不是胶囊** —— 胶囊只留给播放键）。
                androidx.compose.animation.AnimatedVisibility(
                    visible = toastText.isNotEmpty(),
                    enter = fadeIn(tween(PullTheme.state.animMillis(200))),
                    exit = fadeOut(tween(PullTheme.state.animMillis(200))),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 168.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 41.6.dp)
                            .clip(pullShape(Dims.RADIUS_SMALL))
                            .background(PullTheme.colors.surface)
                            .padding(horizontal = 10.4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = toastText,
                            color = if (toastAccent) PullTheme.colors.accentHi else PullTheme.colors.textDim,
                            fontSize = Typo.SUB.sp,
                        )
                    }
                }

            }

            // ---- 启动动画层（压在最上面，播完自毁）----
            if (!bootDone) {
                BootSplash(onDone = { bootDone = true })
            }
        }
    }
}

/** 背景继续铺满窗口，交互内容避开系统栏、刘海和软键盘，并消费已使用的 inset。 */
@Composable
internal fun SafeContentHost(
    modifier: Modifier = Modifier,
    insets: WindowInsets = WindowInsets.safeDrawing,
    onOriginChanged: (Offset) -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier
            .fillMaxSize()
            .windowInsetsPadding(insets)
            .onGloballyPositioned { onOriginChanged(it.positionInWindow()) }
            .clipToBounds(),
        content = content,
    )
}

/**
 * 整页浮层：淡入 + 轻微上滑。
 *
 * 页面收到返回请求时先把 [visible] 改为 false；这里等出场动画结束后才调用 [onDismissed]，
 * 由根导航移除这一层，避免 Compose 在动画开始前就把整个页面从组合树删掉。
 */
@Composable
private fun FullOverlay(
    visible: Boolean,
    onDismissed: () -> Unit,
    content: @Composable () -> Unit,
) {
    val visibility = remember { MutableTransitionState(false) }
    LaunchedEffect(visible) {
        visibility.targetState = visible
        if (!visible) {
            snapshotFlow { visibility.isIdle && !visibility.currentState && !visibility.targetState }
                .first { it }
            onDismissed()
        }
    }
    androidx.compose.animation.AnimatedVisibility(
        visibleState = visibility,
        enter = fadeIn(tween(PullTheme.state.animMillis(260), easing = FastOutSlowInEasing)) +
            slideInVertically(tween(PullTheme.state.animMillis(260), easing = FastOutSlowInEasing)) { it / 22 },
        exit = fadeOut(tween(PullTheme.state.animMillis(180), easing = FastOutSlowInEasing)) +
            slideOutVertically(tween(PullTheme.state.animMillis(180), easing = FastOutSlowInEasing)) { it / 26 },
        modifier = Modifier.fillMaxSize(),
    ) { content() }
}

/** 浮层种类。整页浮层共用一种进出场，操作面板另算。 */
private sealed interface Overlay {
    /**
     * 歌词页。[coverRect] = 播放页大封面的窗口矩形，用来做「封面自己移上去」的补间
     * （原版 `LyricsScreen.gd:190-218`）。null = 直接落位不飞入。
     */
    data class Lyrics(val coverRect: androidx.compose.ui.geometry.Rect?) : Overlay
    data object Taste : Overlay
    data object Appearance : Overlay
    data class Player(val serial: Int, val openSettingsInitially: Boolean, val openQualityInitially: Boolean) : Overlay
    data class Editor(val song: Track? = null) : Overlay
    /** 播放队列页（原版 `QueueScreen.gd`）。 */
    data object Queue : Overlay
    data object Eaten : Overlay
    data class Artist(val song: Track) : Overlay
    // 名字与 `data.Album` 同名，这里必须写全限定类型，否则嵌套类会自指成死循环类型。
    data class Album(val album: com.pullup.player.data.Album) : Overlay
    data class Actions(val song: Track) : Overlay
    data class Playlist(val id: String) : Overlay
    data class Password(val id: String) : Overlay
}

/** 保留：退出提示与浮层淡出都用它算出真实时长。 */
internal fun overlayInMs(motionScale: Float): Int = (Motion.ANIM_VIEW_IN / motionScale * 1000f).toInt().coerceAtLeast(1)

/**
 * 用系统浏览器打开链接。
 *
 * 原版靠 `OS.shell_open()`；Android 侧没有等价物，必须显式发 Intent。加
 * `FLAG_ACTIVITY_NEW_TASK` 是因为这里的 Context 未必是 Activity。
 * 没有浏览器时 `startActivity` 会抛 [android.content.ActivityNotFoundException]，
 * 这是概率极低但真实存在的路径 —— 吞掉比崩掉好。
 */
private fun openInBrowser(context: android.content.Context, url: String) {
    runCatching {
        val intent = android.content.Intent(
            android.content.Intent.ACTION_VIEW,
            android.net.Uri.parse(url),
        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
