#!/usr/bin/env bash
# Opens services one after another and keeps a screenshot and the memory used after each.
# A small copy of each screenshot also goes in the log as base64.
# Usage: try-on-emulator.sh APK "SERVICE..." [seconds per service]
set -uo pipefail
mkdir -p shots
app=com.rounder.app
adb() { timeout "${limit:-45}" "$(type -P adb)" "$@" < /dev/null || { echo "adb $1 ${2:-} gave up or failed" >&2; return 1; }; }
limit=150 adb install -r "$1" || exit 1
adb logcat -c
"$(type -P adb)" logcat -b all < /dev/null > shots/log.txt 2>/dev/null & # kept as it happens, in case Android itself goes down
adb shell settings put global hide_error_dialogs 1

# The emulator's own home screen often stalls, and its message would block the taps.
clear_messages() { adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null; sleep 1; }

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

# Adds up every process Rounder has, in MB.
memory() {
  echo "MEMORY $1 $(adb shell dumpsys meminfo | sed -n '/Total PSS by process/,/Total PSS by OOM/p' | grep "$app" |
    sed -E 's/^ *([0-9,]+)K.*/\1/; s/,//g' | awk '{ total += $1; n++ } END { printf "%d MB in %d processes", total / 1024, n }')"
}

size=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1)
density=$(adb shell wm density | grep -oE '[0-9]+' | tail -1)
middle=$(( ${size#*x} / 2 ))
dp() { echo $(( $1 * density / 160 )); }
sidebar() { clear_messages; adb shell input swipe 8 $middle "$(dp 100)" $middle 150; sleep 1.2; }
# A sidebar button by its place from the top. The seven services come first, then + and settings.
button() { adb shell input tap "$(dp 44)" $(( middle + (2 * $1 - 8) * $(dp 26) )); }

adb shell am start -W -n $app/.MainActivity | grep -E 'TotalTime|WaitTime'
for name in $2; do
  adb shell am start -n $app/.MainActivity --es service "$name" > /dev/null
  sleep "${3:-15}"
  clear_messages
  shot "$name"
  if [ "$name" = SPOTIFY ]; then # Your Library, the third of the four tabs shown when signed out
    adb shell input tap $(( ${size%x*} * 62 / 100 )) $(( ${size#*x} * 935 / 1000 ))
    sleep 4; clear_messages; shot library-opening
    sleep 16; clear_messages; shot library
    adb shell input keyevent BACK; sleep 3; shot library-closed
  fi
  if [ "${MEASURE_MEMORY:-true}" = true ]; then memory "$name"; fi
  echo "STATE $name $(adb shell "uptime; grep -E 'MemAvailable|SwapFree' /proc/meminfo; pidof system_server" | tr -s '\n ' ' ')"
done
sidebar; shot sidebar
button 8; sleep 1.5; shot settings
adb shell input keyevent BACK; sleep 1
sidebar; button 7; sleep 1.5; shot services
adb shell input keyevent BACK; sleep 1
adb shell dumpsys gfxinfo $app | grep -E 'Total frames|Janky frames:|percentile'

sleep 1
grep -E " Rounder +:" shots/log.txt
grep -E "FATAL EXCEPTION|Fatal signal" -A 12 shots/log.txt | cut -c1-220 | head -60
echo "== Why Android stopped things"
grep -E "WATCHDOG|Watchdog *:|am_watchdog|am_anr|ANR in|am_crash|am_kill|lowmemorykiller|Out of memory|surfaceflinger.*(signal|died|hang)|Service '(zygote|surfaceflinger)|DEBUG +: (signal|Abort|Cmdline|backtrace| +#0)" shots/log.txt | grep -v keystore2 | cut -c1-420 | head -60
if grep -E "FATAL EXCEPTION|Fatal signal" -A 2 shots/log.txt | grep -q "$app"; then echo "CRASHED"; exit 1; fi
adb shell pidof $app || { echo "The app is no longer running"; exit 1; }
