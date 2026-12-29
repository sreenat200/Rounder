// Without a minimum scale, a page wider than the screen can still be dragged sideways, even when what
// sticks out is hidden. See fit.css.
const FIT = "width=device-width, initial-scale=1, minimum-scale=1";

function fit() {
  let viewport = document.querySelector("meta[name=viewport]");
  if (!viewport) {
    if (!document.head) return;
    viewport = document.createElement("meta");
    viewport.name = "viewport";
    document.head.append(viewport);
  }
  if (viewport.content !== FIT) viewport.content = FIT;
}

fit();
// The site may replace it while moving between its pages.
new MutationObserver(fit).observe(document.head, { childList: true, subtree: true, attributes: true, attributeFilter: ["content"] });
