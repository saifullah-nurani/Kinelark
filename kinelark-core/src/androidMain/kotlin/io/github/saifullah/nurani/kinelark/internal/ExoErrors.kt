@file:androidx.annotation.OptIn(UnstableApi::class)

package io.github.saifullah.nurani.kinelark.internal

import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import io.github.saifullah.nurani.kinelark.PlayerError
import io.github.saifullah.nurani.kinelark.PlayerErrorCode
import java.io.EOFException
import java.io.FileNotFoundException
import java.net.MalformedURLException

internal fun PlaybackException.toPlayerError(): PlayerError {
    val causes = generateSequence<Throwable>(cause) { it.cause }.take(10).toList()
    val httpStatus = causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
    val code = when {
        httpStatus != null -> PlayerErrorCode.HttpStatus
        causes.any { it is FileNotFoundException } -> PlayerErrorCode.SourceNotFound
        causes.any { it is MalformedURLException } -> PlayerErrorCode.UnsupportedSource
        else -> when (errorCode) {
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
            -> PlayerErrorCode.SourceNotFound

            PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            -> PlayerErrorCode.UnsupportedSource

            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
            PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
            -> PlayerErrorCode.InvalidMedia

            in 2000..2999 -> when {
                causes.any { it is HttpDataSource.HttpDataSourceException } || errorCode in NETWORK_CODES -> PlayerErrorCode.Network
                // The file ends too early.
                causes.any { it is EOFException } -> PlayerErrorCode.InvalidMedia
                else -> PlayerErrorCode.SourceNotFound
            }
            in 3000..3999 -> PlayerErrorCode.InvalidMedia
            in 4000..5999 -> PlayerErrorCode.Decoder
            in 6000..6999 -> PlayerErrorCode.Drm
            else -> PlayerErrorCode.Unknown
        }
    }
    val details = causes.lastOrNull()?.let { ": ${it.message ?: it}" }.orEmpty()
    return PlayerError(code, "$errorCodeName$details", httpStatus)
}

private val NETWORK_CODES = setOf(
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
)
