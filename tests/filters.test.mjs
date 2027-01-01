// Runs the real bundles, as Rust produces them, against mock pages shaped like the two sites.
import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { createRequire } from "node:module";

const playwright = createRequire(import.meta.url)("playwright");
const engine = playwright[process.env.BROWSER || "chromium"];
const core = new URL("../core", import.meta.url).pathname;
const bundle = (site, settings = {}) =>
  JSON.parse(execFileSync("cargo", ["run", "-q", "--example", "bundle", "--", site, JSON.stringify(settings)], { cwd: core, encoding: "utf8" }));

let browser;
before(async () => { browser = await engine.launch(); });
after(() => browser.close());

async function open(site, url, html, { settings, api = {} } = {}) {
  const page = await (await browser.newContext({ viewport: { width: 390, height: 780 } })).newPage();
  const errors = [];
  page.on("pageerror", (e) => errors.push(e.message));
  await page.route("**/*", (r) => {
    const path = new URL(r.request().url()).pathname;
    return path in api
      ? r.fulfill({ contentType: "application/json", body: JSON.stringify(api[path]) })
      : r.fulfill({ contentType: "text/html", body: `<!doctype html><body>${html}` });
  });
  const b = bundle(site, settings);
  await page.addInitScript(() => {
    window.sent = [];
    // Stands in for the app. Rust's own judgement is covered by the Rust tests.
    window.webkit = { messageHandlers: { lull: { postMessage: async (m) => { sent.push(m); return m.type === "score" ? m.texts.map((t) => t.includes("#aiart")) : m.type === "segments" ? [{ start: 10, end: 40, kind: "sponsor" }] : null; } } } };
  });
  await page.addInitScript(b.pageScript);
  await page.addInitScript(b.guardScript);
  await page.goto(url);
  return { page, errors, visible: (sel) => page.locator(sel).evaluateAll((els) => els.filter((e) => e.checkVisibility()).map((e) => e.id)) };
}

const player = () => ({ adPlacements: [{ x: 1 }], playerAds: [1], adSlots: [1], videoDetails: { title: "Keep" }, streamingData: { formats: [1, 2] } });

test("YouTube: ads leave the player data however it arrives", async () => {
  const { page, errors } = await open("youtube", "https://m.youtube.com/watch?v=1", `<script>var ytInitialPlayerResponse = ${JSON.stringify(player())};</script>`, { api: { "/youtubei/v1/player": player() } });
  const got = await page.evaluate(async () => [
    ytInitialPlayerResponse,
    await (await fetch("/youtubei/v1/player")).json(),
    JSON.parse(await (await fetch("/youtubei/v1/player")).text()),
  ]);
  for (const p of got) assert.deepEqual(p, { videoDetails: { title: "Keep" }, streamingData: { formats: [1, 2] } });
  assert.deepEqual(errors, []);
});

test("YouTube: feed data loses ads and Shorts, keeps videos", async () => {
  const video = { richItemRenderer: { content: { videoWithContextRenderer: { id: "v" } } } };
  const feed = { contents: [video, { richItemRenderer: { content: { adSlotRenderer: {} } } }, { richSectionRenderer: { content: { reelShelfRenderer: {} } } }, { gridShelfViewModel: { contents: [{ shortsLockupViewModel: {} }] } }, video] };
  const { page } = await open("youtube", "https://m.youtube.com/", "", { api: { "/youtubei/v1/browse": feed } });
  const read = () => page.evaluate(async () => (await fetch("/youtubei/v1/browse")).json());
  assert.deepEqual(await read(), { contents: [video, video] });
  await page.waitForFunction(() => sent.some((m) => m.type === "removed"));
  assert.deepEqual(await page.evaluate(() => sent.find((m) => m.type === "removed").counts), { ads: 1, shorts: 2 });
});

