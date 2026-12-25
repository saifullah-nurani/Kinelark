<p align="center">
  <img src="docs/images/banner.webp" width="100%" alt="Kinelark, a video and audio player for Kotlin Multiplatform. A film plays in fullscreen on an Android phone, and an iPhone shows the audio player.">
</p>

<p align="center">
  <a href="https://central.sonatype.com/artifact/io.github.saifullah-nurani/kinelark-compose"><img alt="Maven Central" src="https://img.shields.io/maven-central/v/io.github.saifullah-nurani/kinelark-compose?label=Maven%20Central&labelColor=232328&color=c27c00"></a>
  <a href="https://kotlinlang.org"><img alt="Kotlin 2.3.10" src="https://img.shields.io/badge/Kotlin-2.3.10-7F52FF?labelColor=232328&logo=kotlin&logoColor=white"></a>
  <a href="https://www.jetbrains.com/compose-multiplatform/"><img alt="Compose Multiplatform 1.10.2" src="https://img.shields.io/badge/Compose%20Multiplatform-1.10.2-4285F4?labelColor=232328&logo=jetpackcompose&logoColor=white"></a>
  <img alt="Android 7 or newer" src="https://img.shields.io/badge/Android-7%2B-2E9E5B?labelColor=232328&logo=android&logoColor=white">
  <img alt="iOS 15 or newer" src="https://img.shields.io/badge/iOS-15%2B-6E6E73?labelColor=232328&logo=apple&logoColor=white">
  <a href="LICENSE"><img alt="MIT license" src="https://img.shields.io/badge/License-MIT-6E6E73?labelColor=232328"></a>
</p>

Kinelark plays video and audio on Android and iOS. You get one Kotlin API and ready-made Compose views.
Underneath it uses the player of each platform: ExoPlayer (Media3) and AVPlayer.

- **Video.** Files, HLS, DASH and live streams, with subtitles, a choice of quality and audio track,
  fullscreen, picture-in-picture and DRM.
- **Audio.** A full player that takes its colour from the cover, a mini player and a playlist, with shuffle,
  repeat, speed and playback in the background.
- **Your design.** Change colours, texts and options, replace single parts, or build everything yourself from
  small pieces. Nothing depends on Material.
- **Light.** While something plays, only the text of the time recomposes, once a second. The seek bar only
  draws.

<p align="center">
  <a href="#install">Install</a> ·
  <a href="#video-player">Video player</a> ·
  <a href="#audio-player">Audio player</a> ·
  <a href="#seek-bar">Seek bar</a> ·
  <a href="#your-own-controls">Your own controls</a> ·
  <a href="#the-player">Player API</a> ·
  <a href="#setup-for-some-features">Setup</a> ·
  <a href="#sample-app">Sample app</a>
</p>

| Video, Android | Audio, Android | Video, iOS | Audio, iOS |
| :---: | :---: | :---: | :---: |
| <img src="docs/images/android-video.webp" width="180" alt="The video player on an Android phone, above a list of films."> | <img src="docs/images/android-audio.webp" width="180" alt="The audio player on an Android phone: a large cover, the title, a seek bar and buttons."> | <img src="docs/images/ios-video.webp" width="180" alt="The video player on an iPhone, above a list of films."> | <img src="docs/images/ios-audio.webp" width="180" alt="An album on an iPhone, with the mini player at the bottom."> |

## Install

Kinelark is on Maven Central:

```kotlin
commonMain.dependencies {
    // The player and the Compose views
    implementation("io.github.saifullah-nurani:kinelark-compose:1.2.0")

    // Only the player, for apps without Compose
    implementation("io.github.saifullah-nurani:kinelark-core:1.2.0")
}

androidMain.dependencies {
    // Optional: FFmpeg for 10-bit HEVC, DTS, TrueHD and more
    implementation("io.github.saifullah-nurani:kinelark-ffmpeg-android:1.2.0")
}
```

If your app is only for Android, put them all into its normal `dependencies { }` block.
[More formats on Android](#more-formats-on-android) tells you whether you need the FFmpeg module.

Android needs no setup code, the library finds the context by itself. It needs Android 7 (API 24) or iOS 15,
and Kotlin 2.3 or newer. Phones with 16 KB memory pages are supported, also with the FFmpeg module.

## Video player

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

<p align="center">
  <img src="docs/images/video-player.webp" width="640" alt="Controls over a film with chapters. A finger drags the seek bar, a small bubble shows the chapter and the time, and the film jumps there. Then three taps on the right side jump 20 seconds ahead.">
</p>

A tap shows or hides the controls. A double tap on one side jumps ten seconds, and every further tap there jumps
again. [Chapters](#chapters) have their name beside the time. Each part can be changed or replaced:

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
            options = ControlOptions(showSeekButtons = true),
            colors = ControlColors(accent = Color.Red),
            strings = ControlStrings(play = "Start", pause = "Stop"),
            scrubPreview = { positionMs -> ThumbnailAt(positionMs) },
        )
    },
)

