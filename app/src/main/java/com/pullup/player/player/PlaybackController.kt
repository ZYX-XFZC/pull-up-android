package com.pullup.player.player

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import com.pullup.player.data.History
import com.pullup.player.data.MusicApi
import com.pullup.player.data.Preferences
import com.pullup.player.data.Quality
import com.pullup.player.data.TextGuard
import com.pullup.player.data.Track
import com.pullup.player.data.UrlResult
import com.pullup.player.data.toJson
import com.pullup.player.data.trackFromJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 播放引擎，移植自 Godot 版 scripts/PlayerManager.gd，底层换成 Media3 ExoPlayer。
 *
 * 关键差异（有意为之）：
 * - **播放地址解析放进 ResolvingDataSource**。Godot 版是「先异步取 url 再下载」，Kotlin 侧改成
 *   「媒体项用伪协议 `pullup://song/<id>`，真正要读流时才解析成真实地址」，于是自动切下一首、
 *   预取、重试全都白送，不必自己写一套下载管线。解析在那个 loading 线程上同步跑，不卡主线程。
 * - **播放模式直接映射 ExoPlayer**：列表循环 → REPEAT_MODE_ALL；单曲循环 → REPEAT_MODE_ONE；
 *   单次播放 → 用 `pauseAtEndOfMediaItems` 播完即停（配合重复次数递减）。
 * - 磁盘缓存用 Media3 的 SimpleCache（200MiB，LRU），对应原版 user://audio_cache。
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackController(
    context: Context,
    private val api: MusicApi,
    private val prefs: Preferences,
    private val history: History,
    mediaSourceFactory: MediaSource.Factory? = null,
) {

    companion object {
        const val LIST_LOOP = 0
        const val SINGLE_LOOP = 1
        const val ONCE = 2

        /** 会话最多存 60 首。 */
        const val SESSION_MAX_SONGS = 60

        const val CACHE_MAX_BYTES = 200L * 1024L * 1024L

        /** 位置上报间隔，原版 POSITION_EMIT_INTERVAL = 0.1s。 */
        private const val TICK_MS = 250L

        const val PSEUDO_SCHEME = "pullup"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * 本地曲目真实时长回填钩子（文件名 → 秒）。本地文件在扫描时读不出时长，
     * 列表会一直显示 0:00；播放器探测到之后从这里回灌给 LocalLibrary。
     * 用回调而不是直接持有 LocalLibrary，免得播放引擎反向依赖曲库。
     */
    var onLocalDurationResolved: ((fileName: String, seconds: Float) -> Unit)? = null

    /** 已经回填过的文件名，避免每 250ms 重复写盘。 */
    private val reportedDurations = mutableSetOf<String>()

    private val okHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val cache = SimpleCache(
        File(context.applicationContext.filesDir, "audio_cache"),
        LeastRecentlyUsedCacheEvictor(CACHE_MAX_BYTES),
    )

    /** 播放标识 → Track；本地文件按路径区分，兼容旧会话里重复的负 id。 */
    @Volatile
    private var tracksByKey: Map<String, Track> = emptyMap()

    @Volatile
    private var currentSourceUri: Uri? = null

    /** 预取也可能先完成解析，转到该媒体项时恢复它实际打开的档位。 */
    private val resolvedQualities = ConcurrentHashMap<Uri, String>()

    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(mediaSourceFactory ?: DefaultMediaSourceFactory(buildDataSourceFactory(context)))
        .setHandleAudioBecomingNoisy(true)
        // 接管音频焦点：来电、别的 App 出声时自动压低/暂停，放开后自动恢复（原版没有，属于补齐）。
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .setUsage(C.USAGE_MEDIA)
                .build(),
            /* handleAudioFocus = */ true,
        )
        // 息屏继续播：持一个网络唤醒锁，避免锁屏后流被切断。
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()

    // ---- 对外状态 ----------------------------------------------------------

    private val _queue = MutableStateFlow<List<Track>>(emptyList())
    val queue: StateFlow<List<Track>> = _queue.asStateFlow()

    private val _current = MutableStateFlow<Track?>(null)
    val current: StateFlow<Track?> = _current.asStateFlow()

    private val _currentQueueIndex = MutableStateFlow(-1)
    val currentQueueIndex: StateFlow<Int> = _currentQueueIndex.asStateFlow()

    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    private val _playWhenReady = MutableStateFlow(false)
    val playWhenReady: StateFlow<Boolean> = _playWhenReady.asStateFlow()

    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position.asStateFlow()

    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> = _duration.asStateFlow()

    private val _playMode = MutableStateFlow(prefs.playMode())
    val playMode: StateFlow<Int> = _playMode.asStateFlow()

    private val _shuffle = MutableStateFlow(prefs.shuffle())
    val shuffle: StateFlow<Boolean> = _shuffle.asStateFlow()

    private val _repeatCount = MutableStateFlow(prefs.repeatCount())
    val repeatCount: StateFlow<Int> = _repeatCount.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _speed = MutableStateFlow(prefs.speed())
    val speed: StateFlow<Float> = _speed.asStateFlow()

    private val _sleepLeft = MutableStateFlow(0)
    val sleepLeft: StateFlow<Int> = _sleepLeft.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)

    /** 播放失败原因（中文，可直接上屏）；读取后自动清掉。 */
    val error: StateFlow<String?> = _error.asStateFlow()

    /**
     * **服务端实际下发的音质档位**（`standard`/`higher`/`exhigh`…），取自解析回包的 `level` 字段。
     *
     * 它常常低于用户选的档位：实测请求 `lossless`/`hires`/`jyeffect`/`sky`/`jymaster` 时，
     * 服务端一律静默降级回 `exhigh`（无版权凭证）。播放页据此显示**真实**档位，
     * 而不是把用户选的那一档当成已生效 —— 这是用户 m01767 要的「有实际功能」的核心。
     */
    private val _servedQuality = MutableStateFlow("")
    val servedQuality: StateFlow<String> = _servedQuality.asStateFlow()

    /** 一次性失败重试用尽后置位，界面可消费。 */
    fun consumeError() {
        _error.value = null
    }

    private var playsLeft = 1
    private var fallbackTried = false
    private var sleepJob: Job? = null
    private var tickJob: Job? = null
    private var retryJob: Job? = null
    private var playbackGeneration = 0L
    @Volatile
    private var retryQuality: Pair<String, String>? = null
    private val sessionFile = File(context.applicationContext.filesDir, "play_session.json")

    // ---- 初始化 ------------------------------------------------------------

    init {
        // ★ 恢复会话前的 shuffle 状态到 ExoPlayer
        player.shuffleModeEnabled = _shuffle.value
        player.playbackParameters = PlaybackParameters(_speed.value, _speed.value)
        syncPlayModeToPlayer()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _playing.value = isPlaying
                if (isPlaying) startTicker() else stopTicker()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                _playWhenReady.value = playWhenReady
                if (!playWhenReady) cancelPendingRetry()
            }

            override fun onEvents(player: Player, events: Player.Events) {
                updatePlaybackState()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val track = mediaItem?.mediaId?.let { tracksByKey[it] }
                currentSourceUri = mediaItem?.localConfiguration?.uri
                if (track?.playbackKey != _current.value?.playbackKey || reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) {
                    cancelPendingRetry()
                    fallbackTried = false
                    _error.value = null
                    _position.value = 0L
                    _duration.value = 0L
                }
                if (track != null) {
                    _current.value = track
                    // 使用当前媒体源的解析结果；没有结果时不沿用上一首的档位。
                    _servedQuality.value = currentSourceUri?.let { resolvedQualities[it] }.orEmpty()
                    // 真的开始播了才进历史 —— 下载失败/格式不支持永远不进。
                    history.record(track)
                }
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    _position.value = 0L
                    fallbackTried = false
                    if (_playMode.value == ONCE && playsLeft > 1) {
                        playsLeft--
                        // 还在「单次重复」区间内，把当前曲再放一遍。
                        player.repeatMode = Player.REPEAT_MODE_ONE
                    } else if (_playMode.value == ONCE) {
                        player.pauseAtEndOfMediaItems = true
                        player.repeatMode = Player.REPEAT_MODE_OFF
                    }
                }
                saveSession()
            }

            override fun onPlayerError(error: PlaybackException) {
                onPlaybackError(error)
            }
        })
    }

    // ---- 地址解析 ----------------------------------------------------------

    private fun buildDataSourceFactory(context: Context): DataSource.Factory {
        val upstream = OkHttpDataSource.Factory(okHttp)
        val cached = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        val remote = ResolvingDataSource.Factory(cached) { spec: DataSpec ->
            val uri = spec.uri
            if (uri.scheme != PSEUDO_SCHEME) {
                spec
            } else {
                val routeKey = uri.getQueryParameter("key")
                    ?.takeIf { it.isNotBlank() }
                    ?: uri.lastPathSegment.orEmpty()
                val track = tracksByKey[routeKey]
                val songId = track?.id ?: uri.lastPathSegment?.toLongOrNull() ?: 0L
                val known = track?.stream.orEmpty()
                val quality = retryQuality?.takeIf { it.first == track?.playbackKey }?.second ?: prefs.qualityKey()
                when (val r = runBlocking { api.getSongUrl(songId, quality, known, track) }) {
                    is UrlResult.Ok -> {
                        // 服务端实际下发的档位可能低于我们请求的档位（无版权歌曲一律降级），
                        // 如实记下来给播放页显示 —— 不能把用户选的档位当成已生效。
                        recordResolvedQuality(uri, r.served)
                        spec.buildUpon().setUri(r.url.toUri()).build()
                    }
                    is UrlResult.Fail -> throw IOException(r.error)
                }
            }
        }
        // file:// 由本地文件源读取；在线歌曲再进入地址解析与网络缓存。
        return DefaultDataSource.Factory(context, remote)
    }

    private fun recordResolvedQuality(uri: Uri, served: String) {
        resolvedQualities[uri] = served
        // 媒体转场也在主线程处理，检查与回写不能被切歌插入。
        scope.launch {
            if (currentSourceUri == uri) _servedQuality.value = served
        }
    }

    private fun Track.toMediaItem(generation: Long = 0L): MediaItem {
        val uri: Uri = if (local && path.isNotEmpty()) {
            File(path).toUri()
        } else {
            "$PSEUDO_SCHEME://song/$id?key=${Uri.encode(playbackKey)}&generation=$generation".toUri()
        }
        val meta = MediaMetadata.Builder()
            .setTitle(name)
            .setArtist(artist)
            .setAlbumTitle(album)
            .apply { if (cover.isNotBlank()) setArtworkUri(cover.toUri()) }
            .build()
        return MediaItem.Builder()
            .setMediaId(playbackKey)
            .setUri(uri)
            .setMediaMetadata(meta)
            .build()
    }

    // ---- 队列 --------------------------------------------------------------

    /**
     * 播一首歌。[list] 是「当前屏幕上看得见的那一份列表」，它同时就是播放队列；
     * 传空数组则退化成单曲队列（与 Godot 版一致）。
     */
    fun playSong(song: Track, list: List<Track> = emptyList()) {
        if (song.id == 0L && song.name.isBlank() && !song.local) return
        var effective: List<Track> = list
        var index: Int
        if (list.isEmpty()) {
            effective = listOf(song)
            index = 0
        } else {
            effective = list
            index = list.indexOfFirst { it.playbackKey == song.playbackKey }
            if (index < 0) {
                effective = listOf(song)
                index = 0
            }
        }
        setQueue(effective, index, autoplay = true)
    }

    fun playAtIndex(index: Int) {
        val q = _queue.value
        if (index !in q.indices) return
        beginPlaybackRequest()
        player.seekTo(index, 0L)
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.playWhenReady = true
        _current.value = q[index]
    }

    /** 下一首。开了随机就交给 ExoPlayer 的 shuffle 顺序。 */
    fun playNext() {
        if (_queue.value.isEmpty()) return
        beginPlaybackRequest()
        player.seekToNextMediaItem()
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.playWhenReady = true
    }

    /**
     * 上一首。**始终按顺序回退并环绕**，随机模式下也一样 —— 与 Godot 版口径一致。
     */
    fun playPrevious() {
        val q = _queue.value
        if (q.isEmpty()) return
        val idx = currentIndex()
        if (idx < 0) return
        beginPlaybackRequest()
        val prev = if (idx - 1 < 0) q.lastIndex else idx - 1
        player.seekTo(prev, 0L)
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.playWhenReady = true
    }

    /** 插到当前曲之后（不立刻播放）。 */
    fun playAfterCurrent(song: Track) {
        val q = _queue.value.toMutableList()
        val idx = currentIndex()
        if (q.isEmpty() || idx < 0) {
            playSong(song, listOf(song))
            return
        }
        val at = (idx + 1).coerceAtMost(q.size)
        q.add(at, song)
        _queue.value = q
        tracksByKey = tracksByKey + (song.playbackKey to song)
        player.addMediaItem(at, song.toMediaItem(generation = playbackGeneration))
    }

    fun setQueue(list: List<Track>, index: Int, autoplay: Boolean) {
        if (list.isEmpty()) {
            clearQueue()
            return
        }
        beginPlaybackRequest()
        resolvedQualities.clear()
        val selectedIndex = index.coerceIn(list.indices)
        _queue.value = list
        tracksByKey = list.associateBy { it.playbackKey }
        _current.value = list[selectedIndex]
        _position.value = 0L
        _duration.value = 0L
        player.playWhenReady = autoplay
        val items = list.map { it.toMediaItem(generation = playbackGeneration) }
        currentSourceUri = items[selectedIndex].localConfiguration?.uri
        player.setMediaItems(items, selectedIndex, 0L)
        playsLeft = _repeatCount.value
        player.prepare()
        updatePlaybackState()
        saveSession()
    }

    private fun currentIndex(): Int {
        val key = _current.value?.playbackKey ?: return player.currentMediaItemIndex
        val playerIndex = player.currentMediaItemIndex
        if (_queue.value.getOrNull(playerIndex)?.playbackKey == key) return playerIndex
        val idx = _queue.value.indexOfFirst { it.playbackKey == key }
        return if (idx >= 0) idx else player.currentMediaItemIndex
    }

    /**
     * 把一首歌**追加到播放队列末尾**，**不打断当前播放**（`PlayerManager.gd:344 add_to_queue()`）。
     *
     * 与 [playSong] 的区别：`playSong()` 会**换掉整条队列**（列表页点歌就是那个语义），
     * 这里只往现有队列尾部添一首，当前这首继续播，轮到它时再按现在的播放模式走
     * （随机 / 单曲循环 / 列表循环 / 单次的走向一律交给 `_on_finished()` 的现成逻辑）。
     * 已经在队列里就不重复添加（本地歌曲按路径判重）。
     *
     * 返回 true ＝ 真的加进去了；false ＝ 队列里已经有了（或 [song] 是空的）。
     * 队列本来就是空的时候，这一首直接开播 —— 否则「加入队列」等于什么都没发生。
     */
    fun addToQueue(song: Track): Boolean {
        if (song.id == 0L && song.name.isBlank() && !song.local) return false
        val q = _queue.value
        if (q.isEmpty() || currentIndex() < 0) {
            playSong(song, listOf(song))
            return true
        }
        if (q.any { it.playbackKey == song.playbackKey }) return false
        _queue.value = q + song
        tracksByKey = tracksByKey + (song.playbackKey to song)
        player.addMediaItem(song.toMediaItem(generation = playbackGeneration))
        saveSession()
        return true
    }

    /** 当前播放队列的长度（`PlayerManager.gd:358 get_queue_size()`）。 */
    fun getQueueSize(): Int = _queue.value.size

    /**
     * 从队列里删掉第 [index] 首（队列页的「×」）。`PlayerManager.gd:371 remove_from_queue()`。
     *
     * 返回 true ＝ 真删了。拒绝三种情况：
     *   * [index] 越界；
     *   * 队列只剩一首（删光了播放器就没东西可播，界面上的「清空」才是那个语义）；
     *   * 删的是**当前正在播的那首** —— 直接抽走会让当前下标指向别的歌而音频还在放旧歌，
     *     所以调用方要先跳走再删（队列页对当前行不显示「×」）。
     *
     * 删除点落在当前曲目**之前**时下标要跟着前移：这里不用手动算，
     * [currentIndex] 优先取播放器的实际位置，再按播放标识兜底。
     */
    fun removeFromQueue(index: Int): Boolean {
        val q = _queue.value
        if (index < 0 || index >= q.size) return false
        if (q.size <= 1) return false
        val playingIndex = currentIndex()
        if (index == playingIndex) return false
        val next = q.toMutableList()
        next.removeAt(index)
        _queue.value = next
        player.removeMediaItem(index)
        // ExoPlayer publishes the shifted index asynchronously. Update the
        // Compose state immediately so the row protection follows the same
        // current occurrence during the recomposition in between.
        _currentQueueIndex.value = if (index < playingIndex) playingIndex - 1 else playingIndex
        saveSession()
        return true
    }

    /**
     * 清空整条队列并停止播放（队列页的「清空」）。`PlayerManager.gd:389 clear_queue()`。
     *
     * 不做成「逐首删」：那样最后一首永远删不掉（[removeFromQueue] 拒绝清空），
     * 这里直接把队列与当前曲目一起归零，播放器停掉。
     */
    fun clearQueue() {
        beginPlaybackRequest()
        if (_queue.value.isEmpty() && _current.value == null) return
        _queue.value = emptyList()
        tracksByKey = emptyMap()
        resolvedQualities.clear()
        currentSourceUri = null
        player.clearMediaItems()
        _current.value = null
        _duration.value = 0L
        _servedQuality.value = ""
        stop()
        saveSession()
    }

    // ---- 传输控制 ----------------------------------------------------------

    /**
     * 播放/暂停。三态逻辑照搬原版（原注释记录过一个「恢复播放却从头开始」的真实 bug）：
     * 暂停中 → 继续；播放中 → 暂停；有流但停了 → **从原位置**继续；什么都没有 → 起当前曲。
     */
    fun togglePlayPause() {
        if (_current.value == null) return
        when {
            retryJob?.isActive == true || (player.playWhenReady && player.playbackState != Player.STATE_IDLE) -> {
                cancelPendingRetry()
                player.pause()
            }
            player.playerError != null || player.playbackState == Player.STATE_IDLE -> retryCurrent()
            else -> {
                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                player.play()
            }
        }
        updatePlaybackState()
    }

    fun seek(positionMs: Long) {
        val dur = player.duration
        if (dur <= 0L) return
        player.seekTo(positionMs.coerceIn(0L, dur))
        _position.value = positionMs.coerceIn(0L, dur)
    }

    fun stop() {
        cancelPendingRetry()
        player.playWhenReady = false
        player.stop()
        _playing.value = false
        _position.value = 0L
        _loading.value = false
        _playWhenReady.value = false
    }

    fun startCurrent() {
        val song = _current.value ?: return
        val q = _queue.value.ifEmpty { listOf(song) }
        val idx = q.indexOfFirst { it.playbackKey == song.playbackKey }.coerceAtLeast(0)
        setQueue(q, idx, autoplay = true)
    }

    /** 切码率重解析当前曲，保住播放位置。 */
    fun reloadQuality() {
        val song = _current.value ?: return
        if (!song.hasRemoteIdentity) return
        val idx = player.currentMediaItemIndex
        if (idx !in 0 until player.mediaItemCount) return
        val resume = player.playWhenReady
        beginPlaybackRequest()
        val at = player.currentPosition
        api.invalidateSongUrl(song)
        // URI 必须变化，Media3 才会重建媒体源，而不是继续沿用已打开的旧音频流。
        val item = song.toMediaItem(generation = playbackGeneration)
        currentSourceUri = item.localConfiguration?.uri
        player.replaceMediaItem(idx, item)
        player.seekTo(idx, at)
        player.prepare()
        player.playWhenReady = resume
        updatePlaybackState()
    }

    fun setSpeed(value: Float) {
        val v = value.coerceIn(0.5f, 2f)
        _speed.value = v
        prefs.setSpeed(v)
        // 原版改速度同时变调（Godot pitch_scale）；Media3 设 speed=1 保持音高不变，
        // 这里显式用 speed 参数复现「变调」口径。
        player.playbackParameters = PlaybackParameters(v, v)
    }

    // ---- 播放模式 ----------------------------------------------------------

    fun setPlayMode(mode: Int) {
        if (mode !in 0..2 || mode == _playMode.value) return
        _playMode.value = mode
        prefs.setPlayMode(mode)     // ★ 落盘
        playsLeft = _repeatCount.value
        syncPlayModeToPlayer()
    }

    fun cyclePlayMode() = setPlayMode((_playMode.value + 1) % 3)

    fun setShuffle(enabled: Boolean) {
        if (enabled == _shuffle.value) return
        _shuffle.value = enabled
        prefs.setShuffle(enabled)   // ★ 落盘
        player.shuffleModeEnabled = enabled
    }

    fun toggleShuffle() = setShuffle(!_shuffle.value)

    fun setRepeatCount(count: Int) {
        val v = count.coerceIn(1, 99)
        _repeatCount.value = v
        prefs.setRepeatCount(v)     // ★ 落盘
        // 立刻生效到正在播的那首。
        playsLeft = v
    }

    private fun syncPlayModeToPlayer() {
        when (_playMode.value) {
            SINGLE_LOOP -> {
                player.repeatMode = Player.REPEAT_MODE_ONE
                player.pauseAtEndOfMediaItems = false
            }
            ONCE -> {
                player.repeatMode = if (playsLeft > 1) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                player.pauseAtEndOfMediaItems = playsLeft <= 1
            }
            else -> {
                player.repeatMode = Player.REPEAT_MODE_ALL
                player.pauseAtEndOfMediaItems = false
            }
        }
    }

    // ---- 睡眠定时 ----------------------------------------------------------

    fun startSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            _sleepLeft.value = 0
            return
        }
        _sleepLeft.value = minutes
        sleepJob = scope.launch {
            var left = minutes
            while (left > 0) {
                delay(60_000L)
                left--
                _sleepLeft.value = left
            }
            player.playWhenReady = false
        }
    }

    fun stopSleepTimer() = startSleepTimer(0)

    // ---- 位置上报 ----------------------------------------------------------

    private fun startTicker() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (true) {
                updatePlaybackState()
                delay(TICK_MS)
            }
        }
    }

    /**
     * 本地文件扫描时没有时长（列表显示 0:00），第一次播到它时把真实时长回灌给曲库。
     * 每首只回灌一次 —— 否则每 250ms 就会写一次盘。
     */
    private fun reportLocalDuration(durationMs: Long) {
        if (durationMs <= 0L) return
        val track = _current.value ?: return
        if (!track.local || track.path.isEmpty()) return
        val name = File(track.path).name
        if (!reportedDurations.add(name)) return
        onLocalDurationResolved?.invoke(name, durationMs / 1000f)
    }

    private fun stopTicker() {
        tickJob?.cancel()
        tickJob = null
    }

    private fun updatePlaybackState() {
        _currentQueueIndex.value = player.currentMediaItemIndex.takeIf { it in 0 until player.mediaItemCount } ?: -1
        _playing.value = player.isPlaying
        _playWhenReady.value = player.playWhenReady
        _loading.value = retryJob?.isActive == true || player.playbackState == Player.STATE_BUFFERING
        _position.value = player.currentPosition.coerceAtLeast(0L)
        val d = player.duration
        _duration.value = if (d == C.TIME_UNSET || d < 0L) 0L else d
        if (player.playbackState == Player.STATE_READY) {
            _error.value = null
            reportLocalDuration(_duration.value)
        }
    }

    private fun cancelPendingRetry() {
        playbackGeneration++
        retryJob?.cancel()
        retryJob = null
        retryQuality = null
        _loading.value = player.playbackState == Player.STATE_BUFFERING
    }

    private fun beginPlaybackRequest() {
        cancelPendingRetry()
        fallbackTried = false
        _error.value = null
        _servedQuality.value = ""
    }

    /** 重新准备当前媒体项，保留队列和进度。 */
    fun retryCurrent() {
        val song = _current.value ?: return
        if (player.currentMediaItem?.mediaId != song.playbackKey) return
        beginPlaybackRequest()
        if (!song.local) api.invalidateSongUrl(song)
        player.prepare()
        player.playWhenReady = true
        updatePlaybackState()
    }

    // ---- 失败与重试 --------------------------------------------------------

    private fun onPlaybackError(e: PlaybackException) {
        val reason = when (e.errorCode) {
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "无法读取本地文件"
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            -> "音频下载失败"
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            -> "不支持的音频格式"
            else -> "音频下载失败"
        }
        val song = _current.value
        if (song != null && song.hasRemoteIdentity && !fallbackTried && player.playWhenReady) {
            cancelPendingRetry()
            fallbackTried = true
            api.invalidateSongUrl(song)
            // 降级只影响这次重试，保留用户选择的全局音质。
            retryQuality = song.playbackKey to Quality.LEVELS[lowerQualityIndex()].key
            val generation = playbackGeneration
            val mediaId = song.playbackKey
            _loading.value = true
            retryJob = scope.launch {
                delay(120)
                if (generation != playbackGeneration || _current.value?.playbackKey != song.playbackKey ||
                    player.currentMediaItem?.mediaId != mediaId || !player.playWhenReady
                ) return@launch
                retryJob = null
                player.prepare()
                updatePlaybackState()
            }
            return
        }
        _loading.value = false
        _playing.value = false
        _error.value = TextGuard.mask(reason)
        player.playWhenReady = false
        _playWhenReady.value = false
    }

    /**
     * 降级目标档位下标：往下退一档。
     *
     * 旧实现按**码率数值**推断下一档（`>= 999000 → 320000`），那是因为老表只有「标准/极高/无损」
     * 三档且值单调；现在的表里有 `jyeffect`/`sky`/`jymaster` 这些**码率为 0 的档位**，
     * 按数值比会全部落进 `else` 分支退到 320k，逻辑就崩了。直接按**表内下标**往低退最稳。
     */
    private fun lowerQualityIndex(): Int = (prefs.bitrateIndex() - 1).coerceAtLeast(0)

    // ---- 会话持久化 --------------------------------------------------------

    private fun sessionJson(): JSONObject {
        val all = _queue.value
        val index = currentIndex().coerceIn(0, all.lastIndex.coerceAtLeast(0))
        val start = (index - SESSION_MAX_SONGS / 2).coerceIn(0, (all.size - SESSION_MAX_SONGS).coerceAtLeast(0))
        val q = all.drop(start).take(SESSION_MAX_SONGS)
        return JSONObject().apply {
            put("playlist", JSONArray().also { arr -> q.forEach { arr.put(it.toJson()) } })
            put("index", index - start)
            q.getOrNull(index - start)?.let { put("song", it.toJson()) }
            put("position", player.currentPosition.coerceAtLeast(0L) / 1000.0)
            // ★ 会话里也带上播放模式（prefs 已经存了，这里作为双保险）
            put("playMode", _playMode.value)
            put("shuffle", _shuffle.value)
            put("repeatCount", _repeatCount.value)
        }
    }

    fun saveSession() {
        runCatching {
            sessionFile.parentFile?.mkdirs()
            sessionFile.writeText(sessionJson().toString(), Charsets.UTF_8)
        }
    }

    /** 恢复上次的队列与进度。**不自动播放**。 */
    fun restoreSession(): Boolean {
        if (_queue.value.isNotEmpty() || _current.value != null) return false
        if (!sessionFile.exists()) return false
        val o = runCatching { JSONObject(sessionFile.readText(Charsets.UTF_8)) }.getOrNull() ?: return false
        val arr = o.optJSONArray("playlist") ?: return false
        if (arr.length() == 0) return false
        val songs = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { trackFromJson(it) } }
        if (songs.isEmpty()) return false
        val index = o.optInt("index", 0).coerceIn(0, songs.lastIndex)
        val song = songs[index]
        val resumeSeconds = o.optDouble("position", 0.0).coerceAtLeast(0.0)

        _queue.value = songs
        tracksByKey = songs.associateBy { it.playbackKey }
        val items = songs.map { it.toMediaItem(generation = playbackGeneration) }
        currentSourceUri = items[index].localConfiguration?.uri
        player.setMediaItems(items, index, (resumeSeconds * 1000).toLong())
        player.playWhenReady = false
        player.prepare()
        _current.value = song
        _position.value = (resumeSeconds * 1000).toLong()
        updatePlaybackState()
        return true
    }

    fun release() {
        cancelPendingRetry()
        stopTicker()
        sleepJob?.cancel()
        scope.cancel()
        player.release()
        runCatching { cache.release() }
    }
}
