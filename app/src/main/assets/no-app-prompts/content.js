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
const REFUSES = /\b(no|not|later|close|dismiss|cancel|skip|continue|stay|web|browser|privacy|terms)\b|^[x×✕✖]$/i;
const LEGAL = /©|copyright|privacy|terms of|all rights reserved/i;

const textOf = (element) => element.textContent.replace(/\s+/g, " ").trim();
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

// Spotify and others put their player or tabs in a <footer>, so look for the small print.
function isSmallPrint(footer) {
  return LEGAL.test(footer.textContent) && !floating(footer) &&
    !footer.querySelector("video, audio, [role=slider], [role=tab], [role=tablist], input:not([type=email]):not([type=hidden])");
}

function hide(element) {
  element.style.setProperty("display", "none", "important");
  element.dataset.rounderHidden = "";
}

function sweep() {
  for (const footer of document.querySelectorAll("footer, [role=contentinfo]")) {
    if (footer.getClientRects().length && isSmallPrint(footer)) hide(footer);
  }
  const asks = [...document.querySelectorAll(CONTROLS)].filter((e) => e.textContent.length < 400 && ASKS.test(textOf(e)));
  for (const link of new Set([...document.querySelectorAll(STORE_LINKS), ...asks])) {
    if (!link.getClientRects().length) continue; // already hidden
    const box = floating(link);
    if (box && isJustAPrompt(box)) {
      hide(box);
      // A dialog usually locks scrolling behind it.
      for (const root of [document.documentElement, document.body]) {
        if (getComputedStyle(root).overflowY === "hidden") root.style.setProperty("overflow-y", "auto", "important");
      }
    } else {
      hide(link);
    }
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
