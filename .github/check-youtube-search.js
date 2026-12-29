// Opens YouTube's search on its phone site, as Firefox and as Chrome, and prints what the list of
// suggestions and past searches is made of. ADDON=1 adds Rounder's style to it.
const { firefox } = require("playwright");
const fs = require("fs");
const agents = {
  firefox: "Mozilla/5.0 (Android 14; Mobile; rv:162.0) Gecko/162.0 Firefox/162.0",
  chrome: "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Mobile Safari/537.36",
};
const addon = __dirname + "/../app/src/main/assets/no-app-prompts/youtube.css";
const outline = () => {
  const box = document.querySelector("input[name=search_query], input.searchbox-input, input[type=search], ytm-searchbox input");
  const list = document.querySelector(".sbdd_a, .searchbox-dropdown, [role=listbox], yt-searchbox-suggestions, .ytSuggestionsContainer");
  const row = [...document.querySelectorAll(".ytSuggestionComponentMweb")].filter((e) => e.getClientRects().length).slice(0, 3);
  const chain = (e) => { const all = []; for (; e && e !== document.body; e = e.parentElement) all.push(e.tagName.toLowerCase() + (e.id ? "#" + e.id : "") + [...e.classList].map((c) => "." + c).join("")); return all.join(" < "); };
  return { input: box && chain(box).slice(0, 500), list: list && chain(list).slice(0, 500), dark: document.documentElement.outerHTML.slice(0, 300), rows: row.map((e) => e.outerHTML.slice(0, 1500)), in: row[0] && chain(row[0]) };
};

(async () => {
  const browser = await firefox.launch();
  await Promise.all(Object.entries(agents).map(async ([name, userAgent]) => {
    const context = await browser.newContext({ viewport: { width: 412, height: 700 }, hasTouch: true, userAgent, colorScheme: "dark", locale: "en-IN", bypassCSP: true });
    const page = await context.newPage();
    const shot = async (what) => console.log(`SHOT ${name}-${what} ${(await page.screenshot({ type: "jpeg", quality: 50 })).toString("base64")}`);
    try {
      await page.goto("https://m.youtube.com/", { waitUntil: "domcontentloaded" });
      await page.waitForTimeout(5000);
      if (process.env.ADDON) await page.addStyleTag({ content: fs.readFileSync(addon, "utf8") });
      await page.getByText("Search YouTube").first().click({ timeout: 5000 }).catch(() => page.locator("input[name=search_query]").first().click({ force: true, timeout: 5000 }));
      await page.waitForTimeout(1500);
      await page.keyboard.type("tamil song", { delay: 80 });
      await page.waitForTimeout(2000);
      console.log(`YT ${name} typing ${JSON.stringify(await page.evaluate(outline))}`);
      await shot("typing");
      // Past searches need an account, so turn some suggestions into them, the way YouTube builds them.
      const made = await page.evaluate(() => {
        const rows = [...document.querySelectorAll(".ytSuggestionComponentMweb")].slice(0, 5);
        for (const row of rows) {
          row.classList.add("ytSuggestionComponentPersonalizedSuggestion");
          row.querySelectorAll("svg, img, yt-icon, button").forEach((e) => e.remove());
          const right = row.querySelector(".ytSuggestionComponentRightContainer") ?? row;
          right.insertAdjacentHTML("beforeend", '<div class="ytSuggestionComponentRemoveLink" role="button">Remove</div>');
        }
        return rows.length;
      });
      console.log(`YT ${name} made ${made} past searches`);
      await shot("history");
    } catch (error) { console.log("YT", name, "FAILED", error.message.split("\n")[0]); await shot("failed").catch(() => {}); }
  }));
  await browser.close();
})();
