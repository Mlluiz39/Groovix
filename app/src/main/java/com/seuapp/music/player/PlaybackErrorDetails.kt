package com.seuapp.music.player

import androidx.media3.common.PlaybackException

/**
 * O Media3 mostra só "Source error" quando o tipo do erro é SOURCE.
 * A causa real (HTTP 403, URL expirada, timeout...) fica no `cause`;
 * aqui ela vira uma mensagem útil para a UI e para a telemetria.
 */
object PlaybackErrorDetails {

    fun describe(error: PlaybackException): String =
        describe(error.errorCode, error.errorCodeName, error.cause)

    fun reportReason(error: PlaybackException): String =
        reportReason(error.errorCodeName, error.cause)

    internal fun describe(errorCode: Int, errorCodeName: String, cause: Throwable?): String {
        val root = rootCause(cause)
        val rootMessage = root.message
            ?.lineSequence()
            ?.firstOrNull()
            ?.trim()
            ?.take(180)

        val prefix = when (errorCode) {
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                "A fonte recusou o áudio (geralmente link expirado ou bloqueio de IP)."
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "Sem conexão para carregar o áudio."
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE ->
                "A fonte devolveu um conteúdo inválido (link provavelmente expirado)."
            else -> "Não consegui carregar o áudio."
        }

        return buildString {
            append(prefix)
            append(" [")
            append(errorCodeName)
            append("]")
            if (!rootMessage.isNullOrBlank()) {
                append(" — ")
                append(rootMessage)
            }
        }
    }

    internal fun reportReason(errorCodeName: String, cause: Throwable?): String {
        val root = rootCause(cause)
        val rootMessage = root.message
            ?.lineSequence()
            ?.firstOrNull()
            ?.trim()
            ?.take(160)
        return buildString {
            append(errorCodeName)
            if (!rootMessage.isNullOrBlank()) {
                append(": ")
                append(rootMessage)
            }
        }
    }

    private fun rootCause(cause: Throwable?): Throwable {
        var current = cause ?: return EMPTY
        val seen = HashSet<Throwable>()
        while (seen.add(current)) {
            val next = current.cause ?: break
            if (next === current) break
            current = next
        }
        return current
    }

    /** Sentinela para erro sem causa: mensagem vazia, não aparece na UI. */
    private val EMPTY = Throwable()
}
