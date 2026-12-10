#!/usr/bin/env bash
# Builds the invented test film the debug build plays, from ffmpeg's own sources only, into
# src/debug/assets/test-films/. Run from the repository root only to change the film; its output is committed.
# Needs ffmpeg with libx264, libopus and libfreetype. Usage: make-test-film.sh
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
app_dir="$(cd "$script_dir/.." && pwd)"
font="$app_dir/../design/src/main/res/font/geist_regular.ttf"
out="$app_dir/src/debug/assets/test-films/test-film.mkv"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

seconds=90

# One invented line every 6 s, so a switch of subtitles shows within a few seconds.
subtitles() {
  local file="$1" text="$2" start
  : >"$file"
  for ((cue = 0; cue < seconds / 6; cue++)); do
    start=$((cue * 6 + 1))
    printf '%d\n00:%02d:%02d,000 --> 00:%02d:%02d,500\n%s %d\n\n' \
      $((cue + 1)) $((start / 60)) $((start % 60)) $(((start + 3) / 60)) $(((start + 3) % 60)) "$text" $((cue + 1)) >>"$file"
  done
}

subtitles "$work/en.srt" "The tide is turning, line"
subtitles "$work/fr.srt" "La marée tourne, ligne"
subtitles "$work/forced.srt" "Sign on the pier, line"

# Slow gradients with the time drawn large, so a seek shows where it landed.
ffmpeg -hide_banner -loglevel error -y -nostdin \
  -f lavfi -i "gradients=s=960x540:r=24:d=$seconds:speed=0.004:c0=0x1d2b45:c1=0x7a4b5e:c2=0xc98a5b:c3=0x2d5a5a:n=4" \
  -f lavfi -i "sine=f=220:d=$seconds:sample_rate=48000" \
  -f lavfi -i "sine=f=330:d=$seconds:sample_rate=48000" \
  -i "$work/en.srt" -i "$work/fr.srt" -i "$work/forced.srt" \
  -filter_complex "[0:v]drawtext=fontfile=$font:text='%{eif\\:t/60\\:d}\\:%{eif\\:mod(t\\,60)\\:d\\:2}':fontsize=72:fontcolor=white@0.85:x=(w-tw)/2:y=h*0.18[video];[1:a]volume=0.2[english];[2:a]volume=0.2,aformat=channel_layouts=stereo[french]" \
  -map "[video]" -map "[english]" -map "[french]" -map 3 -map 4 -map 5 \
  -c:v libx264 -preset slow -crf 32 -pix_fmt yuv420p -g 48 -profile:v high \
  -c:a libopus -b:a 16k \
  -c:s srt \
  -metadata title="Test film" \
  -metadata:s:a:0 language=eng -metadata:s:a:1 language=fra \
  -metadata:s:s:0 language=eng -metadata:s:s:1 language=fra -metadata:s:s:2 language=eng \
  -disposition:a:0 default -disposition:a:1 0 \
  -disposition:s:0 0 -disposition:s:1 0 -disposition:s:2 forced \
  "$work/test-film.mkv"

mkdir -p "$(dirname "$out")"
mv "$work/test-film.mkv" "$out"
ls -l "$out"
