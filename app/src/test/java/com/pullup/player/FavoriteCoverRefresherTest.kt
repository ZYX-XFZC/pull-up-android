package com.pullup.player

import com.pullup.player.data.FavoriteCoverRefresher
import com.pullup.player.data.Favorites
import com.pullup.player.data.Track
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FavoriteCoverRefresherTest {
    private lateinit var favorites: Favorites

    @Before
    fun setUp() {
        favorites = Favorites(RuntimeEnvironment.getApplication())
        favorites.clear()
    }

    @After
    fun tearDown() {
        favorites.clear()
    }

    @Test
    fun `automatic refresh persists only missing favorite covers and does not repeat`() = runTest {
        favorites.add(Track(id = 9701, name = "missing-art"))
        favorites.add(Track(id = 9702, name = "has-art", cover = "https://img.test/keep.jpg"))
        var requestedKeys = emptyList<String>()
        val refresher = FavoriteCoverRefresher(favorites) { songs ->
            requestedKeys = songs.map { it.playbackKey }
            songs.map { it.copy(cover = "https://img.test/refreshed.jpg") }
        }

        assertEquals(1, refresher.refreshMissingCovers())
        assertEquals(0, refresher.refreshMissingCovers())
        assertEquals(listOf("9701"), requestedKeys)
        assertEquals("https://img.test/refreshed.jpg", favorites.list().first { it.id == 9701L }.cover)
        assertEquals("https://img.test/keep.jpg", favorites.list().first { it.id == 9702L }.cover)
        assertTrue(Favorites(RuntimeEnvironment.getApplication()).list().any {
            it.id == 9701L && it.cover == "https://img.test/refreshed.jpg"
        })
    }

    @Test
    fun `refresh never restores a song removed while metadata is loading`() = runTest {
        favorites.add(Track(id = 9703, name = "removed-during-refresh"))
        val refresher = FavoriteCoverRefresher(favorites) { songs ->
            favorites.remove(9703L)
            songs.map { it.copy(cover = "https://img.test/late.jpg") }
        }

        assertEquals(0, refresher.refreshMissingCovers())
        assertTrue(favorites.list().none { it.id == 9703L })
    }
}
