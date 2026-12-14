package com.freemusicplayer.app

import com.freemusicplayer.app.data.AiPlaylistMaker
import com.freemusicplayer.app.data.ImportItem
import com.freemusicplayer.app.data.SongMatcher
import com.freemusicplayer.app.data.SpotifyImportParser
import com.freemusicplayer.app.data.model.Source
import com.freemusicplayer.app.data.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ImportTest {
    private val playlistJson = """
        {"playlists":[{"name":"Road trip","lastModifiedDate":"2025-01-01","items":[
          {"track":{"trackName":"Night Owl","artistName":"Broke For Free","albumName":"x","trackUri":"spotify:track:1"},"episode":null},
          {"track":null,"episode":{"episodeName":"ep"}},
          {"track":{"trackName":"Monkeys Spinning Monkeys","artistName":"Kevin MacLeod"}}
        ]}]}
    """.trimIndent()

    @Test fun spotifyPlaylistJson() {
        val r = SpotifyImportParser.parse(playlistJson.toByteArray(), "Playlist1.json")
        assertEquals(1, r.size)
        assertEquals("Road trip", r[0].name)
        assertEquals(listOf(ImportItem("Night Owl", "Broke For Free"), ImportItem("Monkeys Spinning Monkeys", "Kevin MacLeod")), r[0].items)
    }

    @Test fun spotifyZipWithLibraryAndHistory() {
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                z.putNextEntry(ZipEntry("Spotify Account Data/Playlist1.json")); z.write(playlistJson.toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("Spotify Account Data/YourLibrary.json"))
                z.write("""{"tracks":[{"artist":"Lobo Loco","album":"a","track":"Hidden Places"}]}""".toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("Spotify Account Data/StreamingHistory_music_0.json"))
                z.write("""[{"artistName":"A","trackName":"One","msPlayed":1},{"artistName":"A","trackName":"One","msPlayed":1},{"artistName":"B","trackName":"Two","msPlayed":1}]""".toByteArray())
                z.closeEntry()
            }
        }.toByteArray()
        val r = SpotifyImportParser.parse(bytes, "my_spotify_data.zip")
        assertEquals(listOf("Road trip", "Liked Songs (from Spotify)", "Most played on Spotify"), r.map { it.name })
        assertEquals(ImportItem("One", "A"), r[2].items.first())
    }

    @Test fun csvAndText() {
        val csv = "Track URI,Track Name,Artist Name(s)\nx,\"Hello, World\",\"Someone, Other\"\ny,Song B,Band\n"
        val c = SpotifyImportParser.parse(csv.toByteArray(), "mix.csv")
        assertEquals("mix", c[0].name)
        assertEquals(listOf(ImportItem("Hello, World", "Someone"), ImportItem("Song B", "Band")), c[0].items)

        val t = SpotifyImportParser.parseText("1. Kevin MacLeod - Monkeys\nSunrise by Lobo Loco\n\nhttps://example.com\nJust a title", "x")!!
        assertEquals(listOf(ImportItem("Monkeys", "Kevin MacLeod"), ImportItem("Sunrise", "Lobo Loco"), ImportItem("Just a title", "")), t.items)
    }

    @Test fun matcherScores() {
        fun track(title: String, artist: String) = Track("audius:1", Source.AUDIUS, title, artist, streamUrl = "u")
        val item = ImportItem("Night Owl (Remastered 2011)", "Broke For Free")
        assertTrue(SongMatcher.score(item, track("Night Owl", "Broke For Free")) > 0.9)
        assertEquals(0.0, SongMatcher.score(item, track("Day Owl Song", "Someone Else")), 0.0)
    }

    @Test fun aiPlanParsing() {
        val answer = "Sure! ```json\n{\"title\":\"Rainy Day\",\"description\":\"Soft.\",\"tags\":[\"chillout\",\"piano\"]," +
            "\"audius_genres\":[\"Ambient\"],\"searches\":[\"rain\",\"soft piano\"]}\n```"
        val p = AiPlaylistMaker.parsePlan(answer)
        assertNotNull(p)
        assertEquals("Rainy Day", p!!.title)
        assertEquals(listOf("chillout", "piano"), p.tags)
        assertEquals(listOf("Ambient"), p.audiusGenres)
        assertNull(AiPlaylistMaker.parsePlan("no json here"))
    }
}

class SpotifyLinkTest {
    @Test fun ids() {
        assertEquals("playlist" to "37i9dQZF1DXcBWIGoYBM5M",
            com.freemusicplayer.app.data.SpotifyLink.parseId("Check this https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc"))
        assertEquals("album" to "4aawyAB9vmqN3uQ7FjRGTy",
            com.freemusicplayer.app.data.SpotifyLink.parseId("https://open.spotify.com/intl-de/album/4aawyAB9vmqN3uQ7FjRGTy"))
        assertNull(com.freemusicplayer.app.data.SpotifyLink.parseId("https://example.com/playlist/x"))
    }

    @Test fun embedPage() {
        val html = """<html><script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"state":{"data":{"entity":
            {"type":"playlist","name":"Chill Mix","trackList":[{"uri":"spotify:track:1","title":"Night Owl","subtitle":"Broke For Free, Someone"},
            {"uri":"spotify:track:2","title":"Sunrise","subtitle":"Lobo Loco"}]}}}}}}</script></html>"""
        val p = com.freemusicplayer.app.data.SpotifyLink.parseEmbed(html)!!
        assertEquals("Chill Mix", p.name)
        assertEquals(listOf(ImportItem("Night Owl", "Broke For Free"), ImportItem("Sunrise", "Lobo Loco")), p.items)
    }

    @Test fun webPlayerPage() {
        val json = """{"data":{"playlistV2":{"__typename":"Playlist","name":"High school","content":{"totalCount":230,"items":[
          {"itemV2":{"data":{"__typename":"Track","uri":"spotify:track:1","name":"Song One",
            "artists":{"items":[{"profile":{"name":"Artist A"}}]},
            "albumOfTrack":{"__typename":"Album","name":"Album X","artists":{"items":[{"profile":{"name":"Artist A"}}]}}}}},
          {"itemV2":{"data":{"__typename":"Track","uri":"spotify:track:2","name":"Song Two","artists":{"items":[{"profile":{"name":"B"}},{"profile":{"name":"C"}}]}}}}
        ]}}}}"""
        val p = com.freemusicplayer.app.data.SpotifyWebParser.parsePage(json)
        assertEquals("High school", p.name)
        assertEquals(230, p.total)
        assertEquals(listOf(ImportItem("Song One", "Artist A"), ImportItem("Song Two", "B")), p.items)
    }

    @Test fun embedToken() {
        val html = """{"session":{"accessToken":"BQAbcdefghijklmnopqrstuvwxyz_123","accessTokenExpirationTimestampMs":1}}"""
        assertEquals("BQAbcdefghijklmnopqrstuvwxyz_123", com.freemusicplayer.app.data.SpotifyLink.embedToken(html))
        assertNull(com.freemusicplayer.app.data.SpotifyLink.embedToken("<html></html>"))
    }

    @Test fun chatSongLine() {
        val m = com.freemusicplayer.app.data.MusicChat.parse("It's by Leonard Cohen, released in 1984.\nSONG: Hallelujah - Leonard Cohen")
        assertEquals("It's by Leonard Cohen, released in 1984.", m.text)
        assertEquals("Hallelujah - Leonard Cohen", m.song)
        assertNull(com.freemusicplayer.app.data.MusicChat.parse("Lo-fi is a relaxed style.").song)
    }
}
