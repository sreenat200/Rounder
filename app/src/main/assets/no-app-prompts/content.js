// Hides "get the app" banners, sheets and buttons. A box is hidden whole only when it holds an
// install prompt and nothing else of use. Otherwise just the prompt's own button goes, so menus,
// tab bars and players stay put.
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
const PLAYER = /\b(play|pause|next|previous|shuffle|mute|volume|seek)\b/i;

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
  const others = [...box.querySelectorAll(CONTROLS)].filter((control) => !asksForApp(control));
  // At most a way to say no. A link to somewhere else in the service makes it a menu.
  return others.length <= 2 && others.every((control) =>
    !(control.localName === "a" && control.origin === location.origin && control.pathname !== location.pathname) &&
    !PLAYER.test((control.getAttribute("aria-label") || "") + " " + textOf(control)));
}

function hide(element) {
  element.style.setProperty("display", "none", "important");
}

function sweep() {
  const asks = [...document.querySelectorAll(CONTROLS)].filter((e) => e.textContent.length < 60 && ASKS.test(textOf(e)));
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
