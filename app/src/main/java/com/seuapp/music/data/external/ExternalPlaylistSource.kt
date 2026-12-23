package com.seuapp.music.data.external

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.seuapp.music.data.importing.ImportSong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Playlist/álbum/faixa de Spotify ou Deezer a partir do link.
 * Só metadados (título/artista) — quem acha a faixa tocável é a busca normal
 * do Groovix. Espelha os `sources/spotify.py` e `sources/deezer.py` da
 * referência, sem precisar de backend/credenciais.
 */
data class ExternalPlaylist(
    val title: String?,
    val source: String,
    val songs: List<ImportSong>
)

class ExternalPlaylistSource(
    private val http: OkHttpClient = defaultHttp()
) {
    companion object {
        const val SPOTIFY = "Spotify"
        const val DEEZER = "Deezer"

        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/126.0 Safari/537.36"
        private const val MAX_TRACKS = 2000
        private const val MAX_PAGES = 30

        private val SPOTIFY_SHORT = Regex(
            "(?:https?://)?(?:spotify\\.link|link\\.tospotify\\.com)/",
            RegexOption.IGNORE_CASE
        )
        private val DEEZER_SHORT = Regex(
            "(?:https?://)?(?:link\\.deezer\\.com|deezer\\.page\\.link)/",
            RegexOption.IGNORE_CASE
        )
        private val SPOTIFY_URL = Regex(
            "spotify\\.com/(?:intl-[a-z]{2}/)?(?:embed/)?(playlist|album|track)/([A-Za-z0-9]+)",
            RegexOption.IGNORE_CASE
        )
        private val DEEZER_URL = Regex(
            "deezer\\.com/(?:[a-z]{2}(?:-[a-z]{2})?/)?(playlist|album|track|artist)/(\\d+)",
            RegexOption.IGNORE_CASE
        )
        private val NEXT_DATA = Regex(
            "<script[^>]*id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>",
            RegexOption.DOT_MATCHES_ALL
        )

        /** "Spotify" / "Deezer" / null — aceita link curto e URL sem esquema. */
        fun detect(rawUrl: String): String? {
            val url = rawUrl.trim().lowercase()
            return when {
                url.contains("spotify.com") || url.contains("spotify.link") ||
                    url.contains("link.tospotify.com") -> SPOTIFY
                url.contains("deezer.com") || url.contains("deezer.page.link") ||
                    url.contains("link.deezer.com") -> DEEZER
                else -> null
            }
        }

        /** Lê o JSON público do embed do Spotify (playlist/álbum/faixa). */
        internal fun parseSpotifyEmbed(html: String): ExternalPlaylist? {
            val match = NEXT_DATA.find(html) ?: return null
            val root = try {
                JsonParser.parseString(match.groupValues[1]).asJsonObject
            } catch (_: Exception) {
                return null
            }
            val entity = root.obj("props")
                ?.obj("pageProps")
                ?.obj("state")
                ?.obj("data")
                ?.obj("entity")
                ?: return null

            val title = entity.str("name")?.clean()?.takeIf { it.isNotEmpty() }
                ?: entity.str("title")?.clean()
            val trackList = entity.arr("trackList")
            val items: List<JsonObject> = when {
                trackList != null && trackList.size() > 0 ->
                    trackList.mapNotNull { it.asObjectOrNull() }
                entity.str("title") != null -> listOf(entity)
                else -> emptyList()
            }

            val songs = items.mapNotNull { parseSpotifySong(it) }
            return ExternalPlaylist(title, SPOTIFY, songs)
        }

        /** Lê uma página da API do Deezer (playlist/álbum/faixa/artista). */
        internal fun parseDeezerPage(
            root: JsonObject,
            fallbackArtist: String? = null
        ): List<ImportSong> {
            val tracks = root.obj("tracks")?.arr("data")
            val data = root.arr("data")
            return when {
                tracks != null -> tracks.mapNotNull {
                    parseDeezerSong(it.asObjectOrNull(), fallbackArtist)
                }
                data != null -> data.mapNotNull {
                    parseDeezerSong(it.asObjectOrNull(), fallbackArtist)
                }
                root.str("title") != null ->
                    listOfNotNull(parseDeezerSong(root, fallbackArtist))
                else -> emptyList()
            }
        }

        private fun parseSpotifySong(item: JsonObject): ImportSong? {
            val title = item.str("title")?.clean().orEmpty()
            if (title.isEmpty()) return null
            val artists = item.arr("artists")
                ?.mapNotNull { it.asObjectOrNull()?.str("name")?.clean() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
            val artist = if (artists.isNotEmpty()) {
                artists.joinToString(", ")
            } else {
                item.str("subtitle")?.clean().orEmpty()
            }
            return ImportSong(title, artist)
        }

        private fun parseDeezerSong(item: JsonObject?, fallbackArtist: String?): ImportSong? {
            if (item == null) return null
            val title = item.str("title")?.clean().orEmpty()
            if (title.isEmpty()) return null
            val artist = item.obj("artist")?.str("name")?.clean()
                ?.takeIf { it.isNotEmpty() }
                ?: fallbackArtist.orEmpty()
            return ImportSong(title, artist)
        }

        private fun String.clean(): String =
            replace('\u00A0', ' ').replace(Regex("\\s+"), " ").trim()

        private fun defaultHttp(): OkHttpClient =
            OkHttpClient.Builder()
                .followRedirects(true)
                .followSslRedirects(true)
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build()

        private fun JsonElement.asObjectOrNull(): JsonObject? =
            if (isJsonObject) asJsonObject else null

        private fun JsonObject.obj(name: String): JsonObject? =
            if (has(name) && get(name).isJsonObject) getAsJsonObject(name) else null

        private fun JsonObject.arr(name: String): JsonArray? =
            if (has(name) && get(name).isJsonArray) getAsJsonArray(name) else null

        private fun JsonObject.str(name: String): String? =
            if (has(name) && !get(name).isJsonNull) {
                try { get(name).asString } catch (_: Exception) { null }
            } else null
    }

    suspend fun load(rawUrl: String): ExternalPlaylist {
        val url = normalize(rawUrl)
        return when (detect(url)) {
            SPOTIFY -> loadSpotify(url)
            DEEZER -> loadDeezer(url)
            else -> throw IllegalArgumentException(
                "Link não reconhecido. Use um link do Spotify ou do Deezer."
            )
        }
    }

    // ---------- Spotify ----------

    private suspend fun loadSpotify(rawUrl: String): ExternalPlaylist {
        val url = canonical(rawUrl)
        val match = SPOTIFY_URL.find(url)
            ?: throw IllegalArgumentException(
                "Link do Spotify inválido. Use playlist, álbum ou faixa."
            )
        val kind = match.groupValues[1].lowercase()
        val id = match.groupValues[2]

        val html = try {
            fetchText("https://open.spotify.com/embed/$kind/$id")
        } catch (e: Exception) {
            throw IllegalStateException(
                "Spotify: não consegui abrir o link público (pode ser privado ou estar fora do ar).",
                e
            )
        }
        val playlist = parseSpotifyEmbed(html)
            ?: throw IllegalStateException(
                "Spotify: não consegui ler os dados públicos do link."
            )
        if (playlist.songs.isEmpty()) {
            throw IllegalStateException("Spotify: nenhuma faixa encontrada nesse link.")
        }
        return playlist
    }

    // ---------- Deezer ----------

    private suspend fun loadDeezer(rawUrl: String): ExternalPlaylist {
        val url = canonical(rawUrl)
        val match = DEEZER_URL.find(url)
            ?: throw IllegalArgumentException(
                "Link do Deezer inválido. Use playlist, álbum, faixa ou artista."
            )
        val kind = match.groupValues[1].lowercase()
        val id = match.groupValues[2]

        if (kind == "artist") return loadDeezerArtist(id)

        val root = fetchJson("https://api.deezer.com/$kind/$id")
        checkDeezerError(root)
        val title = root.str("title")?.clean()?.takeIf { it.isNotEmpty() }
        val fallbackArtist = root.obj("artist")?.str("name")?.clean()

        val songs = LinkedHashMap<String, ImportSong>()
        parseDeezerPage(root, fallbackArtist).forEach { songs.putIfAbsent(it.key(), it) }

        var next: String? = root.obj("tracks")?.str("next") ?: root.str("next")
        var page = 0
        while (next != null && page < MAX_PAGES && songs.size < MAX_TRACKS) {
            val json = fetchJson(next)
            checkDeezerError(json)
            parseDeezerPage(json, fallbackArtist).forEach { songs.putIfAbsent(it.key(), it) }
            next = json.obj("tracks")?.str("next") ?: json.str("next")
            page++
        }

        if (songs.isEmpty()) {
            throw IllegalStateException("Deezer: nenhuma faixa encontrada nesse link.")
        }
        return ExternalPlaylist(title, DEEZER, songs.values.toList())
    }

    private suspend fun loadDeezerArtist(id: String): ExternalPlaylist {
        val name = try {
            fetchJson("https://api.deezer.com/artist/$id").str("name")?.clean()
        } catch (_: Exception) {
            null
        }

        val songs = LinkedHashMap<String, ImportSong>()
        var next: String? = "https://api.deezer.com/artist/$id/top?limit=100"
        var page = 0
        while (next != null && page < MAX_PAGES && songs.size < MAX_TRACKS) {
            val json = fetchJson(next)
            checkDeezerError(json)
            parseDeezerPage(json, name).forEach { songs.putIfAbsent(it.key(), it) }
            next = json.str("next")
            page++
        }
        if (songs.isEmpty()) {
            throw IllegalStateException("Deezer: nenhuma faixa encontrada para esse artista.")
        }
        return ExternalPlaylist(name, DEEZER, songs.values.toList())
    }

    // ---------- rede ----------

    private suspend fun canonical(url: String): String {
        if (!SPOTIFY_SHORT.containsMatchIn(url) && !DEEZER_SHORT.containsMatchIn(url)) {
            return url
        }
        return withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Não consegui abrir o link curto (HTTP ${response.code}).")
                }
                response.request.url.toString()
            }
        }
    }

    private suspend fun fetchText(url: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.8")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code} ao ler ${url.take(90)}")
            }
            response.body?.string() ?: throw IllegalStateException("Resposta vazia de ${url.take(90)}")
        }
    }

    private suspend fun fetchJson(url: String): JsonObject {
        val text = fetchText(url)
        return try {
            JsonParser.parseString(text).asJsonObject
        } catch (e: Exception) {
            throw IllegalStateException("Resposta inválida de ${url.take(90)}", e)
        }
    }

    private fun checkDeezerError(root: JsonObject) {
        val error = root.obj("error") ?: return
        val message = error.str("message") ?: error.str("type") ?: "erro desconhecido"
        throw IllegalStateException("Deezer: $message")
    }

    private fun normalize(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) throw IllegalArgumentException("Informe um link do Spotify ou Deezer.")
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    private fun ImportSong.key(): String =
        title.lowercase() + "|" + artist.lowercase()
}
