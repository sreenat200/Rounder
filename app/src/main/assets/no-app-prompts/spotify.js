// Spotify's phone site only offers Your Library in its own app, but its full site has it as a side
// panel. Tapping Your Library opens the full site with just that panel, over the player. Choosing
// something there opens it in the player, which keeps playing meanwhile.
// ServiceSession.kt knows these two names.
const LIBRARY = "#rounder-library";
const CLOSE = "#rounder-close";
const CHOSEN = "rounder-chosen";

function showOnlyTheLibrary() {
  document.documentElement.classList.add("rounder-library");
  // A folded panel shows covers without names. Spotify remembers one that was folded, sometimes for
  // each screen size, and folds it itself when little room is left beside it, going by this width.
  for (const key of Object.keys(localStorage)) {
    if (/:left-sidebar-state(:\d+x\d+)?$/.test(key)) localStorage.setItem(key, "0");
  }
  const roomy = () => 1280;
  Object.defineProperty(window.wrappedJSObject ?? window, "innerWidth", {
    get: typeof exportFunction === "function" ? exportFunction(roomy, window) : roomy, configurable: true, enumerable: true,
  });
  addEventListener("DOMContentLoaded", () => {
    const back = document.createElement("button");
    back.className = "rounder-back";
    back.setAttribute("aria-label", "Back");
    back.addEventListener("click", () => { location.hash = CLOSE; });
    document.body.append(back);
    let viewport = document.querySelector("meta[name=viewport]");
    if (!viewport) {
      viewport = document.createElement("meta");
      viewport.name = "viewport";
      document.head.append(viewport);
    }
    viewport.content = "width=device-width, initial-scale=1";
  });
  // In case it still comes up folded: the first button in the panel's header unfolds it.
  let tries = 3;
  const unfold = setInterval(() => {
    const panel = document.querySelector("#Desktop_LeftSidebar_Id");
    const width = parseInt(panel?.style.getPropertyValue("--left-sidebar-width"));
    if (!width || width > 100) return;
    const button = panel.querySelector("header button");
    if (!button) return;
    button.click();
    if (--tries === 0) clearInterval(unfold);
  }, 250);
  const start = location.pathname;
  const watch = setInterval(() => {
    if (location.pathname === start || location.pathname.startsWith("/folder")) return;
    clearInterval(watch);
    // The time makes choosing the same playlist twice count as a change.
    localStorage.setItem(CHOSEN, `${Date.now()} ${location.pathname}`);
  }, 100);
}

// The tab after Search. Its name depends on the language, and it isn't a link.
function isLibraryTab(target) {
  const search = target.closest?.("[data-testid=bottom-tab-navigation]")?.querySelector('a[href="/search"]');
  let tab = search;
  while (tab && !tab.nextElementSibling) tab = tab.parentElement;
  return Boolean(tab?.nextElementSibling?.contains(target));
}

function addLibraryToThePlayer() {
  document.addEventListener("click", (event) => {
    if (!isLibraryTab(event.target)) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    window.open(`https://open.spotify.com/${LIBRARY}`);
  }, true);
  addEventListener("storage", (event) => {
    if (event.key !== CHOSEN || !event.newValue) return;
    // Changing the address this way lets the player carry on, where loading the page would stop it.
    history.pushState(null, "", event.newValue.slice(event.newValue.indexOf(" ") + 1));
    dispatchEvent(new PopStateEvent("popstate", { state: null }));
  });
}

if (location.hash === LIBRARY) showOnlyTheLibrary(); else addLibraryToThePlayer();
