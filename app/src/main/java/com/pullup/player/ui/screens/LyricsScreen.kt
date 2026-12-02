package com.pullup.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pullup.player.data.LyricLine
import com.pullup.player.data.LyricsParser
import com.pullup.player.data.Track
import com.pullup.player.ui.LocalApp
import com.pullup.player.ui.components.Cover
import com.pullup.player.ui.theme.Dims
import com.pullup.player.ui.theme.LocalPullTheme
import com.pullup.player.ui.theme.PullTheme
import com.pullup.player.ui.theme.Typo
import com.pullup.player.ui.theme.pullShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Lyrics page entry point. The player remains composed below it for the whole transition. */
@Composable
fun LyricsScreen(
    coverRect: Rect? = null,
    onClose: () -> Unit = {},
) {
    val app = LocalApp.current
    val track by app.playback.current.collectAsStateWithLifecycle()
    val position by app.playback.position.collectAsStateWithLifecycle()

    LyricsScreenContent(
        track = track,
        positionMs = position,
        coverRect = coverRect,
        onClose = onClose,
        onSeek = app.playback::seek,
        loadLyrics = app.api::getLyric,
    )
}

/** Internal seam lets UI tests exercise real lyrics and transitions without a network/player. */
@Composable
internal fun LyricsScreenContent(
    track: Track?,
    positionMs: Long,
    coverRect: Rect?,
    onClose: () -> Unit,
    onSeek: (Long) -> Unit,
    loadLyrics: suspend (Track) -> Result<Pair<String, String>>,
) {
    val c = PullTheme.colors
    val theme = LocalPullTheme.current
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val currentOnClose by rememberUpdatedState(onClose)
    val songKey = track?.playbackKey.orEmpty()

    var lines by remember { mutableStateOf<List<LyricLine>>(emptyList()) }
    var translations by remember { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var browsing by remember { mutableStateOf(false) }
    var browseTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(songKey) {
        lines = emptyList()
        translations = emptyList()
        val current = track
        if (current == null) {
            loading = false
            return@LaunchedEffect
        }

        loading = true
        loadLyrics(current).fold(
            onSuccess = { payload ->
                val main = LyricsParser.parse(payload.first)
                lines = main
                translations = alignTranslations(main, LyricsParser.parse(payload.second))
            },
            onFailure = {
                lines = emptyList()
                translations = emptyList()
            },
        )
        loading = false
    }

    val positionSeconds = positionMs / 1000f
    val currentIndex = LyricsParser.lineAt(lines, positionSeconds)

    // One progress value drives the cover, backdrop, header and lyric viewport. Starting a close
    // while entering cancels/reverses the same Animatable instead of racing a second exit timeline.
    val startRect = remember(coverRect) {
        coverRect?.takeIf { it.width > 1f && it.height > 1f }
    }
    val progress = remember { Animatable(0f) }
    var rootCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var destinationRect by remember { mutableStateOf<Rect?>(null) }
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        // Wait for layout once, then animate from a stable destination. Keying this effect to the
        // measured Rect can continually cancel/restart the entrance while the parent is laying out.
        snapshotFlow { destinationRect }.filterNotNull().first()
        if (closing) return@LaunchedEffect
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = theme.anim(0.42f),
                easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f),
            ),
        )
    }

    val closeLyrics = {
        if (!closing) {
            closing = true
            scope.launch {
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        durationMillis = theme.anim(0.36f),
                        easing = CubicBezierEasing(0.65f, 0f, 0.35f, 1f),
                    ),
                )
                currentOnClose()
            }
        }
    }

    // Back gestures and the animated cover both go through closeLyrics and share the same timeline.
    BackHandler(enabled = true, onBack = closeLyrics)

    val coverSize = 60.dp
    val destination = destinationRect
    val frame = if (destination != null && startRect != null) {
        val fraction = progress.value
        Rect(
            left = androidx.compose.ui.util.lerp(startRect.left, destination.left, fraction),
            top = androidx.compose.ui.util.lerp(startRect.top, destination.top, fraction),
            right = androidx.compose.ui.util.lerp(startRect.right, destination.right, fraction),
            bottom = androidx.compose.ui.util.lerp(startRect.bottom, destination.bottom, fraction),
        )
    } else {
        destination
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("lyrics-root")
            .onGloballyPositioned { rootCoordinates = it },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(c.bg.copy(alpha = 0.94f * progress.value)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Dims.PAD_SCREEN.dp, vertical = 16.dp)
                    .heightIn(min = 72.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // This empty slot establishes the responsive destination; the moving cover is drawn
                // once above the layout and measured in this same root coordinate space.
                Box(
                    modifier = Modifier
                        .size(coverSize)
                        .testTag("lyrics-cover-target")
                        .onGloballyPositioned { coordinates ->
                            val root = rootCoordinates
                            if (root != null) {
                                destinationRect = root.localRectOf(coordinates)
                            }
                        },
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer { alpha = progress.value },
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = track?.name ?: "未在播放",
                        color = c.text,
                        style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track?.artist.orEmpty(),
                        color = c.textDim,
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("lyrics-content")
                    .graphicsLayer { alpha = progress.value }
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.any { it.pressed }) {
                                    browsing = true
                                    browseTick++
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (lines.isEmpty()) {
                    LyricsEmptyState(
                        title = if (loading) "歌词加载中" else "暂无歌词",
                        hint = if (loading) "正在取这份歌词" else "这首歌没有提供歌词",
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = Dims.PAD_SCREEN.dp)
                            .testTag("lyrics-list"),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(lines) { index, line ->
                            LyricRow(
                                line = line,
                                translation = translations.getOrElse(index) { "" },
                                active = index == currentIndex,
                                onClick = {
                                    browsing = false
                                    onSeek((line.time * 1000f).toLong())
                                },
                            )
                        }
                    }
                }
            }
        }

        if (frame != null) {
            val imageAlpha = if (startRect == null) progress.value else 1f
            Box(
                modifier = Modifier
                    .offset { IntOffset(frame.left.roundToInt(), frame.top.roundToInt()) }
                    .size(with(density) { frame.width.toDp() }, with(density) { frame.height.toDp() })
                    .zIndex(1f)
                    .graphicsLayer { alpha = imageAlpha }
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClickLabel = "返回播放页", onClick = closeLyrics)
                    .semantics { contentDescription = "返回播放页" }
                    .testTag("lyrics-cover"),
            ) {
                Cover(url = track?.cover.orEmpty(), size = with(density) { frame.width.toDp().value }, corner = 12)
            }
        }
    }

    LaunchedEffect(browsing, browseTick, currentIndex, lines.size) {
        if (browsing) {
            delay(FOLLOW_IDLE_MS)
            browsing = false
        } else if (currentIndex in lines.indices && listState.layoutInfo.totalItemsCount > 0) {
            val viewport = listState.layoutInfo.viewportSize.height
            listState.animateScrollToItem(currentIndex, -(viewport * 0.4f).roundToInt())
        }
    }
}

