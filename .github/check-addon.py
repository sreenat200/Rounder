"""Loads live sites in Firefox with Rounder's add-on installed, the way GeckoView runs it, and prints what it changes."""
import glob, os, subprocess, tempfile, time, zipfile
from selenium import webdriver
from selenium.webdriver.firefox.options import Options

FOLDER = os.path.join(os.path.dirname(__file__), "../app/src/main/assets/no-app-prompts")
ZIP = os.path.join(tempfile.mkdtemp(), "addon.xpi")
with zipfile.ZipFile(ZIP, "w") as z:
    for path in glob.glob(FOLDER + "/*"):
        z.write(path, os.path.basename(path))

WIDEN = """
  const wide = document.createElement("div");
  wide.style = "position:absolute;top:0;left:0;width:900px;height:5px";
  document.body.append(wide);
  document.body.style.minHeight = "3000px";"""


def look(with_addon):
    options = Options()
    options.add_argument("-headless")
    # Lays pages out as on a phone, where the page's own viewport rules count.
    for name, value in {"dom.meta-viewport.enabled": True, "apz.allow_zooming": True, "ui.useOverlayScrollbars": 1,
                        "general.useragent.override": "Mozilla/5.0 (X11; Linux x86_64; rv:162.0) Gecko/20100101 Firefox/162.0"}.items():
        options.set_preference(name, value)
    browser = webdriver.Firefox(options=options)
    browser.set_page_load_timeout(40)
    browser.set_window_size(500, 900)
    if with_addon:
        browser.install_addon(ZIP, temporary=True)
    kind = "with add-on" if with_addon else "without"
    for url in ("https://www.netflix.com/in/", "https://www.primevideo.com/", "https://open.spotify.com/#rounder-library"):
        try:
            browser.get(url)
            time.sleep(5)
            before = browser.execute_script("return innerWidth")
            browser.execute_script(WIDEN)
            time.sleep(1)
            webdriver.ActionChains(browser).scroll_by_amount(300, 0).perform()
            time.sleep(1)
            sideways = browser.execute_script("return scrollX")
            webdriver.ActionChains(browser).scroll_by_amount(0, 300).perform()
            time.sleep(1)
            print("SCROLL", kind, url, "sideways", sideways, "down", browser.execute_script("return scrollY"), flush=True)
            print("ADDON", kind, url, browser.execute_script(
                "return `screen ${document.documentElement.clientWidth}, page before ${arguments[0]}, page with something 900 wide ${innerWidth}, ${document.querySelector('meta[name=viewport]')?.content}`", before), flush=True)
        except Exception as error:
            print("ADDON", kind, url, "FAILED", str(error).split("\n")[0], flush=True)
    browser.quit()


look(False)
look(True)
