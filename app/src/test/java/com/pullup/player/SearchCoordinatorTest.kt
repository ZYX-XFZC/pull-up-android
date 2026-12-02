package com.pullup.player

import com.pullup.player.data.SearchCoordinator
import com.pullup.player.data.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SearchCoordinatorTest {
    private val first = Track(id = 1, name = "First")
    private val second = Track(id = 2, name = "Second")

    @Test
    fun `typing only requests the last keyword after debounce`() = runTest {
        val requests = mutableListOf<String>()
        val coordinator = SearchCoordinator(this, search = {
            requests += it
            Result.success(listOf(second))
        })

        coordinator.updateInput("f")
        advanceTimeBy(200)
        coordinator.updateInput("final")
        advanceTimeBy(279)
        assertTrue(requests.isEmpty())
        advanceTimeBy(1)
        runCurrent()

        assertEquals(listOf("final"), requests)
        assertEquals(listOf(second), coordinator.state.value.results)
    }

    @Test
    fun `clearing allows the same keyword to be searched again`() = runTest {
        var calls = 0
        val coordinator = SearchCoordinator(this, search = {
            calls++
            Result.success(listOf(first))
        })
        coordinator.updateInput("same")
        coordinator.submit()
        runCurrent()
        assertEquals(1, calls)

        coordinator.updateInput("")
        assertFalse(coordinator.state.value.searched)
        assertTrue(coordinator.state.value.results.isEmpty())
        coordinator.updateInput("same")
        advanceTimeBy(280)
        runCurrent()

        assertEquals(2, calls)
        assertEquals(listOf(first), coordinator.state.value.results)
    }

    @Test
    fun `submit expedites debounce and repeated submit shares in-flight request`() = runTest {
        var calls = 0
        val answer = CompletableDeferred<Result<List<Track>>>()
        val coordinator = SearchCoordinator(this, search = {
            calls++
            answer.await()
        })
        coordinator.updateInput("song")
        advanceTimeBy(100)
        coordinator.submit()
        runCurrent()
        assertEquals(1, calls)

        coordinator.submit()
        coordinator.submit()
        advanceTimeBy(1000)
        runCurrent()
        assertEquals(1, calls)

        answer.complete(Result.success(listOf(first)))
        runCurrent()
        assertFalse(coordinator.state.value.loading)
    }

    @Test
    fun `late response that ignores cancellation cannot replace newer results`() = runTest {
        val oldAnswer = CompletableDeferred<Result<List<Track>>>()
        val coordinator = SearchCoordinator(this, search = {
            if (it == "old") withContext(NonCancellable) { oldAnswer.await() }
            else Result.success(listOf(second))
        })
        coordinator.updateInput("old")
        coordinator.submit()
        runCurrent()
        coordinator.updateInput("new")
        coordinator.submit()
        runCurrent()
        assertEquals(listOf(second), coordinator.state.value.results)

        oldAnswer.complete(Result.success(listOf(first)))
        runCurrent()
        assertEquals("new", coordinator.state.value.query)
        assertEquals(listOf(second), coordinator.state.value.results)
        assertNull(coordinator.state.value.error)
    }

    @Test
    fun `late metadata cannot replace a newer query`() = runTest {
        val oldMetadata = CompletableDeferred<List<Track>>()
        val coordinator = SearchCoordinator(
            scope = this,
            search = { Result.success(listOf(if (it == "old") first else second)) },
            enrich = { songs ->
                if (songs.first().id == first.id) withContext(NonCancellable) { oldMetadata.await() }
                else songs
            },
        )
        coordinator.updateInput("old")
        coordinator.submit()
        runCurrent()
        // Metadata is optional: the usable result is already visible.
        assertEquals(listOf(first), coordinator.state.value.results)
        assertFalse(coordinator.state.value.loading)

        coordinator.updateInput("new")
        coordinator.submit()
        runCurrent()
        oldMetadata.complete(listOf(first.copy(album = "Late metadata")))
        runCurrent()
        assertEquals(listOf(second), coordinator.state.value.results)
    }

    @Test
    fun `clearing cancels pending work without resurfacing an error`() = runTest {
        val oldAnswer = CompletableDeferred<Result<List<Track>>>()
        val coordinator = SearchCoordinator(this, search = {
            withContext(NonCancellable) { oldAnswer.await() }
        })
        coordinator.updateInput("old")
        coordinator.submit()
        runCurrent()
        coordinator.updateInput("")
        oldAnswer.complete(Result.failure(IOException("old failure")))
        runCurrent()

        assertEquals("", coordinator.state.value.query)
        assertFalse(coordinator.state.value.loading)
        assertFalse(coordinator.state.value.searched)
        assertNull(coordinator.state.value.error)
    }

    @Test
    fun `failed search can be retried without editing the keyword`() = runTest {
        var calls = 0
        val coordinator = SearchCoordinator(this, search = {
            calls++
            if (calls == 1) Result.failure(IOException("连接失败"))
            else Result.success(listOf(first))
        })
        coordinator.updateInput("retry")
        coordinator.submit()
        runCurrent()
        assertNotNull(coordinator.state.value.error)
        assertFalse(coordinator.state.value.loading)

        coordinator.submit()
        runCurrent()
        assertEquals(2, calls)
        assertNull(coordinator.state.value.error)
        assertEquals(listOf(first), coordinator.state.value.results)
    }

    @Test
    fun `valid empty results and metadata failures remain successful searches`() = runTest {
        val coordinator = SearchCoordinator(
            scope = this,
            search = { Result.success(if (it == "empty") emptyList() else listOf(first)) },
            enrich = { throw IOException("metadata unavailable") },
        )
        coordinator.updateInput("empty")
        coordinator.submit()
        runCurrent()
        assertTrue(coordinator.state.value.searched)
        assertTrue(coordinator.state.value.results.isEmpty())
        assertNull(coordinator.state.value.error)

        coordinator.updateInput("song")
        coordinator.submit()
        runCurrent()
        assertEquals(listOf(first), coordinator.state.value.results)
        assertNull(coordinator.state.value.error)
        assertFalse(coordinator.state.value.loading)
    }
}
