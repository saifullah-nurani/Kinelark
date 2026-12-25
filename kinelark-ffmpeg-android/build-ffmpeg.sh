#!/usr/bin/env bash
# Builds libkinelark_ffmpeg.so for all Android CPUs into build/native/jniLibs.
# Needs the Android NDK r27 or later. Gradle runs this when the libraries are missing.
#
#   ./build-ffmpeg.sh                 all four CPUs
#   ./build-ffmpeg.sh arm64-v8a       only this one
#
# FFMPEG_ARCHIVE can point to a downloaded ffmpeg-8.1.4.tar.xz, ANDROID_NDK_HOME to the NDK.
set -euo pipefail
cd "$(dirname "$0")"

VERSION=8.1.4
SHA256=8155bdaf6640bfcec206d543a152832d1737a225eb64edf7d9e4f912f0f04bac
API=24

# Only what many phones cannot play on their own. Every codec here makes the app bigger.
DECODERS=hevc,h264,vp9,mpeg4,mpeg2video,mpeg1video,h263,vc1,ac3,eac3,truehd,mlp,dca,mp1float,mp2float,alac

root=$PWD
work=$root/build/native
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
ndk=${ANDROID_NDK_HOME:-$(ls -d "$sdk"/ndk/* 2>/dev/null | sort -V | tail -1 || true)}
[ -d "$ndk/toolchains/llvm/prebuilt" ] || { echo "The Android NDK is missing. Install it in Android Studio or set ANDROID_NDK_HOME." >&2; exit 1; }
bin=$(ls -d "$ndk"/toolchains/llvm/prebuilt/*/bin)
jobs=$(getconf _NPROCESSORS_ONLN)

# Everything gets its final name when it is complete, so it can stop at any time and start again.
mkdir -p "$work"
archive=${FFMPEG_ARCHIVE:-$work/ffmpeg-$VERSION.tar.xz}
if [ ! -f "$archive" ]; then
  curl -fL -o "$archive.part" "https://ffmpeg.org/releases/ffmpeg-$VERSION.tar.xz"
  mv "$archive.part" "$archive"
fi
echo "$SHA256  $archive" | shasum -a 256 -c - >/dev/null || { echo "$archive is not FFmpeg $VERSION. Delete it and try again." >&2; exit 1; }
source=$work/ffmpeg-$VERSION
if [ ! -d "$source" ]; then
  rm -rf "$work/unpacked" && mkdir "$work/unpacked"
  tar -xf "$archive" -C "$work/unpacked"
  mv "$work/unpacked/ffmpeg-$VERSION" "$source"
  rmdir "$work/unpacked"
fi

build() {
  local abi=$1 arch cpu triple extra=()
  case $abi in
    arm64-v8a)   arch=aarch64 cpu=armv8-a triple=aarch64-linux-android ;;
    armeabi-v7a) arch=arm     cpu=armv7-a triple=armv7a-linux-androideabi extra=(--enable-neon --enable-thumb) ;;
    x86_64)      arch=x86_64  cpu=x86-64  triple=x86_64-linux-android extra=(--disable-x86asm) ;;
    x86)         arch=x86     cpu=i686    triple=i686-linux-android extra=(--disable-x86asm --disable-asm) ;;
    *) echo "Unknown CPU: $abi" >&2; exit 1 ;;
  esac
  local cc=$bin/$triple$API-clang out=$work/$abi
  mkdir -p "$out" "$work/jniLibs/$abi"
  echo "Building for $abi"
  local options=(
    --target-os=android --enable-cross-compile --arch=$arch --cpu=$cpu
    --cc="$cc" --cxx="$cc++" --ar="$bin/llvm-ar" --nm="$bin/llvm-nm" --ranlib="$bin/llvm-ranlib" --strip="$bin/llvm-strip"
    --enable-static --disable-shared --enable-pic
    --disable-everything --disable-autodetect --disable-programs --disable-doc --disable-debug --disable-network
    --disable-avdevice --disable-avformat --disable-avfilter --disable-swscale --enable-swresample
    --enable-decoder="$DECODERS"
    --extra-cflags="-ffunction-sections -fdata-sections" ${extra[@]+"${extra[@]}"}
  )
  # A change in our own code does not need FFmpeg again.
  if [ "$(cat "$out/options" 2>/dev/null)" != "$VERSION ${options[*]}" ]; then
    (
      cd "$out"
      # With this link the path of this folder does not end up in the library, so it is the same on every computer.
      ln -sfn "$source" src
      src/configure "${options[@]}" > configure.log 2>&1 || { tail -20 configure.log ffbuild/config.log >&2; exit 1; }
      make -j"$jobs" > make.log 2>&1 || { grep -m10 -A5 "error" make.log >&2; exit 1; }
    )
    echo "$VERSION ${options[*]}" > "$out/options"
  fi
  # The flags for page sizes let the library load on phones with 16 KB memory pages.
  "$cc" -shared -fPIC -O2 -Wall -Wextra -Werror -fvisibility=hidden -std=c11 \
    -I"$source" -I"$out" "$root/native/kinelark_ffmpeg.c" "$root/native/gl_renderer.c" \
    -o "$work/jniLibs/$abi/libkinelark_ffmpeg.so" \
    "$out/libavcodec/libavcodec.a" "$out/libswresample/libswresample.a" "$out/libavutil/libavutil.a" \
    -lm -llog -landroid -lEGL -lGLESv3 \
    -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,-Bsymbolic -Wl,--no-undefined -Wl,-s \
    -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384
}

for abi in ${@:-arm64-v8a armeabi-v7a x86_64 x86}; do build "$abi"; done
ls -l "$work"/jniLibs/*/*.so
