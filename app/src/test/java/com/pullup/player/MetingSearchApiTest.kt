package com.pullup.player

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.pullup.player.data.MusicApi
import com.pullup.player.data.Preferences
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MetingSearchApiTest {
    @Test
    fun `search uses MeTing type search and parses the result shape from the reference API`() = runTest {
        val prefs = Preferences(ApplicationProvider.getApplicationContext())
        val neteaseIndex = Preferences.SOURCE_LEVELS.indexOfFirst { it.second == "netease" }
        val originalSourceIndex = prefs.sourceIndex()
        val stepsToNetease =
            (neteaseIndex - prefs.sourceIndex() + Preferences.SOURCE_LEVELS.size) % Preferences.SOURCE_LEVELS.size
        repeat(stepsToNetease) { prefs.cycleSource() }

        try {
        var captured: Request? = null
        val responseBody = """[
            {
              "name":"晴天",
              "artist":"周杰伦/温岚",
              "url":"https://api.example.test/meting/?server=netease&type=url&id=186016",
              "pic":"https://cdn.example.test/cover.jpg",
              "lrc":"https://api.example.test/meting/?server=netease&type=lrc&id=186016"
            }
        ]"""
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                captured = chain.request()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(responseBody.toResponseBody())
                    .build()
            }
            .build()

        val songs = MusicApi(ApplicationProvider.getApplicationContext(), prefs, httpClient = client)
            .search("晴天 & live", limit = 7)
            .getOrThrow()

        val request = requireNotNull(captured)
        assertEquals(MusicApi.METING_SEARCH_URL.trimEnd('/'), request.url.toString().substringBefore('?').trimEnd('/'))
        assertEquals("netease", request.url.queryParameter("server"))
        assertEquals("search", request.url.queryParameter("type"))
        assertEquals("晴天 & live", request.url.queryParameter("id"))
        assertEquals("7", request.url.queryParameter("limit"))
        assertEquals(1, songs.size)
        assertEquals(186016L, songs.single().id)
        assertEquals("晴天", songs.single().name)
        assertEquals("周杰伦, 温岚", songs.single().artist)
        } finally {
            val stepsToOriginal =
                (originalSourceIndex - prefs.sourceIndex() + Preferences.SOURCE_LEVELS.size) % Preferences.SOURCE_LEVELS.size
            repeat(stepsToOriginal) { prefs.cycleSource() }
        }
    }
}
