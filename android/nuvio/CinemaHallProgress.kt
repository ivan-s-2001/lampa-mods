package com.nuvio.tv.ui.navigation

import android.content.Context
import org.json.JSONObject
import java.util.UUID

/** Durable local handoff for CinemaHall; Nuvio's own progress repository remains authoritative. */
internal object CinemaHallProgress {
    private const val PREFS = "cinemahall_player_bridge"
    private const val ITEMS = "items"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun register(context: Context, request: CinemaHallPlaybackRequest) {
        prefs(context).edit()
            .putString("catalogKey", request.catalogKey)
            .putString("videoId", request.videoId)
            .putString("session", UUID.randomUUID().toString())
            .apply()
    }

    @Synchronized
    fun snapshot(context: Context): JSONObject =
        runCatching { JSONObject(prefs(context).getString(ITEMS, "{}") ?: "{}") }
            .getOrElse { JSONObject() }

    @Synchronized
    fun record(context: Context, videoId: String?, season: Int?, episode: Int?,
               positionMs: Long, durationMs: Long, naturalEnd: Boolean) {
        if (videoId.isNullOrBlank() || durationMs <= 0L || positionMs < 1000L) return
        val prefs = prefs(context)
        if (prefs.getString("videoId", null) != videoId) return
        val key = prefs.getString("catalogKey", null) ?: return
        val session = prefs.getString("session", null) ?: return
        val items = snapshot(context)
        val old = items.optJSONObject(key)
        val completed = naturalEnd || positionMs.toDouble() / durationMs >= 0.95 ||
            (old?.optString("session") == session && old?.optBoolean("completed") == true)
        items.put(key, JSONObject().apply {
            put("season", season ?: JSONObject.NULL)
            put("episode", episode ?: JSONObject.NULL)
            put("time", positionMs.coerceAtMost(durationMs) / 1000.0)
            put("duration", durationMs / 1000.0)
            put("completed", completed)
            put("updated", System.currentTimeMillis())
            put("session", session)
        })
        while (items.length() > 100) {
            val oldest = items.keys().asSequence().filter { it != key }
                .minByOrNull { items.optJSONObject(it)?.optLong("updated") ?: 0L } ?: break
            items.remove(oldest)
        }
        prefs.edit().putString(ITEMS, items.toString()).apply()
    }
}
