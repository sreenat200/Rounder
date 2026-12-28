// Opens every service the way a phone does, with the "no app prompts" add-on's script running,
// and prints each address's result and any "get the app" prompt that is still showing.
const { firefox } = require("playwright");
const fs = require("fs");
const root = __dirname + "/../app/src/main/";
const blocker = fs.readFileSync(root + "assets/no-app-prompts/content.js", "utf8");
const css = fs.readFileSync(root + "assets/no-app-prompts/content.css", "utf8");
const services = [...fs.readFileSync(root + "java/com/rounder/app/StreamApp.kt", "utf8")
  .matchAll(/^ {4}([A-Z0-9]+)\("[^"]+", "(https:[^"]+)".*/gm)].map((m) => [m[1], m[2], /playsOnlyOnDesktop = true/.test(m[0])])
  .filter(([name]) => !process.argv[2] || process.argv[2].split(",").includes(name));

function leftovers() {
  const asks = /google play|app store|\binstall\b|(get|open|use|download) (the |our |in )?\w* ?app\b/i;
  const found = [];
  const walk = (node, path) => {
    for (const e of node.children) {
      const here = path + ">" + e.localName + (e.id ? "#" + e.id : "") + (typeof e.className === "string" && e.className ? "." + e.className.trim().split(/\s+/).slice(0, 2).join(".") : "");
      const own = [...e.childNodes].filter((n) => n.nodeType === 3).map((n) => n.textContent).join(" ").trim();
      const text = [own, e.getAttribute("aria-label"), e.getAttribute("alt"), e.localName === "a" ? e.getAttribute("href") : ""].filter(Boolean).join(" | ");
      if (!/^(script|style|noscript)$/.test(e.localName) && (asks.test(text) || /play\.google\.com|app\.link|onelink/.test(text)) && e.getClientRects().length) found.push(here.split(">").slice(-7).join(">") + "  «" + text.slice(0, 140) + "»");
      if (e.shadowRoot) walk(e.shadowRoot, here + ">#shadow");
      walk(e, here);
    }
  };
  walk(document.documentElement, "");
  return found.slice(0, 8);
}

function hidden() {
  return [...document.querySelectorAll("[data-rounder-hidden]")]
    .map((e) => `<${e.localName}> ${[...e.querySelectorAll("a, button, [role=button]")].length} controls «${e.textContent.replace(/\s+/g, " ").trim().slice(0, 120)}»`).slice(0, 12);
}

(async () => {
  const browser = await firefox.launch({ firefoxUserPrefs: { "ui.primaryPointerCapabilities": 1, "ui.allPointerCapabilities": 1 } });
  const queue = [...services];
  await Promise.all(Array.from({ length: 6 }, async () => {
    for (let next; (next = queue.shift()); ) {
      const [name, url, fullSite] = next;
      const context = await browser.newContext({
        viewport: { width: 412, height: 892 }, bypassCSP: true, hasTouch: true,
        userAgent: `Mozilla/5.0 (${fullSite ? "X11; Linux x86_64" : "Android 14; Mobile"}; rv:162.0) Gecko/${fullSite ? "20100101" : "162.0"} Firefox/162.0`,
      });
      try {
        const page = await context.newPage();
        const answer = await page.goto(url, { waitUntil: "domcontentloaded", timeout: 30000 });
        await page.waitForTimeout(5000);
        if (process.env.RAW !== "1") {
          await page.addStyleTag({ content: css });
          await page.addScriptTag({ content: blocker });
        }
        await page.waitForTimeout(3000);
        const left = await page.evaluate(leftovers);
        console.log(`SITE ${name} ${answer.status()} ${page.url()} "${(await page.title()).slice(0, 70)}"` + left.map((l) => `\n  LEFT ${l}`).join("") + (await page.evaluate(hidden)).map((l) => `\n  HID ${l}`).join(""));
      } catch (error) {
        console.log(`SITE ${name} FAILED ${url} ${error.message.split("\n")[0]}`);
      }
      await context.close();
    }
  }));
  await browser.close();
})();
