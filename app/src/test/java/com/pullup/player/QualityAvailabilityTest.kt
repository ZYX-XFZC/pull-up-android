package com.pullup.player

import com.pullup.player.data.Quality
import com.pullup.player.data.ApiProviders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QualityAvailabilityTest {
    @Test
    fun `quality menu removes unsupported high tiers`() {
        val keys = Quality.availableLevels().map { it.key }
        assertEquals(listOf(Quality.STANDARD, Quality.HIGHER, Quality.EXHIGH), keys)
        assertTrue(keys.none { it in setOf(Quality.LOSSLESS, Quality.HIRES, Quality.JYEFFECT, Quality.SKY, Quality.JYMASTER) })
    }

    @Test
    fun `only automatic and the level-reporting API expose selectable quality`() {
        val supported = listOf(Quality.STANDARD, Quality.HIGHER, Quality.EXHIGH)
        assertEquals(supported, Quality.availableLevels(ApiProviders.AUTO).map { it.key })
        assertEquals(supported, Quality.availableLevels(ApiProviders.AWUP).map { it.key })
        assertTrue(Quality.availableLevels(ApiProviders.METING).isEmpty())
        assertTrue(Quality.availableLevels(ApiProviders.VKEYS).isEmpty())
        assertTrue(Quality.availableLevels(ApiProviders.OFFICIAL).isEmpty())
    }
}
