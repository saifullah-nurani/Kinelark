# Changelog

## 1.2.0

### Added

- **FFmpeg decoders for Android.** The new, optional module `kinelark-ffmpeg-android` plays what a phone cannot decode
  on its own: HEVC and H.264 with 10 bits, MPEG-2, VC-1, DTS, Dolby TrueHD, AC-3 and more. Kinelark finds it by itself.
  An app with its own ExoPlayer can use it too, in Kotlin or Java, with `FfmpegRenderersFactory`.

### Fixed

- **Seeking in MKV and WebM on Android.** The seek bar was missing for many films, because ExoPlayer did not find their
  index. Now you can seek in every MKV file that says or shows how long it is, also in recordings without an index and
  in half a download.
- **Videos that are more than an Android phone promises**, for example with 60 frames per second in 4K. The player refused
  them when they had no sound, and did not list their quality. Now it plays them as well as the phone can.
- **Languages with the same name.** Many films give all their audio tracks the same title. The menu then shows their
  languages instead, so you can tell them apart.

## 1.1.0

### Added

- **Audio player.** `KinelarkAudio` is a full player with cover, title, seek bar and buttons, and takes its
  background from the cover. `KinelarkMiniPlayer` is a bar for the bottom of the screen, `KinelarkPlaylist` shows
  the playlist, and `Artwork` shows only the cover. `AudioOptions.Speech` is for podcasts and audio books.
- **Chapters.** `VideoSource(chapters = listOf(Chapter(0, "Opening"), …))` splits the seek bar. The chapter below the
  finger grows during a drag, and its name appears above the time. The current chapter stands beside the time, or above
  it in a narrow video, and a tap on it opens the list. `ChapterLabel`, `collectChapterAsState()` and
  `VideoSource.chapterAt` are for your own controls.
- **Double tap on its own.** `DoubleTapSeek` works with any controls. The step, the area in the middle and the feedback
  can be changed. `KinelarkControls` has a `seekFeedback` slot for the same.
- **Shuffle.** `KinelarkPlayer.setShuffle`, `PlayerState.isShuffled` and `PlayerState.playOrder`.
- `PlayerConfig.contentType` tells the system whether the player plays films, music or speech.
- `Timebar(player)` reads the player itself and never recomposes for a new position. A `preview` slot shows the time
  or a thumbnail above the handle. The bar also reacts to arrow keys and TV remotes.
- `collectAsState { }` and `collectProgressAsState { }` read one part of the player in your own composables.
- `PlayerState.hasStarted` tells whether the current video has played yet.
- `ShuffleButton`, `RepeatButton`, `SpeedButton`, and `TimeLabel` with a choice of what it shows.
- `ControlColors.Light`, `ControlStrings.Audio`, a `scrubPreview` slot for `KinelarkControls` and a
  `pictureInPicturePlaceholder` slot for `KinelarkVideo`. Without Compose, set
  `KinelarkVideoView.showsPictureInPicturePlaceholder` to false on iOS and draw your own.

### Changed

- While a video plays, only the text of the time recomposes, once a second. Before, the whole bottom row did it four
  times a second, and a drag on the seek bar recomposed all controls. The next song changes only two rows of
  `KinelarkPlaylist`.
- The poster stays until the video starts to play. Before, it went away with the first frame, and many films begin
  with a black one.
- After a double tap on one side of the video, every further tap there jumps again.
- A double tap shows a wave and arrows on the side that jumps, and the big buttons in the middle make room. In the
  middle fifth of the video it does not jump, and a tap there works at once. `ControlOptions.seekDeadZone = 0f` brings
  the old areas back.
- Ad breaks, chapters and highlights each have their own shape on the seek bar.
- The buttons fade out while the user drags the seek bar, so the time above the handle does not cover them.
- The buttons grow with the size of the video.

### Fixed

- **Seek bar.** Scrolling a list with a finger that starts on the bar no longer seeks. The handle no longer jumps back
  for a moment after a seek.
- **Picture-in-picture on Android.** Closing the window with X pauses the video instead of playing on without a
  picture. With several videos on one screen, only the one that plays moves into the window. The controls are gone
  before the window opens.
- **Picture-in-picture on iOS.** The first tap on the button works. While the video plays in the window, a button in
  the app brings it back. From fullscreen, the video goes back to its place first, so the app stays usable behind
  the window. The picture no longer turns black for a moment when the window opens or closes.
- **Fullscreen on iOS.** The picture stays visible when fullscreen opens and closes. Before, it turned black for a
  moment. When the screen has to turn, it fades to black and turns behind that, so nobody sees the app at an angle. In
  a playlist it keeps its direction while the next video loads. Before, it turned to portrait for a moment.
- **Fullscreen in an iPad window.** The arrow and the title start beside the window buttons of iPadOS 26. Before, the
  buttons covered them.
- **Poster on iOS.** For a video that starts in the middle, the poster stays until the start position is reached.
  Before, the first frame of the film could show for a moment.
- **Buttons.** With `showSeekButtons` they keep their place while the next video loads. Before, "Next" moved to the
  spot where "Fast forward" appeared a moment later, so a quick second tap could hit the wrong one.
- **Controls.** They come back when something else pauses the video: the X of the floating window, headphones that are
  pulled out, a call or your own code. Before, only a picture that stood still was left.
- **Live streams.** The controls no longer show a length while the stream loads.
- **A new config.** When the config of `rememberKinelarkPlayer` changes, the new player continues where the old one was.
  Before, the first video started again from the beginning.
- The back button of Android closes the settings menu first and leaves fullscreen after that.
- Subtitles no longer touch the controls.

### Notes

`KinelarkPlayer` has a new function, `setShuffle`. If you have your own implementation of this interface, for example
in tests, add it there. Set `PlayerState.hasStarted` there too, otherwise the poster stays in front of the picture.

## 1.0.0

First release: a video player for Android (7 and newer) and iOS (15 and newer) with Compose views, subtitles, a choice
of quality and audio track, playlists, fullscreen, picture-in-picture, background playback, a disk cache and DRM.