test("YouTube: everything stays when the filters are off", async () => {
  const off = { hideAds: false, hideShortVideo: false, hideAi: false };
  const { page, visible } = await open("youtube", "https://m.youtube.com/", `<ytm-reel-shelf-renderer id=r>r</ytm-reel-shelf-renderer>`, { settings: off, api: { "/p": player() } });
  assert.deepEqual(await page.evaluate(async () => (await fetch("/p")).json()), player());
  assert.deepEqual(await visible("[id]"), ["r"]);
});

test("YouTube: Shorts disappear from the page, and AI titles collapse until tapped", async () => {
  const { page, visible } = await open("youtube", "https://m.youtube.com/", `
    <ytm-pivot-bar-item-renderer id=home>Home</ytm-pivot-bar-item-renderer>
    <ytm-pivot-bar-item-renderer id=shorts><div class=pivot-shorts>Shorts</div></ytm-pivot-bar-item-renderer>
    <ytm-video-with-context-renderer id=short><a href="/shorts/x"><h3>s</h3></a></ytm-video-with-context-renderer>
    <ytm-video-with-context-renderer id=good><h3 id=goodT>Cooking dal</h3></ytm-video-with-context-renderer>
    <ytm-video-with-context-renderer id=ai><h3 id=aiT>City #aiart</h3></ytm-video-with-context-renderer>`);
  await page.waitForSelector('#ai[data-lull="ai"]');
  assert.deepEqual(await visible("ytm-pivot-bar-item-renderer, ytm-video-with-context-renderer, h3"), ["home", "good", "goodT", "ai"]);
  await page.click("#ai");
  assert.ok((await visible("h3")).includes("aiT"));
  // A reused element is judged again.
  await page.evaluate(() => { document.querySelector("#goodT").firstChild.data = "Dragons #aiart"; });
  await page.waitForSelector('#good[data-lull="ai"]');
  await page.evaluate(() => { document.querySelector("#goodT").firstChild.data = "Cricket highlights"; });
  await page.waitForSelector("#goodT");
});

// --- Watching -----------------------------------------------------------------------------------

const PLAYER = `<style>body{margin:0}</style><ytm-mobile-topbar-renderer style="position:fixed;top:0;height:48px;width:100%">top</ytm-mobile-topbar-renderer>
  <div class=player-container style="position:fixed;top:48px;width:100%;height:220px"><div><div id=movie_player style="height:220px;border-radius:9px"><div style="position:relative"><video style="position:absolute;width:300px;height:200px;left:45px"></video></div><button class=ytp-unmute onclick="window.unmuted=(window.unmuted||0)+1">unmute</button></div></div></div><p style="height:3000px">comments</p>`;
const WATCH = "https://m.youtube.com/watch?v=abcdefghijk";

test("YouTube: turned sideways, the video fills the screen, and back again", async () => {
  const { page, errors } = await open("youtube", WATCH, PLAYER);
  const box = () => page.evaluate(() => { const r = document.querySelector("video").getBoundingClientRect(); return [r.x, r.y, r.width, r.height].map(Math.round); });
  const before = await box();
  await page.setViewportSize({ width: 844, height: 390 });
  await page.waitForFunction(() => sent.some((m) => m.type === "full" && m.on), null, { timeout: 5000 });
  assert.deepEqual(await box(), [0, 0, 844, 390]);
  // Nothing of the page shows at any edge.
  assert.ok(await page.evaluate(() => [[2, 2], [840, 2], [2, 386], [840, 386], [400, 20]].every(([x, y]) => document.elementFromPoint(x, y).closest("[data-lull-stage]"))));
  await page.setViewportSize({ width: 390, height: 780 });
  await page.waitForFunction(() => sent.at(-1).type === "full" && !sent.at(-1).on, null, { timeout: 5000 });
  assert.deepEqual(await box(), before);
  assert.deepEqual(errors, []);
});

