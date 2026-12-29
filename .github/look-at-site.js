// Shows how a page comes out at phone size, as the phone and as the full site.
// Usage: node look-at-site.js "URL..." "WIDTH..." ["words to look for in its scripts"]
// RUN, if set, is a script to run in the page first; what it returns is printed on a RESULT line.
// Prints SHOT lines with a small JPEG in base64, for reading from the log.
const { firefox } = require("playwright");
const [urls, widths, words] = [process.argv[2].split(" "), process.argv[3].split(" ").map(Number), (process.argv[4] || "").split(" ").filter(Boolean)];
const around = Number(process.env.AROUND || 80); // characters shown on each side of a word

(async () => {
  const browser = await firefox.launch({ firefoxUserPrefs: { "ui.primaryPointerCapabilities": 1, "ui.allPointerCapabilities": 1 } });
  const visits = urls.flatMap((url, u) => [["phone", 412], ...widths.map((w) => ["full", w])].map(([kind, width]) => ({ url, u, kind, width })));
  const seen = new Set();
  await Promise.all(Array.from({ length: 5 }, async () => {
    for (let visit; (visit = visits.shift()); ) {
      const { url, u, kind, width } = visit;
      const context = await browser.newContext({
        viewport: { width, height: Math.round(width * 2.1) }, hasTouch: true, locale: "en-IN",
        userAgent: `Mozilla/5.0 (${kind === "full" ? "X11; Linux x86_64" : "Android 14; Mobile"}; rv:162.0) Gecko/${kind === "full" ? "20100101" : "162.0"} Firefox/162.0`,
      });
      try {
        const page = await context.newPage();
        page.on("response", async (answer) => {
          const from = answer.url().split("?")[0];
          if (!words.length || !/\.js$/.test(from) || seen.has(from)) return;
          seen.add(from);
          const text = await answer.text().catch(() => "");
          for (const word of words) {
            for (let at = text.indexOf(word), n = 0; at >= 0 && n < 8; at = text.indexOf(word, at + around), n++) {
              console.log(`WORD ${kind} ${from.split("/").pop().slice(0, 40)} ${text.slice(Math.max(0, at - around), at + around).replace(/\s+/g, " ")}`);
            }
          }
        });
        await page.goto(url, { waitUntil: "domcontentloaded", timeout: 30000 });
        await page.waitForTimeout(7000);
        if (process.env.RUN) {
          console.log(`RESULT ${u} ${kind} ${width} ${JSON.stringify(await page.evaluate(process.env.RUN)).slice(0, 9000)}`);
          await page.waitForTimeout(1500);
        }
        const size = await page.evaluate(() => `${document.documentElement.scrollWidth} wide, min-width ${getComputedStyle(document.body).minWidth}`);
        console.log(`LOOK ${u} ${kind} ${width} ${page.url()} ${size}`);
        console.log(`SHOT ${u}-${kind}-${width} ${(await page.screenshot({ type: "jpeg", quality: 45 })).toString("base64")}`);
      } catch (error) {
        console.log(`LOOK ${u} ${kind} ${width} FAILED ${error.message.split("\n")[0]}`);
      }
      await context.close();
    }
  }));
  await browser.close();
})();
