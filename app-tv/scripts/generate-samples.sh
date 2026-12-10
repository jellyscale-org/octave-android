#!/usr/bin/env bash
# Builds the generated test media for picture, sound and subtitle checks, from ffmpeg's own sources only.
# Rebuilds everything on each run into app-tv/build/test-media, which git ignores. Never commit the media.
# The old samples are replaced only after the new ones pass their checks. Usage: generate-samples.sh
set -euo pipefail
export SVT_LOG=1

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
build_dir="$(cd "$script_dir/.." && pwd)/build"
out_dir="$build_dir/test-media"
mkdir -p "$build_dir"
work_dir="$(mktemp -d "$build_dir/test-media.XXXXXX")"
trap 'rm -rf "$work_dir"' EXIT
staging_dir="$work_dir/samples"
mkdir "$staging_dir"

# Long enough to read the TV's and the receiver's info panels.
seconds=60
# The subtitle cues end at 9 s.
subtitle_seconds=10

fail() {
  echo "verification failed: $1" >&2
  exit 1
}

(($# == 0)) || {
  echo "usage: generate-samples.sh" >&2
  exit 2
}

# Arguments: output file name, then ffmpeg arguments.
build() {
  local name="$1"
  shift
  echo "making $name"
  ffmpeg -hide_banner -loglevel error -y -nostdin "$@" "$staging_dir/$name"
}

# The test pattern moves, so judder and dropped frames show. Marked BT.709, so that the player can name the
# range SDR rather than Unknown. Arguments: size, frame rate, length.
pattern() { echo "testsrc2=size=$1:rate=$2:duration=${3:-$seconds},setparams=color_primaries=bt709:color_trc=bt709:colorspace=bt709"; }
tone="sine=frequency=440:sample_rate=48000:duration=$seconds"

# One channel at a time, 3 s each: front left, front right, centre, subwoofer (60 Hz), surround left,
# surround right; then again.
channel() { echo "0.3*sin(2*PI*$2*t)*eq(floor(mod(t,18)/3),$1)"; }
surround="aevalsrc=exprs='$(channel 0 440)|$(channel 1 550)|$(channel 2 660)|$(channel 3 60)|$(channel 4 770)|$(channel 5 880)':c=5.1(side):s=48000:d=$seconds"

h264=(-c:v libx264 -preset veryfast -crf 23 -pix_fmt yuv420p -profile:v high)
aac=(-c:a aac -b:a 128k -ac 2)

# ---- Frame rates (H.264) ----------------------------------------------------

# MP4, because MKV rounds frame times to 1 ms and 59.94 fps then reads as another rate.

# name:ffmpeg rate
frame_rates=(23.976:24000/1001 24:24 25:25 29.97:30000/1001 50:50 59.94:60000/1001)
for entry in "${frame_rates[@]}"; do
  build "h264-1080p-${entry%:*}.mp4" \
    -f lavfi -i "$(pattern 1920x1080 "${entry#*:}")" -f lavfi -i "$tone" "${h264[@]}" "${aac[@]}"
done

# ---- Codecs and HDR10 -------------------------------------------------------

build hevc-1080p-sdr.mkv \
  -f lavfi -i "$(pattern 1920x1080 24000/1001)" -f lavfi -i "$tone" \
  -c:v libx265 -preset veryfast -crf 26 -pix_fmt yuv420p -x265-params log-level=error "${aac[@]}"

build av1-1080p-10bit.mkv \
  -f lavfi -i "$(pattern 1920x1080 24000/1001)" -f lavfi -i "$tone" \
  -c:v libsvtav1 -preset 10 -crf 35 -pix_fmt yuv420p10le "${aac[@]}"

# BT.2020 primaries, PQ transfer, mastering display and content light level.
build hevc-2160p-hdr10.mkv \
  -f lavfi -i "smptehdbars=size=3840x2160:rate=24000/1001:duration=$seconds" -f lavfi -i "$tone" \
  -vf "setparams=color_primaries=bt2020:color_trc=smpte2084:colorspace=bt2020nc:range=tv" \
  -c:v libx265 -preset veryfast -crf 26 -pix_fmt yuv420p10le -profile:v main10 \
  -x265-params "log-level=error:hdr10=1:repeat-headers=1:colorprim=bt2020:transfer=smpte2084:colormatrix=bt2020nc:range=limited:master-display=G(13250,34500)B(7500,3000)R(34000,16000)WP(15635,16450)L(10000000,1):max-cll=1000,400" \
  "${aac[@]}"

# ---- Picture shape ----------------------------------------------------------

# Each has a white square in the middle that must look square on the TV, and a white border on the picture's
# edges that must show on all four sides.
square="drawbox=x=(iw-400)/2:y=(ih-400)/2:w=400:h=400:color=white:t=8,drawbox=x=0:y=0:w=iw:h=ih:color=white:t=8"
build shape-wide-1920x804.mkv \
  -f lavfi -i "$(pattern 1920x804 24000/1001)" -f lavfi -i "$tone" -vf "$square" "${h264[@]}" "${aac[@]}"
# Stored 1440x1080 with 4:3 pixels, shown 16:9.
build shape-anamorphic-1440x1080.mkv \
  -f lavfi -i "$(pattern 1920x1080 24000/1001)" -f lavfi -i "$tone" \
  -vf "$square,scale=1440:1080,setsar=4/3" "${h264[@]}" "${aac[@]}"

# ---- Surround ---------------------------------------------------------------

build ac3-5.1.mkv \
  -f lavfi -i "$(pattern 1920x1080 24000/1001)" -f lavfi -i "$surround" \
  "${h264[@]}" -c:a ac3 -b:a 640k
# ffmpeg's DTS encoder makes the core only, and is marked experimental.
build dts-core-5.1.mkv \
  -f lavfi -i "$(pattern 1920x1080 24000/1001)" -f lavfi -i "$surround" \
  "${h264[@]}" -c:a dca -strict -2 -b:a 1509k

# ---- Subtitles --------------------------------------------------------------

cat > "$work_dir/plain.srt" <<'SRT'
1
00:00:01,000 --> 00:00:04,000
SRT subtitle line one

2
00:00:05,000 --> 00:00:09,000
SRT subtitle line two
SRT

cat > "$work_dir/styled.ass" <<'ASS'
[Script Info]
ScriptType: v4.00+
PlayResX: 640
PlayResY: 360

[V4+ Styles]
Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
Style: Default,DejaVu Sans,28,&H00FFFFFF,&H000000FF,&H00000000,&H80000000,0,0,0,0,100,100,0,0,1,2,1,2,10,10,20,1
Style: Sign,DejaVu Sans,36,&H0000FFFF,&H000000FF,&H00000000,&H80000000,-1,1,0,0,100,100,0,0,1,3,0,8,10,10,20,1

[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
Dialogue: 0,0:00:01.00,0:00:04.00,Default,,0,0,0,,Styled {\i1}ASS{\i0} line one
Dialogue: 0,0:00:05.00,0:00:09.00,Sign,,0,0,0,,{\an8\c&H00FFFF&}Positioned sign text
ASS

# A picture (DVD) subtitle: ffmpeg cannot draw text as pictures. PGS cannot be generated at all.
python3 -I "$script_dir/make-vobsub.py" "$work_dir/vobsub"

build subtitles.mkv \
  -f lavfi -i "$(pattern 1920x1080 24000/1001 $subtitle_seconds)" -f lavfi -i "$tone" \
  -i "$work_dir/plain.srt" -i "$work_dir/styled.ass" -i "$work_dir/vobsub.idx" \
  -map 0:v -map 1:a -map 2:s -map 3:s -map 4:s "${h264[@]}" "${aac[@]}" \
  -c:s:0 srt -c:s:1 ass -c:s:2 copy \
  -metadata:s:s:0 language=eng -metadata:s:s:0 title=SRT \
  -metadata:s:s:1 language=eng -metadata:s:s:1 title=ASS \
  -metadata:s:s:2 language=eng -metadata:s:s:2 title=VobSub \
  -t $subtitle_seconds

cp "$work_dir/plain.srt" "$staging_dir/subtitles.en.srt"

# ---- Verify -----------------------------------------------------------------

# Arguments: file name, stream selector, ffprobe entries. Prints the values, comma separated.
probe() {
  ffprobe -v error -select_streams "$2" -show_entries "$3" -of csv=p=0 "$staging_dir/$1" | paste -sd, -
}

expect() {
  local actual
  actual="$(probe "$1" "$2" "$3")"
  [[ $actual == "$4" ]] || fail "$1 $2 $3 is '$actual', not '$4'"
}

for entry in "${frame_rates[@]}"; do
  rate="${entry#*:}"
  [[ $rate == */* ]] || rate="$rate/1"
  expect "h264-1080p-${entry%:*}.mp4" v:0 stream=codec_name h264
  expect "h264-1080p-${entry%:*}.mp4" v:0 stream=r_frame_rate "$rate"
  expect "h264-1080p-${entry%:*}.mp4" v:0 stream=color_transfer bt709
done
expect hevc-1080p-sdr.mkv v:0 stream=codec_name,profile,color_transfer hevc,Main,bt709
expect av1-1080p-10bit.mkv v:0 stream=codec_name,pix_fmt,color_transfer av1,yuv420p10le,bt709
expect hevc-2160p-hdr10.mkv v:0 stream=profile "Main 10"
expect hevc-2160p-hdr10.mkv v:0 stream=width,height 3840,2160
expect hevc-2160p-hdr10.mkv v:0 stream=color_transfer smpte2084
expect hevc-2160p-hdr10.mkv v:0 stream=color_primaries bt2020
expect shape-wide-1920x804.mkv v:0 stream=width,height 1920,804
expect shape-anamorphic-1440x1080.mkv v:0 stream=width,height,sample_aspect_ratio 1440,1080,4:3
expect ac3-5.1.mkv a:0 stream=codec_name,channels ac3,6
expect dts-core-5.1.mkv a:0 stream=codec_name,profile,channels dts,DTS,6
expect subtitles.mkv s stream=codec_name subrip,ass,dvd_subtitle
# How long the two picture cues stay up, in ms: 3 s and 4 s, rounded down to the format's time unit.
cue_ends="$(ffprobe -v error -select_streams s:2 -show_frames -of compact "$staging_dir/subtitles.mkv" |
  grep -o 'end_display_time=[0-9]*' | cut -d= -f2 | paste -sd, -)"
[[ $cue_ends == 2992,3993 ]] || fail "VobSub cues last '$cue_ends' ms, not 2992,3993"

hdr_frame="$(ffprobe -v error -select_streams v:0 -read_intervals '%+#1' -show_frames "$staging_dir/hevc-2160p-hdr10.mkv")"
[[ $hdr_frame == *"Mastering display metadata"* ]] || fail "HDR10 has no mastering display metadata"
[[ $hdr_frame == *"Content light level metadata"* ]] || fail "HDR10 has no content light level"

rm -rf "$out_dir"
mv "$staging_dir" "$out_dir"

echo
for file in "$out_dir"/*.{mp4,mkv}; do
  echo "== ${file##*/}"
  ffprobe -v error -show_entries stream=codec_name,profile,width,height,sample_aspect_ratio,pix_fmt,color_transfer,color_primaries,r_frame_rate,channels,channel_layout \
    -of compact=p=0 "$file"
done
echo
echo "All samples verified in $out_dir"