test("YouTube: a turn is noticed even when the new size comes late", async () => {
  const { page } = await open("youtube", WATCH, PLAYER);
  await page.evaluate(() => {
    const late = performance.now() + 700;
    for (const [name, old, real] of [["innerWidth", innerWidth, () => document.documentElement.clientWidth], ["innerHeight", innerHeight, () => document.documentElement.clientHeight]]) {
      Object.defineProperty(window, name, { configurable: true, get: () => (performance.now() < late ? old : real()) });
    }
  });
  await page.setViewportSize({ width: 844, height: 390 });
  await page.waitForFunction(() => sent.some((m) => m.type === "full" && m.on), null, { timeout: 4000 });
});

test("YouTube: sound comes on once, and sponsors are skipped once", async () => {
  const { page } = await open("youtube", WATCH, PLAYER);
  await page.waitForFunction(() => window.unmuted, null, { timeout: 5000 });
  assert.deepEqual(await page.evaluate(() => sent.find((m) => m.type === "segments")), { type: "segments", video: "abcdefghijk" });
  const at = (t) => page.evaluate((t) => {
    const v = document.querySelector("video");
    let now = t;
    Object.defineProperty(v, "currentTime", { configurable: true, get: () => now, set: (x) => { now = x; } });
    v.dispatchEvent(new Event("timeupdate"));
    return now;
  }, t);
  assert.equal(await at(5), 5);
  assert.equal(await at(12), 40);
  assert.equal(await at(15), 15, "going back shows it");
  assert.equal(await at(39.8), 39.8);
  assert.deepEqual(await page.evaluate(() => sent.filter((m) => m.type === "skipped")), [{ type: "skipped", kind: "sponsor", seconds: 28 }]);
  assert.equal(await page.evaluate(() => unmuted), 1);
});

test("YouTube: a video carries on in the background unless somebody paused it", async () => {
  const { page } = await open("youtube", WATCH, PLAYER);
  const result = await page.evaluate(() => {
    const v = document.querySelector("video");
    let plays = 0, paused = false;
    v.play = async () => { plays++; paused = false; };
    Object.defineProperty(v, "paused", { get: () => paused });
    const leave = () => document.dispatchEvent(new Event("lull:keep"));
    const log = [document.hidden, document.visibilityState];
    let heard = 0;
    document.addEventListener("visibilitychange", () => heard++);
    document.dispatchEvent(new Event("visibilitychange"));
    log.push(heard);
    v.dispatchEvent(new Event("play")); leave(); log.push(plays); // still playing: nothing to do
    paused = true; leave(); log.push(plays); // stopped by iOS
    v.dispatchEvent(new Event("play")); v.pause(); paused = true; leave(); log.push(plays); // stopped by a person
    return log;
  });
  assert.deepEqual(result, [false, "visible", 0, 0, 1, 1]);
});

test("Android: questions and answers travel as text", async () => {
  const page = await (await browser.newContext()).newPage();
  await page.route("**/*", (r) => r.fulfill({ contentType: "text/html", body: `<!doctype html><body><ytm-video-with-context-renderer id=ai><h3>City #aiart</h3></ytm-video-with-context-renderer>` }));
  await page.addInitScript(() => {
    window.sent = [];
    window.lullApp = { postMessage(text) {
      const m = JSON.parse(text);
      sent.push(m);
      if (m.type === "score") setTimeout(() => this.onmessage({ data: JSON.stringify({ id: m.id, reply: [true] }) }));
    } };
  });
  const b = bundle("youtube");
  await page.addInitScript(b.pageScript);
  await page.addInitScript(b.guardScript);
  await page.goto("https://m.youtube.com/");
  await page.waitForFunction(() => document.querySelector("#ai").dataset.lull === "ai", null, { timeout: 5000 });
});

test("YouTube: with background play off, the page is told the truth", async () => {
  const { page } = await open("youtube", WATCH, PLAYER, { settings: { backgroundPlay: false } });
  assert.equal(await page.evaluate(() => { let heard = 0; document.addEventListener("visibilitychange", () => heard++); document.dispatchEvent(new Event("visibilitychange")); return heard; }), 1);
});

