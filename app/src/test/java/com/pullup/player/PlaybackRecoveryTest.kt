package com.pullup.player

import android.app.Application
import android.content.Context
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.core.app.ApplicationProvider
import com.pullup.player.data.History
import com.pullup.player.data.MusicApi
import com.pullup.player.data.Preferences
import com.pullup.player.data.Track
import com.pullup.player.player.PlaybackController
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@OptIn(ExperimentalCoroutinesApi::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackRecoveryTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var controller: PlaybackController
    private lateinit var prefs: Preferences
    private lateinit var context: Context
    private val a = Track(id = 901, name = "A", artist = "测试")
    private val b = Track(id = 902, name = "B", artist = "测试")

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        context = ApplicationProvider.getApplicationContext()
        prefs = Preferences(context)
        // 所有媒体读取都留在内存，不请求第三方接口或音频地址。
        val sources = DefaultMediaSourceFactory(context).setDataSourceFactory {
            ByteArrayDataSource(byteArrayOf())
        }
        controller = PlaybackController(context, MusicApi(context, prefs), prefs, History(context), sources)
    }

    @After
    fun tearDown() {
        controller.release()
        Dispatchers.resetMain()
    }

    // 直接注入播放器错误回调，独立验证延迟重试与用户操作的竞态。
    // 不依赖 Robolectric 的解码器是否能真实播放音频。
    private fun failPlayback() {
        val callback = PlaybackController::class.java.getDeclaredMethod("onPlaybackError", PlaybackException::class.java)
        callback.isAccessible = true
        callback.invoke(controller, PlaybackException("test failure", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
    }

    @Test
    fun `缓冲未出声时也报告加载状态并能暂停`() {
        controller.setQueue(listOf(a), 0, autoplay = true)
        assertFalse(controller.playing.value)
        assertTrue(controller.loading.value)
        assertTrue(controller.playWhenReady.value)
        controller.togglePlayPause()
        assertFalse(controller.player.playWhenReady)
        assertFalse(controller.playWhenReady.value)
        controller.togglePlayPause()
        assertTrue(controller.player.playWhenReady)
    }

    @Test
    fun `重试等待期间切歌不会把旧歌替换回来`() = runTest(dispatcher) {
        controller.setQueue(listOf(a, b), 0, autoplay = true)
        failPlayback()
        runCurrent()
        advanceTimeBy(60)
        controller.playAtIndex(1)
        advanceTimeBy(200)
        runCurrent()
        assertEquals(b.id.toString(), controller.player.currentMediaItem?.mediaId)
        assertEquals(listOf(a.id, b.id), (0 until controller.player.mediaItemCount).map {
            controller.player.getMediaItemAt(it).mediaId.toLong()
        })
    }

    @Test
    fun `重试等待期间清空队列不会重新开始播放`() = runTest(dispatcher) {
        controller.setQueue(listOf(a), 0, autoplay = true)
        failPlayback()
        runCurrent()
        controller.clearQueue()
        advanceTimeBy(200)
        runCurrent()
        assertEquals(0, controller.player.mediaItemCount)
        assertTrue(controller.queue.value.isEmpty())
        assertFalse(controller.player.playWhenReady)
        assertFalse(controller.loading.value)
    }

    @Test
    fun `重试等待期间暂停不会被任务重新开启`() = runTest(dispatcher) {
        controller.setQueue(listOf(a), 0, autoplay = true)
        failPlayback()
        runCurrent()
        controller.togglePlayPause()
        advanceTimeBy(200)
        runCurrent()
        assertEquals(a.id.toString(), controller.player.currentMediaItem?.mediaId)
        assertFalse(controller.player.playWhenReady)
    }

    @Test
    fun `失败重试保留用户音质偏好`() = runTest(dispatcher) {
        prefs.setBitrateIndex(2)
        controller.setQueue(listOf(a), 0, autoplay = true)
        failPlayback()
        runCurrent()
        advanceTimeBy(200)
        runCurrent()
        assertEquals(2, prefs.bitrateIndex())
        assertEquals(a.id.toString(), controller.player.currentMediaItem?.mediaId)
    }

    @Test
    fun `长队列保存恢复始终保留当前歌曲并正确映射索引`() {
        val songs = (1L..100L).map { Track(id = it, name = "歌$it", artist = "测试") }
        controller.setQueue(songs, 88, autoplay = false)
        controller.saveSession()
        val file = File(context.filesDir, "play_session.json")
        val savedText = file.readText()
        val saved = JSONObject(savedText)
        val queue = saved.getJSONArray("playlist")
        assertEquals(PlaybackController.SESSION_MAX_SONGS, queue.length())
        assertEquals(songs[88].id, queue.getJSONObject(saved.getInt("index")).getLong("id"))
        controller.clearQueue()
        file.writeText(savedText)
        assertTrue(controller.restoreSession())
        assertEquals(songs[88].id, controller.current.value?.id)
        assertEquals(songs[88].id.toString(), controller.player.currentMediaItem?.mediaId)
        assertFalse(controller.player.playWhenReady)
    }
}
