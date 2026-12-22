package io.github.saifullah.nurani.kinelark.compose

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.saifullah.nurani.kinelark.VideoSize
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail
import org.junit.runner.RunWith

/**
 * Real activities, because only the system turns the screen. Run these on a phone that lies flat:
 * Android then keeps the last orientation instead of following the sensor.
 */
@RunWith(AndroidJUnit4::class)
class FullscreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @AfterTest
    fun close() = instrumentation.runOnMainSync {
        FullscreenActivity.current?.finish()
        FullscreenActivity.current = null
    }

    @Test
    fun leavingFullscreenTurnsTheScreenBack() = turnAndReturn(TurningActivity::class.java)

    @Test
    fun leavingFullscreenTurnsTheScreenBackWhenTheActivityIsRecreated() = turnAndReturn(RecreatedActivity::class.java)

    @Test
    fun enteringAgainWhileTheScreenTurnsBackStaysInFullscreen() {
        launch(TurningActivity::class.java)
        setFullscreen(true)
        waitUntil("landscape") { isLandscape }
        setFullscreen(false)
        Thread.sleep(80)
        setFullscreen(true)
        Thread.sleep(2_500)
        waitUntil("landscape again") { isLandscape }
        setFullscreen(false)
        waitUntil("portrait at the end") { !isLandscape && isFree }
    }

    private fun turnAndReturn(type: Class<out FullscreenActivity>) {
        launch(type)
        assertEquals(false, onMain { isLandscape }, "The test starts in portrait")
        setFullscreen(true)
        waitUntil("landscape") { isLandscape }
        setFullscreen(false)
        waitUntil("portrait") { !isLandscape }
        waitUntil("no fixed orientation") { isFree }
        Thread.sleep(500)
        assertEquals(false, onMain { isLandscape }, "The screen stays in portrait")
    }

    private fun launch(type: Class<out FullscreenActivity>) {
        val context = instrumentation.targetContext
        context.startActivity(Intent(context, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitUntil("the activity") { hasWindowFocus() }
    }

    private fun setFullscreen(value: Boolean) = onMain { view.isFullscreen = value }

    private fun <T> onMain(block: FullscreenActivity.() -> T): T? {
        var result: T? = null
        instrumentation.runOnMainSync { result = FullscreenActivity.current?.block() }
        return result
    }

    private fun waitUntil(what: String, condition: FullscreenActivity.() -> Boolean) {
        repeat(100) {
            if (onMain(condition) == true) return
            Thread.sleep(50)
        }
        fail("Waited for $what. Orientation asked for: ${onMain { requestedOrientation }}")
    }

    private val Activity.isLandscape get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private val Activity.isFree get() = requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
}

abstract class FullscreenActivity : ComponentActivity() {
    lateinit var view: VideoViewState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        setContent {
            view = rememberVideoViewState()
            KinelarkVideo(player, Modifier.fillMaxWidth().aspectRatio(16f / 9f), view)
        }
    }

    companion object {
        var current: FullscreenActivity? = null
        private val player = FakePlayer(FakePlayer.playing().copy(videoSize = VideoSize(1920, 1080)))
    }
}

class TurningActivity : FullscreenActivity()

class RecreatedActivity : FullscreenActivity()
