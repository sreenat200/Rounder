#!/usr/bin/env bash
# Finds the sidebar buttons by their labels and opens each service in turn.
set -euo pipefail
mkdir -p shots
app=com.rounder.app
adb install -r app/build/outputs/apk/debug/app-x86_64-debug.apk
adb logcat -c

# Prints "x y" for the middle of the element with the given label.
find_label() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
  adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -F "content-desc=\"$1\"" |
    sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/' |
    awk 'NR==1 { print int(($1+$3)/2), int(($2+$4)/2) }'
}
shot() { adb exec-out screencap -p > "shots/$1.png"; }

size=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1)
middle=$(( ${size#*x} / 2 ))

adb shell am start -W -n $app/.MainActivity
sleep 1; shot 0-launch
sleep 25; shot 1-Netflix

failed=0; n=2
for name in YouTube JioHotstar Stremio ZEE5 "Prime Video" Spotify Netflix; do
  adb shell input swipe 8 $middle 260 $middle 150
  sleep 0.6
  [ $n = 2 ] && shot sidebar
  at=$(find_label "$name")
  if [ -z "$at" ]; then
    echo "MISSING: no '$name' button in the sidebar"; failed=1
  else
    adb shell input tap $at
    # Netflix comes last to show that returning to a running service is instant.
    if [ "$name" = Netflix ]; then sleep 1; else sleep 20; fi
    shot "$n-${name// /-}"
    echo "opened $name"
  fi
  n=$((n + 1))
done

adb logcat -d > shots/log.txt
if grep -E "FATAL EXCEPTION|Fatal signal" shots/log.txt; then echo "CRASHED"; failed=1; fi
adb shell pidof $app || { echo "The app is no longer running"; failed=1; }
exit $failed
