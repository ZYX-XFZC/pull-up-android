package com.pullup.player

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.pullup.player.data.MusicApi
import com.pullup.player.data.ApiProviders
import com.pullup.player.data.Preferences
import com.pullup.player.data.Quality
import com.pullup.player.data.Track
import com.pullup.player.data.UrlResult
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Every response is intercepted in memory; these tests never contact an audio provider. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MusicApiCacheTest {
    private lateinit var prefs: Preferences
    private val requests = AtomicInteger()

    @Before
    fun setUp() {
        prefs = Preferences(ApplicationProvider.getApplicationContext())
        prefs.setApiProvider(ApiProviders.AUTO)
        val sourceStepsToDefault = (Preferences.DEFAULT_SOURCE - prefs.sourceIndex() + Preferences.SOURCE_LEVELS.size) % Preferences.SOURCE_LEVELS.size
        repeat(sourceStepsToDefault) { prefs.cycleSource() }
    }

    @Test
    fun `URL cache retains the confirmed lower quality without another request`() = runTest {
        val api = api { request ->
            if (request.url.host == "api.qijieya.cn") request.reply(code = 503)
            else request.reply("""{"code":200,"data":{"url":"https://audio.test/song.mp3","level":"standard"}}""")
        }

        val first = api.getSongUrl(42L, Quality.LOSSLESS) as UrlResult.Ok
        val cached = api.getSongUrl(42L, Quality.LOSSLESS)

        assertEquals(Quality.STANDARD, first.served)
        assertEquals(first, cached)
        assertEquals(1, requests.get())
    }

    @Test
    fun `quality caches are separate and invalidation refreshes the result`() = runTest {
        val api = api { request ->
            if (request.url.host == "api.qijieya.cn") request.reply(code = 503)
            else {
                val level = request.url.queryParameter("level") ?: Quality.EXHIGH
                request.reply("""{"code":200,"data":{"url":"https://audio.test/$level.mp3","level":"$level"}}""")
            }
        }

        val standard = api.getSongUrl(42L, Quality.STANDARD) as UrlResult.Ok
        val high = api.getSongUrl(42L, Quality.EXHIGH) as UrlResult.Ok
        assertEquals(Quality.STANDARD, standard.served)
        assertEquals(Quality.EXHIGH, high.served)
        assertEquals(2, requests.get())
        assertEquals(standard, api.getSongUrl(42L, Quality.STANDARD))
        assertEquals(2, requests.get())

        api.invalidateSongUrl(42L)
        assertEquals(standard, api.getSongUrl(42L, Quality.STANDARD))
        assertEquals(3, requests.get())
    }

    @Test
    fun `missing server level stays unknown when requesting lossless`() = runTest {
        val api = api { request ->
            if (request.url.host == "api.qijieya.cn") request.reply(code = 503)
            else request.reply("""{"code":200,"data":{"url":"https://audio.test/song.mp3"}}""")
        }

        val first = api.getSongUrl(42L, Quality.LOSSLESS) as UrlResult.Ok
        assertTrue(first.served.isEmpty())
        assertEquals(first, api.getSongUrl(42L, Quality.LOSSLESS))
        assertEquals(1, requests.get())
    }

    @Test
    fun `MeTing redirect does not report a provider name as audio quality`() = runTest {
        val api = api { request ->
            request.reply(code = 302, location = "https://audio.test/meting.mp3")
        }

        val first = api.getSongUrl(42L, Quality.LOSSLESS) as UrlResult.Ok
        assertEquals("https://audio.test/meting.mp3", first.url)
        assertTrue(first.served.isEmpty())
        assertEquals(first, api.getSongUrl(42L, Quality.LOSSLESS))
        assertEquals(2, requests.get())
    }

    @Test
    fun `official fallback does not invent an unreported audio quality`() = runTest {
        val api = api { request -> request.reply(code = 503) }

        val first = api.getSongUrl(42L, Quality.LOSSLESS) as UrlResult.Ok
        assertEquals(MusicApi.NETEASE_OFFICIAL_URL + "42.mp3", first.url)
        assertTrue(first.served.isEmpty())
        assertEquals(first, api.getSongUrl(42L, Quality.LOSSLESS))
        assertEquals(3, requests.get())
    }

    @Test
    fun `AWUP provider requests its API and records the served level`() = runTest {
        prefs.setApiProvider(ApiProviders.AWUP)
        var requestedLevel = ""
        val api = api { request ->
            requestedLevel = request.url.queryParameter("level").orEmpty()
            request.reply("""{"code":200,"data":[{"url":"https://audio.test/song.mp3","level":"exhigh","br":320001,"expi":1200}]}""")
        }

        val result = api.getSongUrl(5257138L, Quality.EXHIGH) as UrlResult.Ok

        assertEquals("exhigh", requestedLevel)
        assertEquals(Quality.EXHIGH, result.served)
        assertEquals(1, requests.get())
    }

    @Test
    fun `AWUP provider does not fall back when explicitly selected`() = runTest {
        prefs.setApiProvider(ApiProviders.AWUP)
        val api = api { request -> request.reply(code = 503) }

        val result = api.getSongUrl(5257138L, Quality.EXHIGH)

        assertTrue(result is UrlResult.Fail)
        assertEquals(1, requests.get())
    }

    @Test
    fun `Netease detail enrichment fills a missing cover without replacing an existing one`() = runTest {
        val api = api { request ->
            assertTrue(request.url.encodedPath.endsWith("song/detail"))
            request.reply(
                """{"code":200,"songs":[{"id":702,"name":"cover-song","ar":[{"id":9,"name":"artist"}],"al":{"id":18,"name":"album","picUrl":"https://img.test/cover.jpg"},"dt":180000}]}""",
            )
        }

        val missing = Track(id = 702, name = "cover-song", artist = "artist")
        val existing = missing.copy(cover = "https://img.test/user-cover.jpg")
        val result = api.enrich(listOf(missing, existing))

        assertEquals("https://img.test/cover.jpg", result[0].cover)
        assertEquals("https://img.test/user-cover.jpg", result[1].cover)
        assertEquals(1, requests.get())
    }

    @Test
    fun `vkeys resolves a playable song directly by id`() = runTest {
        prefs.setApiProvider(ApiProviders.VKEYS)
        val api = api { request ->
            assertEquals("2104034295", request.url.queryParameter("id"))
            assertEquals("4", request.url.queryParameter("quality"))
            request.reply(
                """{"code":200,"data":{"id":2104034295,"url":"https://audio.test/vkeys.mp3","quality":"HQ极高（320k）","kbps":"320kbps"}}""",
            )
        }

        val result = api.getSongUrl(
            2_104_034_295L,
            Quality.EXHIGH,
            track = Track(id = 2_104_034_295L, name = "稻香", artist = "卡罗尔"),
        ) as UrlResult.Ok

        assertEquals("https://audio.test/vkeys.mp3", result.url)
        assertEquals(Quality.EXHIGH, result.served)
        assertEquals(1, requests.get())
    }

    @Test
    fun `vkeys retries by searching and choosing only the exact song id`() = runTest {
        prefs.setApiProvider(ApiProviders.VKEYS)
        val requestedModes = mutableListOf<String>()
        val api = api { request ->
            val id = request.url.queryParameter("id")
            val choose = request.url.queryParameter("choose")
            val word = request.url.queryParameter("word")
            when {
                id != null -> {
                    requestedModes += "id"
                    request.reply("""{"code":500,"message":"not found"}""")
                }
                choose != null -> {
                    requestedModes += "choose"
                    assertEquals("稻香 卡罗尔", word)
                    assertEquals("4", choose)
                    assertEquals("30", request.url.queryParameter("num"))
                    assertEquals("4", request.url.queryParameter("quality"))
                    request.reply(
                        """{"code":200,"data":{"id":2104034295,"url":"https://audio.test/daoxiang.mp3","quality":"HQ极高（320k）","kbps":"320kbps"}}""",
                    )
                }
                else -> {
                    requestedModes += "search"
                    assertEquals("稻香 卡罗尔", word)
                    request.reply(
                        """{"code":200,"data":[{"id":99,"song":"稻香","singer":"其他歌手"},{"id":88,"song":"稻香翻唱","singer":"其他歌手"},{"id":77,"song":"稻香现场","singer":"其他歌手"},{"id":2104034295,"song":"稻香","singer":"卡罗尔"}] }""",
                    )
                }
            }
        }

        val result = api.getSongUrl(
            2_104_034_295L,
            Quality.EXHIGH,
            track = Track(id = 2_104_034_295L, name = "稻香", artist = "卡罗尔"),
        ) as UrlResult.Ok

        assertEquals(listOf("id", "search", "choose"), requestedModes)
        assertEquals("https://audio.test/daoxiang.mp3", result.url)
        assertEquals(Quality.EXHIGH, result.served)
        assertEquals(3, requests.get())
    }

    @Test
    fun `vkeys rejects a missing or mismatched result without using another provider`() = runTest {
        prefs.setApiProvider(ApiProviders.VKEYS)
        var requestedModes = 0
        val api = api { request ->
            requestedModes++
            when {
                request.url.queryParameter("id") != null ->
                    request.reply("""{"code":500,"message":"not found"}""")
                request.url.queryParameter("choose") != null ->
                    request.reply(
                        """{"code":200,"data":{"id":7,"url":"https://audio.test/wrong-song.mp3","quality":"HQ极高（320k）"}}""",
                    )
                else -> request.reply(
                    """{"code":200,"data":[{"id":2104034295,"song":"稻香","singer":"卡罗尔"}]}""",
                )
            }
        }

        val result = api.getSongUrl(
            2_104_034_295L,
            Quality.EXHIGH,
            track = Track(id = 2_104_034_295L, name = "稻香", artist = "卡罗尔"),
        )

        assertTrue(result is UrlResult.Fail)
        // The title+artist attempt and title-only retry each search, choose, and revalidate in vkeys.
        assertEquals(5, requestedModes)
        assertEquals(5, requests.get())
    }

    @Test
    fun `lyrics preserve original and translation on the first and cached reads`() = runTest {
        val original = "[00:00.00]Hello\n[00:04.00]World"
        val translated = "[00:00.00]你好\n[00:04.00]世界"
        val lyricResponse = JSONObject()
            .put("lrc", JSONObject().put("lyric", original))
            .put("tlyric", JSONObject().put("lyric", translated))
            .toString()
        val api = api { request ->
            if (request.url.host == "api.qijieya.cn") request.reply("")
            else request.reply(lyricResponse)
        }

        assertEquals(original to translated, api.getLyric(42L).getOrThrow())
        assertEquals(3, requests.get())
        assertEquals(original to translated, api.getLyric(42L).getOrThrow())
        assertEquals(3, requests.get())
    }

    private fun api(respond: (Request) -> Response): MusicApi {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                requests.incrementAndGet()
                respond(chain.request())
            }
            .build()
        return MusicApi(ApplicationProvider.getApplicationContext(), prefs, httpClient = client)
    }

    private fun Request.reply(body: String = "", code: Int = 200, location: String? = null): Response =
        Response.Builder()
            .request(this)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("In-memory test response")
            .body(body.toResponseBody())
            .apply { if (location != null) header("Location", location) }
            .build()
}
