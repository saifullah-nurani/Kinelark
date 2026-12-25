# Kinelark looks for this class by its name.
-keep class io.github.saifullah.nurani.kinelark.ffmpeg.FfmpegRenderersFactory { public <init>(android.content.Context); }
# The native library looks for these names.
-keepclasseswithmembernames class io.github.saifullah.nurani.kinelark.ffmpeg.Native { native <methods>; }
