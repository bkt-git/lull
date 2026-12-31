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
  const page = await (await browser.newContext()).newPage();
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
    window.webkit = { messageHandlers: { lull: { postMessage: async (m) => { sent.push(m); return m.type === "score" ? m.texts.map((t) => t.includes("#aiart")) : null; } } } };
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
  const feed = { contents: [video, { richItemRenderer: { content: { adSlotRenderer: {} } } }, { richSectionRenderer: { content: { reelShelfRenderer: {} } } }, video] };
  const { page } = await open("youtube", "https://m.youtube.com/", "", { api: { "/youtubei/v1/browse": feed } });
  const read = () => page.evaluate(async () => (await fetch("/youtubei/v1/browse")).json());
  assert.deepEqual(await read(), { contents: [video, video] });
  await page.waitForFunction(() => sent.some((m) => m.type === "removed"));
  assert.deepEqual(await page.evaluate(() => sent.find((m) => m.type === "removed").counts), { ads: 1, shorts: 1 });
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

test("Instagram: the second reel is stopped", async () => {
  const { page } = await open("instagram", "https://www.instagram.com/reel/A/", `<style>body{margin:0}video{display:block;height:100vh}</style><video id=a></video><video id=b></video>`);
  const log = await page.evaluate(async () => {
    const [a, b] = document.querySelectorAll("video");
    const paused = [];
    a.pause = () => paused.push("a"); b.pause = () => paused.push("b");
    a.dispatchEvent(new Event("play")); a.dispatchEvent(new Event("play"));
    b.scrollIntoView();
    b.dispatchEvent(new Event("play"));
    return { paused, ends: sent.filter((m) => m.type === "reelEnd").length };
  });
  assert.deepEqual(log, { paused: ["b"], ends: 1 });
  // Coming back to the same reel later draws a new player, which has to work.
  const again = await page.evaluate(() => {
    document.querySelectorAll("video").forEach((v) => v.remove());
    const v = document.body.appendChild(document.createElement("video"));
    let paused = false;
    v.pause = () => { paused = true; };
    v.dispatchEvent(new Event("play"));
    return paused;
  });
  assert.equal(again, false);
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
