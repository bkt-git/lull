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
  // Instagram can swap in the next reel without changing the address, so watch playback as well.
  const REEL = /^\/(?:[^/]+\/)?reels?\/([\w-]+)/;
  let reel = { id: null, video: null };
  if (site === "instagram" && settings.hideShortVideo) {
    document.addEventListener("play", (e) => {
      const id = location.pathname.match(REEL)?.[1] ?? null;
      if (id !== reel.id || !reel.video?.isConnected) reel = { id, video: null };
      if (!id || !(e.target instanceof HTMLVideoElement)) return;
      const box = e.target.getBoundingClientRect();
      const middle = box.top + box.height / 2;
      const onScreen = middle > 0 && middle < innerHeight;
      if (!reel.video && onScreen) reel.video = e.target;
      else if (e.target !== reel.video) {
        e.target.pause();
        if (onScreen) send({ type: "reelEnd" });
      }
    }, true);
  }

  // --- Watching the page -----------------------------------------------------------------------
  const dirty = new Set();
  let scheduled = false;
  function sweep() {
    scheduled = false;
    keepStyle();
    for (const post of dirty) if (post.isConnected) inspect(post);
    dirty.clear();
    judge();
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
