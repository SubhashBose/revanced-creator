#!/usr/bin/env bash
# Builds the custom patches bundle (.mpp) from src/ with javac.
# usage: custom-patches/build.sh <morphe-desktop-*-all.jar> <output.mpp>
# needs: a JDK 17 or newer (javac, jar)
set -eo pipefail

cli_jar=$1
out=$2
[ -f "$cli_jar" ] && [ -n "$out" ] || { echo "usage: $0 <morphe-desktop-*-all.jar> <output.mpp>" >&2; exit 1; }
command -v javac >/dev/null && command -v jar >/dev/null ||
    { echo "a JDK (javac, jar) is required to build the custom patches" >&2; exit 1; }

src=$(cd "$(dirname "$0")/src" && pwd)
build=$(mktemp -d)
trap 'rm -rf "$build"' EXIT

mkdir -p "$build/classes"
# Morphe loads bundles compiled for Java 17 at most
javac -nowarn --release 17 -cp "$cli_jar" -d "$build/classes" $(find "$src" -name '*.java')

cat >"$build/MANIFEST.MF" <<EOF
Name: revanced-creator custom patches
Description: Patches of revanced-creator, such as default settings
Version: 1.0.0
Author: revanced-creator
License: GNU General Public License v3.0
EOF

jar --create --file "$out" --manifest "$build/MANIFEST.MF" -C "$build/classes" .
echo "built $out"
