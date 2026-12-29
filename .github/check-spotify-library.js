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

  // Signed out, Spotify never folds the panel. This lets it, as it does for someone who has signed in.
  let unlocked = 0;
  await context.route(/web-player\.[0-9a-f]+\.js/, async (route) => {
    const answer = await route.fetch();
    const text = await answer.text();
    const signedIn = text.replace(/=!e,(\w=\(0,\w\.U\)\(`\(min-width: )/, (all, rest) => { unlocked++; return `=!0,${rest}`; });
    // It may also remember the panel for each screen size. Make sure that is so.
    const crowded = signedIn.replace(/\(0,(\w)\.x\)\((\w)\?`\$\{(\w)\}:\$\{(\w)\}`:\3,/, (all, x, flag, name, size) => { unlocked++; return `(0,${x}.x)(\`\${${name}}:\${${size}}\`,`; });
    await route.fulfill({ response: answer, body: crowded });
  });
  const folded = (page) => page.evaluate(() => {
    const panel = document.querySelector("#Desktop_LeftSidebar_Id");
    return `width Spotify gives it ${panel.style.getPropertyValue("--left-sidebar-width")}, words: ${panel.innerText.replace(/\s+/g, " ").slice(0, 160)}`;
  });
  const FOLDED = `for (const size of ["", ":" + screen.availWidth + "x" + screen.availHeight]) localStorage.setItem("anonymous:left-sidebar-state" + size, "1");`;
  const plain = await context.newPage();
  await plain.addInitScript(FOLDED);
  await plain.goto("https://open.spotify.com/?full", { waitUntil: "domcontentloaded" });
  await plain.waitForTimeout(6000);
  console.log("UNLOCKED", unlocked, "WITHOUT ROUNDER", await folded(plain));
  await shot(plain, "without-rounder");
  // What Spotify saved just now, for this screen size too, is there when the library opens.
  console.log("SAVED", await plain.evaluate(() => JSON.stringify(Object.entries(localStorage).filter(([key]) => /left-sidebar-state/.test(key)))));
  await plain.close();

  const library = await context.newPage();
  await library.addInitScript(`if (!sessionStorage.ready) { sessionStorage.ready = 1; ${FOLDED} }`);
  await library.addInitScript(`(() => {${read("spotify.js").replace("location.hash === LIBRARY", "true")}})()`);
  await library.goto("https://open.spotify.com/?full", { waitUntil: "domcontentloaded" });
  await library.addStyleTag({ content: read("spotify.css") });
  await library.waitForTimeout(7000);
  await library.evaluate(() => document.querySelector("#onetrust-close-btn-container button, .onetrust-close-btn-handler")?.click());
  await library.waitForTimeout(1000);
  console.log("WIDTH", await library.evaluate(() => `${document.documentElement.scrollWidth} of ${innerWidth}, panel ${document.querySelector("#Desktop_LeftSidebar_Id").getBoundingClientRect().width}, viewport ${document.querySelector("meta[name=viewport]")?.content}`));
  const stubborn = await context.newPage();
  await stubborn.addInitScript(`(() => {${read("spotify.js").replace("location.hash === LIBRARY", "true")}})()`);
  await stubborn.addInitScript(`if (!sessionStorage.ready) { sessionStorage.ready = 1; ${FOLDED} }`);
  await stubborn.goto("https://open.spotify.com/?full", { waitUntil: "domcontentloaded" });
  await stubborn.addStyleTag({ content: read("spotify.css") });
  await stubborn.waitForTimeout(6000);
  console.log("FOLDED ANYWAY, THEN", await folded(stubborn));
  await shot(stubborn, "stubborn");
  await stubborn.close();
  console.log("UNLOCKED", unlocked, "WITH ROUNDER", await folded(library));
  console.log("SAVED", await library.evaluate(() => JSON.stringify(Object.entries(localStorage).filter(([key]) => /left-sidebar-state/.test(key)))));
  await shot(library, "library");
  await library.evaluate(() => { history.pushState(null, "", "/playlist/37i9dQZF1DXcBWIGoYBM5M"); });
  await player.waitForTimeout(6000);
  console.log("CHOSE", player.url(), "without reloading:", await player.evaluate(() => window.stillHere === true));
  await shot(player, "player");
  await library.evaluate(() => document.querySelector(".rounder-back").click());
  console.log("BACK", library.url());
  await browser.close();
})().catch((error) => { console.log("FAILED", error.message); process.exit(1); });
