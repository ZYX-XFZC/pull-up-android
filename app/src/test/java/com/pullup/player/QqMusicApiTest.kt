package com.pullup.player

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.pullup.player.data.ApiProviders
import com.pullup.player.data.MusicApi
import com.pullup.player.data.MusicPlatforms
import com.pullup.player.data.Preferences
import com.pullup.player.data.Quality
import com.pullup.player.data.Track
import com.pullup.player.data.UrlResult
import com.pullup.player.data.toJson
import com.pullup.player.data.trackFromJson
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class QqMusicApiTest {
    @Test
    fun `old track json remains netease and qq remote ids are persisted`() {
        val old = trackFromJson(org.json.JSONObject("""{"id":97773,"name":"晴天"}"""))
        assertEquals(MusicPlatforms.NETEASE, old.platform)
        assertEquals("97773", old.resolvedRemoteId)
        assertEquals("97773", old.playbackKey)

        val qq = Track(
            id = 97773,
            name = "晴天",
            artist = "周杰伦",
            platform = MusicPlatforms.QQ,
            remoteId = "0039MnYb0qxYhV",
        )
        val restored = trackFromJson(qq.toJson())
        assertEquals("0039MnYb0qxYhV", restored.remoteId)
        assertEquals("tencent:0039MnYb0qxYhV", restored.playbackKey)
        assertNotEquals(old.identity, restored.identity)
    }

    @Test
    fun `qq search keeps mid and maps duration and artist`() = runTest {
        val prefs = Preferences(ApplicationProvider.getApplicationContext())
        prefs.setSourceServer(MusicPlatforms.QQ)
        val api = api(prefs) { request ->
            assertEquals("search", request.url.pathSegments.last())
            assertEquals("晴天", request.url.queryParameter("keyword"))
            assertEquals("song", request.url.queryParameter("type"))
            request.reply(
                """{"code":0,"data":{"list":[{"mid":"0039MnYb0qxYhV","id":97773,"title":"晴天","singer":[{"name":"周杰伦"}],"album":{"name":"叶惠美"},"interval":269}]}}""",
            )
        }

        val song = api.search("晴天", 5).getOrThrow().single()
        assertEquals(MusicPlatforms.QQ, song.platform)
        assertEquals("0039MnYb0qxYhV", song.remoteId)
        assertEquals(269_000, song.duration)
        assertEquals("周杰伦", song.artist)
    }

    @Test
    fun `qq url uses mid and requested quality mapping`() = runTest {
        val prefs = Preferences(ApplicationProvider.getApplicationContext())
        prefs.setSourceServer(MusicPlatforms.QQ)
        prefs.setApiProvider(ApiProviders.AUTO)
        val api = api(prefs) { request ->
            assertEquals("song", request.url.pathSegments[request.url.pathSegments.lastIndex - 1])
            assertEquals("0039MnYb0qxYhV", request.url.queryParameter("mid"))
            assertEquals("320", request.url.queryParameter("quality"))
            request.reply("""{"code":0,"data":{"0039MnYb0qxYhV":"http://audio.test/q.mp3"}}""")
        }
        val track = Track(
            id = 97773,
            name = "晴天",
            platform = MusicPlatforms.QQ,
            remoteId = "0039MnYb0qxYhV",
        )
        val result = api.getSongUrl(track, Quality.EXHIGH)
        assertEquals(UrlResult.Ok("https://audio.test/q.mp3"), result)
    }

    @Test
    fun `qq lyric and detail are track aware`() = runTest {
        val prefs = Preferences(ApplicationProvider.getApplicationContext())
        prefs.setSourceServer(MusicPlatforms.QQ)
        val responses = mutableListOf<String>()
        val api = api(prefs) { request ->
            when (request.url.pathSegments.last()) {
                "lyric" -> request.reply("""{"code":0,"data":{"lyric":"[00:00.00]晴天","trans":"[00:00.00]Sunny"}}""")
                "detail" -> request.reply("""{"code":0,"data":{"mid":"0039MnYb0qxYhV","id":97773,"title":"晴天","singer":[{"name":"周杰伦"}],"album":{"name":"叶惠美"},"interval":269}}""")
                else -> request.reply(code = 404)
            }.also { responses += request.url.pathSegments.last() }
        }
        val track = Track(id = 97773, name = "晴天", platform = MusicPlatforms.QQ, remoteId = "0039MnYb0qxYhV")
        assertEquals("[00:00.00]晴天", api.getLyric(track).getOrThrow().first)
        val detail = api.enrich(listOf(track)).single()
        assertEquals("叶惠美", detail.album)
        assertEquals(listOf("lyric", "detail"), responses)
    }

    @Test
    fun `yakult compatible search and playback response shapes are accepted`() = runTest {
        val prefs = Preferences(ApplicationProvider.getApplicationContext())
        prefs.setSourceServer(MusicPlatforms.QQ)
        val api = api(prefs) { request ->
            when {
                request.url.pathSegments.last() == "search" -> request.reply(
                    """{"code":200,"items":[{"songmid":"mid-modern","title":"晴天","singer":[{"name":"周杰伦"}],"album":"叶惠美","durationMs":269000}]}""",
                )
                request.url.encodedPath.contains("getMusicPlay") -> request.reply(
                    """{"code":200,"data":{"playUrl":"http://audio.test/modern.mp3"}}""",
                )
                else -> request.reply(code = 404)
            }
        }
        val song = api.search("晴天", 3).getOrThrow().single()
        assertEquals("mid-modern", song.remoteId)
        assertEquals(269_000, song.duration)
        assertEquals("叶惠美", song.album)
        assertEquals(UrlResult.Ok("https://audio.test/modern.mp3"), api.getSongUrl(song, Quality.EXHIGH))
    }

    private fun api(prefs: Preferences, respond: (Request) -> Response): MusicApi {
        val client = OkHttpClient.Builder().addInterceptor { chain -> respond(chain.request()) }.build()
        return MusicApi(ApplicationProvider.getApplicationContext(), prefs, httpClient = client)
    }

    private fun Request.reply(body: String = "", code: Int = 200): Response =
        Response.Builder()
            .request(this)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("In-memory test response")
            .body(body.toResponseBody())
            .build()
}