private fun LayoutCoordinates.localRectOf(other: LayoutCoordinates): Rect {
    val topLeft = localPositionOf(other, Offset.Zero)
    val bottomRight = localPositionOf(other, Offset(other.size.width.toFloat(), other.size.height.toFloat()))
    return Rect(topLeft, bottomRight)
}

@Composable
private fun LyricsEmptyState(title: String, hint: String, modifier: Modifier = Modifier) {
    val c = PullTheme.colors
    Column(
        modifier = modifier.testTag("lyrics-empty-state"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(pullShape(Dims.RADIUS_SMALL))
                .background(c.surface),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "♪", color = c.accent, fontSize = Typo.TITLE.sp)
        }
        Text(text = title, color = c.text, style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
        Text(text = hint, color = c.textDim, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun LyricRow(
    line: LyricLine,
    translation: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val c = PullTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(Dims.RADIUS_SMALL.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag("lyric-row-${line.time}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = line.text,
            color = if (active) c.accentHi else c.textDim,
            style = if (active) androidx.compose.material3.MaterialTheme.typography.titleMedium
            else androidx.compose.material3.MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        if (translation.isNotEmpty()) {
            Text(
                text = translation,
                color = c.textDim.copy(alpha = 0.8f),
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun alignTranslations(main: List<LyricLine>, translated: List<LyricLine>): List<String> {
    if (translated.isEmpty()) return List(main.size) { "" }
    val out = ArrayList<String>(main.size)
    var cursor = 0
    main.forEach { line ->
        var best = ""
        var bestGap = 0.31f
        while (cursor < translated.size && translated[cursor].time < line.time - 0.3f) cursor++
        var index = cursor
        while (index < translated.size && translated[index].time <= line.time + 0.3f) {
            val gap = abs(translated[index].time - line.time)
            if (gap < bestGap) {
                bestGap = gap
                best = translated[index].text
            }
            index++
        }
        out += best
    }
    return out
}

private const val FOLLOW_IDLE_MS = 2700L
