package com.seuapp.music.data.external

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Parsers dos links de Spotify (embed) e Deezer (API pública), com o mesmo
 * formato observado nas respostas reais.
 */
class ExternalPlaylistSourceTest {

    @Test
    fun `detecta spotify deezer e links curtos`() {
        assertEquals(
            ExternalPlaylistSource.SPOTIFY,
            ExternalPlaylistSource.detect("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M")
        )
        assertEquals(
            ExternalPlaylistSource.SPOTIFY,
            ExternalPlaylistSource.detect("https://spotify.link/abc123")
        )
        assertEquals(
            ExternalPlaylistSource.DEEZER,
            ExternalPlaylistSource.detect("https://www.deezer.com/br/playlist/908622995")
        )
        assertEquals(
            ExternalPlaylistSource.DEEZER,
            ExternalPlaylistSource.detect("link.deezer.com/xyz")
        )
        assertNull(ExternalPlaylistSource.detect("https://example.com/playlist"))
    }

    @Test
    fun `le playlist do embed do spotify`() {
        val json = """
            {
              "props": {"pageProps": {"state": {"data": {"entity": {
                "type": "playlist",
                "name": "Minha Playlist",
                "title": "Minha Playlist",
                "trackList": [
                  {"title": "Stop The Wedding!", "subtitle": "Ashe", "duration": 198840},
                  {"title": "Song 2", "subtitle": "Artist A,\u00a0Artist B"}
                ]
              }}}}}
            }
        """.trimIndent()
        val html = """<script id="__NEXT_DATA__" type="application/json">$json</script>"""

        val parsed = ExternalPlaylistSource.parseSpotifyEmbed(html)

        assertNotNull(parsed)
        assertEquals("Minha Playlist", parsed!!.title)
        assertEquals(ExternalPlaylistSource.SPOTIFY, parsed.source)
        assertEquals(2, parsed.songs.size)
        assertEquals("Stop The Wedding!", parsed.songs[0].title)
        assertEquals("Ashe", parsed.songs[0].artist)
        assertEquals("Song 2", parsed.songs[1].title)
        assertEquals("Artist A, Artist B", parsed.songs[1].artist)
    }

    @Test
    fun `le faixa unica do spotify usando artists`() {
        val json = """
            {
              "props": {"pageProps": {"state": {"data": {"entity": {
                "type": "track",
                "name": "Stop The Wedding!",
                "title": "Stop The Wedding!",
                "artists": [{"name": "Ashe"}]
              }}}}}
            }
        """.trimIndent()
        val html = """<script id="__NEXT_DATA__" type="application/json">$json</script>"""

        val parsed = ExternalPlaylistSource.parseSpotifyEmbed(html)

        assertNotNull(parsed)
        assertEquals(1, parsed!!.songs.size)
        assertEquals("Stop The Wedding!", parsed.songs[0].title)
        assertEquals("Ashe", parsed.songs[0].artist)
    }

    @Test
    fun `html sem NEXT_DATA nao quebra`() {
        assertNull(ExternalPlaylistSource.parseSpotifyEmbed("<html>erro</html>"))
    }

    @Test
    fun `le playlist do deezer com fallback de artista`() {
        val root = JsonParser.parseString(
            """
            {
              "title": "Discovery",
              "artist": {"name": "Daft Punk"},
              "tracks": {"data": [
                {"title": "One More Time", "artist": {"name": "Daft Punk"}},
                {"title": "Aerodynamic"}
              ]}
            }
            """.trimIndent()
        ).asJsonObject

        val songs = ExternalPlaylistSource.parseDeezerPage(root, root.getAsJsonObject("artist").get("name").asString)

        assertEquals(2, songs.size)
        assertEquals("One More Time", songs[0].title)
        assertEquals("Daft Punk", songs[0].artist)
        assertEquals("Aerodynamic", songs[1].title)
        assertEquals("Daft Punk", songs[1].artist)
    }

    @Test
    fun `le top do artista do deezer`() {
        val root = JsonParser.parseString(
            """
            {"data":[
              {"title":"Get Lucky","artist":{"name":"Daft Punk"}},
              {"title":"Instant Crush","artist":{"name":"Daft Punk"}}
            ]}
            """.trimIndent()
        ).asJsonObject

        val songs = ExternalPlaylistSource.parseDeezerPage(root)

        assertEquals(2, songs.size)
        assertEquals("Get Lucky", songs[0].title)
        assertEquals("Daft Punk", songs[0].artist)
    }

    @Test
    fun `le faixa unica do deezer`() {
        val root = JsonParser.parseString(
            """
            {"title":"Harder, Better, Faster, Stronger","artist":{"name":"Daft Punk"}}
            """.trimIndent()
        ).asJsonObject

        val songs = ExternalPlaylistSource.parseDeezerPage(root)

        assertEquals(1, songs.size)
        assertEquals("Daft Punk", songs[0].artist)
    }
}
