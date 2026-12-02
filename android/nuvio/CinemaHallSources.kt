package com.nuvio.tv.ui.navigation

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.core.player.StreamAutoPlaySelector
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.StreamAutoPlayMode
import org.json.JSONObject

/** One bounded, in-memory catalog snapshot. Never mixes sources from two episodes. */
internal object CinemaHallSources {
    data class Snapshot(val videoId: String, val automatic: Boolean, val streams: List<Stream>)
    @Volatile private var active: Snapshot? = null

    fun register(request: CinemaHallPlaybackRequest, json: JSONObject) {
        val videoId = request.videoId
        val initial = request.infoHash
        if (videoId.isNullOrBlank() || initial.isNullOrBlank()) {
            active = null
            return
        }
        val candidates = json.optJSONArray("candidates")
        val ordered = buildList {
            add(request.asStream())
            if (candidates != null) {
                for (i in 0 until minOf(candidates.length(), 12)) {
                    val candidate = candidates.optJSONObject(i) ?: continue
                    val copy = JSONObject(json.toString())
                    copy.remove("candidates")
                    copy.remove("fileIdx")
                    copy.remove("filename")
                    copy.put("infoHash", candidate.optString("infoHash"))
                    copy.put("streamName", candidate.optString("streamName"))
                    copy.put("trackers", candidate.optJSONArray("trackers"))
                    copy.put("sourceDescription", candidate.optString("description"))
                    runCatching { CinemaHallPlaybackRequest.from(copy).asStream() }.getOrNull()?.let { add(it) }
                }
            }
        }.distinctBy { it.getEffectiveInfoHash()?.lowercase() }
        active = Snapshot(videoId, json.optBoolean("automatic", false), ordered)
    }

    fun forVideo(videoId: String?): Snapshot? = active?.takeIf { it.videoId == videoId }

    fun ordered(snapshot: Snapshot, settings: PlayerSettings): List<Stream> {
        if (!snapshot.automatic) return snapshot.streams
        val mode = if (settings.streamAutoPlayMode == StreamAutoPlayMode.MANUAL)
            StreamAutoPlayMode.FIRST_STREAM else settings.streamAutoPlayMode
        val remaining = snapshot.streams.toMutableList()
        return buildList {
            while (remaining.isNotEmpty()) {
                val picked = StreamAutoPlaySelector.selectAutoPlayStream(
                    streams = remaining, mode = mode,
                    regexPattern = settings.streamAutoPlayRegex,
                    source = settings.streamAutoPlaySource,
                    installedAddonNames = setOf("CinemaHall"),
                    selectedAddons = settings.streamAutoPlaySelectedAddons,
                    selectedPlugins = settings.streamAutoPlaySelectedPlugins
                ) ?: break
                add(picked)
                remaining.remove(picked)
            }
        }
    }

    private fun CinemaHallPlaybackRequest.asStream() = Stream(
        name = streamName, title = streamName, description = sourceDescription,
        url = null, ytId = null, infoHash = infoHash, fileIdx = fileIdx,
        externalUrl = null, behaviorHints = null, addonName = "CinemaHall",
        addonLogo = null, sources = trackers.map { "tracker:$it" }
    )
}
