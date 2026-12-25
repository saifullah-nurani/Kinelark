@file:androidx.annotation.OptIn(UnstableApi::class)

package io.github.saifullah.nurani.kinelark

import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import io.github.saifullah.nurani.kinelark.internal.BackgroundSessions

/**
 * Keeps players with [PlayerConfig.playInBackground] running while the app is hidden.
 *
 * The library does not declare this service, because the foreground service permission has to be
 * explained to Google Play. Add it to the app manifest to use background playback:
 *
 * ```xml
 * <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
 * <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />
 *
 * <service
 *     android:name="io.github.saifullah.nurani.kinelark.KinelarkPlaybackService"
 *     android:exported="true"
 *     android:foregroundServiceType="mediaPlayback">
 *     <intent-filter>
 *         <action android:name="androidx.media3.session.MediaSessionService" />
 *     </intent-filter>
 * </service>
 * ```
 */
public class KinelarkPlaybackService : MediaSessionService() {

    override fun onCreate() {
        super.onCreate()
        BackgroundSessions.service = this
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        BackgroundSessions.find(controllerInfo.connectionHints.getString(BackgroundSessions.EXTRA_SESSION_ID))

    override fun onDestroy() {
        // The players own their sessions, so only let go of them here.
        sessions.toList().forEach(::removeSession)
        if (BackgroundSessions.service === this) BackgroundSessions.service = null
        super.onDestroy()
    }
}
