package com.pullup.player.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal data class RecommendationState(
    val songs: List<Track> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

/** A refresh keeps the last usable result and shares any request already in progress. */
internal class RecommendationCoordinator(
    private val scope: CoroutineScope,
    private val load: suspend () -> Result<List<Track>>,
) {
    private val _state = MutableStateFlow(RecommendationState())
    val state = _state.asStateFlow()
    private var request: Job? = null

    fun refresh() {
        // Set loading before launch: repeated taps must also share a request not yet dispatched.
        if (_state.value.loading || request?.isActive == true || !scope.isActive) return
        _state.update { it.copy(loading = true, error = null) }
        request = scope.launch {
            try {
                val songs = load().getOrThrow()
                currentCoroutineContext().ensureActive()
                check(songs.isNotEmpty()) { "没有拿到数据" }
                _state.update { it.copy(songs = songs, error = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                val detail = failure.message?.takeIf { it.isNotBlank() } ?: "暂时无法获取推荐，请重试"
                _state.update { it.copy(error = "每日推荐加载失败：" + TextGuard.mask(detail)) }
            }
        }.also { job ->
            // Also runs when the owner is cancelled before the coroutine body can start.
            job.invokeOnCompletion { _state.update { it.copy(loading = false) } }
        }
    }
}
