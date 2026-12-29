package com.app.shadetube.ui.search

import com.app.shadetube.catalog.*
import org.junit.Assert.assertEquals
import org.junit.Test

class TopMatchTest {
    private val data = SearchResults(
        tracks = listOf(Track(name = "Echo live"), Track(name = "Echo", artists = listOf(ArtistRef(name = "Nova")))),
        artists = listOf(Artist(name = "Nova")), albums = listOf(Album(name = "Echoes"))
    )

    @Test fun laterExactSongKeepsIndex() = assertEquals(SearchResultTab.Songs to 1, topMatch("echo", data))
    @Test fun titleAndArtist() = assertEquals(SearchResultTab.Songs to 1, topMatch("Nova - Echo", data))
    @Test fun exactArtist() = assertEquals(SearchResultTab.Artists to 0, topMatch("nova", data))
    @Test fun exactAlbum() = assertEquals(SearchResultTab.Albums to 0, topMatch("echoes", data))
    @Test fun songWinsEqualRank() = assertEquals(SearchResultTab.Songs to 0,
        topMatch("Nova", data.copy(tracks = listOf(Track(name = "Nova")))))
}
