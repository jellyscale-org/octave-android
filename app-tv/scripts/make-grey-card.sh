#!/usr/bin/env bash
# Makes a mid-grey test card for the format lab: a minute of #808080 with the time small in the top-left corner, so it
# is plainly playing. Nothing in it is committed; copy it into the lab's test-media folder.
# Needs ffmpeg with libx264 and libfreetype. Usage: make-grey-card.sh <output .mkv>
set -euo pipefail

(($# == 1)) || { echo "usage: make-grey-card.sh <output .mkv>" >&2; exit 1; }
out="$1"
script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
font="$script_dir/../../design/src/main/res/font/geist_regular.ttf"
seconds=60

# The planes are set outright, Y 126 and U and V 128, which a TV shows as 128: a conversion from RGB rounds it off.
# They are tagged in the filter, since tags on the output make ffmpeg convert, and a fine fixed quantizer keeps them
# exact; a flat card stays small at it.
ffmpeg -hide_banner -loglevel error -y -nostdin \
  -f lavfi -i "color=c=0x808080:s=1920x1080:r=24:d=$seconds" \
  -vf "format=yuv420p,geq=lum=126:cb=128:cr=128,drawtext=fontfile=$font:text='%{eif\\:t/60\\:d}\\:%{eif\\:mod(t\\,60)\\:d\\:2}':fontsize=28:fontcolor=black@0.6:x=48:y=40,setparams=range=tv:colorspace=bt709:color_primaries=bt709:color_trc=bt709" \
  -c:v libx264 -preset slow -qp 4 -profile:v high -g 48 \
  -metadata title="Mid-grey test card" \
  "$out"
ls -l "$out"
