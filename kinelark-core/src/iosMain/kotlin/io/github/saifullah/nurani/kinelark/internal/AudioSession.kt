@file:OptIn(ExperimentalForeignApi::class)

package io.github.saifullah.nurani.kinelark.internal

import io.github.saifullah.nurani.kinelark.ContentType
import io.github.saifullah.nurani.kinelark.PlayerConfig
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionMixWithOthers
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionModeDefault
import platform.AVFAudio.AVAudioSessionModeMoviePlayback
import platform.AVFAudio.AVAudioSessionModeSpokenAudio
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.setActive

/** The app has one audio session, shared by all players. */
internal object AudioSession {

    private val users = mutableSetOf<Any>()

    fun activate(user: Any, config: PlayerConfig) {
        users += user
        val session = AVAudioSession.sharedInstance()
        session.setCategory(
            AVAudioSessionCategoryPlayback,
            mode = when (config.contentType) {
                ContentType.Movie -> AVAudioSessionModeMoviePlayback
                ContentType.Music -> AVAudioSessionModeDefault
                ContentType.Speech -> AVAudioSessionModeSpokenAudio
            },
            options = if (config.mixWithOthers) AVAudioSessionCategoryOptionMixWithOthers else 0u,
            error = null,
        )
        session.setActive(true, error = null)
    }

    /** Lets music from other apps continue once the last player is gone. */
    fun deactivate(user: Any) {
        if (!users.remove(user) || users.isNotEmpty()) return
        AVAudioSession.sharedInstance().setActive(
            false,
            withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation,
            error = null,
        )
    }
}
