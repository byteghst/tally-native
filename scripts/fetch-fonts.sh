#!/usr/bin/env bash
# Downloads the app fonts (OFL licensed, from the google/fonts repository) into res/font.
# CI runs this before every build; run it by hand only if you build locally.
set -euo pipefail
DIR="$(cd "$(dirname "$0")/.." && pwd)/app/src/main/res/font"
mkdir -p "$DIR"
BASE="https://raw.githubusercontent.com/google/fonts/main/ofl"
curl -fsSL --retry 3 -o "$DIR/bricolage_grotesque.ttf" "$BASE/bricolagegrotesque/BricolageGrotesque%5Bopsz,wdth,wght%5D.ttf"
curl -fsSL --retry 3 -o "$DIR/figtree.ttf" "$BASE/figtree/Figtree%5Bwght%5D.ttf"
# Tiro Bangla (Bangla everywhere except the daily quote).
curl -fsSL --retry 3 -o "$DIR/tiro_bangla.ttf" "$BASE/tirobangla/TiroBangla-Regular.ttf"
# Hind Siliguri (daily quote, Bangla + English) ships as static weights.
for w in Regular Medium Bold; do
  curl -fsSL --retry 3 -o "$DIR/hind_siliguri_${w,,}.ttf" "$BASE/hindsiliguri/HindSiliguri-$w.ttf"
done
ls -l "$DIR"
