@file:androidx.annotation.OptIn(UnstableApi::class)

package io.github.saifullah.nurani.kinelark.internal

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.DefaultDashChunkSource
import androidx.media3.exoplayer.drm.DefaultDrmSessionManagerProvider
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsDataSourceFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import io.github.saifullah.nurani.kinelark.CacheConfig
import io.github.saifullah.nurani.kinelark.DrmConfig
import io.github.saifullah.nurani.kinelark.KinelarkCache
import io.github.saifullah.nurani.kinelark.SourceType
import io.github.saifullah.nurani.kinelark.VideoSource
import io.github.saifullah.nurani.kinelark.resolvedType
import java.io.File

/** Turns a [VideoSource] into something ExoPlayer can load. */
internal class MediaSources(private val context: Context, private val cacheConfig: CacheConfig?) {

    fun create(source: VideoSource): MediaSource {
        val direct = dataSourceFactory(source.headers)
        val cached = if (cacheConfig != null && source.uri.isHttp()) {
            CacheDataSource.Factory()
                .setCache(KinelarkCache.open(context, cacheConfig.maxBytes))
                .setUpstreamDataSourceFactory(direct)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } else {
            direct
        }
        val drm = DefaultDrmSessionManagerProvider().apply {
            setDrmHttpDataSourceFactory(httpFactory(emptyMap()))
        }
        // Manifests always come from the network, because a cached live manifest would never move on.
        val factory: MediaSource.Factory = when (source.resolvedType()) {
            SourceType.Hls -> HlsMediaSource.Factory(
                HlsDataSourceFactory { type ->
                    (if (type == C.DATA_TYPE_MANIFEST) direct else cached).createDataSource()
                },
            ).setExtractorFactory(DefaultHlsExtractorFactory(0, /* exposeCea608WhenMissingDeclarations = */ false))
            SourceType.Dash -> DashMediaSource.Factory(DefaultDashChunkSource.Factory(cached), direct)
            else -> ProgressiveMediaSource.Factory(cached, MkvAwareExtractors)
        }
        return factory
            .setDrmSessionManagerProvider(drm)
            .setLoadErrorHandlingPolicy(FailFastPolicy)
            .createMediaSource(source.toMediaItem())
    }

    fun dataSourceFactory(headers: Map<String, String>): DataSource.Factory =
        DefaultDataSource.Factory(context, httpFactory(headers))

    private fun httpFactory(headers: Map<String, String>) = DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true)
        .setDefaultRequestProperties(headers)

    private fun VideoSource.toMediaItem(): MediaItem = MediaItem.Builder()
        .setUri(uri.toMediaUri())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(metadata.title)
                .setArtist(metadata.artist)
                .setArtworkUri(metadata.artworkUri?.toMediaUri())
                .build(),
        )
        .setDrmConfiguration(
            when (drm) {
                is DrmConfig.Widevine -> MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
                    .setLicenseUri(drm.licenseUrl)
                    .setLicenseRequestHeaders(drm.headers)
                    .setMultiSession(drm.multiSession)
                    .build()
                is DrmConfig.ClearKey -> MediaItem.DrmConfiguration.Builder(C.CLEARKEY_UUID)
                    .setLicenseUri(drm.licenseUrl)
                    .setLicenseRequestHeaders(drm.headers)
                    .build()
                is DrmConfig.FairPlay, null -> null
            },
        )
        .build()

    /** The default policy retries for several seconds even when the server says the file is not there. */
    private object FailFastPolicy : DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val status = (info.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            val isFinal = status != null && status in 400..499 && status != 408 && status != 429
            return if (isFinal) C.TIME_UNSET else super.getRetryDelayMsFor(info)
        }
    }
}

/** Accepts plain file paths next to URIs. */
internal fun String.toMediaUri(): Uri = if (startsWith("/")) Uri.fromFile(File(this)) else toUri()

private fun String.isHttp(): Boolean =
    startsWith("https://", ignoreCase = true) || startsWith("http://", ignoreCase = true)
