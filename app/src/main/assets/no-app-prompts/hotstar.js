// JioHotstar's Mobile plan only plays in JioHotstar's own app. When the site says so, this adds a
// button that opens the app. ServiceSession.kt knows the address.
const OPEN_APP = "rounder:open-app";
const NOTICE = /download\b.{0,40}\bapp\b.{0,20}\bstart watching/i;

function findNotice() {
  const found = document.evaluate('//body//text()[contains(., "start watching")]', document, null, XPathResult.ORDERED_NODE_SNAPSHOT_TYPE, null);
  for (let i = 0; i < found.snapshotLength; i++) {
    const line = found.snapshotItem(i).parentElement;
    if (!line.closest("script, style, noscript") && NOTICE.test(line.textContent.replace(/\s+/g, " "))) return line;
  }
  return null;
}

function addButton() {
  if (document.querySelector(".rounder-open-app")) return;
  const notice = findNotice();
  if (!notice) return;
  notice.dataset.rounderKeep = ""; // the banner blocker would otherwise take a short notice for an advert
  const link = document.createElement("a");
  link.className = "rounder-open-app";
  link.href = OPEN_APP;
  link.textContent = "Open JioHotstar app";
  link.dataset.rounderKeep = "";
  notice.after(link);
}

addButton();
new MutationObserver(addButton).observe(document.documentElement, { childList: true, subtree: true, characterData: true });
