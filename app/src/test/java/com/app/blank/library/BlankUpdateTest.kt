package com.app.blank.library

import org.junit.Assert.assertEquals
import org.junit.Test
import com.app.blank.spotify.SpotifyParse
import kotlinx.serialization.json.Json

class BlankUpdateTest {
    @Test fun playlistAndAlbumStayDistinct() {
        val t = com.app.blank.catalog.Track(album=com.app.blank.catalog.AlbumRef(id="album",name="Record"))
        val inList = HistoryItem(t,5,"spotify:playlist:p","Mix")
        val cards = HomeRepository.recentContexts(listOf(inList,inList,HistoryItem(t,2)),emptyList())
        assertEquals(2,cards.size)
        assertEquals(Destination.Playlist("spotify:playlist:p"),cards.first().destination)
    }

    @Test fun releaseGenres() {
        val catalog = """{"results":[{"artistName":"Cheema Y & Gur Sidhu","collectionName":"Area 51","primaryGenreName":"Punjabi"},{"artistName":"Karan Aujla","collectionName":"AUJLA SZN 1 - EP","primaryGenreName":"Hip-Hop/Rap"}]}"""
        val genre = com.app.blank.ui.collection.GenreLookup
        assertEquals("Punjabi",genre.match("Cheema Y, Gur Sidhu","Area 51",catalog))
        assertEquals("Hip-Hop/Rap",genre.match("Karan Aujla","AUJLA SZN 1",catalog))
        assertEquals("",genre.match("Karan Aujla","Area 51",catalog))
    }

    @Test fun names() {
        assertEquals(1, nextPlaylistNumber(emptyList(),0))
        assertEquals(5, nextPlaylistNumber(listOf("Old"),4))
        assertEquals(3, nextPlaylistNumber(listOf("My Playlist #2"),0))
    }

    @Test fun profileResults() {
        val res = SpotifyParse.parseSearch(Json.parseToJsonElement("""{"searchV2":{"users":{"items":[{"data":{"uri":"spotify:user:friend","name":"Friend"}},{"data":{}}]}}}"""))
        assertEquals("friend",res.profiles.single().id)
    }
}
