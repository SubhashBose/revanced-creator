#!/usr/bin/env bash
# Builds YTMusic-IconSet.zip (Morphe "Custom branding" customIcon folder) from the SVGs here.
# Needs rsvg-convert (librsvg) and zip. Usage: icons/yt-music/build.sh [out-dir]
set -euo pipefail
src=$(cd "$(dirname "$0")" && pwd)
out=$(cd "${1:-.}" && pwd)
set_dir=$out/YTMusic-IconSet
rm -rf "$set_dir" "$out/YTMusic-IconSet.zip"
for d in mdpi:108 hdpi:162 xhdpi:216 xxhdpi:324 xxxhdpi:432; do
    dpi=${d%%:*} px=${d##*:}
    mkdir -p "$set_dir/mipmap-$dpi"
    rsvg-convert -w "$px" -h "$px" "$src/background.svg" -o "$set_dir/mipmap-$dpi/morphe_adaptive_background_custom.png"
    rsvg-convert -w "$px" -h "$px" "$src/foreground.svg" -o "$set_dir/mipmap-$dpi/morphe_adaptive_foreground_custom.png"
done
mkdir -p "$set_dir/drawable"
cp "$src/morphe_adaptive_monochrome_custom.xml" "$src/morphe_notification_icon_custom.xml" "$set_dir/drawable/"
(cd "$out" && zip -qr YTMusic-IconSet.zip YTMusic-IconSet)
echo "$out/YTMusic-IconSet.zip"
