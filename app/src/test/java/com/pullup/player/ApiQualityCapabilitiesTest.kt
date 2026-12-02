package com.pullup.player

import com.pullup.player.data.ApiProviders
import com.pullup.player.data.ApiEligibility
import com.pullup.player.data.ApiQualityCapabilities
import com.pullup.player.data.ApiQualityObservation
import com.pullup.player.data.Quality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ApiQualityCapabilitiesTest {
    @Test
    fun `only successful responses with served level become selectable`() {
        val observations = listOf(
            ApiQualityObservation(ApiProviders.VKEYS, Quality.STANDARD, Quality.STANDARD, true),
            ApiQualityObservation(ApiProviders.VKEYS, Quality.HIGHER, Quality.HIGHER, true),
            ApiQualityObservation(ApiProviders.VKEYS, Quality.LOSSLESS, Quality.EXHIGH, true),
            ApiQualityObservation(ApiProviders.VKEYS, Quality.HIRES, "", false),
            ApiQualityObservation(ApiProviders.METING, Quality.EXHIGH, "", true),
        )

        assertEquals(
            listOf(Quality.STANDARD, Quality.HIGHER, Quality.EXHIGH),
            ApiQualityCapabilities.verifiedLevels(ApiProviders.VKEYS, observations).map { it.key },
        )
        assertEquals(Quality.EXHIGH, ApiQualityCapabilities.highestVerified(ApiProviders.VKEYS, observations)?.key)
        assertTrue(ApiQualityCapabilities.verifiedLevels(ApiProviders.METING, observations).isEmpty())
    }

    @Test
    fun `vkeys v2 parser reads quality metadata only when an audio URL is present`() {
        val ok = ApiQualityCapabilities.parseVkeys(
            """{"code":200,"data":{"url":"https://audio.test/a.mp3","link":"https://music.163.com/#/song?id=1","quality":"HQ极高（320k）","kbps":"320kbps"}}""",
            Quality.EXHIGH,
        )
        assertTrue(ok.playable)
        assertEquals(Quality.EXHIGH, ok.served)

        val songPageOnly = ApiQualityCapabilities.parseVkeys(
            """{"code":200,"data":{"url":null,"link":"https://music.163.com/#/song?id=1","quality":"SQ无损","kbps":"1000kbps"}}""",
            Quality.LOSSLESS,
        )
        assertTrue(!songPageOnly.playable)
        assertEquals("", songPageOnly.served)

        val error = ApiQualityCapabilities.parseVkeys(
            """{"code":500,"message":"not found"}""",
            Quality.EXHIGH,
        )
        assertTrue(!error.playable)
        assertEquals("", error.served)

        val missingQuality = ApiQualityCapabilities.parseVkeys(
            """{"code":200,"data":{"url":"https://audio.test/a.mp3","link":"https://music.163.com/#/song?id=1"}}""",
            Quality.LOSSLESS,
        )
        assertTrue(missingQuality.playable)
        assertEquals("", missingQuality.served)
        assertTrue(ApiQualityCapabilities.verifiedLevels(ApiProviders.VKEYS, listOf(missingQuality)).isEmpty())

        val searchArray = ApiQualityCapabilities.parseVkeys(
            """{"code":200,"data":[{"id":1,"song":"Example","quality":"SQ无损"}]}""",
            Quality.EXHIGH,
        )
        assertTrue(!searchArray.playable)
        assertEquals("", searchArray.served)
    }

    @Test
    fun `vkeys v2 quality labels map only to matching app tiers`() {
        assertEquals(Quality.STANDARD, ApiQualityCapabilities.vkeysServedLevel("标准（128k）"))
        assertEquals("", ApiQualityCapabilities.vkeysServedLevel("标准（64k）"))
        assertEquals(Quality.HIGHER, ApiQualityCapabilities.vkeysServedLevel("HQ极高（192k）"))
        assertEquals(Quality.EXHIGH, ApiQualityCapabilities.vkeysServedLevel("HQ极高（320k）"))
        assertEquals(Quality.LOSSLESS, ApiQualityCapabilities.vkeysServedLevel("SQ无损"))
        assertEquals(Quality.HIRES, ApiQualityCapabilities.vkeysServedLevel("高解析度无损（Hi-Res）"))
        assertEquals(Quality.JYEFFECT, ApiQualityCapabilities.vkeysServedLevel("高清臻音（Spatial Audio）"))
        assertEquals(Quality.SKY, ApiQualityCapabilities.vkeysServedLevel("沉浸环绕声（Surround Audio）"))
        assertEquals(Quality.JYMASTER, ApiQualityCapabilities.vkeysServedLevel("超清母带（Master）"))
        assertEquals(Quality.HIGHER, ApiQualityCapabilities.vkeysServedLevel("unknown", "192kbps"))
        assertEquals("", ApiQualityCapabilities.vkeysServedLevel("unknown", "0kbps"))
    }

    @Test
    fun `vkeys quality request numbers follow the v2 documentation`() {
        assertEquals(2, Quality.vkeysQuality(Quality.STANDARD))
        assertEquals(3, Quality.vkeysQuality(Quality.HIGHER))
        assertEquals(4, Quality.vkeysQuality(Quality.EXHIGH))
        assertEquals(5, Quality.vkeysQuality(Quality.LOSSLESS))
        assertEquals(6, Quality.vkeysQuality(Quality.HIRES))
        assertEquals(7, Quality.vkeysQuality(Quality.JYEFFECT))
        assertEquals(8, Quality.vkeysQuality(Quality.SKY))
        assertEquals(9, Quality.vkeysQuality(Quality.JYMASTER))
    }

    @Test
    fun `anonymous 128k QQ-like source is below the formal source threshold`() {
        val observations = listOf(
            ApiQualityObservation("qq-anonymous", Quality.STANDARD, Quality.STANDARD, true, bitrateKbps = 128),
        )
        val summary = ApiQualityCapabilities.summarize("qq-anonymous", observations)

        assertEquals(ApiEligibility.BELOW_MINIMUM, summary.eligibility)
        assertTrue(!ApiQualityCapabilities.isFormalSource("qq-anonymous", observations))
        assertEquals(128, summary.highestBitrateKbps)
        assertEquals(Quality.STANDARD, summary.preferredQuality?.key)
        assertTrue(summary.reason.contains("320K"))
    }

    @Test
    fun `unknown QQ capability is not promoted to a formal API`() {
        val summary = ApiQualityCapabilities.summarize("qq-anonymous", emptyList())

        assertEquals(ApiEligibility.UNVERIFIED, summary.eligibility)
        assertTrue(!ApiQualityCapabilities.isFormalSource("qq-anonymous", emptyList()))
        assertTrue(summary.preferredQuality == null)
    }

    @Test
    fun `AWUP 320k sample passes threshold but lossless is only preferred when proven`() {
        val mp3 = ApiQualityCapabilities.parseAwup(
            """{"code":200,"data":[{"url":"https://audio.test/a.mp3","level":"exhigh","br":320001,"type":"mp3"}]}""",
            Quality.EXHIGH,
        )
        val mp3Summary = ApiQualityCapabilities.summarize(ApiProviders.AWUP, listOf(mp3))
        assertEquals(ApiEligibility.VERIFIED, mp3Summary.eligibility)
        assertEquals(320, mp3Summary.highestBitrateKbps)
        assertTrue(!mp3Summary.losslessVerified)
        assertEquals(Quality.EXHIGH, mp3Summary.preferredQuality?.key)

        val flac = mp3.copy(
            requested = Quality.LOSSLESS,
            served = Quality.LOSSLESS,
            bitrateKbps = 1000,
            lossless = true,
        )
        val flacSummary = ApiQualityCapabilities.summarize(ApiProviders.AWUP, listOf(mp3, flac))
        assertTrue(flacSummary.losslessVerified)
        assertEquals(Quality.LOSSLESS, flacSummary.preferredQuality?.key)

        val flacWithoutBitrate = ApiQualityCapabilities.summarize(
            ApiProviders.AWUP,
            listOf(flac.copy(bitrateKbps = 0)),
        )
        assertEquals(ApiEligibility.VERIFIED, flacWithoutBitrate.eligibility)
        assertEquals(0, flacWithoutBitrate.highestBitrateKbps)
        assertTrue(flacWithoutBitrate.reason.contains("无损"))
    }
}
