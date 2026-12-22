# Kinelark

A video player for Kotlin Multiplatform. One API and one Compose view for Android and iOS, built on the
players of each platform: ExoPlayer (Media3) and AVPlayer.

```kotlin
@Composable
fun VideoPage() {
    val player = rememberKinelarkPlayer {
        setSource(VideoSource("https://example.com/video.m3u8"))
        play()
    }
    KinelarkVideo(player, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
}
```

That gives you the picture, controls, subtitles, fullscreen and picture-in-picture.

## What it does

| | Android | iOS |
| :--- | :---: | :---: |
| MP4 and other plain files, local or from the web | yes | yes |
| HLS, live and on demand | yes | yes |
| DASH | yes | no, AVPlayer cannot play it |
| Playlists, repeat, speed, volume, exact seeking | yes | yes |
| Choice of quality, audio track and subtitles | yes | yes |
| Subtitle files next to the video (WebVTT, SRT) | yes | yes |
| Fullscreen that turns the screen | yes | yes |
| Picture-in-picture | Android 8+ | yes |
| Background playback with system controls | yes | yes |
| Disk cache | files, HLS, DASH | files |
| DRM | Widevine, ClearKey | FairPlay |
| Custom HTTP headers | yes | yes |

Needs Android 7 (API 24) or iOS 15.

## Install

Kinelark is not on Maven Central yet. Publish it to your local Maven repository:

```bash
./gradlew publishToMavenLocal
```

Then add `mavenLocal()` to the repositories of your app, and:

```kotlin
commonMain.dependencies {
    // The player and the Compose views
    implementation("io.github.saifullah-nurani:kinelark-compose:1.0.0")

    // Only the player, for apps without Compose
    implementation("io.github.saifullah-nurani:kinelark-core:1.0.0")
}
```

Android needs no setup code. The library finds the context by itself.

## The player

```kotlin
val player = KinelarkPlayer()
player.setPlaylist(
    listOf(
        VideoSource("https://example.com/one.mp4"),
        VideoSource(
            uri = "https://example.com/two.m3u8",
            headers = mapOf("Authorization" to "Bearer $token"),
            subtitles = listOf(SubtitleSource("https://example.com/two.hi.vtt", language = "hi", label = "हिन्दी")),
            startPositionMs = 30_000,
        ),
    ),
)
player.play()

player.seekBy(10_000)
player.setSpeed(1.5f)
player.setRepeatMode(RepeatMode.All)
player.next()

player.release() // when you are done
```

Use a player from the main thread. `rememberKinelarkPlayer` releases it for you.

What is happening is in four flows:

| Flow | Contains |
| :--- | :--- |
| `state` | status, playlist, current video, size, tracks, speed, volume, error |
| `progress` | position, buffered position and duration |
| `cues` | the subtitle lines to show now |
| `events` | things that happen once: loaded, finished, seek completed, failed |

### Quality, audio and subtitles

```kotlin
val tracks = player.state.value.tracks
player.setQuality(VideoQuality.Limit(maxHeight = 720))     // adapt, but not above 720p
player.setQuality(VideoQuality.Fixed(tracks.video.first().id))
player.selectAudioTrack(tracks.audio.last().id)
player.selectSubtitle(tracks.subtitles.first().id)         // null turns them off
```

`PlayerConfig(preferredAudioLanguage = "hi", preferredSubtitleLanguage = "en")` chooses languages for every
video.

### Errors

```kotlin
player.state.collect { state ->
    val error = state.error ?: return@collect
    when (error.code) {
        PlayerErrorCode.Network -> showOffline()
        PlayerErrorCode.HttpStatus -> report(error.httpStatus)
        else -> log(error.message)
    }
}
player.retry() // loads the video again at the same position
```

### Cache

```kotlin
val player = KinelarkPlayer(PlayerConfig(cache = CacheConfig(maxBytes = 500L * 1024 * 1024)))
KinelarkCache.sizeBytes()
KinelarkCache.clear()
```

All players share one cache, and the first player that uses it sets the size. The oldest videos are removed
when it is full. `sizeBytes` and `clear` are suspend functions.

### DRM

```kotlin
VideoSource("https://example.com/video.mpd", drm = DrmConfig.Widevine("https://license.example.com"))

VideoSource(
    "https://example.com/video.m3u8",
    drm = DrmConfig.FairPlay(certificateUrl = "https://example.com/cert.der", licenseUrl = "https://license.example.com"),
)
```

If your FairPlay server wraps the key in JSON or Base64, pass `requestLicense` and do the request yourself.

## The views

`KinelarkVideo` is the complete view. Each part can be changed or replaced:

```kotlin
val view = rememberVideoViewState(autoPictureInPicture = true)

KinelarkVideo(
    player = player,
    state = view,
    resizeMode = ResizeMode.Crop,
    poster = { Thumbnail() },
    controls = {
        KinelarkControls(
            player,
            view,
            colors = ControlColors(accent = Color.Red),
            strings = ControlStrings(play = "चलाएँ", pause = "रोकें"),
        )
    },
)

view.isFullscreen = true
view.enterPictureInPicture()
```

