// Runs in WebKit's isolated world: it shares the page's elements but none of its variables, so the
// site can neither see nor call it. Hides what page.js could not catch, and talks to the app.
(() => {
  "use strict";
  const { site, settings, css } = /*CONFIG*/ null;
  const app = window.webkit?.messageHandlers?.lull;
  const send = (message) => (app ? Promise.resolve(app.postMessage(message)).catch(() => null) : Promise.resolve(null));

  // --- Styles -------------------------------------------------------------------------------
  const style = document.createElement("style");
  style.textContent = css;
  const keepStyle = () => { if (!style.isConnected) (document.head || document.documentElement)?.append(style); };

  // --- Counting ----------------------------------------------------------------------------
  let pending = {};
  let flushTimer = 0;
  function count(kind, n = 1) {
    pending[kind] = (pending[kind] || 0) + n;
    flushTimer ||= setTimeout(() => {
      send({ type: "removed", counts: pending });
      pending = {};
      flushTimer = 0;
    }, 600);
  }
  document.addEventListener("lull:removed", (e) => {
    const [kind, n] = String(e.detail).split(":");
    if (["ads", "shorts", "suggested", "ai"].includes(kind)) count(kind, Math.min(Number(n) || 0, 100));
  });

  const mark = (el, how, kind) => {
    if (el.dataset.lull) return;
    el.dataset.lull = how;
    count(kind);
  };

  // --- Instagram labels --------------------------------------------------------------------
  const SPONSORED = new Set(["Sponsored", "Ad", "Gesponsert", "Sponsorisé", "Patrocinado", "Publicidad", "Sponsorizzato", "प्रायोजित", "広告", "광고", "Реклама"]);
  const SUGGESTED = new Set(["Suggested for you", "Suggested posts", "Suggested", "Vorgeschlagen", "Suggestions pour vous", "Sugerencias para ti"]);
  const AI_LABEL = new Set(["AI info", "Made with AI", "AI Info", "KI-Info", "Infos sur l’IA", "Información de IA"]);

  /** Labels are short texts of their own above the picture, never part of a caption. */
  function labelOf(post) {
    const header = post.querySelector("header") ?? post;
    for (const el of header.querySelectorAll("span, a, h2, div")) {
      if (el.childElementCount) continue;
      const text = el.textContent.trim();
      if (settings.hideAds && SPONSORED.has(text)) return "ads";
      if (settings.hideSuggested && SUGGESTED.has(text)) return "suggested";
      if (settings.hideAi && AI_LABEL.has(text)) return "ai";
    }
    return null;
  }

  // --- AI wording, judged by the Rust engine -------------------------------------------------
  const POSTS = site === "instagram"
    ? "article"
    : "ytm-video-with-context-renderer, ytm-compact-video-renderer, ytm-rich-item-renderer";
  const TITLE = ".media-item-headline, .video-card-title, h3, h4";
  const judged = new WeakMap();
  let waiting = new Map();
  let judging = false;

  const guessing = settings.hideAi && settings.aiStrictness !== "labelled";

  /** What the author wrote. Never comments: other people shouting "AI!" proves nothing. */
  function wordsOf(post) {
    if (site === "youtube") return post.querySelector(TITLE)?.textContent ?? "";
    const caption = post.querySelector("h1") ?? post.querySelector("header ~ div span[dir='auto']");
    return caption?.textContent ?? "";
  }

  async function judge() {
    if (judging || !waiting.size) return;
    judging = true;
    const batch = [...waiting];
    waiting = new Map();
    const verdicts = await send({ type: "score", texts: batch.map(([, text]) => text.slice(0, 1200)) });
    batch.forEach(([post, text], i) => {
      // The element may have been reused for another post while we waited.
      if (verdicts?.[i] && judged.get(post) === text) mark(post, "ai", "ai");
    });
    judging = false;
    judge();
  }

  function inspect(post) {
    if (site === "instagram") {
      // On a profile or a single post you asked for it, so only the feed is filtered.
      if (location.pathname !== "/") return;
      const label = labelOf(post);
      if (label) return mark(post, "gone", label);
    }
    if (!guessing) return;
    // A rich item wraps a video; judge the inner one only.
    if (site === "youtube" && post.matches("ytm-rich-item-renderer") && post.querySelector("ytm-video-with-context-renderer")) return;
    const text = wordsOf(post).trim();
    if (text.length < 4 || judged.get(post) === text) return;
    // Lists reuse elements while scrolling: new words mean a new post.
    if (post.dataset.lull === "ai") delete post.dataset.lull;
    judged.set(post, text);
    if (!post.dataset.lullShown) waiting.set(post, text);
  }

  document.addEventListener("click", (e) => {
    const post = e.target instanceof Element ? e.target.closest('[data-lull="ai"]') : null;
    if (!post) return;
    e.preventDefault();
    e.stopPropagation();
    delete post.dataset.lull;
    post.dataset.lullShown = "1";
  }, true);

  // --- One reel at a time --------------------------------------------------------------------
  // A reel opens either on its own address or in a viewer on top of a chat, which leaves the address
  // alone. Either way the reels sit in one tall scroller. Hold that still and there is no next reel.
  const REEL = /^\/(?:[^/]+\/)?reels?\/[\w-]+/;
  const inReelZone = () => REEL.test(location.pathname) || location.pathname.startsWith("/direct/");
  let pin = null; // { pager, video, top, path }

  function pagerOf(video) {
    const box = video.getBoundingClientRect();
    const onReelPage = REEL.test(location.pathname);
    // In a chat, small videos inside bubbles are none of our business.
    if (!onReelPage && (box.height < innerHeight * 0.5 || box.width < innerWidth * 0.85)) return null;
    let overlay = null;
    for (let el = video.parentElement; el && el !== document.body; el = el.parentElement) {
      if (el.clientHeight < innerHeight * 0.6) continue;
      const { overflowY, position } = getComputedStyle(el);
      if (overflowY === "auto" || overflowY === "scroll") return el;
      if (position === "fixed" || el.getAttribute("role") === "dialog") overlay = el;
    }
    return overlay ?? (onReelPage ? document.scrollingElement : null);
  }

  function unpinIfLeft() {
    if (pin && (!pin.pager.isConnected || !inReelZone())) {
      delete pin.pager.dataset.lullPin;
      pin = null;
    }
  }

  function onPlay(e) {
    unpinIfLeft();
    const video = e.target;
    if (!(video instanceof HTMLVideoElement) || !inReelZone()) return;
    const box = video.getBoundingClientRect();
    const middle = box.top + box.height / 2;
    const onScreen = box.height > 0 && middle > 0 && middle < innerHeight;
    if (!pin) {
      const pager = onScreen ? pagerOf(video) : null;
      if (!pager) return;
      pin = { pager, video, top: pager.scrollTop };
      pager.dataset.lullPin = "1";
      return;
    }
    if (video === pin.video || !pin.pager.contains(video)) return;
    const moved = Math.abs(pin.pager.scrollTop - pin.top) > innerHeight * 0.4;
    // Instagram sometimes redraws the player of the same reel. That is still the one you opened.
    if (onScreen && !moved && !pin.video.isConnected) { pin.video = video; return; }
    video.pause();
    if (onScreen) send({ type: "reelEnd" });
  }

  let touch = null;
  /** Comments and captions scroll by themselves inside a reel; those may move. */
  function scrollsByItself(target) {
    for (let el = target; el instanceof Element && el !== pin.pager; el = el.parentElement) {
      if (el.matches("textarea, input, [contenteditable]")) return true;
      if (el.scrollHeight > el.clientHeight + 4 && /auto|scroll/.test(getComputedStyle(el).overflowY)) return true;
    }
    return false;
  }
  function onTouchStart(e) {
    unpinIfLeft();
    const t = e.touches[0];
    touch = pin && t && e.touches.length === 1 && pin.pager.contains(e.target) && !scrollsByItself(e.target)
      ? { x: t.clientX, y: t.clientY, vertical: null, told: false }
      : null;
  }
  function onTouchMove(e) {
    if (!touch) return;
    const dx = e.touches[0].clientX - touch.x;
    const dy = e.touches[0].clientY - touch.y;
    if (touch.vertical === null && (dx || dy)) touch.vertical = Math.abs(dy) >= Math.abs(dx);
    if (!touch.vertical) return;
    e.preventDefault();
    e.stopImmediatePropagation();
    if (dy < -50 && !touch.told) {
      touch.told = true;
      send({ type: "reelEdge" });
    }
  }

  if (site === "instagram" && settings.hideShortVideo) {
    document.addEventListener("play", onPlay, true);
    window.addEventListener("touchstart", onTouchStart, { capture: true, passive: true });
    window.addEventListener("touchmove", onTouchMove, { capture: true, passive: false });
    window.addEventListener("pointermove", (e) => { if (touch?.vertical) e.stopImmediatePropagation(); }, true);
    window.addEventListener("wheel", (e) => {
      if (pin && pin.pager.contains(e.target) && !scrollsByItself(e.target)) { e.preventDefault(); e.stopImmediatePropagation(); }
    }, { capture: true, passive: false });
  }

  // --- The app's own tab bar -------------------------------------------------------------------
  // The app draws a native bar and presses the site's hidden one, so moving around stays instant.
  // If a site changes and its bar can't be understood, it is left visible and the app shows none.
  let bar = null; // { element, tabs: Map(name -> element to press) }
  let lastBar = "";
  let barNote = "";

  const pathOf = (link) => new URL(link.href, location.href).pathname;
  const BUTTONS = "button, [role=button]";

  function instagramTab(link) {
    const path = pathOf(link);
    if (path === "/") return "home";
    if (path.startsWith("/explore")) return "search";
    // Signed out, this one reads /something/direct/.
    if (/\/direct(\/|$)/.test(path)) return "messages";
    if (path.startsWith("/create")) return "create";
    if (path.startsWith("/reels")) return "reels";
    return "profile";
  }

  const isStrip = (box) => box.height > 0 && box.height <= 130 && box.width >= innerWidth * 0.85;

  function findInstagramBar() {
    for (const home of document.querySelectorAll("a[href]")) {
      if (pathOf(home) !== "/") continue;
      let el = home;
      while (el && el !== document.body && el.querySelectorAll("a[href]").length < 3) el = el.parentElement;
      if (!el || el === document.body || !isStrip(el.getBoundingClientRect())) continue;
      // Take its background along, and the space it leaves for the iPhone's home indicator.
      while (el.parentElement !== document.body && isStrip(el.parentElement.getBoundingClientRect())) el = el.parentElement;
      if (Math.abs(el.getBoundingClientRect().bottom - innerHeight) > 24) continue;
      const tabs = new Map();
      for (const link of el.querySelectorAll("a[href]")) {
        const name = instagramTab(link);
        if (!tabs.has(name)) tabs.set(name, link);
      }
      const buttons = [...el.querySelectorAll(BUTTONS)].filter((b) => !b.closest("a[href]") && !b.querySelector("a[href]") && b.getBoundingClientRect().width > 0);
      if (buttons.length === 1 && !tabs.has("create")) tabs.set("create", buttons[0]);
      return { element: el, tabs, buttons: buttons.length, isClear: tabs.has("home") && tabs.has("profile") && buttons.length <= 1 };
    }
    return null;
  }

  function findYoutubeBar() {
    const element = document.querySelector("ytm-pivot-bar-renderer");
    if (!element || !element.getBoundingClientRect().height) return null;
    const tabs = new Map();
    let isClear = true;
    for (const item of element.querySelectorAll("ytm-pivot-bar-item-renderer")) {
      const hints = item.innerHTML;
      const name = /pivot-shorts|"\/shorts/.test(hints) ? "shorts"
        : /pivot-(w2w|home)/.test(hints) ? "home"
        : /pivot-subs|feed\/subscriptions/.test(hints) ? "subscriptions"
        : /pivot-(library|you|account)|feed\/(library|you)/.test(hints) ? "you" : null;
      if (name) tabs.set(name, item.querySelector("a, button, [role=tab]") ?? item);
      else isClear = false;
    }
    return { element, tabs, isClear: isClear && tabs.has("home") && tabs.size >= 2 };
  }

  function activeTab(tabs) {
    const path = location.pathname;
    if (path === "/") return "home";
    if (site === "youtube") {
      return path.startsWith("/feed/subscriptions") ? "subscriptions" : /^\/feed\/(you|library|account)|^\/account/.test(path) ? "you" : "";
    }
    if (path.startsWith("/explore")) return "search";
    if (path.startsWith("/direct")) return "messages";
    const profile = tabs.get("profile");
    return profile?.href && new URL(profile.href).pathname === path ? "profile" : "";
  }

  /** The Reels button goes together with every wrapper that offers nothing else, so no gap is left. */
  function closeReelsGap() {
    for (const link of document.querySelectorAll('a[href="/reels/"]')) {
      let el = link;
      for (let up = el.parentElement; up && up !== document.body; up = up.parentElement) {
        const others = [...up.querySelectorAll(`a[href], ${BUTTONS}, input`)].some((o) => !link.contains(o) && !o.contains(link));
        if (others || up.getBoundingClientRect().height > 130) break;
        el = up;
      }
      if (!el.dataset.lull) el.dataset.lull = "gone";
    }
  }

  function checkBar() {
    if (site === "instagram" && settings.hideShortVideo) closeReelsGap();
    const found = site === "instagram" ? findInstagramBar() : findYoutubeBar();
    if (bar && bar.element !== found?.element) delete bar.element.dataset.lullBar;
    bar = found?.isClear ? found : null;
    barNote = found ? `${[...found.tabs.keys()]} buttons=${found.buttons ?? 0}` : "none";
    if (bar) bar.element.dataset.lullBar = "1";
    const hidden = settings.hideShortVideo ? ["reels", "shorts"] : [];
    const tabs = bar ? [...bar.tabs.keys()].filter((t) => !hidden.includes(t)) : [];
    const state = { type: "bar", tabs, active: bar ? activeTab(bar.tabs) : "" };
    const key = JSON.stringify(state);
    if (key !== lastBar) { lastBar = key; send(state); }
  }

  globalThis.lullGo = (name) => {
    if (!bar) return false;
    if (activeTab(bar.tabs) === name) scrollTo({ top: 0, behavior: "smooth" });
    else bar.tabs.get(name)?.click();
    return true;
  };

  // --- "Use the app" buttons ---------------------------------------------------------------------
  const NAGS = new Set(["Open App", "Open app", "Open Instagram", "Use the app", "Use App", "Get the app", "Get app", "Open in app"]);
  /** The strip around such a button: text, perhaps a cross to close it, and nothing else to press. */
  function bannerOf(nag) {
    let banner = nag;
    for (let up = nag.parentElement; up && up !== document.body; up = up.parentElement) {
      const others = [...up.querySelectorAll(`a[href], ${BUTTONS}, input`)].filter((o) => !nag.contains(o) && !o.contains(nag));
      const box = up.getBoundingClientRect();
      if (others.length > 1 || others.some((o) => o.textContent.trim().length > 1) || box.height > 160) break;
      // Anything with a second button has to look like a banner at the bottom, not like a toolbar.
      if (others.length && box.height > 0 && box.top < innerHeight / 2) break;
      banner = up;
    }
    return banner;
  }

  function hideNags() {
    for (const el of document.querySelectorAll("a, button, [role=button]")) {
      if (el.textContent.length >= 24 || !NAGS.has(el.textContent.trim())) continue;
      // A pop-up without its button would be an empty box. Those have a cross to close them.
      if (el.closest("[role=dialog]")) continue;
      // Already gone with its banner. A lone button is looked at again: its banner may have grown since.
      if (el.parentElement?.closest('[data-lull="gone"]')) continue;
      const banner = site === "instagram" ? bannerOf(el) : el;
      if (banner.dataset.lull !== "gone") banner.dataset.lull = "gone";
    }
  }

  function setUpPage() {
    // Stops the page from zooming in when a text field gets the focus.
    const meta = document.querySelector('meta[name="viewport"]');
    if (meta && !meta.content.includes("maximum-scale=1,")) {
      meta.content = `${meta.content.replace(/,?\s*(maximum-scale|user-scalable)=[^,]*/g, "")}, maximum-scale=1, user-scalable=no`;
    }
    const page = site === "instagram" && /^\/explore\/?$/.test(location.pathname) ? "explore" : "";
    if ((document.documentElement.dataset.lullPage ?? "") !== page) document.documentElement.dataset.lullPage = page;
  }

  /** The colour along the top edge, which the app continues behind the clock. */
  let lastColor = "";
  function reportColor() {
    for (let el = document.elementFromPoint(innerWidth / 2, 1) ?? document.body; el; el = el.parentElement) {
      const rgba = getComputedStyle(el).backgroundColor.match(/[\d.]+/g)?.map(Number);
      if (!rgba || rgba.length < 3 || (rgba[3] ?? 1) < 0.9) continue;
      const rgb = rgba.slice(0, 3);
      if (String(rgb) !== lastColor) { lastColor = String(rgb); send({ type: "color", rgb }); }
      return;
    }
  }

  // Reading sizes is slow, so this runs a few times a second at most, never on every change.
  let checkTimer = 0;
  let isReady = false;
  function checkSoon() {
    checkTimer ||= setTimeout(() => {
      checkTimer = 0;
      unpinIfLeft();
      setUpPage();
      hideNags();
      checkBar();
      if (document.body) reportColor();
      if (!isReady && (bar || document.readyState === "complete")) {
        isReady = true;
        send({ type: "ready" });
      }
    }, 120);
  }
  document.addEventListener("readystatechange", checkSoon);
  window.addEventListener("popstate", checkSoon);

  // --- Problem report -----------------------------------------------------------------------------
  /** The page's skeleton for fixing filters: no words, names, pictures or addresses in it. */
  globalThis.lullOutline = () => {
    const known = /^(reels?|direct|inbox|t|p|explore|stories|accounts|login|create|shorts|watch|feed|subscriptions|you|library|search|tags|comments)$/;
    const shape = (path) => path.split("/").map((s) => (!s || known.test(s) ? s : "*")).join("/");
    const lines = [`${site} ${shape(location.pathname)} ${innerWidth}x${innerHeight} pin=${!!pin} bar=${barNote} clear=${!!bar}`];
    const walk = (el, depth) => {
      if (lines.length > 1800 || depth > 60) return;
      const box = el.getBoundingClientRect();
      const { overflowY, position, display } = getComputedStyle(el);
      if (display === "none" && !el.dataset.lull) return;
      let line = `${" ".repeat(depth)}${el.localName}`;
      if (el.localName.includes("-") || site === "youtube") line += [...el.classList].slice(0, 3).map((c) => `.${c}`).join("");
      if (el.getAttribute("role")) line += `[${el.getAttribute("role")}]`;
      if (el instanceof HTMLAnchorElement) line += ` href=${shape(new URL(el.href || "/", location.href).pathname)}`;
      line += ` ${Math.round(box.x)},${Math.round(box.y)},${Math.round(box.width)}x${Math.round(box.height)}`;
      if (overflowY === "auto" || overflowY === "scroll") line += ` scroll(${el.scrollHeight})`;
      if (position === "fixed" || position === "sticky") line += ` ${position}`;
      for (const key in el.dataset) if (key.startsWith("lull")) line += ` ${key}=${el.dataset[key]}`;
      lines.push(line);
      if (el.localName !== "svg") for (const child of el.children) walk(child, depth + 1);
    };
    if (document.body) walk(document.body, 0);
    return lines.join("\n");
  };

  // --- Watching the page -----------------------------------------------------------------------
  const dirty = new Set();
  let scheduled = false;
  function sweep() {
    scheduled = false;
    keepStyle();
    for (const post of dirty) if (post.isConnected) inspect(post);
    dirty.clear();
    judge();
    checkSoon();
  }
  function note(node) {
    const el = node instanceof Element ? node : node.parentElement;
    if (!el) return;
    const owner = el.closest(POSTS);
    if (owner) dirty.add(owner);
    if (node instanceof Element) for (const post of node.querySelectorAll(POSTS)) dirty.add(post);
  }
  new MutationObserver((changes) => {
    for (const change of changes) {
      if (change.type === "characterData") note(change.target);
      else for (const node of change.addedNodes) note(node);
    }
    // A microtask runs before the next paint, so labelled posts never flash up.
    if (!scheduled) { scheduled = true; queueMicrotask(sweep); }
  }).observe(document, { childList: true, subtree: true, characterData: true });

  keepStyle();
  if (document.documentElement) note(document.documentElement);
  sweep();
})();
