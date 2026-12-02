package com.nuvio.tv.ui.navigation

import android.net.Uri
import org.json.JSONObject

/**
 * Validates the catalog-to-player boundary. It deliberately does not resolve,
 * buffer, decode or render media: all of that remains upstream Nuvio code.
 */
internal data class CinemaHallPlaybackRequest(
    val url: String,
    val title: String,
    val contentId: String?,
    val videoId: String?,
    val contentType: String,
    val season: Int?,
    val episode: Int?,
    val infoHash: String?,
    val fileIdx: Int?,
    val filename: String?,
    val poster: String?,
    val backdrop: String?,
    val streamName: String?,
    val trackers: List<String>
) {
    fun route(): String = Screen.Player.createRoute(
        streamUrl = url,
        title = title,
        contentId = contentId,
        videoId = videoId,
        contentType = contentType,
        contentName = title,
        season = season,
        episode = episode,
        poster = poster,
        backdrop = backdrop,
        streamName = streamName,
        infoHash = infoHash,
        fileIdx = fileIdx,
        filename = filename,
        sources = trackers.map { "tracker:$it" },
        returnToHomeOnBack = true,
        addonName = "CinemaHall"
    )

    companion object {
        private val V1 = Regex("^[a-fA-F0-9]{40}$")
        private fun JSONObject.string(key: String): String? =
            optString(key, "").trim().takeIf { it.isNotEmpty() && it.length <= 8192 }
        private fun http(value: String?): String? = value?.takeIf {
            val uri = Uri.parse(it)
            uri.scheme in listOf("http", "https") &&
                !uri.host.isNullOrBlank() && uri.userInfo == null
        }
        private fun JSONObject.integer(key: String): Int? =
            if (has(key) && !isNull(key)) {
                get(key).toString().toIntOrNull()?.also { require(it >= 0) }
                    ?: error("Invalid $key")
            } else null

        fun from(json: JSONObject): CinemaHallPlaybackRequest {
            require(json.optString("action") == "play") { "Unsupported action" }
            val title = json.string("title")?.take(512) ?: error("Missing title")
            val hash = json.string("infoHash")?.let {
                require(V1.matches(it)) { "Only verified v1 info-hashes are supported in this preview" }
                it.lowercase()
            }
            val type = json.optString("contentType", "movie")
            require(type == "movie" || type == "series") { "Unsupported content type" }
            val season = json.integer("season")
            val episode = json.integer("episode")
            val file = json.integer("fileIdx")
            val filename = json.string("filename")
            if (type == "series") {
                require(season != null && episode != null && episode > 0) { "Missing episode identity" }
                require(hash == null || file != null || filename != null) {
                    "Torrent episode requires a verified file index or filename"
                }
            }
            val url = hash?.let { "torrent://$it" } ?: http(json.string("url"))
                ?: error("Expected HTTP(S) URL or torrent info-hash")
            val trackers = json.optJSONArray("trackers")?.let { array ->
                (0 until minOf(array.length(), 32)).mapNotNull { i ->
                    array.optString(i).takeIf { value ->
                        val uri = Uri.parse(value)
                        value.length <= 2048 &&
                            uri.scheme in listOf("udp", "http", "https") &&
                            !uri.host.isNullOrBlank() && uri.userInfo == null
                    }
                }.distinct()
            }.orEmpty()
            return CinemaHallPlaybackRequest(
                url, title, json.string("contentId"), json.string("videoId"),
                type, season, episode, hash, file, filename,
                http(json.string("poster")), http(json.string("backdrop")),
                json.string("streamName"), trackers
            )
        }
    }
}
