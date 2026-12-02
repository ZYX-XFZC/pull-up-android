package com.pullup.player

import com.pullup.player.data.Quality
import org.junit.Assert.assertEquals
import org.junit.Test

class QualityPlaybackLabelTest {
    @Test
    fun `without a track the label describes a preference rather than current audio`() {
        assertEquals(
            "所选音质：无损",
            Quality.playbackLabel(Quality.LOSSLESS, "", hasTrack = false, local = false, loading = false),
        )
    }

    @Test
    fun `pending resolution never labels requested lossless as current quality`() {
        assertEquals("当前音质：确认中…", label(served = "", loading = true))
    }

    @Test
    fun `an absent or unrecognized level is presented as unavailable information`() {
        listOf("", "meting", "unknown-level").forEach { served ->
            assertEquals("当前音质：音源未提供", label(served = served))
        }
    }

    @Test
    fun `a confirmed downgrade shows the actual level and selected preference`() {
        assertEquals("当前音质：exhigh（所选无损）", label(served = Quality.EXHIGH))
    }

    @Test
    fun `an equal or higher confirmed level does not report a downgrade`() {
        assertEquals(
            "当前音质：较高",
            Quality.playbackLabel(Quality.HIGHER, Quality.HIGHER, hasTrack = true, local = false, loading = false),
        )
        assertEquals(
            "当前音质：exhigh",
            Quality.playbackLabel(Quality.STANDARD, Quality.EXHIGH, hasTrack = true, local = false, loading = false),
        )
    }

    @Test
    fun `local playback does not claim a network quality preference applies to the file`() {
        assertEquals(
            "当前音质：本地音频",
            Quality.playbackLabel(Quality.LOSSLESS, "", hasTrack = true, local = true, loading = false),
        )
    }

    private fun label(served: String, loading: Boolean = false): String = Quality.playbackLabel(
        requested = Quality.LOSSLESS,
        served = served,
        hasTrack = true,
        local = false,
        loading = loading,
    )
}
