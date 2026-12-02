package com.pullup.player.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class SearchState(
    val input: String = "",
    val query: String = "",
    val results: List<Track> = emptyList(),
    val loading: Boolean = false,
    val searched: Boolean = false,
    val error: String? = null,
)

/** One task owns both the debounce and request, including submissions from the keyboard. */
internal class SearchCoordinator(
    private val scope: CoroutineScope,
    private val search: suspend (String) -> Result<List<Track>>,
    private val enrich: suspend (List<Track>) -> List<Track> = { it },
    private val onSearch: (String) -> Unit = {},
    private val debounceMs: Long = 280L,
) {
    private val _state = MutableStateFlow(SearchState())
    val state: StateFlow<SearchState> = _state.asStateFlow()

    private var job: Job? = null
    private var generation = 0L
    private var requestStarted = false

    fun updateInput(input: String) {
        if (input.trim() == _state.value.input.trim()) {
            _state.value = _state.value.copy(input = input)
            return
        }
        schedule(input, debounceMs)
    }

    /** Submit immediately, or retry a completed request; an in-flight request is shared. */
    fun submit() {
        if (_state.value.input.isBlank() || (requestStarted && job?.isActive == true)) return
        schedule(_state.value.input, 0L)
    }

    private fun schedule(input: String, waitMs: Long) {
        val token = ++generation
        job?.cancel()
        requestStarted = false
        val query = input.trim()
        _state.value = SearchState(input = input, query = query, loading = query.isNotEmpty())
        if (query.isEmpty()) {
            job = null
            return
        }
        job = scope.launch {
            if (waitMs > 0L) delay(waitMs)
            requestStarted = true
            try {
                onSearch(query)
                val songs = search(query).getOrThrow()
                currentCoroutineContext().ensureActive()
                if (generation != token) return@launch
                // Display usable results immediately; metadata must not hold up search.
                _state.value = _state.value.copy(results = songs, loading = false, searched = true)
                if (songs.isEmpty()) return@launch

                val enriched = try {
                    enrich(songs)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    emptyList()
                }
                currentCoroutineContext().ensureActive()
                if (generation != token) return@launch
                val byKey = enriched.associateBy { it.playbackKey }
                _state.value = _state.value.copy(results = songs.map { byKey[it.playbackKey] ?: it })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (generation == token) {
                    _state.value = _state.value.copy(
                        loading = false,
                        searched = true,
                        error = "搜索失败：" + TextGuard.mask(failure.message ?: "暂时无法搜索，请重试"),
                    )
                }
            } finally {
                if (generation == token) requestStarted = false
            }
        }
    }
}
