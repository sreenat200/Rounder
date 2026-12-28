#!/usr/bin/env bash
# Opens each service from the sidebar in turn and keeps a screenshot of it.
# A small copy of each screenshot also goes in the log as base64.
set -uo pipefail
mkdir -p shots
app=com.rounder.app
adb install -r app/build/outputs/apk/debug/app-x86_64-debug.apk || exit 1
adb logcat -c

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

# Sidebar order, counted from its middle button; the buttons are 52dp apart.
# Netflix comes again at the end to show that returning to a running service is instant.
n=2
for entry in YouTube:-2 JioHotstar:-1 Stremio:0 ZEE5:1 Prime:2 Spotify:3 Netflix-again:-3; do
  name=${entry%%:*}; place=${entry##*:}
  adb shell input swipe 8 $middle "$(dp 100)" $middle 150
  sleep 0.8
  [ $n = 2 ] && shot sidebar && adb shell input swipe 8 $middle "$(dp 100)" $middle 150 && sleep 0.8
  adb shell input tap "$(dp 44)" $(( middle + place * $(dp 52) ))
  case $name in Netflix-again) sleep 1 ;; *) sleep 20 ;; esac
  shot "$n-$name"
  n=$((n + 1))
done

adb logcat -d > shots/log.txt
grep -E "FATAL EXCEPTION|Fatal signal|AndroidRuntime" -A 12 shots/log.txt | head -60
if grep -qE "FATAL EXCEPTION|Fatal signal" shots/log.txt; then echo "CRASHED"; exit 1; fi
adb shell pidof $app || { echo "The app is no longer running"; exit 1; }
