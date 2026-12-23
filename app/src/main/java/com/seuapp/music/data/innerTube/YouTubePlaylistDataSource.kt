package com.seuapp.music.data.innerTube

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.seuapp.music.data.api.InnerTubeApi
import com.seuapp.music.data.api.InnerTubeClient
import com.seuapp.music.data.model.Track

/**
 * Playlist do YouTube / YouTube Music (link `?list=...`) ou vídeo único.
 *
 * Equivalente nativo ao que o `ytmusicapi`/`yt-dlp` faz no projeto
 * playlist-converter: busca `youtubei/v1/browse` com `browseId = "VL<id>"`,
 * lê os `musicResponsiveListItemRenderer` e segue as continuações até o fim.
 * Não precisa de login, cookies, ffmpeg nem servidor.
 */
data class YouTubePlaylist(
    val title: String?,
    val tracks: List<Track>
)

/** Uma página do browse + o token da próxima (quando existe). */
internal data class YouTubePlaylistPage(
    val tracks: List<Track>,
    val nextToken: String?
)

class YouTubePlaylistDataSource(private val api: InnerTubeApi) {

    companion object {
        const val MAX_TRACKS = 1000
        private const val MAX_PAGES = 30
        private const val WEB_REMIX_NAME = "WEB_REMIX"
        private const val WEB_REMIX_VERSION = "1.20240101.00.00"
        private const val WEB_REMIX_CLIENT_ID = "67"
        private val PLAYLIST_ID = Regex("[?&]list=([A-Za-z0-9_-]+)")
        private val VIDEO_ID = Regex("[?&]v=([A-Za-z0-9_-]{11})")
        private val SHORT_VIDEO_ID =
            Regex("(?:youtu\\.be/|/shorts/|/embed/|/live/)([A-Za-z0-9_-]{11})")
        private val BARE_VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
        private val TIME_TEXT = Regex("^\\d{1,2}:\\d{2}(:\\d{2})?$")

        /** `?list=...` — cobre youtube.com, music.youtube.com e youtu.be. */
        fun extractPlaylistId(input: String): String? =
            PLAYLIST_ID.find(input)?.groupValues?.get(1)

        /** `?v=...`, `youtu.be/...`, `/shorts/...` ou id solto. */
        fun extractVideoId(input: String): String? {
            VIDEO_ID.find(input)?.let { return it.groupValues[1] }
            SHORT_VIDEO_ID.find(input)?.let { return it.groupValues[1] }
            if (BARE_VIDEO_ID.matches(input.trim())) return input.trim()
            return null
        }

        /** Título da playlist (microformat da página de browse). */
        fun parseTitle(root: JsonObject): String? =
            root.obj("microformat")
                ?.obj("microformatDataRenderer")
                ?.str("title")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

        /**
         * Lê faixas e o próximo token de uma resposta do browse. É público
         * (internal) para os testes unitários rodarem sem rede.
         */
        internal fun parsePage(root: JsonObject): YouTubePlaylistPage {
            val tracks = LinkedHashMap<String, Track>()
            collectTracks(root, tracks)

            val token = targetedContinuationToken(root)
                ?: generalContinuationToken(root)
            return YouTubePlaylistPage(tracks.values.toList(), token)
        }

        // ---------- itens ----------

        private fun collectTracks(el: JsonElement, out: LinkedHashMap<String, Track>) {
            if (el.isJsonObject) {
                val o = el.asJsonObject
                o.obj("musicResponsiveListItemRenderer")?.let { item ->
                    parseMusicItem(item)?.let { out.putIfAbsent(it.id, it) }
                }
                o.obj("playlistVideoRenderer")?.let { item ->
                    parsePlaylistVideo(item)?.let { out.putIfAbsent(it.id, it) }
                }
                o.entrySet().forEach { (_, value) -> collectTracks(value, out) }
            } else if (el.isJsonArray) {
                el.asJsonArray.forEach { collectTracks(it, out) }
            }
        }

        private fun parseMusicItem(r: JsonObject): Track? {
            val flex = r.arr("flexColumns")
            val videoId = r.obj("playlistItemData")?.str("videoId")
                ?: r.obj("navigationEndpoint")?.obj("watchEndpoint")?.str("videoId")
                ?: flex?.let { videoIdFromFlex(it) }
                ?: return null

            var title = videoId
            var channel = ""

            if (flex != null) {
                flex.safeGet(0)?.asObjectOrNull()
                    ?.obj("musicResponsiveListItemFlexColumnRenderer")
                    ?.let { column ->
                        column.obj("text")?.arr("runs")?.safeGet(0)?.asObjectOrNull()
                            ?.str("text")?.let { title = it }
                    }

                if (flex.size() > 1) {
                    val runs = flex.safeGet(1)?.asObjectOrNull()
                        ?.obj("musicResponsiveListItemFlexColumnRenderer")
                        ?.obj("text")?.arr("runs")
                    channel = runs?.mapNotNull { run ->
                        run.asObjectOrNull()?.str("text")
                    }.orEmpty().joinToString("").trim()
                }
            }

            val duration = fixedColumnDuration(r) ?: flexDuration(flex)
            val thumbnail = musicThumbnail(r)

            return Track(
                id = videoId,
                title = title.ifBlank { videoId },
                channel = channel,
                duration = duration,
                thumbnail = thumbnail ?: defaultThumbnail(videoId),
                url = "https://www.youtube.com/watch?v=$videoId"
            )
        }

        private fun parsePlaylistVideo(r: JsonObject): Track? {
            val videoId = r.str("videoId") ?: return null
            val title = r.obj("title")?.let { t ->
                t.arr("runs")?.safeGet(0)?.asObjectOrNull()?.str("text")
                    ?: t.str("simpleText")
            } ?: videoId
            val channel = r.obj("ownerText")?.arr("runs")?.safeGet(0)?.asObjectOrNull()?.str("text")
                ?: r.obj("longBylineText")?.arr("runs")?.safeGet(0)?.asObjectOrNull()?.str("text")
                ?: r.obj("shortBylineText")?.arr("runs")?.safeGet(0)?.asObjectOrNull()?.str("text")
                ?: ""
            val duration = r.obj("lengthText")?.str("simpleText")?.let { parseDurationToMs(it) }
            val thumbnail = lastThumbnail(r.obj("thumbnail")?.arr("thumbnails"))

            return Track(
                id = videoId,
                title = title.ifBlank { videoId },
                channel = channel,
                duration = duration,
                thumbnail = thumbnail ?: defaultThumbnail(videoId),
                url = "https://www.youtube.com/watch?v=$videoId"
            )
        }

        private fun videoIdFromFlex(flex: JsonArray): String? {
            for (i in 0 until flex.size()) {
                val column = flex.safeGet(i)?.asObjectOrNull()
                    ?.obj("musicResponsiveListItemFlexColumnRenderer") ?: continue
                val runs = column.obj("text")?.arr("runs") ?: continue
                for (j in 0 until runs.size()) {
                    val id = runs.safeGet(j)?.asObjectOrNull()
                        ?.obj("navigationEndpoint")?.obj("watchEndpoint")?.str("videoId")
                    if (id != null) return id
                }
            }
            return null
        }

        private fun fixedColumnDuration(r: JsonObject): Long? {
            val columns = r.arr("fixedColumns") ?: return null
            for (i in 0 until columns.size()) {
                val column = columns.safeGet(i)?.asObjectOrNull()
                    ?.obj("musicResponsiveListItemFixedColumnRenderer") ?: continue
                val text = column.obj("text")
                val value = text?.arr("runs")?.safeGet(0)?.asObjectOrNull()?.str("text")
                    ?: text?.str("simpleText")
                if (value != null) return parseDurationToMs(value)
            }
            return null
        }

        private fun flexDuration(flex: JsonArray?): Long? {
            if (flex == null) return null
            for (i in 0 until flex.size()) {
                val column = flex.safeGet(i)?.asObjectOrNull()
                    ?.obj("musicResponsiveListItemFlexColumnRenderer") ?: continue
                val runs = column.obj("text")?.arr("runs") ?: continue
                for (j in runs.size() - 1 downTo 0) {
                    val text = runs.safeGet(j)?.asObjectOrNull()?.str("text") ?: continue
                    if (TIME_TEXT.matches(text.trim())) return parseDurationToMs(text)
                }
            }
            return null
        }

        private fun musicThumbnail(r: JsonObject): String? {
            val thumbnails = r.obj("thumbnail")
                ?.obj("musicThumbnailRenderer")
                ?.obj("thumbnail")
                ?.arr("thumbnails")
            return lastThumbnail(thumbnails)
        }

        private fun lastThumbnail(thumbnails: JsonArray?): String? {
            if (thumbnails == null || thumbnails.size() == 0) return null
            val url = thumbnails.safeGet(thumbnails.size() - 1)?.asObjectOrNull()?.str("url")
                ?: return null
            return when {
                url.startsWith("http") -> url
                url.startsWith("//") -> "https:$url"
                else -> "https://$url"
            }
        }

        private fun defaultThumbnail(videoId: String): String =
            "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        // ---------- continuação ----------

        /**
         * Tokens vêm dentro da "prateleira" da playlist (ou do
         * `appendContinuationItemsAction` na paginação). Evita pegar tokens
         * de menus/descrição que não são a próxima página de faixas.
         */
        private fun targetedContinuationToken(root: JsonObject): String? {
            val tokens = LinkedHashSet<String>()
            collectPlaylistContinuations(root, tokens)
            return tokens.firstOrNull()
        }

        private fun collectPlaylistContinuations(el: JsonElement, tokens: MutableSet<String>) {
            if (el.isJsonObject) {
                val o = el.asJsonObject
                listOf(
                    "musicPlaylistShelfRenderer",
                    "musicPlaylistShelfContinuation",
                    "playlistVideoListRenderer",
                    "playlistVideoListContinuation"
                ).forEach { key ->
                    o.obj(key)?.let { shelf ->
                        continuationItemTokens(shelf.arr("contents"), tokens)
                        shelf.arr("continuations")?.forEach { continuation ->
                            continuation.asObjectOrNull()
                                ?.obj("nextContinuationData")
                                ?.str("continuation")
                                ?.takeIf { it.isNotBlank() }
                                ?.let(tokens::add)
                        }
                    }
                }
                o.obj("appendContinuationItemsAction")?.let { action ->
                    continuationItemTokens(action.arr("continuationItems"), tokens)
                }
                o.entrySet().forEach { (_, value) ->
                    collectPlaylistContinuations(value, tokens)
                }
            } else if (el.isJsonArray) {
                el.asJsonArray.forEach { collectPlaylistContinuations(it, tokens) }
            }
        }

        private fun continuationItemTokens(items: JsonArray?, tokens: MutableSet<String>) {
            if (items == null) return
            for (i in 0 until items.size()) {
                val item = items.safeGet(i)?.asObjectOrNull() ?: continue
                item.obj("continuationItemRenderer")
                    ?.obj("continuationEndpoint")
                    ?.obj("continuationCommand")
                    ?.str("token")
                    ?.takeIf { it.isNotBlank() }
                    ?.let(tokens::add)
            }
        }

        /** Rede de segurança para respostas com formato diferente do esperado. */
        private fun generalContinuationToken(root: JsonObject): String? {
            val tokens = LinkedHashSet<String>()
            collectGeneralContinuations(root, tokens)
            return tokens.firstOrNull()
        }

        private fun collectGeneralContinuations(el: JsonElement, tokens: MutableSet<String>) {
            if (el.isJsonObject) {
                val o = el.asJsonObject
                o.obj("continuationItemRenderer")
                    ?.obj("continuationEndpoint")
                    ?.obj("continuationCommand")
                    ?.str("token")
                    ?.takeIf { it.isNotBlank() }
                    ?.let(tokens::add)
                o.obj("nextContinuationData")
                    ?.str("continuation")
                    ?.takeIf { it.isNotBlank() }
                    ?.let(tokens::add)
                o.entrySet().forEach { (_, value) ->
                    collectGeneralContinuations(value, tokens)
                }
            } else if (el.isJsonArray) {
                el.asJsonArray.forEach { collectGeneralContinuations(it, tokens) }
            }
        }

        // ---------- helpers JSON ----------

        private fun JsonElement.asObjectOrNull(): JsonObject? =
            if (isJsonObject) asJsonObject else null

        private fun JsonArray.safeGet(index: Int): JsonElement? =
            if (index in 0 until size()) get(index) else null

        private fun JsonObject.obj(name: String): JsonObject? =
            if (has(name) && get(name).isJsonObject) getAsJsonObject(name) else null

        private fun JsonObject.arr(name: String): JsonArray? =
            if (has(name) && get(name).isJsonArray) getAsJsonArray(name) else null

        private fun JsonObject.str(name: String): String? =
            if (has(name) && !get(name).isJsonNull) {
                try { get(name).asString } catch (_: Exception) { null }
            } else null

        private fun parseDurationToMs(value: String): Long? {
            return try {
                val parts = value.trim().split(":").map { it.toLong() }
                when (parts.size) {
                    2 -> parts[0] * 60_000 + parts[1] * 1000
                    3 -> parts[0] * 3_600_000 + parts[1] * 60_000 + parts[2] * 1000
                    else -> null
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    /**
     * Carrega um link: playlist primeiro (`list=`), senão vídeo único.
     * @throws IllegalArgumentException link inválido
     * @throws IllegalStateException playlist sem faixas/indisponível
     */
    suspend fun load(input: String): YouTubePlaylist {
        val url = input.trim()
        if (url.isEmpty()) throw IllegalArgumentException("Informe um link do YouTube.")

        extractPlaylistId(url)?.let { return loadPlaylist(it) }

        val videoId = extractVideoId(url)
            ?: throw IllegalArgumentException(
                "Link do YouTube inválido. Use uma playlist (?list=...) ou um vídeo."
            )
        return loadVideo(videoId)
    }

    suspend fun loadPlaylist(playlistId: String): YouTubePlaylist {
        val out = LinkedHashMap<String, Track>()
        val visitedTokens = HashSet<String>()
        var token: String? = null
        var title: String? = null
        var page = 0

        while (page < MAX_PAGES && out.size < MAX_TRACKS) {
            val json = if (page == 0) {
                browse(playlistBody(playlistId))
            } else {
                browse(continuationBody(token!!))
            }

            if (page == 0) title = parseTitle(json)

            val parsed = parsePage(json)
            parsed.tracks.forEach { out.putIfAbsent(it.id, it) }

            val next = parsed.nextToken
                ?.takeIf { it.isNotBlank() && visitedTokens.add(it) }
                ?: break
            token = next
            page++
        }

        if (out.isEmpty()) {
            throw IllegalStateException(
                "Nenhuma faixa encontrada nessa playlist. " +
                    "Verifique se ela é pública e se o link está completo."
            )
        }
        return YouTubePlaylist(title, out.values.toList())
    }

    private suspend fun loadVideo(videoId: String): YouTubePlaylist {
        val json = try {
            api.oembed("https://www.youtube.com/watch?v=$videoId")
        } catch (e: Exception) {
            throw IllegalStateException(
                "Não consegui ler os dados do vídeo (ele pode ser privado ou ter sido removido).",
                e
            )
        }
        val title = json.str("title")?.trim().orEmpty().ifEmpty { videoId }
        val track = Track(
            id = videoId,
            title = title,
            channel = json.str("author_name")?.trim().orEmpty(),
            duration = null,
            thumbnail = json.str("thumbnail_url") ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
            url = "https://www.youtube.com/watch?v=$videoId"
        )
        return YouTubePlaylist(title, listOf(track))
    }

    private fun playlistBody(playlistId: String): JsonObject {
        val browseId = if (playlistId.startsWith("VL")) playlistId else "VL$playlistId"
        return JsonObject().apply {
            addProperty("browseId", browseId)
            add("context", clientContext())
        }
    }

    private fun continuationBody(token: String): JsonObject =
        JsonObject().apply {
            addProperty("continuation", token)
            add("context", clientContext())
        }

    private fun clientContext(): JsonObject {
        val client = JsonObject().apply {
            addProperty("clientName", WEB_REMIX_NAME)
            addProperty("clientVersion", WEB_REMIX_VERSION)
            addProperty("hl", "pt")
            addProperty("gl", "BR")
            addProperty("originalUrl", "https://music.youtube.com/")
        }
        return JsonObject().apply { add("client", client) }
    }

    private suspend fun browse(body: JsonObject): JsonObject =
        api.browse(
            clientId = WEB_REMIX_CLIENT_ID,
            clientVersion = WEB_REMIX_VERSION,
            userAgent = InnerTubeClient.DESKTOP_UA,
            body = body
        )
}
