package com.pullup.player

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.test.core.app.ApplicationProvider
import com.pullup.player.data.History
import com.pullup.player.data.MusicApi
import com.pullup.player.data.Preferences
import com.pullup.player.data.Track
import com.pullup.player.data.toJson
import com.pullup.player.player.PlaybackController
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
class PlaybackIdentityQualityTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var prefs: Preferences
    private lateinit var controller: PlaybackController
    private lateinit var sources: RecordingSourceFactory

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        context = ApplicationProvider.getApplicationContext()
        prefs = Preferences(context)
        sources = RecordingSourceFactory(
            DefaultMediaSourceFactory(context).setDataSourceFactory {
                ByteArrayDataSource(byteArrayOf())
            },
        )
        controller = PlaybackController(context, MusicApi(context, prefs), prefs, History(context), sources)
    }

    @After
    fun tearDown() {
        controller.release()
        Dispatchers.resetMain()
    }

    private fun localPair(): Pair<Track, Track> {
        // Java 的 Aa / BB 哈希碰撞，也会影响旧版以文件名哈希生成的负 id。
        assertEquals("Aa.mp3".hashCode(), "BB.mp3".hashCode())
        val first = Track(id = -123456, name = "Aa", local = true, path = File(context.filesDir, "music/Aa.mp3").absolutePath)
        return first to first.copy(name = "BB", path = File(context.filesDir, "music/BB.mp3").absolutePath)
    }

    @Test
    fun `实际数据源从本地文件读取指定范围而不经过HTTP`() {
        val file = File(context.filesDir, "local audio.wav")
        file.writeBytes(byteArrayOf(10, 20, 30, 40, 50))
        val factoryMethod = PlaybackController::class.java.getDeclaredMethod("buildDataSourceFactory", Context::class.java)
        factoryMethod.isAccessible = true
        val factory = factoryMethod.invoke(controller, context) as DataSource.Factory
        val source = factory.createDataSource()
        try {
            assertEquals(3L, source.open(DataSpec.Builder().setUri(file.toUri()).setPosition(1L).setLength(3L).build()))
            val actual = ByteArray(3)
            assertEquals(3, source.read(actual, 0, actual.size))
            assertArrayEquals(byteArrayOf(20, 30, 40), actual)
            assertEquals(file.toUri(), source.uri)
        } finally {
            source.close()
        }
    }

    @Test
    fun `相同负id的本地歌曲可以分别选中且转场元数据对应实际文件`() {
        val (first, second) = localPair()
        controller.playSong(second, listOf(first, second))
        assertEquals(1, controller.player.currentMediaItemIndex)
        assertEquals(second.path, controller.current.value?.path)
        assertEquals(second.playbackKey, controller.player.currentMediaItem?.mediaId)
        assertEquals(second.name, controller.player.currentMediaItem?.mediaMetadata?.title)
        controller.playPrevious()
        assertEquals(first.path, controller.current.value?.path)
        assertEquals(first.playbackKey, controller.player.currentMediaItem?.mediaId)
        controller.playNext()
        assertEquals(second.path, controller.current.value?.path)
    }

    @Test
    fun `队列按本地路径去重且只保护实际正在播放的那一项`() {
        val (first, second) = localPair()
        controller.setQueue(listOf(first), 0, autoplay = false)
        assertTrue(controller.addToQueue(second))
        assertFalse(controller.addToQueue(second.copy(name = "更新的名称")))
        controller.playAtIndex(1)
        assertFalse(controller.removeFromQueue(1))
        assertTrue(controller.removeFromQueue(0))
        assertEquals(listOf(second), controller.queue.value)
        assertEquals(second.path, controller.current.value?.path)
        assertEquals(second.playbackKey, controller.player.currentMediaItem?.mediaId)
    }

    @Test
    fun `旧会话中相同负id的不同文件恢复后仍保持选中项和位置`() {
        val (first, second) = localPair()
        val oldSession = JSONObject()
            .put("playlist", JSONArray().put(first.toJson()).put(second.toJson()))
            .put("index", 1)
            .put("position", 12.5)
        File(context.filesDir, "play_session.json").writeText(oldSession.toString())
        assertTrue(controller.restoreSession())
        assertEquals(second.path, controller.current.value?.path)
        assertEquals(second.playbackKey, controller.player.currentMediaItem?.mediaId)
        assertEquals(12_500L, controller.player.currentPosition)
        assertFalse(controller.player.playWhenReady)
        controller.saveSession()
        val saved = JSONObject(File(context.filesDir, "play_session.json").readText())
        assertEquals(1, saved.getInt("index"))
        controller.playPrevious()
        assertEquals(first.path, controller.current.value?.path)
    }

    @Test
    fun `切换音质重建媒体源并保留暂停位置队列和当前歌曲`() {
        val songs = listOf(Track(id = 21, name = "A"), Track(id = 22, name = "B"))
        controller.setQueue(songs, 1, autoplay = false)
        controller.player.seekTo(1, 12_345L)
        val oldItem = controller.player.currentMediaItem!!
        val otherItem = controller.player.getMediaItemAt(0)
        val initialSourceCount = sources.items.size
        prefs.setBitrateIndex(0)
        controller.reloadQuality()
        val changed = controller.player.currentMediaItem!!
        assertEquals(initialSourceCount + 1, sources.items.size)
        assertNotEquals(oldItem.localConfiguration?.uri, changed.localConfiguration?.uri)
        assertEquals(oldItem.mediaId, changed.mediaId)
        assertEquals(otherItem, controller.player.getMediaItemAt(0))
        assertEquals(songs, controller.queue.value)
        assertEquals(songs[1], controller.current.value)
        assertEquals(1, controller.player.currentMediaItemIndex)
        assertEquals(12_345L, controller.player.currentPosition)
        assertFalse(controller.player.playWhenReady)

        prefs.setBitrateIndex(1)
        controller.reloadQuality()
        assertEquals(initialSourceCount + 2, sources.items.size)
        assertNotEquals(changed.localConfiguration?.uri, controller.player.currentMediaItem?.localConfiguration?.uri)
    }

    @Test
    fun `播放中切换音质继续播放且本地文件不重建音质流`() {
        controller.setQueue(listOf(Track(id = 23, name = "C")), 0, autoplay = true)
        controller.reloadQuality()
        assertTrue(controller.player.playWhenReady)
        val (local, _) = localPair()
        controller.setQueue(listOf(local), 0, autoplay = false)
        val count = sources.items.size
        val item = controller.player.currentMediaItem
        controller.reloadQuality()
        assertEquals(count, sources.items.size)
        assertEquals(item, controller.player.currentMediaItem)
        assertFalse(controller.player.playWhenReady)
    }

    private fun recordQuality(uri: Uri, served: String) {
        val method = PlaybackController::class.java.getDeclaredMethod("recordResolvedQuality", Uri::class.java, String::class.java)
        method.isAccessible = true
        method.invoke(controller, uri, served)
    }

    @Test
    fun `预取歌曲的音质在转场时恢复且不覆盖当前歌曲`() = runTest(dispatcher) {
        controller.setQueue(listOf(Track(id = 31), Track(id = 32)), 0, autoplay = false)
        val nextUri = controller.player.getMediaItemAt(1).localConfiguration!!.uri
        recordQuality(nextUri, "higher")
        runCurrent()
        assertEquals("", controller.servedQuality.value)
        controller.playAtIndex(1)
        assertEquals("higher", controller.servedQuality.value)
    }

    @Test
    fun `解析完成后主线程回写之前切歌不显示旧歌曲的音质`() = runTest(dispatcher) {
        controller.setQueue(listOf(Track(id = 41), Track(id = 42)), 0, autoplay = false)
        val oldUri = controller.player.currentMediaItem!!.localConfiguration!!.uri
        recordQuality(oldUri, "exhigh")
        controller.playAtIndex(1)
        runCurrent()
        assertEquals("", controller.servedQuality.value)
        recordQuality(controller.player.currentMediaItem!!.localConfiguration!!.uri, "standard")
        runCurrent()
        assertEquals("standard", controller.servedQuality.value)
    }

    @Test
    fun `切音质后的旧解析回包不能覆盖新媒体源的档位`() = runTest(dispatcher) {
        controller.setQueue(listOf(Track(id = 51)), 0, autoplay = false)
        val oldUri = controller.player.currentMediaItem!!.localConfiguration!!.uri
        controller.reloadQuality()
        recordQuality(oldUri, "exhigh")
        runCurrent()
        assertEquals("", controller.servedQuality.value)
        recordQuality(controller.player.currentMediaItem!!.localConfiguration!!.uri, "higher")
        runCurrent()
        assertEquals("higher", controller.servedQuality.value)
    }

    private class RecordingSourceFactory(private val delegate: MediaSource.Factory) : MediaSource.Factory by delegate {
        val items = mutableListOf<MediaItem>()

        override fun createMediaSource(mediaItem: MediaItem): MediaSource {
            items += mediaItem
            return delegate.createMediaSource(mediaItem)
        }
    }
}