const post = (id, header, caption = "hello there") => `<article id=${id}><header><div><span>${header}</span></div></header><img><h1>${caption}</h1></article>`;

test("Instagram: labelled ads, suggestions and AI posts go; friends stay", async () => {
  const { page, errors, visible } = await open("instagram", "https://www.instagram.com/", `
    <a id=reels href="/reels/">R</a><a id=dm href="/direct/inbox/">D</a>
    ${post("friend", "asha")}${post("ad", "Sponsored")}${post("sug", "Suggested for you")}${post("ailabel", "AI info")}
    ${post("caption", "ravi", "Sponsored by my mum's cooking")}`);
  assert.deepEqual(await visible("article, a"), ["dm", "friend", "caption"]);
  assert.deepEqual(errors, []);
});

test("Instagram: a profile you opened is left alone", async () => {
  const { visible } = await open("instagram", "https://www.instagram.com/someone/", post("p", "AI info", "#aiart"));
  assert.deepEqual(await visible("article"), ["p"]);
});

test("Instagram: feed data loses ads, suggestions and AI-detected media", async () => {
  const node = (extra) => ({ node: { ad: null, explore_story: null, suggested_users: null, media: { id: 1, gen_ai_detection_method: { detection_method: "NONE" } }, ...extra } });
  const page_info = { has_next_page: true, end_cursor: "c" };
  const feed = { data: { feed: { edges: [node(), node({ ad: { id: 2 } }), node({ media: null, explore_story: {} }), node({ media: { id: 3, gen_ai_detection_method: { detection_method: "C2PA_METADATA" } } })], page_info }, xdt_injected_story_units: { ad_media_items: [1, 2] } } };
  const { page } = await open("instagram", "https://www.instagram.com/", "", { api: { "/graphql/query": feed } });
  // Instagram uses XMLHttpRequest and JSON.parse.
  const got = await page.evaluate(() => new Promise((done) => {
    const x = new XMLHttpRequest();
    x.onload = () => done(JSON.parse(x.responseText));
    x.open("GET", "/graphql/query"); x.send();
  }));
  assert.deepEqual(got, { data: { feed: { edges: [node()], page_info }, xdt_injected_story_units: { ad_media_items: [] } } });
});

const REELS = (inner) => `<style>body{margin:0}.pager{height:100vh;overflow-y:auto;scroll-snap-type:y mandatory}.slide{height:100vh}video{display:block;width:100%;height:90vh}.comments{height:60px;overflow-y:auto}</style>${inner}`;
const SLIDES = `<div class=pager><div class=slide><video id=a></video><div class=comments id=c><p style="height:500px">c</p></div></div><div class=slide><video id=b></video></div></div>`;

/** Swipes on `sel` and says whether the page was allowed to move. */
const swipe = (page, sel, dx, dy) => page.evaluate(([sel, dx, dy]) => {
  const el = document.querySelector(sel);
  const fire = (type, x, y) => {
    const e = new Event(type, { bubbles: true, cancelable: true });
    Object.defineProperty(e, "touches", { value: [{ clientX: x, clientY: y }] });
    el.dispatchEvent(e);
    return !e.defaultPrevented;
  };
  fire("touchstart", 200, 500);
  fire("touchmove", 200 + dx / 4, 500 + dy / 4);
  return fire("touchmove", 200 + dx, 500 + dy);
}, [sel, dx, dy]);
const play = (page, sel) => page.evaluate((sel) => {
  const v = document.querySelector(sel);
  let paused = false;
  v.pause = () => { paused = true; };
  v.dispatchEvent(new Event("play"));
  return paused;
}, sel);

