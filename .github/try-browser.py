#!/usr/bin/env python3
"""Drives Rounder Browser on an emulator through real websites and keeps a picture of each step.

Usage: try-browser.py APK [STEP...]   (every step if none is named)
A small copy of each picture also goes in the log as base64.
"""
import base64, io, json, os, re, subprocess, sys, time, traceback, urllib.request
import xml.etree.ElementTree as ET
from PIL import Image

APP = "com.rounder.browser"
os.makedirs("shots", exist_ok=True)


def adb(*args, limit=45, binary=False):
    done = subprocess.run(["adb", *args], stdin=subprocess.DEVNULL, capture_output=True, timeout=limit)
    return done.stdout if binary else done.stdout.decode(errors="replace")


def shell(command, limit=45):
    return adb("shell", command, limit=limit)


def clear_messages():
    """The emulator's own home screen often stalls, and its message would cover the app."""
    shell("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS")
    time.sleep(0.6)


def shot(name, clear=True):
    if clear: clear_messages()
    data = adb("exec-out", "screencap", "-p", binary=True)
    if data[:4] != b"\x89PNG":
        return print("NO PICTURE", name) # private and guest pages refuse screenshots
    open(f"shots/{name}.png", "wb").write(data)
    image = Image.open(io.BytesIO(data)).convert("RGB")
    image.thumbnail((360, 800))
    small = io.BytesIO()
    image.save(small, "JPEG", quality=62)
    print("SHOT", name, base64.b64encode(small.getvalue()).decode(), flush=True)


def nodes():
    for _ in range(3):
        shell("uiautomator dump /sdcard/ui.xml", limit=40)
        text = adb("exec-out", "cat", "/sdcard/ui.xml")
        if text.startswith("<?xml"):
            found = [n.attrib for n in ET.fromstring(text).iter("node")]
            if not any("isn't responding" in n.get("text", "") for n in found):
                return found
            print("MESSAGE", [n["text"] for n in found if "responding" in n.get("text", "")])
            clear_messages()
        time.sleep(1)
    return []


def find(words, exact=True, top=False):
    """Where the words are. The list also holds what is covered; [top] takes the last match, which is in front."""
    for node in reversed(nodes()) if top else nodes():
        for value in (node.get("text", ""), node.get("content-desc", "")):
            if value == words or not exact and words.lower() in value.lower():
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", node["bounds"]))
                if x2 > x1 and y2 > y1:
                    return (x1 + x2) // 2, (y1 + y2) // 2
    return None


def tap(words, exact=True, wait=1.0, tries=4, top=False):
    for _ in range(tries):
        place = find(words, exact, top)
        if place:
            shell("input tap %d %d" % place)
            time.sleep(wait)
            return
        time.sleep(1)
    raise AssertionError(f"“{words}” isn't on the screen")


def swipe(x1, y1, x2, y2, ms=250):
    shell(f"input swipe {x1} {y1} {x2} {y2} {ms}")


def type_text(words):
    shell("input text " + words.replace(" ", "%s"))


def back(wait=0.8):
    shell("input keyevent BACK")
    time.sleep(wait)


def go(url, wait=12):
    shell(f"am start -n {APP}/.MainActivity -a android.intent.action.VIEW -d '{url}'")
    time.sleep(wait)


def menu(name, wait=1.5):
    tap("Menu")
    tap(name, wait=wait)


def settings(name, wait=1.0):
    """Opens a row of Settings, further down if need be."""
    menu("Settings")
    for _ in range(3):
        if find(name, top=True): break
        swipe(540, 1700, 540, 900); time.sleep(0.8)
    tap(name, wait=wait, top=True)


# Steps

def start():
    print(shell(f"am start -W -n {APP}/.MainActivity"))
    time.sleep(3)
    shot("start")


def typing():
    """The keyboard comes up with the field, every time."""
    shown = lambda: "mInputShown=true" in shell("dumpsys input_method")
    for turn in range(4):
        tap("Search or enter address", wait=1.5); up = shown(); print("KEYBOARD", turn, up)
        if turn == 0: shot("keyboard", clear=False)
        assert up, "the keyboard didn't come up"
        back(); back()
    menu("Settings"); tap("Search settings", wait=1.5); type_text("dark"); time.sleep(1); shot("settings-search", clear=False); back(); back()


