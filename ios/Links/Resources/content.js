// Runs in Safari. When a link from another app (WhatsApp, Mail…) lands on a video or post, passes it
// on to Lull. Safari asks before it switches apps; the button is there in case that is dismissed.
(() => {
  "use strict";
  const openApp = (url) => { location.href = url; };

  const isLink = location.hostname.endsWith("youtube.com")
    ? /^\/(watch|shorts\/|live\/|playlist|@|channel\/)/.test(location.pathname)
    : /^\/(?:[^/]+\/)?(p|reels?|share|stories)\/./.test(location.pathname);
  if (!isLink || window.top !== window) return;

  const target = `lull://open?url=${encodeURIComponent(location.href)}`;
  // Once per page: whoever comes back to Safari on purpose is left in peace.
  const key = "lull-opened";
  if (sessionStorage.getItem(key) !== location.href) {
    sessionStorage.setItem(key, location.href);
    openApp(target);
  }

  const addButton = () => {
    if (document.getElementById("lull-open")) return;
    const link = document.createElement("a");
    link.id = "lull-open";
    link.href = target;
    link.textContent = "Open in Lull";
    link.style.cssText =
      "position:fixed;z-index:2147483647;left:50%;bottom:calc(env(safe-area-inset-bottom) + 76px);transform:translateX(-50%);" +
      "padding:15px 26px;border-radius:99px;background:#ff8257;color:#09171f;font:600 16px -apple-system,system-ui;" +
      "text-decoration:none;box-shadow:0 6px 24px rgba(0,0,0,.35)";
    document.body.append(link);
  };
  if (document.body) addButton();
  else document.addEventListener("DOMContentLoaded", addButton);
})();
