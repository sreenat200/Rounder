// Hides "get the app" banners, sheets and buttons. It only ever hides a floating banner or dialog
// that contains such a link, or else the link itself, so the page's own content stays put.
const STORE_LINKS = [
  'a[href*="play.google.com/store/apps"]',
  'a[href^="market:"]',
  'a[href^="intent:"]',
  'a[href*=".app.link"]',
  'a[href*="onelink.me"]',
  'a[href*="spotify.link"]',
  'a[href*="/download/android"]',
].join(",");
const ASKS = /^(get|open|use|install|download|try|continue in|open in|watch in|listen in|switch to)\b.{0,24}\bapp$/i;

function floating(element) {
  for (let node = element; node && node !== document.body; node = node.parentElement) {
    if (node.matches('[role="dialog"],[role="alertdialog"],dialog,[aria-modal="true"]')) return node;
    const position = getComputedStyle(node).position;
    if (position === "fixed" || position === "sticky") return node;
  }
  return null;
}

// A page's menu bar or player can float too. Those hold more than an install prompt does.
function isJustAPrompt(box) {
  if (box.querySelector("video, audio, input, nav, form") || box.matches("nav, header, main")) return false;
  return box.querySelectorAll("a, button, [role=button]").length <= 5;
}

function hide(element) {
  element.style.setProperty("display", "none", "important");
}

function sweep() {
  const asks = [...document.querySelectorAll("button, a, [role=button]")].filter(
    (e) => e.childElementCount < 4 && e.textContent.length < 40 && ASKS.test(e.textContent.trim()));
  for (const link of new Set([...document.querySelectorAll(STORE_LINKS), ...asks])) {
    if (link.offsetParent === null && getComputedStyle(link).position !== "fixed") continue; // already hidden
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
  if (waiting) return;
  waiting = true;
  setTimeout(() => requestIdleCallback(() => { waiting = false; sweep(); }, { timeout: 1000 }), 300);
}

sweep();
new MutationObserver(later).observe(document.documentElement, { childList: true, subtree: true });
