package com.pullup.player

import com.pullup.player.data.RecommendationCoordinator
import com.pullup.player.data.Track
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RecommendationCoordinatorTest {
    private val previous = Track(id = 11, name = "Previous recommendation")
    private val fresh = Track(id = 12, name = "Fresh recommendation")

    @Test
    fun `rapid refreshes share a request before dispatch and while awaiting its response`() = runTest {
        val answer = CompletableDeferred<Result<List<Track>>>()
        var calls = 0
        val coordinator = RecommendationCoordinator(this) {
            calls++
            answer.await()
        }

        coordinator.refresh()
        coordinator.refresh()
        assertTrue(coordinator.state.value.loading)
        runCurrent()
        assertEquals(1, calls)

        repeat(5) { coordinator.refresh() }
        runCurrent()
        assertEquals(1, calls)
        assertTrue(coordinator.state.value.loading)

        answer.complete(Result.success(listOf(fresh)))
        runCurrent()
        assertEquals(listOf(fresh), coordinator.state.value.songs)
        assertFalse(coordinator.state.value.loading)
        assertNull(coordinator.state.value.error)
    }

    @Test
    fun `failed refresh retains usable songs and retry clears the error before awaiting recovery`() = runTest {
        val recovery = CompletableDeferred<Result<List<Track>>>()
        var calls = 0
        val coordinator = RecommendationCoordinator(this) {
            when (++calls) {
                1 -> Result.success(listOf(previous))
                2 -> Result.failure(IOException("连接失败"))
                else -> recovery.await()
            }
        }
        coordinator.refresh()
        runCurrent()
        coordinator.refresh()
        runCurrent()

        assertEquals(listOf(previous), coordinator.state.value.songs)
        assertEquals("每日推荐加载失败：连接失败", coordinator.state.value.error)
        assertFalse(coordinator.state.value.loading)

        coordinator.refresh()
        assertNull(coordinator.state.value.error)
        assertTrue(coordinator.state.value.loading)
        assertEquals(listOf(previous), coordinator.state.value.songs)
        runCurrent()
        recovery.complete(Result.success(listOf(fresh)))
        runCurrent()

        assertEquals(3, calls)
        assertEquals(listOf(fresh), coordinator.state.value.songs)
        assertFalse(coordinator.state.value.loading)
        assertNull(coordinator.state.value.error)
    }

    @Test
    fun `empty recommendations do not erase the last usable playlist`() = runTest {
        var calls = 0
        val coordinator = RecommendationCoordinator(this) {
            Result.success(if (++calls == 1) listOf(previous) else emptyList())
        }
        coordinator.refresh()
        runCurrent()
        coordinator.refresh()
        runCurrent()

        assertEquals(listOf(previous), coordinator.state.value.songs)
        assertEquals("每日推荐加载失败：没有拿到数据", coordinator.state.value.error)
        assertFalse(coordinator.state.value.loading)
    }

    @Test
    fun `cancelled result is not displayed as a network error and allows another refresh`() = runTest {
        var calls = 0
        val coordinator = RecommendationCoordinator(this) {
            if (++calls == 1) Result.failure(CancellationException("request cancelled"))
            else Result.success(listOf(fresh))
        }
        coordinator.refresh()
        runCurrent()
        assertFalse(coordinator.state.value.loading)
        assertNull(coordinator.state.value.error)

        coordinator.refresh()
        runCurrent()
        assertEquals(2, calls)
        assertEquals(listOf(fresh), coordinator.state.value.songs)
    }

    @Test
    fun `response that ignores owner cancellation cannot publish songs or errors`() = runTest {
        val owner = SupervisorJob(coroutineContext[Job])
        val answer = CompletableDeferred<Result<List<Track>>>()
        val coordinator = RecommendationCoordinator(CoroutineScope(coroutineContext + owner)) {
            withContext(NonCancellable) { answer.await() }
        }
        coordinator.refresh()
        runCurrent()
        owner.cancel()
        answer.complete(Result.success(listOf(fresh)))
        runCurrent()

        assertTrue(coordinator.state.value.songs.isEmpty())
        assertFalse(coordinator.state.value.loading)
        assertNull(coordinator.state.value.error)
    }

    @Test
    fun `cancelling before dispatch releases loading without starting a request`() = runTest {
        val owner = SupervisorJob(coroutineContext[Job])
        var calls = 0
        val coordinator = RecommendationCoordinator(CoroutineScope(coroutineContext + owner)) {
            calls++
            Result.success(listOf(fresh))
        }
        coordinator.refresh()
        owner.cancel()
        runCurrent()

        assertEquals(0, calls)
        assertFalse(coordinator.state.value.loading)
        assertNull(coordinator.state.value.error)
    }
}
