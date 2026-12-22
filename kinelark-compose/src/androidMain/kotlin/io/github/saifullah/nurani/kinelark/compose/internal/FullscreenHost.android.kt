package io.github.saifullah.nurani.kinelark.compose.internal

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.saifullah.nurani.kinelark.KinelarkPlayer
import io.github.saifullah.nurani.kinelark.compose.FullscreenOrientation
import io.github.saifullah.nurani.kinelark.compose.VideoViewState

/**
 * Covers the window of the activity. A dialog would be a second window, and Android leaves those out
 * of picture-in-picture.
 */
@Composable
internal actual fun FullscreenHost(player: KinelarkPlayer, state: VideoViewState, content: @Composable () -> Unit) {
    val activity = LocalContext.current.findActivity()
    if (activity == null) {
        LaunchedEffect(Unit) { state.isFullscreen = false }
        return
    }
    val parent = rememberCompositionContext()
    val currentContent by rememberUpdatedState(content)

    DisposableEffect(activity) {
        val window = activity.window.decorView as ViewGroup
        val overlay = ComposeView(activity).apply {
            setParentCompositionContext(parent)
            setContent { currentContent() }
            // Touches must not reach the screen below.
            isClickable = true
        }
        window.addView(overlay, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        val screenBelow = activity.findViewById<View>(android.R.id.content)
        val accessibilityBefore = screenBelow.importantForAccessibility
        screenBelow.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        onDispose {
            screenBelow.importantForAccessibility = accessibilityBefore
            overlay.disposeComposition()
            window.removeView(overlay)
        }
    }

    if (state.isFullscreen) {
        HideSystemBars(activity)
        if (state.fullscreenOrientation == FullscreenOrientation.MatchVideo) MatchOrientation(activity, player, state)
        BackHandler { state.isFullscreen = false }
    }
}

@Composable
private fun HideSystemBars(activity: Activity) = DisposableEffect(activity) {
    val window = activity.window
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    val insets = ViewCompat.getRootWindowInsets(window.decorView)
    // Asked one by one: together they only count as visible when every kind of bar exists.
    val barsBefore = listOf(WindowInsetsCompat.Type.statusBars(), WindowInsetsCompat.Type.navigationBars())
        .filter { insets?.isVisible(it) ?: true }
    val behaviorBefore = controller.systemBarsBehavior
    controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    controller.hide(WindowInsetsCompat.Type.systemBars())

    var cutoutModeBefore: Int? = null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        cutoutModeBefore = window.attributes.layoutInDisplayCutoutMode
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }
    onDispose {
        barsBefore.forEach(controller::show)
        controller.systemBarsBehavior = behaviorBefore
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && cutoutModeBefore != null) {
            window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = cutoutModeBefore }
        }
    }
}

@Composable
private fun MatchOrientation(activity: Activity, player: KinelarkPlayer, state: VideoViewState) {
    val playerState by player.state.collectAsState()
    val isPortrait = playerState.videoSize?.run { height > width }
    LaunchedEffect(activity, isPortrait) {
        if (isPortrait == null) return@LaunchedEffect
        if (state.orientationToRestore == null) state.orientationToRestore = activity.requestedOrientation
        activity.requestedOrientation = if (isPortrait) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
    DisposableEffect(activity) {
        onDispose {
            // The next activity continues in fullscreen and restores it later.
            if (activity.isChangingConfigurations) return@onDispose
            state.orientationToRestore?.let { activity.requestedOrientation = it }
            state.orientationToRestore = null
        }
    }
}
