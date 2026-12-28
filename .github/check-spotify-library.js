// Taps Your Library on the live Spotify phone site and chooses a playlist from it, with the add-on's
// scripts in place. Signed out, so the playlist is opened by address rather than by tapping a row.
const { firefox } = require("playwright");
const fs = require("fs");
const addon = __dirname + "/../app/src/main/assets/no-app-prompts/";
const read = (name) => fs.readFileSync(addon + name, "utf8");
const agent = (full) => `Mozilla/5.0 (${full ? "X11; Linux x86_64" : "Android 14; Mobile"}; rv:162.0) Gecko/${full ? "20100101" : "162.0"} Firefox/162.0`;

(async () => {
  const browser = await firefox.launch();
  const context = await browser.newContext({ viewport: { width: 412, height: 865 }, hasTouch: true, bypassCSP: true, userAgent: agent(false) });
  // The app gives the library page its own identity. Here the address decides.
  await context.route("https://open.spotify.com/?full", (route) => route.continue({ headers: { ...route.request().headers(), "user-agent": agent(true) } }));
  const shot = async (page, name) => console.log(`SHOT ${name} ${(await page.screenshot({ type: "jpeg", quality: 45 })).toString("base64")}`);
  const player = await context.newPage();
  await player.goto("https://open.spotify.com/", { waitUntil: "domcontentloaded" });
  await player.waitForTimeout(6000);
  await player.evaluate(() => document.querySelector("#onetrust-close-btn-container button, .onetrust-close-btn-handler")?.click());
  await player.waitForTimeout(1500);
  await player.addScriptTag({ content: `(() => {${read("spotify.js")}})()` });
  await player.evaluate(() => { window.stillHere = true; });
  const [popup] = await Promise.all([context.waitForEvent("page", { timeout: 8000 }), player.getByText("Your Library").last().click()]);
  console.log("TAP opened", popup.url());
  await popup.close();

  const library = await context.newPage();
  await library.addInitScript(`(() => {${read("spotify.js").replace("location.hash === LIBRARY", "true")}})()`);
  await library.goto("https://open.spotify.com/?full", { waitUntil: "domcontentloaded" });
  await library.addStyleTag({ content: read("spotify.css") });
  await library.waitForTimeout(7000);
  await library.evaluate(() => document.querySelector("#onetrust-close-btn-container button, .onetrust-close-btn-handler")?.click());
  await library.waitForTimeout(1000);
  console.log("WIDTH", await library.evaluate(() => `${document.documentElement.scrollWidth} of ${innerWidth}, panel ${document.querySelector("#Desktop_LeftSidebar_Id").getBoundingClientRect().width}, viewport ${document.querySelector("meta[name=viewport]")?.content}`));
  await shot(library, "library");
  await library.evaluate(() => { history.pushState(null, "", "/playlist/37i9dQZF1DXcBWIGoYBM5M"); });
  await player.waitForTimeout(6000);
  console.log("CHOSE", player.url(), "without reloading:", await player.evaluate(() => window.stillHere === true));
  await shot(player, "player");
  await library.evaluate(() => document.querySelector(".rounder-back").click());
  console.log("BACK", library.url());
  await browser.close();
})().catch((error) => { console.log("FAILED", error.message); process.exit(1); });
