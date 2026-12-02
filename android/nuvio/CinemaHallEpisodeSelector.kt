package com.nuvio.tv.core.torrent

/** Never guess which episode a multi-file torrent contains. Pure and unit-testable. */
internal object CinemaHallEpisodeSelector {
    private val video = Regex("""\.(mkv|mp4|m4v|avi|mov|ts|m2ts|webm|mpg|mpeg)$""", RegexOption.IGNORE_CASE)
    private val excluded = Regex("""(?:^|[/\\ ._-])(?:sample|trailer|трейлер)(?:[/\\ ._-]|$)""", RegexOption.IGNORE_CASE)
    private val se = Regex("""(?i)(?:^|[^a-z0-9])s(\d{1,2})[ ._-]*e(\d{1,3})(?!\d)""")
    private val cross = Regex("""(?i)(?:^|[^a-z0-9])(\d{1,2})x(\d{1,3})(?!\d)""")
    private val multi = Regex("""(?i)^(?:[ ._]*[-–][ ._]*(?:e\d|\d)|[ ._-]*e\d)""")

    fun select(files: List<Pair<Int, String>>, season: Int, episode: Int): Int? =
        files.filter { (_, path) ->
            if (!video.containsMatchIn(path) || excluded.containsMatchIn(path)) return@filter false
            val name = path.substringAfterLast('/').substringAfterLast('\\')
            val matches = (se.findAll(name) + cross.findAll(name)).toList()
            if (matches.size != 1) return@filter false
            val match = matches.single()
            !multi.containsMatchIn(name.substring(match.range.last + 1)) &&
                match.groupValues[1].toIntOrNull() == season &&
                match.groupValues[2].toIntOrNull() == episode
        }.singleOrNull()?.first
}
