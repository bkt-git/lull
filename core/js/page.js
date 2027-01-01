// Runs inside the page, before its own scripts. Removes ads, Shorts and AI-labelled posts from the
// data the site downloads, so they are never drawn. Cheap by design: a response is only walked
// when its text contains one of the markers below.
(() => {
  "use strict";
  const { site, settings } = /*CONFIG*/ null;
  if (window.top !== window) return;

  const report = (kind, n) => document.dispatchEvent(new CustomEvent("lull:removed", { detail: `${kind}:${n}` }));

  const YT_AD_FIELDS = ["adPlacements", "playerAds", "adSlots", "adBreakHeartbeatParams"];
  const YT_AD_ITEMS = ["adSlotRenderer", "promotedSparklesWebRenderer", "promotedVideoRenderer", "companionAdRenderer"];
  const YT_SHORT_ITEMS = ["reelShelfRenderer", "shortsLockupViewModel", "reelItemRenderer"];

  const has = (o, keys) => keys.some((k) => o[k] != null);

  /** A shelf with nothing but Shorts would stay behind as an empty gap. */
  const isShortsShelf = (shelf) => Array.isArray(shelf?.contents) && shelf.contents.length > 0 && shelf.contents.every((c) => c && has(c, YT_SHORT_ITEMS));

  /** Why an entry of a list should go, or null to keep it. */
  function reasonToDrop(item) {
    if (!item || typeof item !== "object") return null;
    if (site === "youtube") {
      const inner = item.richItemRenderer?.content ?? item.richSectionRenderer?.content ?? item;
      if (settings.hideAds && (has(inner, YT_AD_ITEMS) || inner.command?.reelWatchEndpoint?.adClientParams?.isAd)) return "ads";
      if (settings.hideShortVideo && (has(inner, YT_SHORT_ITEMS) || isShortsShelf(inner.gridShelfViewModel))) return "shorts";
      return null;
    }
    const node = item.node ?? item;
    if (settings.hideAds && (node.ad != null || node.media?.ad_id != null || node.ad_id != null)) return "ads";
    if (settings.hideSuggested && (node.explore_story != null || node.suggested_users != null)) return "suggested";
    if (settings.hideAi && isAiLabelled(node.media ?? node.explore_story?.media ?? node)) return "ai";
    return null;
  }

  function isAiLabelled(media) {
    const method = media.gen_ai_detection_method?.detection_method;
    return typeof method === "string" && method !== "" && method !== "NONE";
  }

  const MARKERS = site === "youtube"
    ? [...YT_AD_FIELDS, ...YT_AD_ITEMS, ...YT_SHORT_ITEMS]
    : ['"ad"', '"ad_id"', '"ad_media_items"', '"explore_story"', '"suggested_users"', '"gen_ai_detection_method"'];
  const worthWalking = (text) => MARKERS.some((m) => text.includes(m));

  /** Edits `root` in place. Iterative, because these trees can be very deep. */
  function clean(root) {
    if (!root || typeof root !== "object") return root;
    const counts = {};
    const stack = [root];
    while (stack.length) {
      const value = stack.pop();
      if (Array.isArray(value)) {
        let kept = 0;
        for (const item of value) {
          const why = reasonToDrop(item);
          if (why) counts[why] = (counts[why] || 0) + 1;
          else value[kept++] = item;
        }
        if (kept !== value.length) value.length = kept;
      } else if (settings.hideAds) {
        if (site === "youtube") {
          for (const field of YT_AD_FIELDS) {
            if (field in value) {
              if (field === "adPlacements" && value[field]?.length) counts.ads = (counts.ads || 0) + 1;
              delete value[field];
            }
          }
        } else if (value.ad_media_items?.length) {
          counts.ads = (counts.ads || 0) + value.ad_media_items.length;
          value.ad_media_items = [];
        }
      }
      for (const key in value) {
        const child = value[key];
        if (child && typeof child === "object") stack.push(child);
      }
    }
    for (const kind in counts) report(kind, counts[kind]);
    return root;
  }

  /** A site must never break because of us: on any surprise, hand back what it would have got. */
  function safely(value) {
    try { return clean(value); } catch { return value; }
  }

  const parse = JSON.parse;
  JSON.parse = function (text, reviver) {
    const value = parse.call(this, text, reviver);
    return typeof text === "string" && value && typeof value === "object" && worthWalking(text) ? safely(value) : value;
  };

  // response.json() does not go through JSON.parse, so it needs the same treatment.
  const readText = Response.prototype.text;
  Response.prototype.json = async function () {
    return JSON.parse(await readText.call(this));
  };

  if (site === "youtube" && settings.backgroundPlay) keepPlayingInBackground();

  /**
   * iOS stops a video when its app leaves the screen, and YouTube stops it when its page is hidden.
   * The page no longer hears that it is hidden, and a stop that nobody asked for is undone.
   */
  function keepPlayingInBackground() {
    const isHidden = Object.getOwnPropertyDescriptor(Document.prototype, "hidden").get.bind(document);
    Object.defineProperty(document, "hidden", { configurable: true, get: () => false });
    Object.defineProperty(document, "visibilityState", { configurable: true, get: () => "visible" });

    let leftAt = 0;
    for (const type of ["visibilitychange", "webkitvisibilitychange"]) {
      window.addEventListener(type, (e) => {
        e.stopImmediatePropagation();
        if (isHidden()) leftAt = Date.now();
      }, true);
    }

    // YouTube's own pause button and the lock screen both end up in pause(). iOS does not.
    const asked = new WeakSet();
    const pause = HTMLMediaElement.prototype.pause;
    HTMLMediaElement.prototype.pause = function () {
      asked.add(this);
      return pause.call(this);
    };
    let last = null;
    document.addEventListener("play", (e) => {
      asked.delete(e.target);
      last = e.target;
    }, true);
    const resume = (video) => {
      if (video?.isConnected && video.paused && !video.ended && !video.muted && !asked.has(video)) video.play().catch(() => {});
    };
    document.addEventListener("pause", (e) => {
      // Only right after leaving: a later stop is a phone call or the lock screen.
      if (isHidden() && Date.now() - leftAt < 4000) resume(e.target);
    }, true);
    document.addEventListener("lull:keep", () => resume(last));

    // Something for the lock screen to show, if YouTube gives it nothing.
    document.addEventListener("playing", (e) => {
      const session = navigator.mediaSession;
      if (!session || e.target.muted) return;
      setTimeout(() => {
        const id = new URLSearchParams(location.search).get("v");
        if (session.metadata || !id) return;
        session.metadata = new MediaMetadata({
          title: document.title.replace(/ - YouTube$/, ""),
          artist: "YouTube",
          artwork: [{ src: `https://i.ytimg.com/vi/${encodeURIComponent(id)}/hqdefault.jpg`, sizes: "480x360", type: "image/jpeg" }],
        });
      }, 1200);
    }, true);
  }

  if (site === "youtube") {
    // The first video's data is written into the page as a plain variable.
    for (const name of ["ytInitialPlayerResponse", "ytInitialData"]) {
      let current;
      Object.defineProperty(window, name, {
        configurable: true,
        enumerable: true,
        get: () => current,
        set: (value) => { current = value && typeof value === "object" ? safely(value) : value; },
      });
    }
  }
})();
