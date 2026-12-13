#!/usr/bin/env bash
# Exports the approved foreground as square launcher icons for Android versions before adaptive icons.
# Usage: export-launcher-icons.sh <path to ic_launcher_foreground.svg>
set -euo pipefail

foreground="${1:?usage: export-launcher-icons.sh <ic_launcher_foreground.svg>}"
[[ -f $foreground ]] || { echo "No such foreground: $foreground" >&2; exit 1; }

res_dir="$(dirname "$0")/../src/main/res"
scratch="$(mktemp -d)"
trap 'rm -rf "$scratch"' EXIT

# The foreground's canvas is 108 units and the mark fills 44.64 of them. Rendering it at 1.5 times the
# icon size puts the mark at 62% of the square, as in the approved web icon.
while read -r density size; do
  rendered_size=$((size * 3 / 2))
  rsvg-convert --width="$rendered_size" --height="$rendered_size" "$foreground" >"$scratch/foreground.png"
  target="$res_dir/mipmap-$density/ic_launcher.png"
  magick -size "${size}x${size}" "xc:#101010" "$scratch/foreground.png" -gravity center -composite -strip "PNG24:$target"
  optipng -quiet -o2 "$target"
done <<'DENSITIES'
mdpi 80
hdpi 120
xhdpi 160
xxhdpi 240
xxxhdpi 320
DENSITIES