view.isFullscreen = true
view.enterPictureInPicture()
```

- `poster` is what people see until the video starts to play, for example a thumbnail.
- `controls = null` removes the controls, and `VideoSurface` shows only the picture.
- `ControlOptions` turns buttons on and off, and sets the speeds, the seek step and the look of the seek bar.
- `ControlStrings` contains every text, including those for screen readers.
- `overlay` draws on top of the controls and stays visible, for a watermark or your own buttons.
- `surface` replaces the picture, for example to put `VideoSurface` in your own frame.
- `pictureInPicturePlaceholder` is what stays in the app on iOS while the video plays in the floating window. With
  `null`, iOS shows its own text there.
- `KinelarkVideoView` in `kinelark-core` is a normal Android view and iOS `UIView` for apps without Compose.

## Audio player

```kotlin
@Composable
fun MusicPage(songs: List<VideoSource>) {
    val config = PlayerConfig(contentType = ContentType.Music, playInBackground = true)
    val player = rememberKinelarkPlayer(config) { setPlaylist(songs) }

    KinelarkAudio(player, Modifier.fillMaxSize(), contentModifier = Modifier.safeDrawingPadding())
}
```

The title, the artist and the cover come from the metadata of each item. The lock screen shows the same:

```kotlin
VideoSource(
    uri = "https://example.com/aria.mp3",
    metadata = VideoMetadata(
        title = "Aria",
        artist = "Kimiko Ishizaka",
        artworkUri = "https://example.com/aria.jpg",
    ),
)
```

<p align="center">
  <img src="docs/images/audio-player.webp" width="290" alt="The mini player opens into the full audio player. The background changes its colour with the cover of the next song.">
</p>

| View | What it is |
| :--- | :--- |
| `KinelarkAudio` | The full player. In a wide space the cover moves to the left of the buttons. |
| `KinelarkMiniPlayer` | A bar for the bottom of the screen. A tap on it usually opens the full player. |
| `KinelarkPlaylist` | The playlist with covers. Moving bars mark the current item. |
| `Artwork` | Only the cover. |

For podcasts and audio books, `AudioOptions.Speech` replaces shuffle and repeat with 15-second jumps and a speed
button:

```kotlin
KinelarkAudio(player, options = AudioOptions.Speech, colors = ControlColors.Light)
```

- `ControlColors.Light` is for light apps. `AudioOptions(tintBackground = false)` shows your own background.
- `header` and `footer` add your own rows, for example a button that closes the player.
- `artwork` replaces the cover, for example to load it with Coil. The built-in loader needs no other library.
- Music needs the [background playback](#background-playback) setup to go on when the app leaves the screen.

## Seek bar

`Timebar` is the seek bar on its own. The video and the audio player use it, and you can place it anywhere:

```kotlin
Timebar(
    player = player,
    // The shape of the handle, and how the bar reacts to a touch
    scrubber = ScrubberShape.Pill,
    animation = TimebarAnimation.Grow,
    // Ad breaks
    markers = listOf(TimebarMarker(30_000), TimebarMarker(120_000)),
    colors = TimebarDefaults.colors(played = Color.Red),
    // Shown above the handle during a drag
    preview = { positionMs -> ThumbnailAt(positionMs) },
)
```

<p align="center">
  <img src="docs/images/seek-bar.webp" width="380" alt="Six seek bars in different styles, with ad breaks, chapters and highlights. A finger drags one after the other, and the rest follow when it lets go.">
</p>

| Setting | Choices |
| :--- | :--- |
| `ScrubberShape` | `Circle`, `Pill`, `Diamond`, `Square`, `None`, or `Custom` to draw your own |
| `TimebarAnimation` | `Grow`, `Pop` (only the handle), `Expand` (only the track) or `None` |
| `MarkerKind` | `Ad`, `Chapter` or `Highlight`, each with its own shape |
| `TimebarMetrics` | the height of the track, the size of the handle and the height that reacts to touches |

New positions are only drawn, so nothing recomposes while the video plays or while the user drags. A vertical drag
is left to the list around the bar. Arrow keys, TV remotes and screen readers can move the position too.

The built-in controls read the same settings from `ControlOptions` and `AudioOptions`:

```kotlin
ControlOptions(
    scrubber = ScrubberShape.Diamond,
    markers = listOf(TimebarMarker(45_000)),
)
```

If you hold the position yourself, there is a second `Timebar` that takes `positionMs`, `durationMs` and `onSeek`.

### Chapters

Chapters belong to the video, so each item of a playlist has its own:

```kotlin
VideoSource(
    uri = "https://example.com/film.mp4",
    chapters = listOf(
        Chapter(0, "On the bridge"),
        Chapter(42_000, "Forty years later"),
        Chapter(191_000, "All systems go"),
    ),
)
```

- They split the seek bar. During a drag, the chapter below the finger grows and its name appears above the time.
- The current chapter stands beside the time, or above it in a narrow video. A tap on it opens the list, which is also in the settings menu.
- The audio player shows the chapter between the two times, for podcasts and audio books.
- `ChapterLabel(player)` and `player.collectChapterAsState()` are for your own controls, and
  `PlayerSettingsPanel(player, startsWithChapters = true)` is the list for your own sheet.
- `chapterBreaks` of `Timebar` splits the bar for parts without a name.

You have to pass the chapters yourself. The player does not read them from the file.

## Your own controls

Each button reads the player itself, so a custom bar is just layout:

```kotlin
Row(verticalAlignment = Alignment.CenterVertically) {
    PlayPauseButton(player)
    MuteButton(player)
    TimeLabel(player, TimeDisplay.PositionAndDuration)
    Spacer(Modifier.weight(1f))
    SettingsButton { showSheet = true }
    PictureInPictureButton(view)
    FullscreenButton(view)
}
```

There are also `PreviousButton`, `NextButton`, `SeekBackButton`, `SeekForwardButton`, `ShuffleButton`,
`RepeatButton`, `SpeedButton` and `LiveIndicator`. `PlayerSettingsPanel(player)` is a list of quality, speed, audio
and subtitles for your own sheet, and `SubtitleView` shows the subtitles anywhere.

### Double tap

`DoubleTapSeek` is the double tap of the built-in controls on its own. Put it below your buttons:

```kotlin
KinelarkVideo(
    player = player,
    controls = {
        DoubleTapSeek(
            player = player,
            stepMs = 15_000,
            // The part in the middle that does not jump
            deadZone = 0.3f,
            onTap = { showButtons = !showButtons },
            onSeek = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
        )
        if (showButtons) MyButtons()
    },
)
```

The wave, the arrows and the time are the default `feedback`. Pass your own to replace them. It gets the time of all
jumps so far, how many there were and where the last tap was. In the built-in controls, that slot is `seekFeedback`,
and the big buttons in the middle make room for it.

### Reading the player

To read the player in your own composables, select the part you show. It recomposes only when that part changes:

```kotlin
val isPlaying by player.collectAsState { it.isPlaying }
val seconds by player.collectProgressAsState { it.positionMs / 1_000 }
```

## What it does

| | Android | iOS |
| :--- | :---: | :---: |
| MP4, MP3 and other plain files, local or from the web | yes | yes |
| MKV | yes | no, AVPlayer cannot open it |
| HLS, live and on demand | yes | yes |
| DASH | yes | no, AVPlayer cannot play it |
| Playlists, shuffle, repeat, speed, volume, exact seeking | yes | yes |
| Choice of quality, audio track and subtitles | yes | yes |
| Subtitle files next to the video (WebVTT, SRT) | yes | yes |
| Fullscreen that turns the screen | yes | yes |
| Picture-in-picture | Android 8+ | yes |
| Background playback with system controls | yes | yes |
| Disk cache | files, HLS, DASH | files |
| DRM | Widevine, ClearKey | FairPlay |
| Custom HTTP headers | yes | yes |

## The player

`KinelarkPlayer` works without any view, so you can keep it in a view model:

```kotlin
val player = KinelarkPlayer()
player.setPlaylist(
    listOf(
        VideoSource("https://example.com/one.mp4"),
        VideoSource(
            uri = "https://example.com/two.m3u8",
            headers = mapOf("Authorization" to "Bearer $token"),
            subtitles = listOf(SubtitleSource("https://example.com/two.es.vtt", language = "es")),
            startPositionMs = 30_000,
        ),
    ),
)
player.play()

