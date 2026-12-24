# kinelark-ffmpeg-android

FFmpeg decoders for [Kinelark](../README.md) and for every other app with ExoPlayer (Media3) on Android. The
[main README](../README.md#more-formats-on-android) shows how to use them.

## Build

The first build of this module compiles FFmpeg. That takes a few minutes and needs:

- macOS or Linux
- the Android NDK r27 or newer (Android Studio › SDK Manager › SDK Tools)

```bash
./build-ffmpeg.sh              # all CPUs
./build-ffmpeg.sh arm64-v8a    # only one
```

The script downloads the source of FFmpeg 8.1.4 from ffmpeg.org and checks it. To add or remove codecs, change
`DECODERS` in the script and `FfmpegLibrary.codecName`.

## License

The code in this folder is under the [MIT License](../LICENSE). `libkinelark_ffmpeg.so` also contains parts of
[FFmpeg](https://ffmpeg.org) 8.1.4, unchanged, under the
[GNU Lesser General Public License 2.1 or later](src/main/resources/META-INF/kinelark-ffmpeg/LGPL-2.1.txt). It contains
no parts of FFmpeg under the GPL.

An app with this module has to follow the LGPL. In short, this is not legal advice:

- Say in the app that it uses FFmpeg under the LGPL 2.1, and include the license text. The library already puts it into
  the app at `META-INF/kinelark-ffmpeg/`.
- Say where the source is. This folder and the script above are the complete source of the library.
- Let users replace `libkinelark_ffmpeg.so` with their own build of it.

Some of these codecs have patents in some countries, for example HEVC. Ask a lawyer if that matters for your app.
