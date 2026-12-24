#!/usr/bin/env bash
# Makes the small videos used by the playback tests. Needs ffmpeg 7 or later.
# The results are committed, so this only has to run when a test needs a new kind of video.
set -euo pipefail
cd "$(dirname "$0")"
rm -rf media && mkdir -p media/hls media/live media/dash && cd media

ff() { ffmpeg -hide_banner -loglevel error -y "$@"; }
h264=(-c:v libx264 -preset veryfast -profile:v baseline -pix_fmt yuv420p -g 30 -crf 32)
aac=(-c:a aac -b:a 48k)

# Plain files
ff -f lavfi -i testsrc=s=640x360:r=30:d=6 -f lavfi -i sine=f=440:d=6 "${h264[@]}" "${aac[@]}" -shortest -movflags +faststart basic.mp4
ff -f lavfi -i testsrc2=s=320x240:r=60:d=2 "${h264[@]}" -an -movflags +faststart silent.mp4
# Two languages with the same title, like in many films from the internet.
ff -f lavfi -i testsrc=s=64x36:r=10:d=1 -f lavfi -i sine=440:d=1 -f lavfi -i sine=880:d=1 -map 0 -map 1 -map 2 "${h264[@]}" \
  -c:a aac -b:a 32k -metadata:s:a title=a.website -metadata:s:a:0 language=hin -metadata:s:a:1 language=tel titles.mkv
# 10 bits are too much for some phones.
ff -f lavfi -i testsrc=s=320x180:r=25:d=1 -an -c:v libx265 -preset veryfast -x265-params log-level=error:keyint=25 -pix_fmt yuv420p10le -tag:v hvc1 \
  -movflags +faststart tenbit.mp4
# No phone promises 1000 frames per second, but they all play it.
ff -f lavfi -i testsrc=s=320x180:r=1000:d=0.5 "${h264[@]}" -an -movflags +faststart fast.mp4
ff -i basic.mp4 -t 2 -c copy cut.mp4
ff -display_rotation 90 -i cut.mp4 -c copy -movflags +faststart rotated.mp4
rm cut.mp4
ff -f lavfi -i testsrc=s=320x180:r=30:d=0.3 -f lavfi -i sine=f=880:d=0.3 "${h264[@]}" "${aac[@]}" -movflags +faststart short.mp4
ff -f lavfi -i sine=f=330:d=3 "${aac[@]}" -movflags +faststart audio.m4a

# One minute of MKV with a key frame every two seconds. The tests damage its index in several ways.
ff -f lavfi -i testsrc=s=160x90:r=10:d=60 -f lavfi -i sine=f=440:d=60 -c:v libx264 -preset veryfast -pix_fmt yuv420p \
  -g 20 -keyint_min 20 -sc_threshold 0 -bf 2 -crf 40 -c:a aac -b:a 24k -fflags +bitexact minute.mkv

# Subtitle files
printf 'WEBVTT\n\n00:00.000 --> 00:02.000\nHello from the file\n\n00:03.000 --> 00:06.000\nSecond line\n' > en.vtt
printf '1\n00:00:00,000 --> 00:00:06,000\nनमस्ते\n' > hi.srt

# Two audio tracks and two subtitles in one file
ff -f lavfi -i testsrc=s=640x360:r=30:d=6 -f lavfi -i sine=f=440:d=6 -f lavfi -i sine=f=880:d=6 -i en.vtt -i hi.srt \
  -map 0:v -map 1:a -map 2:a -map 3:s -map 4:s "${h264[@]}" "${aac[@]}" -c:s mov_text \
  -metadata:s:a:0 language=eng -metadata:s:a:1 language=hin -metadata:s:s:0 language=eng -metadata:s:s:1 language=hin \
  -disposition:a:0 default -disposition:a:1 0 -disposition:s:0 0 -disposition:s:1 0 -movflags +faststart tracks.mp4

# Damaged files
echo 'this is not a video' > broken.mp4
head -c 1500 basic.mp4 > truncated.mp4

# HLS: two qualities, two audio languages, one subtitle
hls=(-hls_time 2 -hls_playlist_type vod -hls_list_size 0)
ff -i basic.mp4 -an "${h264[@]}" "${hls[@]}" -hls_segment_filename 'hls/v360_%d.ts' hls/v360.m3u8
ff -i basic.mp4 -an -vf scale=320:180 "${h264[@]}" "${hls[@]}" -hls_segment_filename 'hls/v180_%d.ts' hls/v180.m3u8
ff -f lavfi -i sine=f=440:d=6 "${aac[@]}" "${hls[@]}" -hls_segment_filename 'hls/en_%d.ts' hls/en.m3u8
ff -f lavfi -i sine=f=880:d=6 "${aac[@]}" "${hls[@]}" -hls_segment_filename 'hls/hi_%d.ts' hls/hi.m3u8
# ffmpeg starts MPEG-TS at 1.4 s, which is 126000 ticks of the 90 kHz clock.
printf 'WEBVTT\nX-TIMESTAMP-MAP=MPEGTS:126000,LOCAL:00:00:00.000\n\n00:00.000 --> 00:06.000\nHello from the stream\n' > hls/subs.vtt
printf '#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:6\n#EXT-X-MEDIA-SEQUENCE:0\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXTINF:6.0,\nsubs.vtt\n#EXT-X-ENDLIST\n' > hls/subs.m3u8
cat > hls/master.m3u8 <<'E'
#EXTM3U
#EXT-X-VERSION:4
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",LANGUAGE="en",DEFAULT=YES,AUTOSELECT=YES,URI="en.m3u8"
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Hindi",LANGUAGE="hi",DEFAULT=NO,AUTOSELECT=YES,URI="hi.m3u8"
#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="sub",NAME="English",LANGUAGE="en",DEFAULT=NO,AUTOSELECT=YES,FORCED=NO,URI="subs.m3u8"
#EXT-X-STREAM-INF:BANDWIDTH=250000,RESOLUTION=320x180,CODECS="avc1.42c00d,mp4a.40.2",AUDIO="aud",SUBTITLES="sub"
v180.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=700000,RESOLUTION=640x360,CODECS="avc1.42c01e,mp4a.40.2",AUDIO="aud",SUBTITLES="sub"
v360.m3u8
E

# One minute of segments. The test server shows a moving window of them as a live stream.
ff -f lavfi -i testsrc=s=160x90:r=10:d=60 -f lavfi -i sine=f=440:d=60 -c:v libx264 -preset veryfast -profile:v baseline -pix_fmt yuv420p \
  -g 20 -keyint_min 20 -sc_threshold 0 -crf 40 -c:a aac -b:a 24k "${hls[@]}" -hls_segment_filename 'live/%d.ts' live/all.m3u8
rm live/all.m3u8

# DASH: two qualities
ff -i basic.mp4 -map 0:v -map 0:v -map 0:a "${h264[@]}" -s:v:1 320x180 "${aac[@]}" \
  -adaptation_sets "id=0,streams=v id=1,streams=a" -seg_duration 2 -f dash dash/manifest.mpd
