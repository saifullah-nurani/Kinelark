#!/usr/bin/env bash
# Makes the small files of the tests. Needs ffmpeg 7 or later with libx264 and libx265. The results are committed.
set -euo pipefail
cd "$(dirname "$0")"
rm -rf assets && mkdir -p assets && cd assets

ff() { ffmpeg -hide_banner -loglevel error -y "$@"; }
# Red, green, blue and white stripes in BT.709, so that the tests know which colors to expect.
stripes="color=red:s=80x180:r=25:d=4[a];color=lime:s=80x180:r=25:d=4[b];color=blue:s=80x180:r=25:d=4[c];color=white:s=80x180:r=25:d=4[d];[a][b][c][d]hstack=4,scale=out_color_matrix=bt709:out_range=tv,setparams=color_primaries=bt709:color_trc=bt709"
bt709=setparams=colorspace=bt709:color_primaries=bt709:color_trc=bt709:range=tv
colors=(-colorspace bt709 -color_primaries bt709 -color_trc bt709 -color_range tv)
x265=(-c:v libx265 -preset fast -tag:v hvc1 -x265-params "log-level=error:keyint=25:bframes=3:colormatrix=bt709:colorprim=bt709:transfer=bt709")

ff -filter_complex "$stripes,format=yuv420p10le[v]" -map '[v]' "${x265[@]}" "${colors[@]}" hevc10.mkv
ff -filter_complex "$stripes,format=yuv420p[v]" -map '[v]' "${x265[@]}" "${colors[@]}" hevc8.mkv
ff -filter_complex "$stripes,format=yuv420p10le[v]" -map '[v]' -c:v libx264 -profile:v high10 -g 25 "${colors[@]}" h264_10.mkv
ff -filter_complex "$stripes,format=yuv444p10le[v]" -map '[v]' -c:v libx264 -profile:v high444 -g 25 "${colors[@]}" h264_444.mkv
ff -filter_complex "$stripes,format=yuv420p,setsar=2[v]" -map '[v]' -c:v mpeg2video -q:v 4 -g 25 -bf 2 "${colors[@]}" mpeg2_wide.mkv
ff -filter_complex "$stripes,format=yuv420p10le[v]" -map '[v]' -c:v libvpx-vp9 -profile:v 2 -g 25 -deadline realtime -cpu-used 8 "${colors[@]}" vp9_10.mkv
ff -filter_complex "$stripes,format=yuv420p[v]" -map '[v]' -c:v mpeg4 -q:v 3 -g 25 -bf 2 "${colors[@]}" mpeg4.mkv
ff -filter_complex "$stripes,format=yuv420p,trim=end=2[v]" -map '[v]' -c:v mpeg4 -q:v 3 -g 25 -bf 2 -vtag XVID "${colors[@]}" bframes.avi
# ExoPlayer looks for more tracks in the first 8 KB after a video and a sound, so it needs both.
ff -filter_complex "$stripes,format=yuv420p,trim=end=2[v];sine=f=440:d=2,aformat=sample_rates=48000[a]" -map '[v]' -map '[a]' \
  -c:v mpeg2video -q:v 4 -g 25 -bf 2 "${colors[@]}" -c:a mp2 -b:a 96k -f vob bframes.mpg
# The video says that its pixels are twice as wide as high, and the file says that they are square.
ff -i h264_444.mkv -c copy -bsf:v h264_metadata=sample_aspect_ratio=2/1 shape.mkv
# As if the phone was held sideways. ffmpeg counts the other way round.
ff -filter_complex "$stripes,format=yuv420p10le,trim=end=1[v]" -map '[v]' "${x265[@]}" "${colors[@]}" upright.mp4
for degrees in 90 180 270; do ff -display_rotation:v:0 -$degrees -i upright.mp4 -c copy rotated$degrees.mp4; done
rm upright.mp4
# Every column is a bit brighter and bluer than the one before.
ff -f lavfi -i "nullsrc=s=320x180:r=5:d=1,format=yuv420p10le,geq=lum='64+2.6*X':cb='64+5.6*X':cr=512,$bt709" -c:v libx265 -preset fast -tag:v hvc1 \
  -x265-params "log-level=error:lossless=1:colormatrix=bt709:colorprim=bt709:transfer=bt709" "${colors[@]}" ramp.mkv
