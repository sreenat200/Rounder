// The privileged half of the page tools: the ad blocker, and what a page itself isn't allowed to do.
"use strict";

let blocking = false;
let allowed = new Set(); // sites where ads were turned back on
let blocklist = null;
let stopped = 0; // since the app was last told
const blockedCount = new Map(); // tab id -> requests stopped on its current page

const hostOf = (url) => {
  try { return new URL(url).hostname; } catch { return ""; }
};

/** Whether [host] or a domain above it is in [set]. */
const inSet = (set, host) => {
  for (let at = host; at; ) {
    if (set.has(at)) return true;
    const dot = at.indexOf(".");
    if (dot < 0) return false;
    at = at.slice(dot + 1);
  }
  return false;
};

async function loadBlocklist() {
  if (blocklist) return;
  const text = await (await fetch(browser.runtime.getURL("blocklist.txt"))).text();
  blocklist = new Set(text.split("\n").filter(Boolean));
}

browser.webRequest.onBeforeRequest.addListener((request) => {
  if (request.type === "main_frame") {
    blockedCount.set(request.tabId, 0);
    return {};
  }
  if (!blocking || !blocklist) return {};
  const page = hostOf(request.documentUrl || request.originUrl || "");
  const host = hostOf(request.url);
  const top = request.frameAncestors?.length ? hostOf(request.frameAncestors.at(-1).url) : page;
  // A site's own files are never blocked, so opening a listed site on purpose still works.
  if (inSet(allowed, top) || host === top || host.endsWith("." + top) || !inSet(blocklist, host)) return {};
  blockedCount.set(request.tabId, (blockedCount.get(request.tabId) || 0) + 1);
  if (!stopped++) setTimeout(() => { app.postMessage({ stopped }); stopped = 0; }, 1000);
  return { cancel: true };
}, { urls: ["http://*/*", "https://*/*", "ws://*/*", "wss://*/*"] }, ["blocking"]);

const app = browser.runtime.connectNative("rounder");
app.onMessage.addListener(async (message) => {
  if (message.type !== "ads") return;
  blocking = message.on;
  allowed = new Set(message.allowed);
  if (blocking) await loadBlocklist();
});

const asDataUrl = async (url, limit) => {
  const response = await fetch(url, { credentials: "omit" });
  if (!response.ok) return null;
  const blob = await response.blob();
  if (blob.size > limit) return null;
  return new Promise((done) => {
    const reader = new FileReader();
    reader.onload = () => done(reader.result);
    reader.onerror = () => done(null);
    reader.readAsDataURL(blob);
  });
};

browser.runtime.onMessage.addListener(async (message, sender) => {
  const target = { tabId: sender.tab.id };
  switch (message.type) {
    case "blocked": return blockedCount.get(sender.tab.id) || 0;
    case "css": return browser.scripting.insertCSS({ target, css: message.css, origin: "USER" });
    case "uncss": return browser.scripting.removeCSS({ target, css: message.css, origin: "USER" });
    case "readability": return browser.scripting.executeScript({ target, files: ["Readability.js"] });
    case "devtools":
      await browser.scripting.executeScript({ target, world: "MAIN", files: ["eruda.js"] });
      await browser.scripting.executeScript({
        target, world: "MAIN", args: [message.panel],
        func: (panel) => {
          const tools = window.eruda;
          if (!tools) return;
          if (!window.__rounderTools) {
            window.__rounderTools = true;
            tools.init({ defaults: { displaySize: 55, transparency: 1 } });
          }
          // Naming a panel (console, elements, network, resources, sources or info) only chooses it.
          tools.show();
          if (panel) tools.show(panel);
        },
      });
      return true;
    case "fetch-text": {
      const response = await fetch(message.url, { credentials: "omit" });
      return response.ok ? response.text() : null;
    }
    case "fetch-data": return asDataUrl(message.url, 6_000_000).catch(() => null);
  }
});
