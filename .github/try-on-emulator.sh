#!/usr/bin/env bash
# Opens each service from the sidebar in turn and keeps a screenshot of it.
# A small copy of each screenshot also goes in the log as base64.
set -uo pipefail
mkdir -p shots
app=com.rounder.app
adb install -r app/build/outputs/apk/release/app-x86_64-release.apk || exit 1
adb logcat -c
adb shell settings put global hide_error_dialogs 1 # the emulator's own home screen often stalls

shot() {
  adb exec-out screencap -p > "shots/$1.png"
  echo "SHOT $1 $(python3 - "shots/$1.png" <<'P'
import base64, io, sys
from PIL import Image
image = Image.open(sys.argv[1]).convert("RGB")
image.thumbnail((360, 800))
out = io.BytesIO()
image.save(out, "JPEG", quality=60)
print(base64.b64encode(out.getvalue()).decode())
P
)"
}

size=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1)
density=$(adb shell wm density | grep -oE '[0-9]+' | tail -1)
middle=$(( ${size#*x} / 2 ))
dp() { echo $(( $1 * density / 160 )); }

adb shell am start -W -n $app/.MainActivity
sleep 1; shot 0-launch
sleep 25; shot 1-Netflix

# Opens the sidebar and taps one of its eight buttons, which are 52dp apart around the middle.
open_and_tap() {
  adb shell input swipe 8 $middle "$(dp 100)" $middle 150
  sleep 1.2
  adb shell input tap "$(dp 44)" $(( middle + (2 * $1 - 7) * $(dp 26) ))
}

n=2
for name in YouTube JioHotstar Stremio ZEE5 Prime Spotify; do
  open_and_tap $(( n - 1 ))
  sleep 20; shot "$n-$name"
  n=$((n + 1))
done
# Netflix is already running, so it should be there at once.
open_and_tap 0; sleep 3; shot 8-Netflix-again
adb shell input swipe 8 $middle "$(dp 100)" $middle 150; sleep 1.2; shot 9-sidebar
adb shell input tap "$(dp 44)" $(( middle + 7 * $(dp 26) )); sleep 2; shot 10-services

adb logcat -d > shots/log.txt
grep -E "FATAL EXCEPTION|Fatal signal|AndroidRuntime" -A 12 shots/log.txt | head -60
if grep -qE "FATAL EXCEPTION|Fatal signal" shots/log.txt; then echo "CRASHED"; exit 1; fi
adb shell pidof $app || { echo "The app is no longer running"; exit 1; }
