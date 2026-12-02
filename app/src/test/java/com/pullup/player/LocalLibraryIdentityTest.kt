package com.pullup.player

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.pullup.player.data.LocalLibrary
import com.pullup.player.data.Track
import com.pullup.player.data.toJson
import com.pullup.player.data.trackFromJson
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LocalLibraryIdentityTest {
    private lateinit var library: LocalLibrary
    private lateinit var sourceDir: File

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        library = LocalLibrary(context)
        library.clear()
        sourceDir = File(context.cacheDir, "local-library-identity").apply {
            deleteRecursively()
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        library.clear()
        sourceDir.deleteRecursively()
    }

    @Test
    fun `colliding legacy ids keep different local paths and targeted deletion`() {
        assertEquals("Aa.mp3".hashCode(), "BB.mp3".hashCode())
        val firstSource = File(sourceDir, "Aa.mp3").apply { writeText("first") }
        val secondSource = File(sourceDir, "BB.mp3").apply { writeText("second") }
        assertEquals(2, library.import(listOf(firstSource.absolutePath, secondSource.absolutePath)).imported)

        val tracks = library.list()
        assertEquals(2, tracks.size)
        assertEquals(tracks[0].id, tracks[1].id)
        assertNotEquals(tracks[0].playbackKey, tracks[1].playbackKey)
        assertFalse(library.removeTrack(tracks[0].id))
        assertTrue(library.removeTrack(tracks[0]))
        assertTrue(firstSource.exists())
        assertTrue(File(tracks[1].path).exists())
        assertEquals(1, library.count())
    }

    @Test
    fun `import classifies flac duplicates unsupported files and failed paths`() {
        val flac = File(sourceDir, "album.flac").apply { writeText("flac") }
        assertEquals(1, library.import(listOf(flac.absolutePath)).imported)
        val duplicate = library.import(listOf(flac.absolutePath))
        assertEquals(listOf("album.flac"), duplicate.skipped)
        assertTrue(duplicate.failed.isEmpty())

        val unsupported = File(sourceDir, "notes.txt").apply { writeText("text") }
        val directory = File(sourceDir, "folder").apply { mkdir() }
        val result = library.import(listOf(unsupported.absolutePath, directory.absolutePath))
        assertEquals(2, result.failed.size)
        assertEquals(listOf("notes.txt"), result.unsupported)
        assertEquals(1, result.failed.count { it !in result.unsupported })
        assertEquals(1, library.count())
    }

    @Test
    fun `legacy json roundtrip preserves local path and numeric id`() {
        val track = Track(id = -1234, name = "旧本地歌", local = true, path = "/data/user/0/com.pullup/files/music/old.mp3")
        val restored = trackFromJson(track.toJson())
        assertEquals(track.id, restored.id)
        assertEquals(track.path, restored.path)
        assertEquals(track.playbackKey, restored.playbackKey)
    }
}
