package com.seuapp.music.data.innerTube

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.seuapp.music.data.api.InnerTubeApi
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Espelha o que o `ytmusicapi`/`yt-dlp` faz no playlist-converter: link da
 * playlist -> faixas. Fixtures com o mesmo formato do InnerTube real.
 */
class YouTubePlaylistDataSourceTest {

    private fun json(text: String): JsonObject =
        JsonParser.parseString(text).asJsonObject

    private fun musicItem(
        id: String,
        title: String,
        artists: String,
        duration: String,
        comment: String
    ): String = """
        {
          "musicResponsiveListItemRenderer": {
            "playlistItemData": {"videoId": "$id"},
            "flexColumns": [
              {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "$title"}]}}},
              {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "$artists"}]}}}
            ],
            "fixedColumns": [
              {"musicResponsiveListItemFixedColumnRenderer": {"text": {"runs": [{"text": "$duration"}]}}}
            ],
            "thumbnail": {
              "musicThumbnailRenderer": {
                "thumbnail": {"thumbnails": [{"url": "https://i.ytimg.com/vi/$id/hqdefault.jpg"}]}
              }
            },
            "menu": {"menuRenderer": {"items": []}}
          }
        }
    """.trimIndent()

    private fun page(items: List<String>, token: String? = null, title: String? = null): JsonObject {
        val continuation = if (token != null) {
            """{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"$token"}}}}"""
        } else ""
        val contents = (items + listOfNotNull(continuation.takeIf { it.isNotEmpty() })).joinToString(",")
        val micro = if (title != null) {
            ""","microformat":{"microformatDataRenderer":{"title":"$title"}}"""
        } else ""
        return json(
            """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "secondaryContents": {
                    "sectionListRenderer": {
                      "contents": [{
                        "musicPlaylistShelfRenderer": {
                          "contents": [ $contents ]
                        }
                      }]
                    }
                  }
                }
              }
              $micro
            }
            """.trimIndent()
        )
    }

    @Test
    fun `extrai playlist e video dos links`() {
        assertEquals(
            "PLMC9KNkIncKtPzgY-5rmhvj7fax8fdxoj",
            YouTubePlaylistDataSource.extractPlaylistId(
                "https://music.youtube.com/playlist?list=PLMC9KNkIncKtPzgY-5rmhvj7fax8fdxoj"
            )
        )
        assertEquals(
            "RDCLAK5uy_abc",
            YouTubePlaylistDataSource.extractPlaylistId(
                "https://www.youtube.com/watch?v=kPa7bsKwL-c&list=RDCLAK5uy_abc"
            )
        )
        assertNull(
            YouTubePlaylistDataSource.extractPlaylistId("https://youtu.be/kPa7bsKwL-c")
        )

        assertEquals(
            "kPa7bsKwL-c",
            YouTubePlaylistDataSource.extractVideoId("https://www.youtube.com/watch?v=kPa7bsKwL-c")
        )
        assertEquals(
            "kPa7bsKwL-c",
            YouTubePlaylistDataSource.extractVideoId("https://youtu.be/kPa7bsKwL-c")
        )
        assertEquals("kPa7bsKwL-c", YouTubePlaylistDataSource.extractVideoId("kPa7bsKwL-c"))
        assertNull(YouTubePlaylistDataSource.extractVideoId("nao e um link"))
    }

    @Test
    fun `le a primeira pagina com titulo, artistas, duracao e token`() {
        val root = page(
            items = listOf(
                musicItem(
                    id = "kPa7bsKwL-c",
                    title = "Die With A Smile",
                    artists = "Lady Gaga e Bruno Mars",
                    duration = "4:13",
                    comment = ""
                )
            ),
            token = "TOKEN_A",
            title = "Pop Music Playlist"
        )

        val parsed = YouTubePlaylistDataSource.parsePage(root)

        assertEquals(1, parsed.tracks.size)
        assertEquals("kPa7bsKwL-c", parsed.tracks[0].id)
        assertEquals("Die With A Smile", parsed.tracks[0].title)
        assertEquals("Lady Gaga e Bruno Mars", parsed.tracks[0].channel)
        assertEquals(253_000L, parsed.tracks[0].duration)
        assertEquals(
            "https://i.ytimg.com/vi/kPa7bsKwL-c/hqdefault.jpg",
            parsed.tracks[0].thumbnail
        )
        assertEquals("https://www.youtube.com/watch?v=kPa7bsKwL-c", parsed.tracks[0].url)
        assertEquals("TOKEN_A", parsed.nextToken)
        assertEquals("Pop Music Playlist", YouTubePlaylistDataSource.parseTitle(root))
    }

    @Test
    fun `le pagina de continuacao via appendContinuationItemsAction`() {
        val root = json(
            """
            {
              "onResponseReceivedActions": [{
                "appendContinuationItemsAction": {
                  "continuationItems": [
                    ${musicItem("aaaaaaaaaaa", "Segunda", "Artista B", "3:05", "")},
                    {"continuationItemRenderer": {"continuationEndpoint": {"continuationCommand": {"token": "TOKEN_B"}}}}
                  ]
                }
              }]
            }
            """.trimIndent()
        )

        val parsed = YouTubePlaylistDataSource.parsePage(root)

        assertEquals(1, parsed.tracks.size)
        assertEquals("aaaaaaaaaaa", parsed.tracks[0].id)
        assertEquals(185_000L, parsed.tracks[0].duration)
        assertEquals("TOKEN_B", parsed.nextToken)
    }

