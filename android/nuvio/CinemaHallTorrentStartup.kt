package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.ui.navigation.CinemaHallSources
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Original Nuvio's HTTP autoplay fallback excludes direct torrents. Use its
 * selection policy but extend the preparation ladder to this catalog's P2P
 * snapshot. Cancellation (Back, shutdown) never advances to another release.
 */
internal suspend fun PlayerRuntimeController.prepareCinemaHallInitialTorrent(initialHash: String): String {
    val snapshot = CinemaHallSources.forVideo(currentVideoId)
        ?: return startTorrentStream(initialHash, navigationArgs.fileIdx, navigationArgs.filename, navigationArgs.torrentTrackers)
    val settings = playerSettingsDataStore.playerSettings.first()
    val ordered = CinemaHallSources.ordered(snapshot, settings)
    require(ordered.isNotEmpty()) { "No CinemaHall source matches the native autoplay preferences" }
    val canRetry = snapshot.automatic && settings.streamAutoPlayFallbackOnFailure
    val attempts = if (canRetry) (settings.streamAutoPlayFallbackMaxSources + 1).coerceIn(1, 6) else 1
    val timeoutMs = settings.streamAutoPlayFallbackStartupTimeoutSeconds.coerceIn(10, 90) * 1000L
    var last: Exception? = null
    for (stream in ordered.take(attempts)) {
        val hash = stream.getEffectiveInfoHash() ?: continue
        val trackers = stream.sources.orEmpty().filter { it.startsWith("tracker:") }.map { it.removePrefix("tracker:") }
        currentTorrentSources = stream.sources
        currentFilename = null
        _uiState.update {
            it.copy(currentStreamName = stream.name, currentStreamInfoHash = hash,
                currentStreamFileIdx = stream.fileIdx, currentStreamDescription = stream.description,
                currentStreamAddonName = stream.addonName, error = null)
        }
        try {
            val result = if (canRetry) withTimeoutOrNull(timeoutMs) {
                startTorrentStream(hash, stream.fileIdx, null, trackers)
            } else startTorrentStream(hash, stream.fileIdx, null, trackers)
            if (result != null) return result
            last = IllegalStateException("Torrent preparation timed out")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            last = error
        }
    }
    throw last ?: IllegalStateException("No playable torrent source")
}