- `controls = null` removes the controls, and `VideoSurface` shows only the picture.
- `ControlStrings` contains every text, including those for screen readers.
- `overlay` draws on top of the controls and stays visible, for a watermark or your own buttons.
- `surface` replaces the picture, for example to put `VideoSurface` in your own frame.
- `KinelarkVideoView` in `kinelark-core` is a normal Android view and iOS `UIView` for apps without Compose.

### The seek bar

`Timebar` is the seek bar on its own. It shows the buffered amount, ad markers and chapters, takes any
handle shape and animates when touched. The built-in controls use it, and you can place it anywhere:

```kotlin
val progress by player.progress.collectAsState()

Timebar(
    positionMs = progress.positionMs,
    durationMs = progress.durationMs,
    bufferedMs = progress.bufferedMs,
    onSeek = player::seekTo,
    scrubber = ScrubberShape.Pill,                 // Circle, Pill, Diamond, Square, None or Custom
    animation = TimebarAnimation.Grow,             // None, Grow, Pop or Expand
    markers = listOf(TimebarMarker(30_000), TimebarMarker(120_000)),   // ad breaks
    chapterBreaks = listOf(60_000, 120_000),       // split into chapters
    colors = TimebarDefaults.colors(played = Color.Red),
)
```

The built-in bar reads the same settings from `ControlOptions`:

```kotlin
KinelarkControls(
    player, view,
    options = ControlOptions(
        showSeekButtons = true,                    // rewind / fast-forward buttons
        scrubber = ScrubberShape.Diamond,
        markers = listOf(TimebarMarker(45_000, MarkerKind.Ad)),
        chapterBreaks = listOf(90_000),
    ),
)
```

### Build your own controls

Each button reads the player itself, so a custom bar is just layout:

```kotlin
Row(verticalAlignment = Alignment.CenterVertically) {
    PlayPauseButton(player)
    MuteButton(player)                             // mute and unmute
    TimeLabel(player)
    Spacer(Modifier.weight(1f))
    SettingsButton { showSheet = true }
    PictureInPictureButton(view)
    FullscreenButton(view)
}
```

`PreviousButton`, `NextButton`, `SeekBackButton`, `SeekForwardButton` and `LiveIndicator` work the same way.
For track selection, drop `PlayerSettingsPanel(player)` into your own sheet, or read `player.state.value.tracks`
and build the list yourself.

## Setup for some features

### Fullscreen and picture-in-picture on Android

```xml
<activity
    android:name=".MainActivity"
    android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboardHidden"
    android:supportsPictureInPicture="true" />
```

Without `configChanges`, Android recreates the activity when the screen turns. `rememberKinelarkPlayer`
continues at the same position, but the video loads again.

### Background playback

```kotlin
KinelarkPlayer(PlayerConfig(playInBackground = true))
```

**Android.** Add this to the manifest. It is not part of the library, because Google Play asks every app with
this permission to explain it.

```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />

<application>
    <service
        android:name="io.github.saifullah.nurani.kinelark.KinelarkPlaybackService"
        android:exported="true"
        android:foregroundServiceType="mediaPlayback">
        <intent-filter>
            <action android:name="androidx.media3.session.MediaSessionService" />
        </intent-filter>
    </service>
</application>
```

Kinelark does not ask for the notification permission. On Android 13 and later the notification shows in the
media controls without it.

**iOS.** Turn on *Signing & Capabilities → Background Modes → Audio, AirPlay, and Picture in Picture*.
Picture-in-picture needs this too.

`VideoSource.metadata` sets the title and artwork that the system shows.

### Plain `http://` addresses

Both systems block them by default. Android needs `android:usesCleartextTraffic="true"` or a network security
config, and iOS an `NSAppTransportSecurity` exception.

## Known limits

- There is a short gap between the videos of a playlist, because the next one loads only when it starts.
- iOS can only cap the quality. `VideoQuality.Fixed` means "at most this one" there.
- The iOS cache does not cover HLS.
- FairPlay needs a real device. The iOS Simulator cannot play it.
- Subtitles that are images (PGS, VobSub, DVB) are not shown.
- Casting, downloads for offline use and ads are not included.

## Build

```bash
./gradlew :kinelark-core:testAndroidHostTest       # logic tests, no device needed
./gradlew :kinelark-core:connectedAndroidDeviceTest :kinelark-compose:connectedAndroidDeviceTest
./gradlew :androidApp:installDebug                 # sample app
./gradlew dokkaGenerate                            # API docs in build/dokka/html
```

The iOS tests play real videos, so they need a simulator that is already running:

```bash
xcrun simctl boot "iPhone 17"
./gradlew :kinelark-core:iosSimulatorArm64Test :kinelark-compose:iosSimulatorArm64Test
```

For the iOS sample, open `iosApp/iosApp.xcodeproj` in Xcode.

## License

[MIT](LICENSE)