def home():
    go("https://en.wikipedia.org/wiki/Mysore", 10); go("https://www.theguardian.com/", 12)
    go("https://github.com/", 10); tap("Home", wait=2); shot("home")
    tap("Search or enter address", wait=2); shot("typing", clear=False); type_text("mysore pal"); time.sleep(2); shot("typed", clear=False)
    tap("Clear"); back(1.5); shot("typing-list", clear=False); back(1.5)
    tap("Go private", wait=2); shot("home-private"); tap("Leave private", wait=2)
    menu("Settings"); shot("settings"); swipe(540, 1700, 540, 700); time.sleep(1); shot("settings-down"); back()
    x, y = find("Hold to talk")
    shell(f"input tap {x} {y}"); time.sleep(0.5); shot("mic-tap", clear=False)
    hold = lambda ms: subprocess.Popen(["adb", "shell", f"input swipe {x} {y} {x} {y} {ms}"], stdin=subprocess.DEVNULL)
    held = hold(1500); held.wait(); time.sleep(1.5); shot("mic-permission", clear=False)
    for answer in ("While using the app", "Only this time", "Allow"):
        if find(answer): tap(answer); break
    silent = lambda: "Muted: true" in shell("dumpsys audio").split("- STREAM_MUSIC:")[1][:120]
    held = hold(6000); time.sleep(2.5); print("MIC silent while held", silent()); shot("mic-held", clear=False); print(shell("dumpsys audio | grep -i -A12 'RecordActivityMonitor'")[:900])
    held.wait(); time.sleep(5); print("MIC silent afterwards", silent()); assert not silent(); shot("mic-released", clear=False); print("MIC AFTER", shell("dumpsys audio | grep -i -A6 'RecordActivityMonitor'")[:500])
    settings("Home screen"); tap("Obsidian Dock", wait=4, top=True); back(); back(1.5)
    tap("Edit"); tap("Remove Mail"); shot("home-edit", clear=False); tap("Undo"); tap("Done")
    tap("Add a shortcut", wait=2); type_text("Linear"); shot("home-add", clear=False); tap("URL (e.g. linear.app)"); type_text("linear.app"); tap("Add shortcut", wait=2); back() if find("Add shortcut") else None; shot("home-added")
    for style in ("Swiss Paper", "Thumb Arc", "Pure Zen", "Colour Spaces", "Obsidian Dock", "Search Sheet", "Skylight"):
        settings("Home screen"); tap(style, wait=4, top=True); back(); back(1.5); shot("style-" + style.split()[0].lower())
        if style == "Colour Spaces": swipe(900, 700, 200, 700); time.sleep(1); shot("spaces-work"); swipe(200, 700, 900, 700); time.sleep(1)
    shell(f"am force-stop {APP}"); shell(f"am start -n {APP}/.MainActivity"); time.sleep(0.3); shot("opening", clear=False)


def read():
    go("https://en.wikipedia.org/wiki/Moon")
    shot("wiki")
    for _ in range(3): swipe(540, 1700, 540, 700)
    time.sleep(1); shot("wiki-scrolled")
    swipe(540, 900, 540, 1500); time.sleep(1); shot("wiki-bar-back")
    menu("Reader", 3); shot("reader")
    back(1.5)
    menu("Find in page"); type_text("lunar"); time.sleep(2); shot("find")
    tap("Close")
    tap("About this site", wait=2.5); shot("site-sheet"); back()
    menu("Zoom"); tap("Larger"); tap("Larger"); shot("zoom"); tap("Smaller"); tap("Smaller"); back()


def save():
    go("https://en.wikipedia.org/wiki/Mysore", 10)
    menu("Save or print"); tap("Keep for offline", wait=15)
    menu("Save or print"); tap("Save as PDF", wait=20)
    shell("svc wifi disable; svc data disable"); time.sleep(2)
    menu("Offline pages"); shot("offline-list"); tap("Mysore - Wikipedia", wait=6, top=True); shot("offline-page"); swipe(540, 1700, 540, 500); time.sleep(1); shot("offline-lower"); swipe(540, 700, 540, 1500)
    shell("svc wifi enable; svc data enable"); time.sleep(8)
    menu("Downloads"); shot("downloads"); back()


def download():
    go("https://codeload.github.com/mozilla/readability/zip/refs/tags/0.5.0", 6)
    shot("download-ask"); tap("Download", wait=2) if find("Download") else tap("DOWNLOAD", wait=2)
    time.sleep(6); menu("Downloads"); shot("download-list"); back()


def developer():
    go("https://example.com", 6)
    menu("Developer"); tap("Console and network", wait=4); shot("console")
    go("https://example.org", 6)
    menu("Developer"); tap("Page source", wait=5); shot("source")


def translate():
    go("https://de.wikipedia.org/wiki/Mond", 12)
    menu("Translate", 4); shot("translate-sheet")
    tap("Translate"); time.sleep(40); shot("translated")


def dark():
    go("https://example.com", 5)
    settings("Appearance"); tap("Dark pages"); back(); back(); time.sleep(2); shot("dark-page")
    settings("Appearance"); tap("Dark pages"); back(); back()


def extension():
    menu("Extensions", 2); shot("extensions")
    tap("Add", wait=12); shot("extension-ask")
    tap("Add", wait=8) if find("Add") else tap("ADD", wait=8)
    shot("extension-added"); back()


def tabs():
    go("https://github.com", 8); go("https://www.openstreetmap.org", 8)
    menu("New private tab", 2) # private pages refuse screenshots
    tap(next(n["content-desc"] for n in nodes() if re.fullmatch(r"\d+ tabs?", n.get("content-desc", "")))); tap("Tabs"); time.sleep(2); shot("tabs")
    back(); back()


def split():
    go("https://en.wikipedia.org/wiki/Moon", 8)
    menu("Split screen"); tap("Another copy of this page", wait=7); shot("split")
    menu("End split", 2); shot("split-ended")