    @Test
    fun `ultima pagina sem continuation`() {
        val root = json(
            """
            {
              "onResponseReceivedActions": [{
                "appendContinuationItemsAction": {
                  "continuationItems": [
                    ${musicItem("bbbbbbbbbbb", "Fim", "Artista C", "2:00", "")}
                  ]
                }
              }]
            }
            """.trimIndent()
        )

        val parsed = YouTubePlaylistDataSource.parsePage(root)

        assertEquals(1, parsed.tracks.size)
        assertNull(parsed.nextToken)
    }

    @Test
    fun `aceita playlistVideoRenderer do cliente web`() {
        val root = json(
            """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "itemSectionRenderer": {
                              "contents": [{
                                "playlistVideoRenderer": {
                                  "videoId": "ccccccccccc",
                                  "title": {"runs": [{"text": "Video Web"}]},
                                  "ownerText": {"runs": [{"text": "Canal Web"}]},
                                  "lengthText": {"simpleText": "1:02:10"},
                                  "thumbnail": {"thumbnails": [{"url": "https://i.ytimg.com/vi/ccccccccccc/hqdefault.jpg"}]}
                                }
                              }]
                            }
                          }]
                        }
                      }
                    }
                  }]
                }
              }
            }
            """.trimIndent()
        )

        val parsed = YouTubePlaylistDataSource.parsePage(root)

        assertEquals(1, parsed.tracks.size)
        assertEquals("Video Web", parsed.tracks[0].title)
        assertEquals("Canal Web", parsed.tracks[0].channel)
        assertEquals(3_730_000L, parsed.tracks[0].duration)
    }

    @Test
    fun `pagina a playlist ate o fim e remove duplicados`() = runBlocking {
        val api = FakeApi(
            pages = listOf(
                page(
                    listOf(musicItem("kPa7bsKwL-c", "Primeira", "Artista A", "4:13", "")),
                    token = "TOKEN_A",
                    title = "Minha Playlist"
                ),
                page(
                    listOf(
                        musicItem("kPa7bsKwL-c", "Primeira", "Artista A", "4:13", ""),
                        musicItem("aaaaaaaaaaa", "Segunda", "Artista B", "3:05", "")
                    ),
                    token = "TOKEN_B"
                ),
                page(listOf(musicItem("bbbbbbbbbbb", "Terceira", "Artista C", "2:00", "")))
            )
        )

        val result = YouTubePlaylistDataSource(api).loadPlaylist("PLabc")

        assertEquals("Minha Playlist", result.title)
        assertEquals(listOf("kPa7bsKwL-c", "aaaaaaaaaaa", "bbbbbbbbbbb"), result.tracks.map { it.id })
        assertEquals(3, api.browseCalls)
    }

    @Test
    fun `video unico usa oembed`() = runBlocking {
        val api = FakeApi(
            pages = emptyList(),
            oembed = json(
                """
                {"title":"Video Unico","author_name":"Canal X","thumbnail_url":"https://i.ytimg.com/vi/kPa7bsKwL-c/hqdefault.jpg"}
                """.trimIndent()
            )
        )

        val result = YouTubePlaylistDataSource(api).load("https://youtu.be/kPa7bsKwL-c")

        assertEquals("Video Unico", result.title)
        assertEquals(1, result.tracks.size)
        assertEquals("kPa7bsKwL-c", result.tracks[0].id)
        assertEquals("Canal X", result.tracks[0].channel)
    }

    @Test
    fun `link invalido e playlist vazia dao erro claro`() = runBlocking {
        val emptyApi = FakeApi(pages = listOf(page(emptyList())))
        assertNotNull(
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { YouTubePlaylistDataSource(emptyApi).load("texto qualquer") }
            }.message
        )
        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking { YouTubePlaylistDataSource(FakeApi(listOf(page(emptyList())))).loadPlaylist("PLvazia") }
        }
        assertTrue(error.message!!.contains("Nenhuma faixa"))
    }

    private class FakeApi(
        private val pages: List<JsonObject>,
        private val oembed: JsonObject = JsonObject()
    ) : InnerTubeApi {
        var browseCalls: Int = 0
            private set

        override suspend fun search(key: String, prettyPrint: Boolean, body: JsonObject): JsonObject =
            JsonObject()

        override suspend fun player(
            key: String,
            prettyPrint: Boolean,
            clientId: String?,
            clientVersion: String?,
            userAgent: String?,
            apiFormatVersion: String?,
            body: JsonObject
        ): JsonObject = JsonObject()

        override suspend fun next(key: String, prettyPrint: Boolean, body: JsonObject): JsonObject =
            JsonObject()

        override suspend fun browse(
            key: String,
            prettyPrint: Boolean,
            clientId: String?,
            clientVersion: String?,
            userAgent: String?,
            body: JsonObject
        ): JsonObject {
            val page = pages.getOrNull(browseCalls) ?: JsonObject()
            browseCalls++
            return page
        }

        override suspend fun oembed(url: String, format: String): JsonObject = oembed

        override suspend fun timedText(url: String): String = ""
    }
}
