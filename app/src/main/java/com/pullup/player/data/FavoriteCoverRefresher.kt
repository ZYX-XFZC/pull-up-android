package com.pullup.player.data

import kotlinx.coroutines.CancellationException

/** Fills missing artwork for existing remote favorites without re-adding removed songs. */
internal class FavoriteCoverRefresher(
    private val favorites: Favorites,
    private val enrich: suspend (List<Track>) -> List<Track>,
) {
    private val attemptedKeys = mutableSetOf<String>()

    suspend fun refreshMissingCovers(): Int {
        val pending = favorites.list()
            .filter { !it.local && it.hasRemoteIdentity && it.cover.isBlank() }
            .filter { attemptedKeys.add(it.playbackKey) }
        if (pending.isEmpty()) return 0

        return try {
            favorites.fillMissingCovers(enrich(pending))
        } catch (cancelled: CancellationException) {
            // Let a later composition retry if the page was left while the request was running.
            attemptedKeys.removeAll(pending.map { it.playbackKey }.toSet())
            throw cancelled
        } catch (_: Exception) {
            // Don't repeat a failed request on every StateFlow update. Re-entering the library
            // creates a new refresher and permits one more automatic attempt.
            0
        }
    }
}