def youtube():
    go("https://m.youtube.com/watch?v=jNQXAC9IVRw", 14); shot("youtube") # often asks test machines to sign in
    go("https://archive.org/download/BigBuckBunny_124/Content/big_buck_bunny_720p_surround.mp4", 14); shell("input tap 540 1180"); time.sleep(5); shot("video")
    shell("input keyevent HOME"); time.sleep(4)
    print("SOUND", re.findall(r"state=PlaybackState \{state=\w+", shell("dumpsys media_session"))[:3])
    shell("cmd statusbar expand-notifications"); time.sleep(3); shot("sound-notification", clear=False); shell("cmd statusbar collapse")


def ads():
    go("https://www.theguardian.com/international", 16); shot("ads"); tap("About this site", wait=3); shot("ads-sheet"); back()


def remote():
    menu("Tools"); tap("Remote control"); tap("Allow remote control", exact=False, wait=2); shot("remote")
    code = next(n["content-desc"] for n in nodes() if re.fullmatch(r"(\d ){5}\d", n.get("content-desc", ""))).replace(" ", "")
    adb("forward", "tcp:8642", "tcp:8642")

    def ask(path, body="", cookie=""):
        request = urllib.request.Request("http://127.0.0.1:8642" + path, body.encode(), {"X-Rounder": "1", "Cookie": cookie}, method="POST")
        return urllib.request.urlopen(request, timeout=15)

    cookie = ask("/pair", code).headers["Set-Cookie"].split(";")[0]
    back(); back()
    ask("/run", json.dumps({"do": "open", "value": "example.net"}), cookie); time.sleep(8)
    state = json.load(ask("/state", "", cookie))
    print("REMOTE", [tab["url"] for tab in state["tabs"]])
    open("shots/remote-picture.jpg", "wb").write(ask("/picture", "", cookie).read())
    assert any("example.net" in tab["url"] and tab["current"] for tab in state["tabs"])
    shot("remote-opened")


def automation():
    go("https://en.wikipedia.org/wiki/Moon", 8)
    menu("Tools"); tap("Automations"); tap("Record on en.wikipedia.org", wait=2)
    shell("input tap 228 483") # the article's Talk link
    time.sleep(6); shot("recording"); tap("Done", wait=2); shot("automation-name")
    tap("Save", wait=2) if find("Save") else tap("SAVE", wait=2)
    shot("automation"); tap("Run", wait=14); shot("automation-ran")


def film():
    menu("Tools"); tap("Record the screen", wait=3); shot("film-ask")
    for words in ("Start now", "Start", "Start recording"):
        if find(words): tap(words, wait=3); break
    go("https://example.com", 6); shot("filming"); tap("Stop", wait=3); shot("filmed")


def password():
    """A practice sign-in page with public test details."""
    go("https://the-internet.herokuapp.com/login", 12)
    for name, words in (("Username", "tomsmith"), ("Password", "SuperSecretPassword!")):
        tap(name); type_text(words); time.sleep(1)
    shell("input keyevent ENTER"); time.sleep(6); shot("password-offer")
    tap("Save", tries=2) if find("Save") else print("PASSWORD no Save button:", [n["text"] for n in nodes() if n.get("text")][:30])
    go("https://the-internet.herokuapp.com/login", 10); tap("Username", wait=3); shot("password-fill")
    back(); menu("Passwords"); shot("passwords"); back()


def people():
    menu("Profiles"); tap("Guest", wait=4); shot("guest")
    go("https://example.com", 6); menu("Bookmarks"); back(); menu("Profiles"); shot("guest-profiles")
    tap("Leave guest mode", wait=4); shot("back-from-guest")


def look():
    settings("Appearance"); tap("Theme", top=True); tap("Dark", wait=4, top=True); shot("dark-settings")
    tap("Address bar", top=True); tap("At the top", wait=4, top=True); back(); back()
    go("https://en.wikipedia.org/wiki/Mysore", 9); shot("dark-top"); menu("Settings"); shot("dark-top-settings"); back(); shell("input tap 540 200")