for (const [name, path, wrap] of [
  ["on its own page", "/reels/A/", (s) => s],
  ["in a viewer over a chat", "/direct/t/1/", (s) => `<div style="position:fixed;inset:0">${s}</div>`],
]) {
  test(`Instagram: a reel ${name} plays, but there is no next one`, async () => {
    const { page, errors } = await open("instagram", `https://www.instagram.com${path}`, REELS(wrap(SLIDES)));
    assert.equal(await play(page, "#a"), false);
    assert.equal(await page.evaluate(() => getComputedStyle(document.querySelector(".pager")).overflowY), "hidden");
    assert.equal(await swipe(page, "#a", 0, -200), false, "swiping up is held");
    assert.equal(await swipe(page, "#a", -200, 0), true, "swiping sideways still works");
    assert.equal(await swipe(page, "#c", 0, -200), true, "comments still scroll");
    assert.equal(await page.evaluate(() => sent.filter((m) => m.type === "reelEdge").length), 1);
    // Even if the site moves on by itself, with the first player thrown away.
    await page.evaluate(() => { document.querySelector("#a").remove(); document.querySelector(".pager").scrollTop = innerHeight; });
    assert.equal(await play(page, "#b"), true);
    assert.equal(await page.evaluate(() => sent.filter((m) => m.type === "reelEnd").length), 1);
    assert.deepEqual(errors, []);
  });
}

test("Instagram: a redrawn player of the same reel keeps playing", async () => {
  const { page } = await open("instagram", "https://www.instagram.com/reel/A/", REELS(SLIDES));
  await play(page, "#a");
  await page.evaluate(() => { document.querySelector("#a").outerHTML = "<video id=a2></video>"; });
  assert.equal(await play(page, "#a2"), false);
});

test("Instagram: chats and the home feed scroll freely", async () => {
  const bubble = `<div class=pager><div style="height:3000px"><video id=a style="width:200px;height:300px"></video></div></div>`;
  for (const [path, html] of [["/direct/t/1/", bubble], ["/", `<article>${SLIDES}</article>`]]) {
    const { page } = await open("instagram", `https://www.instagram.com${path}`, REELS(html));
    assert.equal(await play(page, "#a"), false);
    assert.equal(await swipe(page, "#a", 0, -200), true, path);
  }
});

test("Instagram: leaving the viewer lets the chat scroll again", async () => {
  const { page } = await open("instagram", "https://www.instagram.com/direct/t/1/", REELS(`<div id=chat>chat</div><div id=viewer style="position:fixed;inset:0">${SLIDES}</div>`));
  await play(page, "#a");
  await page.evaluate(() => document.querySelector("#viewer").remove());
  assert.equal(await swipe(page, "#chat", 0, -200), true);
});

const lastBar = (page) => page.evaluate(() => sent.filter((m) => m.type === "bar").at(-1));

// Copied from the structure of the real page: nested strips, empty helpers, a hidden button.
const instagramBar = (hrefs) => `<div id=outer style="position:fixed;bottom:0;left:0;right:0;height:113px"><div style="height:45px"><div style="position:fixed;bottom:34px;left:0;right:0;height:44px"><div style="display:flex">${hrefs.map((href) => `<div class=slot style="flex:1;height:44px"><a role=link href="${href}" onclick="event.preventDefault();window.went='${href}'"><div style="height:44px;width:24px">x</div></a><div></div></div>`).join("")}<div style="display:none"><button>1</button><button>2</button></div></div></div></div></div>`;
for (const [name, hrefs, tabs] of [
  ["signed in", ["/", "/explore/", "/reels/", "/direct/inbox/", "/asha/"], ["home", "search", "messages", "profile"]],
  ["signed out", ["/", "/_u/direct/", "/reels/", "/explore/", "/accounts/login/"], ["home", "messages", "search", "profile"]],
]) {
  test(`Instagram: the app takes over the bottom bar, ${name}`, async () => {
    const { page, errors } = await open("instagram", "https://www.instagram.com/", `<a href="/">logo</a>${instagramBar(hrefs)}`);
    await page.waitForFunction(() => sent.some((m) => m.type === "bar" && m.tabs.length), null, { timeout: 5000 });
    assert.deepEqual(await lastBar(page), { type: "bar", tabs, active: "home" });
    assert.equal(await page.evaluate(() => getComputedStyle(document.querySelector("#outer")).visibility), "hidden");
    // The Reels slot is gone, not just empty.
    assert.equal(await page.evaluate(() => [...document.querySelectorAll(".slot")].filter((e) => e.offsetWidth > 0).length), 4);
    assert.match(await page.evaluate(() => { lullGo("messages"); return went; }), /direct/);
    assert.ok(await page.evaluate(() => sent.some((m) => m.type === "ready")));
    assert.deepEqual(errors, []);
  });
}

