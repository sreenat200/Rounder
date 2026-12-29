#!/usr/bin/env bash
# Opens a website the person added, from a server on this machine as if it were one at home, in the real app.
# Usage: try-own-website.sh APK
set -uo pipefail
app=com.rounder.app
mkdir -p shots site
source <(sed -n '/^adb()/p; /^clear_messages()/p; /^shot() {/,/^}/p' "$(dirname "$0")/try-on-emulator.sh")
python3 - <<'P'
from PIL import Image, ImageDraw
icon = Image.new("RGB", (192, 192), (255, 170, 0))
ImageDraw.Draw(icon).ellipse((40, 40, 152, 152), fill=(20, 20, 20))
icon.save("site/icon.png")
fit = "../app/src/main/assets/no-app-prompts/fit"
page = """<!doctype html><html><head><meta name=viewport content="width=device-width,initial-scale=1"><title>Home films</title>
<link rel=manifest href=app.json>%s</head><body style="margin:0;background:#123;color:#fff;font:24px sans-serif">
<div style="position:absolute;top:0;left:0;height:60px;width:700px;background:linear-gradient(90deg,red,yellow,lime,cyan,blue)"></div>
<p style="margin:90px 16px">My films at home</p><div style="height:2000px;background:linear-gradient(#123,#a4c)"></div>%s</body></html>"""
css, js = (open("site/" + fit + end).read() for end in (".css", ".js"))
open("site/fitted.html", "w").write(page % (f"<style>{css}</style>", f"<script>{js}</script>"))
open("site/plain.html", "w").write(page % ("", ""))
open("site/app.json", "w").write('{"name":"Home films","icons":[{"src":"icon.png","sizes":"192x192","type":"image/png"}]}')
P
python3 -m http.server 8000 --directory site > shots/server.txt 2>&1 &
trap "kill $!" EXIT
limit=150 adb install -r "$1" || exit 1
adb root; sleep 4; timeout 60 "$(type -P adb)" wait-for-device
adb logcat -c
cat > prefs.xml <<'X'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
<string name="own">[{&quot;name&quot;:&quot;OWN1&quot;,&quot;label&quot;:&quot;Home films&quot;,&quot;url&quot;:&quot;http://10.0.2.2:8000/plain.html&quot;},{&quot;name&quot;:&quot;OWN2&quot;,&quot;label&quot;:&quot;Fitted&quot;,&quot;url&quot;:&quot;http://10.0.2.2:8000/fitted.html&quot;}]</string>
<string name="services">OWN1,OWN2,SPOTIFY</string>
<string name="last">OWN1</string>
</map>
X
adb push prefs.xml /data/local/tmp/rounder.xml
adb shell "o=\$(stat -c %u:%g /data/data/$app); mkdir -p /data/data/$app/shared_prefs; cp /data/local/tmp/rounder.xml /data/data/$app/shared_prefs/; chown -R \$o /data/data/$app/shared_prefs; restorecon -R /data/data/$app; ls -lZ /data/data/$app/shared_prefs"
adb shell am start -W -n $app/.MainActivity | grep TotalTime
sleep 14; clear_messages; shot plain
adb shell input swipe 900 1500 200 1500 400; sleep 2; shot plain-after-swiping-left
adb shell am start -n $app/.MainActivity --es service OWN2 > /dev/null
sleep 9; clear_messages; shot fitted
adb shell input swipe 900 1500 200 1500 400; sleep 2; shot fitted-after-swiping-left
adb shell input swipe 500 1500 500 700 400; sleep 2; shot fitted-after-scrolling-down
adb shell input swipe 8 1200 260 1200 150; sleep 1.5; shot sidebar
adb shell ls -l /data/data/$app/files/icons
cat shots/server.txt | cut -c1-120
adb logcat -d | grep -E " Rounder +:|FATAL EXCEPTION|Fatal signal" | head
adb shell pidof $app || { echo "The app is no longer running"; exit 1; }