def foot():
    """A website's own row of buttons at its foot stays clear of the bar."""
    import http.server, threading
    row = lambda name, colour: f"<nav style='position:fixed;left:0;right:0;bottom:0;height:64px;background:{colour};font:24px sans-serif;display:flex;align-items:center;justify-content:space-around'><button onclick='document.title=\"pressed\"'>{name}</button><b>One</b><b>Two</b></nav>"
    pages = {"/fixed": row("Fixed", "gold"),
             "/late": f"<script>setTimeout(()=>document.body.insertAdjacentHTML('beforeend',`{row('Late', 'tomato')}`),1500)</script>",
             "/full": "<div style='position:fixed;inset:0;display:flex;flex-direction:column;background:#cde'><p style='flex:1'>Top</p><p style='background:skyblue;margin:0;padding:20px'>Foot</p></div>"}
    class Page(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            body = "<!doctype html><meta name=viewport content='width=device-width'><title>waiting</title><body>" + "<p>Some words to scroll</p>" * 60 + pages.get(self.path, "")
            self.send_response(200); self.send_header("Content-Type", "text/html"); self.end_headers(); self.wfile.write(body.encode())
        def log_message(self, *words): pass
    server = http.server.ThreadingHTTPServer(("0.0.0.0", 8123), Page)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    adb("reverse", "tcp:8123", "tcp:8123")
    for name in pages:
        go("http://localhost:8123" + name, 6); shot("foot" + name.replace("/", "-"))
        if name == "/full": continue
        swipe(540, 1500, 540, 700); time.sleep(1.5); shot("foot" + name.replace("/", "-") + "-scrolled")
        swipe(540, 900, 540, 1500); time.sleep(1.5); shot("foot" + name.replace("/", "-") + "-back")


def first():
    """The first page after a start shows by itself, time after time."""
    import http.server, threading
    class Page(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            self.send_response(200); self.send_header("Content-Type", "text/html"); self.end_headers()
            self.wfile.write(b"<!doctype html><meta name=viewport content='width=device-width'><title>Page</title><body style='background:#fff'><p>Some words</p>")
        def log_message(self, *words): pass
    server = http.server.ThreadingHTTPServer(("0.0.0.0", 8124), Page)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    stuck = 0
    for turn in range(10):
        # Half with nothing kept, as on the first day, and half as on any other.
        shell(f"pm clear {APP}" if turn < 5 else f"am force-stop {APP}"); shell(f"am start -W -n {APP}/.MainActivity"); time.sleep(1 + turn % 4)
        adb("reverse", "tcp:8124", "tcp:8124"); began = time.time(); go("http://localhost:8124/", 0)
        seen = None
        while seen is None and time.time() - began < 30: # nothing touches the screen meanwhile
            image = Image.open(io.BytesIO(adb("exec-out", "screencap", "-p", binary=True))).convert("RGB")
            if image.getpixel((540, 1200)) == (255, 255, 255): seen = round(time.time() - began, 1)
            else: time.sleep(0.5)
        print("FIRST", turn, "shown after", seen, flush=True)
        if seen is None: stuck += 1; shot(f"stuck-{turn}", clear=False)
    print("FIRST stuck", stuck, "of 10", flush=True)
    assert not stuck, f"{stuck} of 10 stayed blank"


def again():
    """The page that was open last time shows by itself after a start."""
    import http.server, threading
    class Page(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            self.send_response(200); self.send_header("Content-Type", "text/html"); self.end_headers()
            self.wfile.write(b"<!doctype html><meta name=viewport content='width=device-width'><title>Page</title><body style='background:#fff'><p>Some words</p>")
        def log_message(self, *words): pass
    server = http.server.ThreadingHTTPServer(("0.0.0.0", 8126), Page)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    adb("reverse", "tcp:8126", "tcp:8126"); go("http://localhost:8126/", 15); shell("input keyevent HOME"); time.sleep(2)
    stuck = 0
    for turn in range(10):
        shell(f"am force-stop {APP}"); began = time.time(); shell(f"am start -n {APP}/.MainActivity")
        seen = None
        while seen is None and time.time() - began < 30: # nothing touches the screen meanwhile
            image = Image.open(io.BytesIO(adb("exec-out", "screencap", "-p", binary=True))).convert("RGB")
            if image.getpixel((540, 1200)) == (255, 255, 255): seen = round(time.time() - began, 1)
            else: time.sleep(0.5)
        print("AGAIN", turn, "shown after", seen, flush=True)
        if seen is None: stuck += 1; shot(f"again-{turn}", clear=False)
        time.sleep(1)
    print("AGAIN stuck", stuck, "of 10", flush=True)
    assert not stuck, f"{stuck} of 10 stayed blank"


def webgpu():
    """Off until it is switched on, and then a website can compute and draw with it."""
    import http.server, threading, urllib.parse
    reports = []
    html = b"""<!doctype html><meta name=viewport content='width=device-width'><title>GPU</title><body style='font:20px sans-serif'><pre id=out style='white-space:pre-wrap'></pre><canvas id=c width=256 height=256 style='border:1px solid'></canvas><script>
    const say = t => { out.textContent += t + '\\n'; return fetch('/report?' + encodeURIComponent(t)) };
    (async () => { try {
      await say('gpu ' + !!navigator.gpu); if (!navigator.gpu) return;
      const a = await navigator.gpu.requestAdapter(); await say('adapter ' + (a ? [a.info.vendor, a.info.architecture, a.info.description, a.info.isFallbackAdapter].join('|') : a)); if (!a) return;
      await say('f16 ' + a.features.has('shader-f16') + ' buffer ' + a.limits.maxStorageBufferBindingSize);
      const d = await a.requestDevice(); d.lost.then(l => say('lost ' + l.message)); d.onuncapturederror = e => say('error ' + e.error.message);
      const code = '@group(0) @binding(0) var<storage,read_write> v: array<u32>; @compute @workgroup_size(4) fn main(@builtin(global_invocation_id) i: vec3u) { v[i.x] = i.x * i.x + 1u; }';
      const p = d.createComputePipeline({layout:'auto', compute:{module:d.createShaderModule({code})}});
      const b = d.createBuffer({size:16, usage:GPUBufferUsage.STORAGE|GPUBufferUsage.COPY_SRC}), r = d.createBuffer({size:16, usage:GPUBufferUsage.MAP_READ|GPUBufferUsage.COPY_DST});
      const e = d.createCommandEncoder(), q = e.beginComputePass(); q.setPipeline(p); q.setBindGroup(0, d.createBindGroup({layout:p.getBindGroupLayout(0), entries:[{binding:0, resource:{buffer:b}}]})); q.dispatchWorkgroups(1); q.end(); e.copyBufferToBuffer(b,0,r,0,16); d.queue.submit([e.finish()]);
      await r.mapAsync(GPUMapMode.READ); await say('computed ' + [...new Uint32Array(r.getMappedRange())]);
      const g = c.getContext('webgpu'), format = navigator.gpu.getPreferredCanvasFormat(); g.configure({device:d, format});
      const m = d.createShaderModule({code:'@vertex fn v(@builtin(vertex_index) i: u32) -> @builtin(position) vec4f { let p = array(vec2f(0,.8), vec2f(-.8,-.8), vec2f(.8,-.8)); return vec4f(p[i],0,1); } @fragment fn f() -> @location(0) vec4f { return vec4f(1,0,0,1); }'});
      const w = d.createRenderPipeline({layout:'auto', vertex:{module:m}, fragment:{module:m, targets:[{format}]}});
      const draw = () => { const e = d.createCommandEncoder(), t = e.beginRenderPass({colorAttachments:[{view:g.getCurrentTexture().createView(), clearValue:[0,1,0,1], loadOp:'clear', storeOp:'store'}]}); t.setPipeline(w); t.draw(3); t.end(); d.queue.submit([e.finish()]); requestAnimationFrame(draw) }; draw();
      await say('drawn');
    } catch (x) { say('failed ' + x) } })()</script>"""
    class Page(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            if self.path.startswith("/report?"): reports.append(urllib.parse.unquote(self.path[8:])); print("WEBGPU", reports[-1], flush=True)
            self.send_response(200); self.send_header("Content-Type", "text/html"); self.end_headers(); self.wfile.write(b"" if "report" in self.path else html)
        def log_message(self, *words): pass
    server = http.server.ThreadingHTTPServer(("0.0.0.0", 8125), Page)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    adb("reverse", "tcp:8125", "tcp:8125")
    print("WEBGPU as it comes"); go("http://localhost:8125/", 10)
    assert reports == ["gpu false"], reports
    menu("Settings"); tap("Sites", wait=2, top=True); swipe(540, 1700, 540, 900); time.sleep(1)
    tap("WebGPU", wait=2, top=True); shot("webgpu-ask", clear=False); tap("Turn on", wait=1.5) if find("Turn on") else tap("TURN ON", wait=1.5); shot("webgpu-on", clear=False)
    before = shell(f"pidof {APP}"); tap("Restart", wait=9); after = shell(f"pidof {APP}"); print("WEBGPU restarted", before, after); shot("webgpu-restarted"); assert after and before != after
    reports.clear(); print("WEBGPU switched on"); go("http://localhost:8125/?on", 25); shot("webgpu-page")
    assert "gpu true" in reports, reports
    print("WEBGPU works" if "drawn" in reports else "WEBGPU no adapter or it failed here", reports)


def scan():
    """The lens reads a QR code with the camera, and from a photo when the camera isn't allowed."""
    import http.server, threading, segno
    asked = []
    class Page(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            asked.append(self.path)
            self.send_response(200); self.send_header("Content-Type", "text/html"); self.end_headers(); self.wfile.write(b"<!doctype html><meta name=viewport content='width=device-width'><title>Found</title><h1>The page of the code</h1>")
        def log_message(self, *words): pass
    server = http.server.ThreadingHTTPServer(("0.0.0.0", 8127), Page)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    adb("reverse", "tcp:8127", "tcp:8127")
    segno.make("http://localhost:8127/photo").save("code.png", scale=14, border=4); adb("push", "code.png", "/sdcard/Download/code.png")
    tap("Scan a QR code", wait=1.6); shot("scan-camera", clear=False)
    for _ in range(12):
        if find("Open", top=True): break
        time.sleep(1)
    seen = bool(find("Open", top=True)); print("SCAN camera", seen); shot("scan-found", clear=False)
    if seen: assert not asked, asked; tap("Open", wait=5, top=True); shot("scan-opened"); print("SCAN asked", asked); assert "/HUNG" in asked
    shell(f"pm revoke {APP} android.permission.CAMERA"); shell(f"am force-stop {APP}"); shell(f"am start -W -n {APP}/.MainActivity"); time.sleep(4)
    if find("Home"): tap("Home", wait=2)
    tap("Scan a QR code", wait=2); shot("scan-ask", clear=False); tap("Don\u2019t allow", wait=2) if find("Don\u2019t allow") else tap("Don't allow", wait=2)
    shot("scan-denied", clear=False); tap("Choose a photo", wait=4); shot("scan-photos", clear=False)
    # Android's own picker calls it by the day it was taken.
    tap("Photo taken", exact=False, wait=3)
    if find("Add", exact=False) and not find("Open", top=True): tap("Add", exact=False, wait=3)
    shot("scan-photo-found", clear=False)
    tap("Open", wait=5, top=True); shot("scan-photo-opened"); print("SCAN asked", asked); assert "/photo" in asked
    assert seen, "the camera didn't find the code"


def icon():
    """The app's icon, as the phone itself shows it."""
    shell(f"am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:{APP}"); time.sleep(4); shot("icon-settings")
    shell("input keyevent HOME"); time.sleep(3); swipe(540, 1900, 540, 500, 300); time.sleep(4); shot("icon-launcher")


def phone():
    """Restarts the app: tabs come back, and nothing is left on in the background."""
    shell(f"am force-stop {APP}"); time.sleep(1)
    print(shell(f"am start -W -n {APP}/.MainActivity")); time.sleep(8); shot("restarted")
    print("MEMORY", " ".join(dict.fromkeys(re.findall(rf"[\d,]+K: {APP}\S*", shell("dumpsys meminfo", limit=90)))))
    print(re.findall(r"(?:Total frames|Janky frames|\d+th percentile).*", shell(f"dumpsys gfxinfo {APP}"))[:8])


def beep():
    """What the phone's speech service plays, and whether the phone shakes, while the microphone is held."""
    shell(f"pm grant {APP} android.permission.RECORD_AUDIO")
    tts = shell("pm list packages -U com.google.android.tts"); print("BEEP who", tts.strip(), shell("settings get secure voice_recognition_service").strip(), "|", shell("dumpsys package com.google.android.tts | grep versionName").strip()[:120])
    for haptics in ("1", "0"):
        shell(f"settings put system haptic_feedback_enabled {haptics}")
        x, y = find("Hold to talk"); held = subprocess.Popen(["adb", "shell", "input", "swipe", str(x), str(y), str(x), str(y), "7000"])
        for n in range(4): time.sleep(1.1); shot(f"wave-{haptics}-{n}", clear=False)
        held.wait(); time.sleep(4)
        for line in shell("dumpsys vibrator_manager").splitlines():
            if APP in line and "reason" in line or "opPkg=" + APP in line: print("BEEP shake", haptics, line.strip()[:420])
    audio = shell("dumpsys audio"); at = audio.find("PlaybackActivityMonitor dump")
    for line in audio[at:at + 14000].splitlines():
        if "player piid" in line or " rec " in line: print("BEEP |", line[:260])
    who = re.search(r"uid:(\d+)", tts)[1]; beeps = re.findall(rf"new player piid:(\d+) uid/pid:{who}/", audio); print("BEEP count", len(beeps))
    assert "android12" in sys.argv or not beeps, "the speech service beeped"

def talk_parts(): talk("parts")
def talk_whole(): talk("whole")
def talk_beeping(): talk("beeping")


def talk(way):
    """The same sentences to one way of listening. Each way has a phone of its own: changing between them freezes the emulator."""
    import glob, grpc
    shell(f"pm grant {APP} android.permission.RECORD_AUDIO")
    proto = glob.glob(os.environ["ANDROID_HOME"] + "/emulator/lib/emulator_controller.proto")[0]
    subprocess.run([sys.executable, "-m", "grpc_tools.protoc", "-I" + os.path.dirname(proto), "--python_out=.", "--grpc_python_out=.", proto], check=True)
    sys.path.insert(0, "."); import emulator_controller_pb2 as pb, emulator_controller_pb2_grpc as rpc
    phone = rpc.EmulatorControllerStub(grpc.insecure_channel("localhost:8554"))
    lines = ["weather in London", "trains from Mysore to Bangalore", "best coffee shops near me", "how tall is Mount Everest", "cricket score today", "cheap flights to Singapore", "how to make masala dosa", "football results"]
    sounds = {}
    for words in lines:
        subprocess.run(f'echo "{words}" | python3 -m piper -m en_US-lessac-medium -f say.wav && sox say.wav -r 16000 -c 1 -b 16 -e signed say.raw', shell=True, check=True)
        sounds[words] = bytes(32000) + open("say.raw", "rb").read() + bytes(9600) # the emulator loses the start of what it is given
    def say(words):
        sound = sounds[words]
        def parts():
            begun = time.time()
            for n, at in enumerate(range(0, len(sound), 9600)):
                yield pb.AudioPacket(format=pb.AudioFormat(samplingRate=16000, channels=pb.AudioFormat.Mono, format=pb.AudioFormat.AUD_FMT_S16), audio=sound[at:at + 9600])
                time.sleep(max(0, begun + (n + 1) * .3 - time.time() - .05))
        phone.injectAudio(parts(), timeout=len(sound) / 32000 + 15)
    from urllib.parse import unquote_plus
    adb("root"); time.sleep(4); adb("wait-for-device")
    folder = f"/data/data/{APP}/files"
    right = tried = 0
    def loudness(raw):
        import array
        a = array.array("h", raw[:len(raw) // 2 * 2]); return "".join(str(min(9, int((sum(v * v for v in a[k:k + 1600]) / 1600) ** .5 / 300))) for k in range(0, len(a) - 1600, 1600))
    shell("setprop log.tag.RounderVoice DEBUG")
    for n, words in enumerate([lines[0]] + lines * 2):
        first = n == 0
        # Each try begins on an empty start page; what was searched for is in the tab it opened.
        shell(f"am force-stop {APP}"); shell(f"find {folder} -name 'tabs*' -type f -delete; rm -f {folder}/voice.pcm")
        shell(f"setprop log.tag.RounderBeeps {'DEBUG' if way == 'beeping' else 'INFO'}; setprop log.tag.RounderWhole {'DEBUG' if way == 'whole' else 'INFO'}")
        shell(f"am start -W -n {APP}/.MainActivity"); time.sleep(2.5)
        place = find("Hold to talk")
        if not place: shot(f"talk-lost-{n}-{way}"); print("TALK lost", way, words); continue
        x, y = place; held = subprocess.Popen(["adb", "shell", "input", "swipe", str(x), str(y), str(x), str(y), str(int(len(sounds[words]) / 32 + 1500))])
        time.sleep(1)
        try: say(words)
        except grpc.RpcError as problem: print("TALK the sound got stuck:", problem.code(), flush=True)
        held.wait(); time.sleep(5); shell("input keyevent HOME"); time.sleep(1.5)
        heard = re.findall(r"duckduckgo\.com\\*/\?q=([^&\" ]*)", shell(f"cat $(find {folder} -name 'tabs*' -type f)"))
        heard = unquote_plus(heard[-1]) if heard else None
        if not first: tried += 1; right += (heard or "").lower() == words.lower()
        print("TALK", way.ljust(8), "| said:", words, "| heard:", heard, "| (warming up)" if first else "", flush=True)
        if way != "beeping": print("TALK given", loudness(adb("exec-out", "cat", f"{folder}/voice.pcm", binary=True)), "\nTALK said ", loudness(sounds[words]))
    print("TALK right:", way, right, "of", tried, flush=True)
    assert tried > 12, "too few sentences got through"


def engines():
    """Another search engine, chosen in the field."""
    tap("Search or enter address", wait=2); shot("engine", clear=False)
    tap("Search engine: ", exact=False, wait=1.5); shot("engine-list", clear=False)
    tap("Google", wait=1.5); shot("engine-google", clear=False)
    type_text("mysore palace"); time.sleep(1); shell("input keyevent ENTER"); time.sleep(9); shot("engine-found")
    print("ENGINE", [n.get("text") for n in nodes() if "google" in n.get("text", "").lower()][:3])
    assert find("google", exact=False), "Google wasn't asked"
    back(2); shell(f"am force-stop {APP}"); shell(f"am start -W -n {APP}/.MainActivity"); time.sleep(4)


def high_security():
    settings("Security"); shot("security")
    tap("High security", wait=1, top=True); shot("security-on")
    tap("Restart", wait=9); shot("security-restarted")


def secure():
    """How the connection to a server that tells is locked, and pages with high security on."""
    def trace(name, host="www.cloudflare.com"):
        go(f"https://{host}/cdn-cgi/trace?" + name, wait=9); shot("trace-" + name)
        text = " ".join(n.get("text", "") + " " + n.get("content-desc", "") for n in nodes())
        print("TRACE", name, re.findall(r"\b(?:tls|kex|sni|http|warp)=\S+", text))
        print("PROCESSES", name, [l.split()[0] + " " + l.split()[-1] for l in shell("ps -A").splitlines() if APP in l])
    trace("ordinary", "crypto.cloudflare.com")
    high_security()
    trace("high", "crypto.cloudflare.com")
    for n, url in enumerate(["https://en.wikipedia.org/wiki/Moon", "https://www.onlinesbi.sbi/", "https://www.irctc.co.in/nget/train-search", "https://browserleaks.com/webrtc"]):
        go(url, wait=14); shot(f"high-{n}")
    print("CRASH", [l for l in shell("logcat -d -b crash").splitlines() if APP in l][:6])


def video(high):
    """YouTube, with the phone's own notes kept here, so they can still be read if the phone freezes."""
    if high: high_security()
    notes = open("live.txt", "w"); watch = subprocess.Popen(["adb", "logcat", "-b", "main,system,crash,kernel", "-T", "1"], stdout=notes)
    try:
        go("https://m.youtube.com/", wait=5)
        for n in range(8):
            began = time.time(); top = shell("top -b -n 1 -m 5 -q -o %CPU,RES,ARGS; grep MemAvailable /proc/meminfo")
            print("VIDEO", n, round(time.time() - began, 1), "s", " / ".join(" ".join(l.split())[:70] for l in top.splitlines()), flush=True); time.sleep(3)
        shot("video-high" if high else "video-ordinary")
        go("https://m.youtube.com/watch?v=aqz-KE-bpKQ", wait=20); shot("watch-high" if high else "watch-ordinary")
    finally:
        watch.terminate(); print("\n".join("LIVE " + l[:200] for l in open("live.txt", errors="replace").read().splitlines()[-50:]))


def video_high(): video(True)
def video_ordinary(): video(False)


def locked():
    """What is kept is unreadable, comes back after a restart, and the whole browser can be locked."""
    adb("root"); time.sleep(4); adb("wait-for-device")
    own = f"/data/data/{APP}"
    def traces(): # the engine keeps its own things in files/mozilla, which this isn't about
        return shell(f"grep -rl -a 'wikipedia' {own}/files {own}/databases {own}/cache/tab-* 2>/dev/null | grep -v /mozilla/; ls {own}/databases {own}/files/icons | head -20").split()
    go("https://en.wikipedia.org/wiki/Moon", wait=10); shell("input keyevent HOME"); time.sleep(3); print("KEPT open", traces())
    shell(f"am start -n {APP}/.MainActivity"); time.sleep(2)
    settings("Security"); tap("Encrypt what I do", wait=3, top=True); shot("encrypted")
    shell("input keyevent HOME"); time.sleep(3); after = traces(); print("KEPT locked", after); print(shell(f"ls -l {own}/files/profile-main {own}/files; head -c 60 {own}/files/profile-main/store | xxd | head -3"))
    assert not any("store-main" in f or "profile-main" in f or "wikipedia" in f for f in after), "something is still readable"
    shell(f"am force-stop {APP}"); print(shell(f"am start -W -n {APP}/.MainActivity")); time.sleep(6); shot("encrypted-again")
    menu("History", wait=2); shot("encrypted-history"); assert find("Moon", exact=False, top=True), "the history is gone"
    back(1)
    shell("locksettings set-pin 1234"); time.sleep(2)
    settings("Security"); tap("Lock the browser", wait=3, top=True); shot("lock-ask", clear=False)
    def pin(): shell("input text 1234"); time.sleep(1); shell("input keyevent ENTER"); time.sleep(3)
    pin(); shot("lock-on")
    shell("input keyevent HOME"); time.sleep(8); shell(f"am start -n {APP}/.MainActivity"); time.sleep(4); shot("lock-back", clear=False)
    print("LOCK events", [l[6:] for l in shell("logcat -b events -d").splitlines() if re.search(r"wm_on_(stop|paused|start|restart)_called", l) and APP in l][-8:])
    def refuse(): # the PIN is asked for at once; Back closes its keyboard, and then it
        for _ in range(3):
            if find("The browser is locked"): return True
            assert not find("Menu") and not find("Security", top=True), "it can be used without the PIN"
            shell("input keyevent BACK"); time.sleep(2)
        return find("The browser is locked")
    assert refuse(), "no lock"; shot("lock-refused", clear=False)
    tap("Unlock", wait=3); pin(); shot("lock-open"); assert not find("The browser is locked"), "it stays locked"
    shell(f"am force-stop {APP}"); shell(f"am start -W -n {APP}/.MainActivity"); time.sleep(5); shot("lock-start", clear=False)
    assert refuse(), "a fresh start isn't locked"
    shell("locksettings clear --old 1234")


def viewfinder():
    """The camera's picture shows behind the square, with no code to be found."""
    shell(f"pm grant {APP} android.permission.CAMERA")
    tap("Scan a QR code", wait=2); shot("view-2", clear=False); time.sleep(3); shot("view-5", clear=False); time.sleep(4); shot("view-9", clear=False)
    picture = Image.open("shots/view-9.png").convert("L"); w, h = picture.size
    inside = picture.crop((int(w * .25), int(h * .36), int(w * .75), int(h * .56)))
    print("VIEW light", inside.getextrema(), "camera", re.findall(r"Camera ID: \S+|Device \S+ is open|Client package name: \S+|Client Package Name: \S+", shell("dumpsys media.camera"))[:6])
    print("VIEW log", [l[-220:] for l in shell("logcat -d").splitlines() if re.search(r"CameraX|PreviewView|Camera2|TextureView", l) and re.search(r" [WE] ", l)][-8:])
    assert inside.getextrema()[1] > 30, "only black behind the square"
    # The square is clear and what is around it is darkened: compare the same plain wall just under and over its top edge.
    from PIL import ImageStat
    wall = lambda top, bottom: ImageStat.Stat(picture.crop((int(w * .42), int(h * top), int(w * .56), int(h * bottom)))).mean[0]
    print("VIEW clear", wall(.33, .35), "dark", wall(.295, .315)); assert wall(.33, .35) > wall(.295, .315) * 1.5, "the square isn't clear"
    assert Image.open("shots/view-5.png").convert("L").crop((int(w * .25), int(h * .36), int(w * .75), int(h * .56))).getextrema()[1] > 30, "the camera is slow to start"


STEPS = [start, typing, engines, secure, video_high, video_ordinary, locked, home, read, save, download, developer, translate, dark, extension, tabs, split, youtube, ads, remote, automation, film, password, people, look, foot, first, again, webgpu, scan, viewfinder, beep, talk_parts, talk_whole, talk_beeping, icon, phone]

print(adb("install", "-r", "-g", sys.argv[1], limit=170))
adb("logcat", "-c")
shell("settings put global hide_error_dialogs 1")
bad = []
for step in [s for s in STEPS if s.__name__ in sys.argv[2:] or "all" in sys.argv[2:] or len(sys.argv) == 2 or s is start]:
    began = time.time()
    try:
        step()
        print("RESULT", step.__name__, "ok", round(time.time() - began), flush=True)
    except Exception as problem:
        bad.append(step.__name__)
        print("RESULT", step.__name__, "FAILED", repr(problem)[:300], flush=True)
        traceback.print_exc()
        try: shot("failed-" + step.__name__)
        except Exception: pass
        for _ in range(4): back(0.3)
        shell(f"am start -n {APP}/.MainActivity"); time.sleep(2)
log = adb("logcat", "-d", limit=60)
open("shots/log.txt", "w").write(log)
crash = [line for line in log.split("\n") if re.search(r"FATAL EXCEPTION|E AndroidRuntime:|Fatal signal|ANR in", line)]
print("\n".join(line[:220] for line in crash[:50]))
sys.exit(1 if bad or any(APP in line for line in crash) else 0)
