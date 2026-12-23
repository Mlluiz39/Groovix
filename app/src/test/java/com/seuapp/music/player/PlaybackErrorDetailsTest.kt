package com.seuapp.music.player

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class PlaybackErrorDetailsTest {

    @Test
    fun `mostra codigo e causa real do HTTP`() {
        val message = PlaybackErrorDetails.describe(
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            "ERROR_CODE_IO_BAD_HTTP_STATUS",
            IOException("Invalid response code 403")
        )

        assertTrue(message.contains("ERROR_CODE_IO_BAD_HTTP_STATUS"))
        assertTrue(message.contains("403"))
    }

    @Test
    fun `pega a causa mais profunda`() {
        val root = SocketTimeoutException("tempo esgotado")
        val message = PlaybackErrorDetails.describe(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            "ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT",
            IllegalStateException("camada externa", root)
        )

        assertTrue(message.contains("ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT"))
        assertTrue(message.contains("tempo esgotado"))
    }

    @Test
    fun `sem causa continua legivel`() {
        val message = PlaybackErrorDetails.describe(
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            "ERROR_CODE_IO_BAD_HTTP_STATUS",
            null
        )

        assertTrue(message.contains("ERROR_CODE_IO_BAD_HTTP_STATUS"))
        assertTrue(message.isNotBlank())
    }
}