# The colors of old videos, BT.601. The codecs cannot name them.
old=${stripes//bt709/smpte170m}
ff -filter_complex "$old,format=yuv420p[v]" -map '[v]' -c:v mpeg1video -q:v 4 -g 25 mpeg1.mp4
ff -filter_complex "$old,scale=352:288,format=yuv420p[v]" -map '[v]' -c:v h263 -q:v 3 -g 25 h263.3gp
# Many films do not name their colors. Without black bars this one has 536 rows, but the colors of HD.
ff -filter_complex "$stripes,trim=end=1,scale=1280:536:flags=neighbor,setsar=1,format=yuv420p10le,setparams=colorspace=unknown:color_primaries=unknown:color_trc=unknown:range=unknown[v]" \
  -map '[v]' -c:v libx265 -preset fast -tag:v hvc1 -x265-params log-level=error film.mkv
# HDR: 58 % of PQ is the white of a normal screen, and 75 % of HLG.
ff -f lavfi -i "color=0x949494:s=320x180:r=25:d=1,format=gray10le,format=yuv420p10le" -c:v libx265 -preset fast \
  -x265-params "log-level=error:colormatrix=bt2020nc:colorprim=bt2020:transfer=smpte2084" -colorspace bt2020nc -color_primaries bt2020 -color_trc smpte2084 hdr.mkv
ff -f lavfi -i "color=gray:s=320x180:r=25:d=1,format=gray10le,geq=lum=767,format=yuv420p10le" -c:v libx265 -preset fast \
  -x265-params "log-level=error:colormatrix=bt2020nc:colorprim=bt2020:transfer=arib-std-b67" -colorspace bt2020nc -color_primaries bt2020 -color_trc arib-std-b67 hlg.mkv

tone="sine=f=440:d=2,aformat=sample_rates=48000"
ff -f lavfi -i "$tone,aformat=channel_layouts=5.1(side)" -c:a dca -strict -2 -b:a 768k dts.mkv
ff -f lavfi -i "$tone,aformat=channel_layouts=5.1(side)" -c:a ac3 -b:a 192k ac3.mkv
ff -f lavfi -i "$tone,aformat=channel_layouts=5.1(side)" -c:a eac3 -b:a 192k eac3.mkv
ff -f lavfi -i "$tone,aformat=channel_layouts=stereo" -c:a truehd -strict -2 truehd.mkv
ff -f lavfi -i "$tone,aformat=channel_layouts=stereo" -c:a alac alac.m4a
ff -f lavfi -i "$tone,aformat=channel_layouts=stereo" -c:a mp2 mp2.mkv
# Each channel is louder than the one before.
loud() { local o= i; for i in $(seq "$1"); do o+="${o:+|}0.1*$i*sin(2*PI*60*t)"; done; echo "aevalsrc=$o:s=48000:d=2:c=$2"; }
ff -f lavfi -i "$(loud 4 quad)" -c:a ac3 -b:a 384k channels4.mkv
ff -f lavfi -i "$(loud 6 '5.1(side)')" -c:a ac3 -b:a 640k channels6.mkv
# Films often begin with a logo in stereo, and television stations change it for the advertisements.
for layout in stereo '5.1(side)'; do ff -f lavfi -i "sine=f=440:d=1,aformat=sample_rates=48000:channel_layouts=$layout" -c:a ac3 -b:a 192k "${layout::1}.ac3"; done
cat s.ac3 5.ac3 > stereo_then_surround.ac3 && cat 5.ac3 s.ac3 > surround_then_stereo.ac3
for file in stereo_then_surround surround_then_stereo; do ff -i $file.ac3 -c copy $file.mkv; done
rm ./*.ac3