player.seekBy(10_000)
player.setSpeed(1.5f)
player.setRepeatMode(RepeatMode.All)
player.setShuffle(true)
player.next()

player.release() // when you are done
```

Use a player from the main thread. `rememberKinelarkPlayer` releases it for you.

What is happening is in four flows:

| Flow | Contains |
| :--- | :--- |
| `state` | status, playlist, current item, size, tracks, speed, volume, error |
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

`PlayerConfig(preferredAudioLanguage = "es", preferredSubtitleLanguage = "en")` chooses languages for every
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
val cache = CacheConfig(maxBytes = 500L * 1024 * 1024)
val player = KinelarkPlayer(PlayerConfig(cache = cache))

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
    drm = DrmConfig.FairPlay(
        certificateUrl = "https://example.com/cert.der",
        licenseUrl = "https://license.example.com",
    ),
)
```

If your FairPlay server wraps the key in JSON or Base64, pass `requestLicense` and do the request yourself.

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

### Plain `http://` addresses

Both systems block them by default. Android needs `android:usesCleartextTraffic="true"` or a network security
config, and iOS an `NSAppTransportSecurity` exception.

### More formats on Android

Many phones cannot decode 10-bit HEVC, DTS or TrueHD, which are common in MKV films. The player then reports
`PlayerErrorCode.Decoder`. Add `kinelark-ffmpeg-android` from [Install](#install), and Kinelark decodes them with FFmpeg.
There is nothing else to do. The phone still decodes everything it can, because that needs less battery.

- **Video:** HEVC and H.264 with up to 10 bits, VP9, MPEG-4, MPEG-2, MPEG-1, H.263 and VC-1. HDR films get the
  brightness of a normal screen.
- **Audio:** DTS, DTS-HD, Dolby TrueHD, AC-3, E-AC-3, MP1, MP2 and ALAC.

The module does not need the rest of Kinelark. An app with its own ExoPlayer uses it like this, in Java too. It then only
gets the decoders, because the better seeking in MKV files is a part of `kinelark-core`.

```java
ExoPlayer player = new ExoPlayer.Builder(context, new FfmpegRenderersFactory(context)).build();
```

It adds 3 to 6 MB for each type of CPU, so publish an app bundle, which only sends one of them to each phone. FFmpeg is
under the [LGPL 2.1](kinelark-ffmpeg-android/README.md), so name it in the licenses of your app.

## Known limits

- There is a short gap between the items of a playlist, because the next one loads only when it starts.
- MKV files do not play on iOS. Use MP4 or HLS there.
- iOS can only cap the quality. `VideoQuality.Fixed` means "at most this one" there.
- The iOS cache does not cover HLS.
- FairPlay needs a real device. The iOS Simulator cannot play it.
- Subtitles that are images (PGS, VobSub, DVB) are not shown.
- Android: seeking in an MKV file whose index is missing or hidden needs a server that can send parts of a file
  (`Accept-Ranges: bytes`). It always works with files on the phone.
- The FFmpeg decoders run on the CPU. A cheap phone plays 1080p with 10 bits without dropping frames, but only a fast one
  plays 4K smoothly.
- The FFmpeg decoders cannot play DRM or Dolby Vision profile 5, and they need OpenGL ES 3, which only a few very old phones
  lack. They do not remove the fine lines of interlaced video, for example from a DVD. VC-1 is not tested yet.
- Casting, downloads for offline use and ads are not included.
- The 16 KB support is checked in the library files, but not yet on a phone with 16 KB pages.
- This version is tested on Android 16 and in the iOS 26 Simulator, but not yet on a real iPhone.

## Sample app

The app in the pictures is in this repository. It has a tab for films with every kind of stream, an album with the
audio players, a feed that plays the video on screen, and a page with seek bars in different styles.

```bash
./gradlew :androidApp:installDebug
```

For iOS, open `iosApp/iosApp.xcodeproj` in Xcode.

## Build

```bash
./gradlew :kinelark-core:testAndroidHostTest       # logic tests, no device needed
./gradlew :kinelark-core:connectedAndroidDeviceTest :kinelark-compose:connectedAndroidDeviceTest
./gradlew :kinelark-ffmpeg-android:connectedDebugAndroidTest   # compiles FFmpeg first, needs the Android NDK
./gradlew dokkaGenerate                            # API docs in build/dokka/html
```

The iOS tests play real videos, so they need a simulator that is already running:

```bash
xcrun simctl boot "iPhone 17"
./gradlew :kinelark-core:iosSimulatorArm64Test :kinelark-compose:iosSimulatorArm64Test
```

## License

Kinelark is under the [MIT License](LICENSE). The module `kinelark-ffmpeg-android` also contains
[FFmpeg](https://ffmpeg.org), which is under the [LGPL 2.1](kinelark-ffmpeg-android/README.md).

The films in the sample and in the pictures are [Sintel](https://durian.blender.org),
[Tears of Steel](https://mango.blender.org) and [Big Buck Bunny](https://peach.blender.org), © Blender Foundation,
[CC BY 3.0](https://creativecommons.org/licenses/by/3.0/). The music is the
[Open Goldberg Variations](https://opengoldbergvariations.org), played by Kimiko Ishizaka, in the public domain
([CC0](https://creativecommons.org/publicdomain/zero/1.0/)).
