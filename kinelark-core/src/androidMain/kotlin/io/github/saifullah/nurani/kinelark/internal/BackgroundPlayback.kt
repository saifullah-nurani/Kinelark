@file:androidx.annotation.OptIn(UnstableApi::class)

package io.github.saifullah.nurani.kinelark.internal

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.os.bundleOf
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.saifullah.nurani.kinelark.KinelarkPlaybackService

/** Keeps one player alive in [KinelarkPlaybackService] with a media notification. */
internal class BackgroundPlayback(private val context: Context) {

    private var session: MediaSession? = null
    private var sessionPlayer: SessionPlayer? = null
    private var controller: ListenableFuture<MediaController>? = null
    private var hasNext = false
    private var hasPrevious = false

    init {
        checkServiceIsDeclared()
    }

    fun start(player: Player, listener: EngineListener) {
        if (session != null) return
        val sessionPlayer = SessionPlayer(player, listener).also { this.sessionPlayer = it }
        sessionPlayer.setNavigation(hasNext, hasPrevious)

        val id = "kinelark-${nextId++}"
        val session = MediaSession.Builder(context, sessionPlayer).setId(id).apply {
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { intent ->
                val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                setSessionActivity(PendingIntent.getActivity(context, 0, intent, flags))
            }
        }.build().also { this.session = it }
        BackgroundSessions.add(id, session)

        // Connecting starts the service. It shows the notification and goes to the foreground by itself.
        val token = SessionToken(context, ComponentName(context, KinelarkPlaybackService::class.java))
        controller = MediaController.Builder(context, token)
            .setConnectionHints(bundleOf(BackgroundSessions.EXTRA_SESSION_ID to id))
            .buildAsync()
    }

    fun setNavigation(hasNext: Boolean, hasPrevious: Boolean) {
        this.hasNext = hasNext
        this.hasPrevious = hasPrevious
        sessionPlayer?.setNavigation(hasNext, hasPrevious)
    }

    fun release() {
        controller?.let(MediaController::releaseFuture)
        controller = null
        session?.let { session ->
            BackgroundSessions.remove(session)
            session.release()
        }
        session = null
        sessionPlayer = null
    }

    private fun checkServiceIsDeclared() {
        val component = ComponentName(context, KinelarkPlaybackService::class.java)
        try {
            context.packageManager.getServiceInfo(component, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            throw IllegalStateException(
                "playInBackground needs KinelarkPlaybackService in AndroidManifest.xml. See 'Background playback' in the README.",
                e,
            )
        }
    }

    /** Sends next, previous and seek from the notification to the shared player logic. */
    private class SessionPlayer(player: Player, private val listener: EngineListener) : ForwardingSimpleBasePlayer(player) {

        private var hasNext = false
        private var hasPrevious = false

        fun setNavigation(hasNext: Boolean, hasPrevious: Boolean) {
            this.hasNext = hasNext
            this.hasPrevious = hasPrevious
            invalidateState()
        }

        override fun getState(): State {
            val state = super.getState()
            val commands = state.availableCommands.buildUpon()
                .addIf(Player.COMMAND_SEEK_TO_NEXT, hasNext)
                .addIf(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, hasNext)
                .addIf(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, hasPrevious)
            if (!hasNext) commands.removeAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            return state.buildUpon().setAvailableCommands(commands.build()).build()
        }

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
            when (seekCommand) {
                Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> listener.onNextRequested()
                Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> listener.onPreviousRequested()
                else -> if (positionMs == C.TIME_UNSET) {
                    return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
                } else {
                    listener.onSeekRequested(positionMs)
                }
            }
            return Futures.immediateVoidFuture()
        }
    }

    private companion object {
        var nextId = 0
    }
}

/** Connects players, which create sessions, with the service, which Android creates. Main thread only. */
internal object BackgroundSessions {
    const val EXTRA_SESSION_ID = "io.github.saifullah.nurani.kinelark.SESSION_ID"

    /** Sessions of the players that are alive, oldest first. */
    private val sessions = LinkedHashMap<String, MediaSession>()
    var service: KinelarkPlaybackService? = null

    fun add(id: String, session: MediaSession) {
        sessions[id] = session
    }

    /** The system does not know our ids, so it gets the newest session. */
    fun find(id: String?): MediaSession? = sessions[id] ?: sessions.values.lastOrNull()

    fun remove(session: MediaSession) {
        sessions.values.remove(session)
        val service = service ?: return
        if (service.isSessionAdded(session)) service.removeSession(session)
        if (sessions.isEmpty()) service.stopSelf()
    }
}
