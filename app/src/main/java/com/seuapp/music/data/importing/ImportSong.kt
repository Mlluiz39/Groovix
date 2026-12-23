package com.seuapp.music.data.importing

/**
 * Música vinda de uma fonte externa (CSV do Spotify, link do Spotify/Deezer).
 * Serve só para buscar e casar com uma faixa tocável no Groovix.
 */
data class ImportSong(
    val title: String,
    val artist: String
) {
    val query: String get() = if (artist.isBlank()) title else "$title $artist"
}
