// Hides "get the app" banners, sheets and buttons. A box is hidden whole only when it holds an
// install prompt and nothing else of use. Otherwise just the prompt's own button goes, so menus,
// tab bars and players stay put. Also hides the website footer at the end of a page.
const STORE_LINKS = [
  'a[href*="play.google.com/store/apps"]',
  'a[href*="apps.apple.com"]',
  'a[href^="market:"]',
  'a[href^="intent:"]',
  'a[href*=".app.link"]',
  'a[href*="onelink.me"]',
  'a[href*="spotify.link"]',
  'a[href*="/download/android"]',
].join(",");
const CONTROLS = "a, button, [role=button], [role=tab], tp-yt-paper-item";
const ASKS = /^(get|open|use|install|download|try|continue in|open in|watch in|listen in|switch to)\b.{0,24}\bapp$/i;
// The words beside the button, as in "Open the Prime Video app", and what the button then says.
const PITCH = /\b(get|open|use|install|download|try|better|faster|watch|listen|continue)\b.{0,60}\bapp\b/i;
const VERB = /^(open|get|get it|install|install now|download|download now|use app|view|try|try now|go)$/i;
// The same banner when all of it is one link.
const WHOLE = /^(get|open|use|install|download)\b.{0,60}\bapp\W*(open|get|install|download)$/i;
const REFUSES = /\b(no|not|later|close|dismiss|cancel|skip|continue|stay|web|browser|privacy|terms)\b|^[x×✕✖]$/i;
const NOT_NOW = /^(not now|no,? thanks|maybe later|later|dismiss|close|cancel|skip|got it)$/i;
const LEGAL = /©|copyright|privacy|terms of|all rights reserved/i;

const textOf = (element) => element.textContent.replace(/\s+/g, " ").trim();
// Rounder's own button, and the notice it belongs to. See hotstar.js.
const KEEP = "[data-rounder-keep]";
const asksForApp = (control) => control.matches(STORE_LINKS) || ASKS.test(textOf(control));

function floating(element) {
  for (let node = element; node && node !== document.body; node = node.parentElement) {
    if (node.matches('[role="dialog"],[role="alertdialog"],dialog,[aria-modal="true"]')) return node;
    const position = getComputedStyle(node).position;
    if (position === "fixed" || position === "sticky") return node;
  }
  return null;
}

function isJustAPrompt(box) {
  if (box.matches("nav, header, main, [role=navigation], [role=tablist]")) return false;
  if (box.querySelector("video, audio, input, nav, form, main, [role=navigation], [role=tablist], [role=tab], [role=slider]")) return false;
  const controls = [...box.querySelectorAll(CONTROLS)];
  const asks = controls.filter(asksForApp);
  const others = controls.filter((control) => !asksForApp(control));
  if (others.length > 2) return false;
  // Anything besides a way to say no makes it a header, a menu or a player. A close button often
  // has no name, so allow for that when the box has a sales pitch to go with it.
  const pitch = asks.reduce((text, control) => text.replace(textOf(control), ""), textOf(box));
  return others.every((control) => {
    const name = `${control.getAttribute("aria-label") || control.title || ""} ${textOf(control)}`.trim();
    return name ? REFUSES.test(name) : pitch.length >= 20;
  });
}

const nameOf = (control) => control.getAttribute("aria-label") || textOf(control) || control.title || "";

// A bubble that offers the app or "Not now" and nothing else. It can be part of a tab bar, as when
// Spotify answers a tap on Your Library, so it is looked for from the inside out.
function bubbleAround(link) {
  let bubble = null;
  let isWhole = false; // the bubble floats by itself, so anything with more text around it isn't part of it
  for (let box = link.parentElement; box && box !== document.body; box = box.parentElement) {
    if (box.matches("main, nav, header, [role=navigation], [role=tablist]")) break;
    if (box.querySelector("video, audio, input, nav, form, main, [role=navigation], [role=tablist], [role=tab], [role=slider]")) break;
    if (isWhole && textOf(box) !== textOf(bubble)) break;
    const others = [...box.querySelectorAll(CONTROLS)].filter((control) => !asksForApp(control));
    if (textOf(box).length > 300 || !others.every((control) => NOT_NOW.test(nameOf(control)))) break;
    if (others.length) bubble = box;
    if (bubble && /absolute|fixed/.test(getComputedStyle(box).position)) isWhole = true;
  }
  return bubble;
}

