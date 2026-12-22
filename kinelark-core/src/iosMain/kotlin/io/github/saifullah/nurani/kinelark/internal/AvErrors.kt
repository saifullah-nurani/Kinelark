package io.github.saifullah.nurani.kinelark.internal

import io.github.saifullah.nurani.kinelark.PlayerError
import io.github.saifullah.nurani.kinelark.PlayerErrorCode
import platform.AVFoundation.AVFoundationErrorDomain
import platform.Foundation.NSError
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSUnderlyingErrorKey

/** Reads the most specific cause out of a chain of AVFoundation errors. */
internal fun NSError?.toPlayerError(isRemote: Boolean): PlayerError {
    if (this == null) return PlayerError(PlayerErrorCode.Unknown, "AVPlayer failed without a reason")
    val chain = generateSequence(this) { it.userInfo[NSUnderlyingErrorKey] as? NSError }.take(10).toList()
    val message = chain.joinToString(" <- ") { "${it.domain} ${it.code}: ${it.localizedDescription}" }

    chain.firstNotNullOfOrNull { it.httpStatus(isRemote) }?.let {
        return PlayerError(PlayerErrorCode.HttpStatus, message, it)
    }
    val code = chain.asReversed().firstNotNullOfOrNull { it.knownCode() } ?: PlayerErrorCode.Unknown
    return PlayerError(code, message)
}

/** iOS hides most HTTP errors behind other codes. */
private fun NSError.httpStatus(isRemote: Boolean): Int? = when {
    !isRemote -> null
    domain == HTTP_ERROR_DOMAIN -> code.toInt()
    domain == NSURLErrorDomain -> when (code) {
        -1100L -> 404
        -1102L -> 403
        -1013L -> 401
        else -> null
    }
    domain == "CoreMediaErrorDomain" || domain == "NSOSStatusErrorDomain" -> when (code) {
        -12938L -> 404
        -12660L -> 403
        -12937L -> 401
        -12661L -> 503
        in 400L..599L -> code.toInt()
        else -> null
    }
    else -> null
}

private fun NSError.knownCode(): PlayerErrorCode? = when (domain) {
    FAIRPLAY_ERROR_DOMAIN -> PlayerErrorCode.Drm
    NSURLErrorDomain -> when (code) {
        -1100L, -1101L, -1102L -> PlayerErrorCode.SourceNotFound
        -1000L, -1002L, -1022L -> PlayerErrorCode.UnsupportedSource
        -1011L -> PlayerErrorCode.HttpStatus
        -1008L -> PlayerErrorCode.Unknown
        else -> PlayerErrorCode.Network
    }
    AVFoundationErrorDomain -> when (code) {
        -11828L, -11829L, -11849L -> PlayerErrorCode.InvalidMedia
        -11821L, -11833L, -11834L, -11839L -> PlayerErrorCode.Decoder
        -11831L, -11835L, -11836L -> PlayerErrorCode.Drm
        -11838L -> PlayerErrorCode.UnsupportedSource
        else -> null
    }
    else -> null
}
