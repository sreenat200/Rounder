// Keeps a full site shown at a phone's width from sliding sideways. See fit.css.
function fit() {
  const root = document.documentElement;
  if (!document.body) return;
  if (!document.querySelector("[data-rounder-fit]")) {
    // The page scrolls by the root's own rule, or by the body's if the root has none. Giving the other
    // one a rule would turn the body into a second scrolling area inside the page.
    const { overflowX, overflowY } = getComputedStyle(root);
    (overflowX === "visible" && overflowY === "visible" ? document.body : root).dataset.rounderFit = "";
  }
  // Without a minimum scale, the page can still be dragged to what sticks out, even when it is hidden.
  let viewport = document.querySelector("meta[name=viewport]");
  if (!viewport) {
    viewport = document.createElement("meta");
    viewport.name = "viewport";
    document.head.append(viewport);
  }
  if (!viewport.content) viewport.content = "width=device-width, initial-scale=1, minimum-scale=1";
  else if (!/minimum-scale\s*=\s*1/.test(viewport.content)) viewport.content += ", minimum-scale=1";
}

fit();
// The site may replace either while moving between its pages.
new MutationObserver(fit).observe(document.head, { childList: true, subtree: true, attributes: true, attributeFilter: ["content"] });
