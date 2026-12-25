package io.github.saifullah.nurani.kinelark.compose

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.saifullah.nurani.kinelark.PlaybackStatus
import io.github.saifullah.nurani.kinelark.VideoSize
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith

/** The floating window of the system around real activities. */
@RunWith(AndroidJUnit4::class)
class PictureInPictureTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @BeforeTest
    fun open() {
        assumeTrue(context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE))
        WindowActivity.reset()
        start()
        waitUntil("the activity") { hasWindowFocus() }
    }

    @AfterTest
    fun close() = instrumentation.runOnMainSync {
        WindowActivity.current?.finishAndRemoveTask()
        WindowActivity.current = null
    }

    @Test
    fun theButtonOpensTheWindow() {
        assertTrue(onMain { views[0].isPictureInPictureSupported })
        onMain { views[0].enterPictureInPicture() }
        waitUntil("the window") { isInPictureInPictureMode && views[0].isInPictureInPicture }
        assertTrue(onMain { player(0).state.value.playWhenReady }, "The video plays on")
        assertTrue(onMain { views[0].showsOnlyPicture })
        assertFalse(onMain { views[0].isEnteringPictureInPicture })
    }

    @Test
    fun leavingTheAppOpensTheWindowOnlyWhenAsked() {
        goHome()
        Thread.sleep(1_500)
        assertFalse(onMain { isInPictureInPictureMode })
        assertFalse(onMain { views[0].showsOnlyPicture }, "The controls are back")

        start()
        waitUntil("the activity") { hasWindowFocus() }
        onMain { auto.value = true }
        settle()
        goHome()
        waitUntil("the window") { isInPictureInPictureMode && views[0].isInPictureInPicture }
    }

    @Test
    fun aVideoThatWaitsForDataOpensTheWindowToo() {
        onMain {
            auto.value = true
            player(0).state.value = player(0).state.value.copy(status = PlaybackStatus.Buffering, isPlaying = false)
        }
        settle()
        goHome()
        waitUntil("the window") { isInPictureInPictureMode }
    }

    @Test
    fun aPausedVideoDoesNotOpenTheWindow() {
        onMain { auto.value = true }
        settle()
        onMain { player(0).pause() }
        settle()
        goHome()
        Thread.sleep(1_500)
        assertFalse(onMain { isInPictureInPictureMode })
    }

    @Test
    fun aVideoThatLeavesTheScreenAtOnceOpensNothing() {
        onMain {
            views[0].enterPictureInPicture()
            count.value = 0
        }
        Thread.sleep(1_000)
        assertFalse(onMain { isInPictureInPictureMode })
    }

    @Test
    fun comingBackPlaysOnAndClosingPauses() {
        onMain { views[0].enterPictureInPicture() }
        waitUntil("the window") { views[0].isInPictureInPicture }
        start()
        waitUntil("the whole app") { !isInPictureInPictureMode && hasWindowFocus() }
        assertFalse(onMain { views[0].showsOnlyPicture })
        Thread.sleep(700)
        assertTrue(onMain { player(0).state.value.playWhenReady }, "Coming back plays on")

        onMain {
            views[0].areControlsVisible = false
            views[0].enterPictureInPicture()
        }
        waitUntil("the window again") { views[0].isInPictureInPicture }
        // What the X of the window does: the task stops and stays in the background.
        onMain { moveTaskToBack(true) }
        waitUntil("the pause") { !player(0).state.value.playWhenReady }
        assertFalse(onMain { views[0].isInPictureInPicture })

        start()
        waitUntil("the controls of the paused video") { views[0].areControlsVisible }
    }

    @Test
    fun onlyTheVideoThatPlaysGetsTheWindow() {
        onMain {
            count.value = 2
            auto.value = true
        }
        settle()
        onMain { player(0).pause() }
        settle()
        goHome()
        waitUntil("the window") { isInPictureInPictureMode && views[1].isInPictureInPicture }
        assertEquals(listOf(false, true), onMain { views.take(2).map { it.isInPictureInPicture } })
    }

    private fun start() = context.startActivity(Intent(context, WindowActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun goHome() {
        assertTrue(instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME))
    }

    /** Gives Compose and the system time to take over a change. */
    private fun settle() {
        instrumentation.waitForIdleSync()
        Thread.sleep(400)
    }

    private fun <T> onMain(block: WindowActivity.() -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching { checkNotNull(WindowActivity.current).block() } }
        return checkNotNull(result).getOrThrow()
    }

    private fun waitUntil(what: String, condition: WindowActivity.() -> Boolean) {
        repeat(100) {
            var isMet = false
            instrumentation.runOnMainSync { isMet = WindowActivity.current?.condition() == true }
            if (isMet) return
            Thread.sleep(50)
        }
        fail("Waited for $what")
    }
}

class WindowActivity : ComponentActivity() {
    val views = List(2) { VideoViewState() }
    val auto = mutableStateOf(false)
    val count = mutableStateOf(1)

    internal fun player(index: Int) = players[index]

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        setContent {
            Column {
                for (index in 0 until count.value) {
                    views[index].autoPictureInPicture = auto.value
                    KinelarkVideo(players[index], Modifier.fillMaxWidth().aspectRatio(16f / 9f), views[index])
                }
            }
        }
    }

    companion object {
        var current: WindowActivity? = null
        private var players = emptyList<FakePlayer>()

        fun reset() {
            players = List(2) { FakePlayer(FakePlayer.playing().copy(videoSize = VideoSize(1920, 1080))) }
        }
    }
}
