// Runs in every page and does what the app asks: reader, zoom, dark pages, saving, recording and automations.
"use strict";

if (window === window.top) {
  const app = browser.runtime.connectNative("rounder");
  const say = (message) => app.postMessage(message);
  const background = (type, more = {}) => browser.runtime.sendMessage({ type, ...more });
  const applied = new Map();

  /** Adds or replaces one of the app's own styles; pages can't refuse them. */
  async function style(name, css) {
    const old = applied.get(name);
    if (old === css) return;
    if (old) await background("uncss", { css: old });
    applied.set(name, css);
    if (css) await background("css", { css });
  }

  // Dark pages

  const luminance = (colour) => {
    const [r, g, b, a = 1] = (colour.match(/[\d.]+/g) || []).map(Number);
    return a < 0.1 || r === undefined ? null : (0.299 * r + 0.587 * g + 0.114 * b) / 255;
  };

  function isDarkAlready() {
    for (const element of [document.body, document.documentElement]) {
      const light = element && luminance(getComputedStyle(element).backgroundColor);
      if (light !== null && light !== undefined && light !== "") return light < 0.4;
    }
    return getComputedStyle(document.documentElement).colorScheme.includes("dark");
  }

  const DARK = `html { filter: invert(0.92) hue-rotate(180deg) !important; background: #fff !important }
    img, video, picture, canvas, iframe, embed, object, svg image, [style*="background-image"] { filter: invert(1) hue-rotate(180deg) !important }
    picture img { filter: none !important }`;

  let darkWanted = false;
  async function darken() {
    if (!darkWanted) return style("dark", "");
    if (!applied.get("dark") && !isDarkAlready()) await style("dark", DARK);
  }

  // Reader

  const READER = `html[data-rounder-reader] { overflow: auto !important; filter: none !important; background: var(--paper) !important }
    html[data-rounder-reader] > body { display: none !important }
    #rounder-reader, #rounder-reader * { all: revert !important }
    #rounder-reader { display: block !important; box-sizing: border-box !important; min-height: 100vh !important; padding: 40px 22px 120px !important;
      background: var(--paper) !important; color: var(--ink) !important; font: var(--size)/1.65 Georgia, "Noto Serif", serif !important; overflow-wrap: anywhere !important }
    #rounder-reader > div { max-width: 40rem !important; margin: 0 auto !important }
    #rounder-reader h1 { font-size: 1.7em !important; line-height: 1.2 !important; margin: 0 0 .4em !important }
    #rounder-reader .about { color: var(--soft) !important; font: .8em/1.5 system-ui, sans-serif !important; margin: 0 0 2em !important }
    #rounder-reader img, #rounder-reader video, #rounder-reader svg { max-width: 100% !important; height: auto !important; border-radius: 8px !important }
    #rounder-reader figure { margin: 1.5em 0 !important }
    #rounder-reader figcaption { color: var(--soft) !important; font-size: .8em !important }
    #rounder-reader a { color: inherit !important; text-decoration: underline !important; text-underline-offset: 3px !important }
    #rounder-reader pre { overflow-x: auto !important; font-size: .85em !important }
    #rounder-reader table { display: block !important; overflow-x: auto !important }
    #rounder-reader blockquote { margin: 1.2em 0 !important; padding-left: 1em !important; border-left: 3px solid var(--soft) !important }`;

  async function openReader({ dark, size }) {
    await background("readability");
    const copy = document.cloneNode(true);
    const article = new Readability(copy).parse();
    if (!article || article.textContent.trim().length < 250) return false;
    const reader = document.createElement("div");
    reader.id = "rounder-reader";
    const inner = reader.appendChild(document.createElement("div"));
    inner.dir = article.dir || "auto";
    inner.appendChild(document.createElement("h1")).textContent = article.title;
    const minutes = Math.max(1, Math.round(article.length / 1100));
    const about = inner.appendChild(document.createElement("p"));
    about.className = "about";
    about.textContent = [article.byline, article.siteName || location.hostname, `${minutes} min read`].filter(Boolean).join(", ");
    const clean = new DOMParser().parseFromString(article.content, "text/html");
    for (const element of clean.querySelectorAll("script, style, iframe, form, input, button")) element.remove();
    for (const element of clean.querySelectorAll("*")) {
      for (const { name } of [...element.attributes]) if (/^(on|style$|class$|id$)/i.test(name)) element.removeAttribute(name);
    }
    inner.append(...clean.body.childNodes);
    const [paper, ink, soft] = dark ? ["#0c0c0f", "#e9e9ec", "#9a9aa2"] : ["#ffffff", "#17171a", "#66666e"];
    await style("reader", READER.replaceAll("var(--paper)", paper).replaceAll("var(--ink)", ink).replaceAll("var(--soft)", soft).replaceAll("var(--size)", size + "px"));
    document.documentElement.append(reader);
    document.documentElement.dataset.rounderReader = "";
    scrollTo(0, 0);
    return true;
  }

  async function closeReader() {
    document.getElementById("rounder-reader")?.remove();
    delete document.documentElement.dataset.rounderReader;
    await style("reader", "");
    return true;
  }

  // Saving a page as one file that opens without a connection

  async function savePage() {
    const absolute = (url, base = document.baseURI) => { try { return new URL(url, base).href; } catch { return ""; } };
    const copy = document.documentElement.cloneNode(true);
    const live = [...document.images];
    [...copy.querySelectorAll("img")].forEach((image, i) => {
      const from = live[i]?.currentSrc || absolute(image.getAttribute("src") || image.dataset.src || "");
      image.removeAttribute("srcset");
      image.removeAttribute("loading");
      image.setAttribute("src", from);
    });
    for (const element of copy.querySelectorAll("script, noscript, iframe, object, embed, source, base, #rounder-reader, link:not([rel~=stylesheet]), meta[http-equiv]")) element.remove();
    for (const element of copy.querySelectorAll("*")) {
      for (const { name } of [...element.attributes]) if (/^on/i.test(name)) element.removeAttribute(name);
    }
    for (const link of copy.querySelectorAll("a[href]")) link.href = absolute(link.getAttribute("href"));

    let room = 40_000_000;
    const files = new Map();
    const inline = async (url) => {
      if (!/^https?:/.test(url)) return url;
      if (!files.has(url)) files.set(url, room > 0 ? background("fetch-data", { url }).catch(() => null) : Promise.resolve(null));
      const data = await files.get(url);
      if (data) room -= data.length;
      return data || url;
    };
    const inlineCss = async (css, base) => {
      const urls = new Set([...css.matchAll(/url\(\s*["']?([^"')]+)["']?\s*\)/g)].map((match) => match[1]).filter((url) => !url.startsWith("data:")));
      await Promise.all([...urls].slice(0, 60).map(async (url) => {
        const data = await inline(absolute(url, base));
        css = css.replaceAll(url, data);
      }));
      return css;
    };
    await Promise.all([...copy.querySelectorAll("link[rel~=stylesheet]")].map(async (link) => {
      const url = absolute(link.getAttribute("href") || "");
      const css = await background("fetch-text", { url }).catch(() => null);
      const sheet = document.createElement("style");
      if (link.media) sheet.media = link.media;
      sheet.textContent = css ? await inlineCss(css, url) : "";
      link.replaceWith(sheet);
    }));
    await Promise.all([...copy.querySelectorAll("img")].slice(0, 250).map(async (image) => image.setAttribute("src", await inline(image.getAttribute("src") || ""))));
    copy.querySelector("head")?.insertAdjacentHTML("afterbegin", `<meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; style-src 'unsafe-inline'; font-src data:; media-src data:">`);
    return "<!DOCTYPE html>\n" + copy.outerHTML;
  }

  /** Long answers go in pieces; one message has a size limit. */
  function sendParts(id, text) {
    const size = 400_000;
    const total = Math.ceil(text.length / size);
    for (let i = 0; i < total; i++) say({ type: "part", id, index: i, total, text: text.slice(i * size, (i + 1) * size) });
  }

  // Automations: a step names its element by a selector, and by its words in case the page changed

  const words = (element) => (element.innerText || element.value || element.ariaLabel || element.placeholder || "").trim().replace(/\s+/g, " ").slice(0, 60);
  const ACTIONABLE = "a, button, input, select, textarea, summary, label, [role=button], [role=link], [role=tab], [role=menuitem], [onclick]";

  function selectorFor(element) {
    const unique = (selector) => document.querySelectorAll(selector).length === 1;
    if (element.id && !/\d{3,}/.test(element.id) && unique("#" + CSS.escape(element.id))) return "#" + CSS.escape(element.id);
    for (const name of ["data-testid", "name", "aria-label", "placeholder"]) {
      const value = element.getAttribute(name);
      const selector = value && `${element.localName}[${name}="${CSS.escape(value)}"]`;
      if (selector && unique(selector)) return selector;
    }
    const steps = [];
    for (let at = element; at && at !== document.documentElement; at = at.parentElement) {
      const alike = at.parentElement ? [...at.parentElement.children].filter((other) => other.localName === at.localName) : [];
      steps.unshift(at.localName + (alike.length > 1 ? `:nth-of-type(${alike.indexOf(at) + 1})` : ""));
      const selector = steps.join(" > ");
      if (unique(selector)) return selector;
    }
    return steps.join(" > ");
  }

  const isVisible = (element) => {
    const box = element.getBoundingClientRect();
    return box.width > 0 && box.height > 0 && getComputedStyle(element).visibility !== "hidden";
  };

  function findTarget({ selector, words: wanted }) {
    let found = null;
    try { found = selector ? document.querySelector(selector) : null; } catch { /* not a selector */ }
    const text = (wanted || "").toLowerCase();
    if (found && isVisible(found) && (!text || words(found).toLowerCase() === text)) return found;
    if (text) {
      const all = [...document.querySelectorAll(ACTIONABLE)].filter(isVisible);
      const same = all.find((element) => words(element).toLowerCase() === text) || all.find((element) => words(element).toLowerCase().includes(text));
      if (same) return same;
      if (!found) return null;
    }
    return found && isVisible(found) ? found : null;
  }

  const wait = (ms) => new Promise((done) => setTimeout(done, ms));

  async function act(step) {
    if (step.type === "scroll") {
      scrollBy({ top: step.to === "end" ? document.documentElement.scrollHeight : innerHeight * 0.85, behavior: "smooth" });
      return true;
    }
    let target = null;
    for (let i = 0; i < 40 && !(target = findTarget(step)); i++) await wait(250); // up to ten seconds
    if (!target) return false;
    if (step.type === "find") return true;
    target.scrollIntoView({ block: "center" });
    await wait(150);
    if (step.type === "type") {
      target.focus();
      const type = Object.getPrototypeOf(target);
      const setter = Object.getOwnPropertyDescriptor(type, "value")?.set;
      if (setter) setter.call(target, step.value); else if (target.isContentEditable) target.textContent = step.value;
      target.dispatchEvent(new InputEvent("input", { bubbles: true }));
      target.dispatchEvent(new Event("change", { bubbles: true }));
      if (step.enter) {
        const form = target.form;
        const goOn = target.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", code: "Enter", keyCode: 13, bubbles: true, cancelable: true }));
        if (goOn && form) form.requestSubmit();
      }
    } else target.click();
    return true;
  }

  let recording = false;
  document.addEventListener("click", (event) => {
    if (!recording || !event.isTrusted) return;
    const target = event.composedPath().find((element) => element.matches?.(ACTIONABLE));
    if (!target || target.matches("input:not([type=button], [type=submit], [type=checkbox], [type=radio]), textarea, select")) return;
    say({ type: "step", step: { type: "tap", selector: selectorFor(target), words: words(target) } });
  }, true);
  document.addEventListener("change", (event) => {
    const target = event.target;
    if (!recording || !event.isTrusted || !target.matches?.("input, textarea, select")) return;
    if (["checkbox", "radio", "file"].includes(target.type)) return;
    // Passwords and card numbers never go into an automation.
    if (target.type === "password" || /password|cc-|one-time/.test(target.autocomplete || "")) return say({ type: "skipped-secret" });
    say({ type: "step", step: { type: "type", selector: selectorFor(target), words: "", label: target.ariaLabel || target.placeholder || target.name || "", value: target.value } });
  }, true);

  // The site's icon, for tabs and shortcuts

  function tellIcon() {
    const links = [...document.querySelectorAll("link[rel~=icon], link[rel=apple-touch-icon]")].filter((link) => !/svg/.test(link.type + link.href));
    const size = (link) => parseInt(link.sizes?.value) || (link.rel === "apple-touch-icon" ? 180 : 16);
    const best = links.sort((a, b) => Math.abs(size(a) - 128) - Math.abs(size(b) - 128))[0];
    if (location.protocol !== "file:") say({ type: "icon", url: best?.href || location.origin + "/favicon.ico" });
  }

  const ready = () => document.readyState === "loading"
    ? new Promise((done) => document.addEventListener("DOMContentLoaded", done, { once: true })) : Promise.resolve();

  const does = {
    async setup({ zoom, dark, ads }) {
      await style("zoom", zoom && zoom !== 100 ? `:root { zoom: ${zoom / 100} !important }` : "");
      // Empty boxes where ads were.
      await style("ads", ads ? `ins.adsbygoogle, [id^="google_ads_"], [id^="div-gpt-ad"], [data-ad-slot], .ad-banner, .advertisement { display: none !important }` : "");
      darkWanted = dark;
      await ready();
      await darken();
      return true;
    },
    "reader-open": openReader,
    "reader-close": closeReader,
    blocked: () => background("blocked"),
    devtools: (message) => background("devtools", message),
    act: (message) => act(message.step),
    record: ({ on }) => { recording = on; return true; },
    async save({ id }) { sendParts(id, await savePage()); return undefined; },
  };

  app.onMessage.addListener(async (message) => {
    let value = null;
    try { value = await does[message.type](message); } catch (error) { say({ type: "failed", id: message.id, why: String(error) }); return; }
    if (value !== undefined) say({ type: "done", id: message.id, value });
  });

  ready().then(tellIcon);
  addEventListener("load", () => darken(), { once: true });
  addEventListener("pageshow", (event) => { if (event.persisted) say({ type: "hello" }); });
}
