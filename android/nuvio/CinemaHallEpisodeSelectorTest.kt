package com.nuvio.tv.core.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CinemaHallEpisodeSelectorTest {
    @Test fun exactEpisode() {
        assertEquals(7, CinemaHallEpisodeSelector.select(listOf(
            2 to "Show.S01E01.mkv", 7 to "Show.S01E02.mkv",
            8 to "sample/Show.S01E02.mkv", 9 to "Show.S01E02.srt"
        ), 1, 2))
        assertEquals(3, CinemaHallEpisodeSelector.select(listOf(3 to "Show.2x03.mp4"), 2, 3))
    }
    @Test fun refusesAmbiguousOrUnmatched() {
        assertNull(CinemaHallEpisodeSelector.select(listOf(1 to "Show.S01E02-E03.mkv"), 1, 2))
        assertNull(CinemaHallEpisodeSelector.select(listOf(1 to "Show.S01E02E03.mkv"), 1, 2))
        assertNull(CinemaHallEpisodeSelector.select(listOf(1 to "Show.S01E03.mkv"), 1, 2))
        assertNull(CinemaHallEpisodeSelector.select(listOf(1 to "Show.S01E02.mkv", 2 to "Show.S01E02.mp4"), 1, 2))
        assertNull(CinemaHallEpisodeSelector.select(listOf(1 to "Show.S01E20.mkv"), 1, 2))
    }
}