test("Instagram: the open-the-app banner goes completely, also when its cross comes late", async () => {
  const { page } = await open("instagram", "https://www.instagram.com/", `
    <div id=header style="position:fixed;top:0;left:0;right:0;height:44px"><a href="/create/">+</a></div>
    <article id=post>post</article>
    <div id=banner style="position:fixed;bottom:84px;left:0;right:0;padding:8px;background:#0c1014"><div><span>Instagram is better in the app</span><button>Open Instagram</button></div></div>
    ${instagramBar(["/", "/explore/", "/reels/", "/direct/inbox/", "/asha/"])}`);
  const shown = () => page.evaluate(() => ["header", "post", "banner"].filter((id) => document.getElementById(id).checkVisibility()));
  await page.waitForFunction(() => sent.some((m) => m.type === "bar" && m.tabs.length), null, { timeout: 5000 });
  assert.deepEqual(await shown(), ["header", "post"]);

  // The site draws a fresh one, its cross last.
  await page.evaluate(() => {
    const b = document.querySelector("#banner");
    delete b.dataset.lull;
    b.innerHTML = "<div><button>Use the app</button></div>";
  });
  await page.waitForTimeout(250);
  await page.evaluate(() => {
    const b = document.querySelector("#banner");
    delete b.dataset.lull;
    b.querySelector("button").dataset.lull = "gone";
    b.insertAdjacentHTML("beforeend", "<div role=button style='position:absolute;right:8px;top:12px'><svg width=16 height=16></svg></div>");
  });
  await page.waitForTimeout(250);
  assert.deepEqual(await shown(), ["header", "post"]);
  assert.equal((await lastBar(page)).tabs.length, 4);
});

test("Instagram: hiding the button on the sign-in page leaves the rest", async () => {
  const { page } = await open("instagram", "https://www.instagram.com/", `<main><p id=text>Share everyday moments</p><div><button>Open Instagram</button></div><div><a id=login href="/accounts/login/">Log in</a> or <a id=signup href="/accounts/signup/">sign up</a></div></main>`);
  await page.waitForFunction(() => sent.some((m) => m.type === "ready"), null, { timeout: 5000 });
  assert.equal(await page.evaluate(() => ["text", "login", "signup"].every((id) => document.getElementById(id).checkVisibility())), true);
  assert.equal(await page.locator("button").isVisible(), false);
});

test("the app hears the page's top colour, and pop-ups keep their button", async () => {
  const { page } = await open("instagram", "https://www.instagram.com/", `<style>html{background:rgb(12,16,20)}</style><div role=dialog><button>Open Instagram</button></div>`);
  await page.waitForFunction(() => sent.some((m) => m.type === "color"), null, { timeout: 5000 });
  assert.deepEqual(await page.evaluate(() => sent.filter((m) => m.type === "color").at(-1).rgb), [12, 16, 20]);
  assert.ok(await page.locator("button").isVisible());
});