// Spotify and others put their player or tabs in a <footer>, so look for the small print.
function isSmallPrint(footer) {
  return LEGAL.test(footer.textContent) && !floating(footer) &&
    !footer.querySelector("video, audio, [role=slider], [role=tab], [role=tablist], input:not([type=email]):not([type=hidden])");
}

// A banner in the page itself: a line about the app and its button, with nothing else around them.
function bannerAround(line) {
  let banner = null;
  for (let box = line; box && box !== document.body; box = box.parentElement) {
    if (box.matches("main, nav, header, [role=navigation], [role=tablist]") || textOf(box).length > 200) break;
    if (box.querySelector("video, audio, input, nav, form, main, h1, [role=navigation], [role=tablist], [role=slider]")) break;
    const controls = [...box.querySelectorAll(CONTROLS), ...(box.matches(CONTROLS) ? [box] : [])];
    const names = controls.map(nameOf);
    const goes = controls.some((control, i) => asksForApp(control) || VERB.test(names[i]) || WHOLE.test(names[i])) ||
      // Some buttons are only styled to look like one.
      [...box.querySelectorAll("div, span")].some((e) => !e.childElementCount && VERB.test(textOf(e)));
    if (controls.length > 4 || !names.every((name, i) => !name || asksForApp(controls[i]) || VERB.test(name) || REFUSES.test(name) || PITCH.test(name) || WHOLE.test(name))) break;
    if (goes) banner = box;
  }
  return banner;
}

function linesAboutTheApp() {
  const found = document.evaluate('//body//text()[contains(., "app") or contains(., "App") or contains(., "APP")]', document, null, XPathResult.ORDERED_NODE_SNAPSHOT_TYPE, null);
  return Array.from({ length: found.snapshotLength }, (_, i) => found.snapshotItem(i))
    .filter((node) => node.data.length < 120 && !node.parentElement.closest(`script, style, noscript, [data-rounder-hidden], ${KEEP}`))
    .map((node) => node.parentElement);
}

function hide(element) {
  element.style.setProperty("display", "none", "important");
  element.dataset.rounderHidden = "";
}

function hidePrompt(box) {
  const wasFloating = floating(box);
  hide(box);
  if (!wasFloating) return;
  // A dialog usually locks scrolling behind it.
  for (const root of [document.documentElement, document.body]) {
    if (getComputedStyle(root).overflowY === "hidden") root.style.setProperty("overflow-y", "auto", "important");
  }
}

function sweep() {
  for (const footer of document.querySelectorAll("footer, [role=contentinfo]")) {
    if (footer.getClientRects().length && isSmallPrint(footer)) hide(footer);
  }
  const asks = [...document.querySelectorAll(CONTROLS)].filter((e) => e.textContent.length < 400 && ASKS.test(textOf(e)) && !e.closest(KEEP));
  for (const link of new Set([...document.querySelectorAll(STORE_LINKS), ...asks])) {
    if (!link.getClientRects().length) continue; // already hidden
    const box = floating(link);
    const bubble = bubbleAround(link);
    if (box && isJustAPrompt(box)) {
      hidePrompt(box);
    } else if (bubble) {
      hidePrompt(bubble);
      // Lets the site put it away too, so that it doesn't wait for an answer. Links could lead elsewhere.
      [...bubble.querySelectorAll("button")].find((button) => NOT_NOW.test(nameOf(button)))?.click();
    } else {
      hide(link);
    }
  }
  for (const line of linesAboutTheApp()) {
    // The line can be split up, as in "Open the <b>Prime Video</b> app".
    const whole = [line, line.parentElement].find((e) => textOf(e).length < 120 && PITCH.test(textOf(e)));
    const banner = whole && line.getClientRects().length && bannerAround(whole);
    if (banner) hidePrompt(banner);
  }
}

let waiting = false;
function later() {
  if (waiting || document.hidden) return;
  waiting = true;
  setTimeout(() => requestIdleCallback(() => { waiting = false; sweep(); }, { timeout: 1000 }), 400);
}

sweep();
new MutationObserver(later).observe(document.documentElement, { childList: true, subtree: true });
document.addEventListener("visibilitychange", later);