test("a bar that can't be understood stays with the site", async () => {
  const { page } = await open("youtube", "https://m.youtube.com/", `<ytm-pivot-bar-renderer id=bar style="display:block"><ytm-pivot-bar-item-renderer><a class=pivot-w2w>H</a></ytm-pivot-bar-item-renderer><ytm-pivot-bar-item-renderer><a class=pivot-new>?</a></ytm-pivot-bar-item-renderer></ytm-pivot-bar-renderer>`);
  await page.waitForFunction(() => sent.some((m) => m.type === "ready"));
  assert.deepEqual((await lastBar(page)).tabs, []);
  assert.equal(await page.evaluate(() => getComputedStyle(document.querySelector("#bar")).visibility), "visible");
});

test("YouTube: the app takes over the bottom bar", async () => {
  const { page } = await open("youtube", "https://m.youtube.com/feed/subscriptions", `<ytm-mobile-topbar-renderer><a>Open App</a></ytm-mobile-topbar-renderer><ytm-pivot-bar-renderer style="display:block">${["w2w", "shorts", "subs", "library"].map((c) => `<ytm-pivot-bar-item-renderer><div role=tab class=pivot-${c}>${c}</div></ytm-pivot-bar-item-renderer>`).join("")}</ytm-pivot-bar-renderer>`);
  await page.waitForFunction(() => sent.some((m) => m.type === "bar"));
  assert.deepEqual(await lastBar(page), { type: "bar", tabs: ["home", "subscriptions", "you"], active: "subscriptions" });
  assert.equal(await page.evaluate(() => document.querySelector("a").checkVisibility()), false);
});

test("the problem report holds no words, names or addresses", async () => {
  const { page } = await open("instagram", "https://www.instagram.com/direct/t/998877/", `<div role=main aria-label="Asha"><a href="/asha_secret/">Asha</a><p id=secretid class=secretclass>private message</p><img src="/x.jpg" alt="Asha at home"></div>`);
  const text = await page.evaluate(() => lullOutline());
  assert.match(text, /div\[main\]/);
  assert.doesNotMatch(text, /asha|private|secret|998877|jpg/i);
});

test("Safari hands links to the app, once, and leaves other pages alone", async () => {
  const { readFileSync } = await import("node:fs");
  const script = readFileSync(new URL("../ios/Links/Resources/content.js", import.meta.url), "utf8");
  const run = async (url) => {
    const page = await (await browser.newContext()).newPage();
    await page.route("**/*", (r) => r.fulfill({ contentType: "text/html", body: "<body>hi" }));
    await page.goto(url);
    const source = script.replace("(url) => { location.href = url; }", "(url) => { (window.opened ??= []).push(url); }");
    assert.notEqual(source, script);
    await page.evaluate(source);
    await page.evaluate(source);
    return { opened: await page.evaluate(() => window.opened ?? []), button: await page.locator("#lull-open").count() };
  };
  const watch = "https://m.youtube.com/watch?v=abc&t=4";
  assert.deepEqual(await run(watch), { opened: [`lull://open?url=${encodeURIComponent(watch)}`], button: 1 });
  assert.equal((await run("https://www.instagram.com/reel/A/")).opened.length, 1);
  for (const u of ["https://m.youtube.com/", "https://www.instagram.com/accounts/login/", "https://www.instagram.com/"]) assert.deepEqual(await run(u), { opened: [], button: 0 }, u);
});

test("the filters stay fast on a long page", async () => {
  const { page } = await open("instagram", "https://www.instagram.com/", "<main></main>");
  const html = post("x", "someone").repeat(2000).replaceAll("id=x", "");
  const ms = await page.evaluate(async (h) => {
    const t = performance.now();
    document.querySelector("main").innerHTML = h;
    await new Promise((r) => setTimeout(r));
    return performance.now() - t;
  }, html);
  console.log(`# 2000 posts inserted and checked in ${ms.toFixed(0)} ms`);
  assert.ok(ms < 1000, `${ms} ms`);
});
