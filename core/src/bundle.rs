//! Turns settings into the three things WebKit needs: network rules, a page script and a guard script.

use crate::{Settings, Site};
use serde::Serialize;
use serde_json::{json, Value};

const PAGE_JS: &str = include_str!("../js/page.js");
const GUARD_JS: &str = include_str!("../js/guard.js");

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Bundle {
    /// WebKit content-blocker JSON.
    pub rules: String,
    /// Changes with the rules, so the app can reuse WebKit's compiled copy.
    pub rules_id: String,
    /// Runs in the page's own world, before anything else: strips data before it is drawn.
    pub page_script: String,
    /// Runs in an isolated world the page cannot see: hides whatever is left.
    pub guard_script: String,
}

pub fn build(site: Site, settings: &Settings) -> Bundle {
    let rules = network_rules(settings).to_string();
    Bundle {
        rules_id: format!("lull-{:016x}", fnv1a(rules.as_bytes())),
        rules,
        page_script: inject(PAGE_JS, &json!({ "site": site, "settings": settings })),
        guard_script: inject(GUARD_JS, &json!({ "site": site, "settings": settings, "css": css(site, settings) })),
    }
}

fn inject(script: &str, config: &Value) -> String {
    script.replacen("/*CONFIG*/ null", &config.to_string(), 1)
}

/// Stable across builds, unlike the standard library's hasher.
fn fnv1a(bytes: &[u8]) -> u64 {
    bytes.iter().fold(0xcbf2_9ce4_8422_2325, |h, b| (h ^ u64::from(*b)).wrapping_mul(0x0100_0000_01b3))
}

fn network_rules(s: &Settings) -> Value {
    let mut rules = Vec::new();
    if s.hide_ads {
        // WebKit's filters have no "a|b", so each host gets its own rule.
        for host in ["doubleclick\\.net", "googlesyndication\\.com", "googleadservices\\.com", "google-analytics\\.com", "googletagmanager\\.com"] {
            rules.push(json!({
                "trigger": { "url-filter": format!("^https?://([^/]+\\.)?{host}/") },
                "action": { "type": "block" }
            }));
        }
        for path in ["/pagead/", "/api/stats/ads", "/get_midroll_", "/youtubei/v1/player/ad_break"] {
            rules.push(json!({
                "trigger": { "url-filter": format!("^https?://[^/]+\\.youtube\\.com{path}") },
                "action": { "type": "block" }
            }));
        }
    }
    if rules.is_empty() {
        // WebKit refuses an empty list.
        rules.push(json!({ "trigger": { "url-filter": "^https?://lull\\.invalid/" }, "action": { "type": "block" } }));
    }
    Value::Array(rules)
}

fn selectors(site: Site, s: &Settings) -> Vec<&'static str> {
    let mut out: Vec<&'static str> = Vec::new();
    let mut add = |on: bool, list: &[&'static str]| {
        if on {
            out.extend_from_slice(list);
        }
    };
    match site {
        Site::Instagram => {
            add(s.hide_short_video, &["a[href=\"/reels/\"]", "a[href^=\"/reels/?\"]"]);
            add(s.hide_ads, &["article:has(a[href^=\"https://www.facebook.com/ads/\"])"]);
            add(s.hide_stories, &["[data-pagelet=\"story_tray\"]", "a[href^=\"/stories/\"]"]);
            add(s.hide_comments, &["a[href$=\"/comments/\"]"]);
        }
        Site::Youtube => {
            add(s.hide_short_video, &[
                "ytm-pivot-bar-item-renderer:has(.pivot-shorts)",
                "ytm-pivot-bar-item-renderer:has(a[href^=\"/shorts\"])",
                "ytm-reel-shelf-renderer",
                "ytm-shorts-lockup-view-model",
                "ytm-shorts-lockup-view-model-v2",
                "ytm-rich-section-renderer:has(ytm-shorts-lockup-view-model)",
                "ytm-rich-section-renderer:has(ytm-shorts-lockup-view-model-v2)",
                "grid-shelf-view-model:has(a[href^=\"/shorts/\"])",
                "ytm-rich-item-renderer:has(a[href^=\"/shorts/\"])",
                "ytm-video-with-context-renderer:has(a[href^=\"/shorts/\"])",
                "ytm-compact-video-renderer:has(a[href^=\"/shorts/\"])",
                "yt-tab-shape[tab-title=\"Shorts\"]",
            ]);
            add(s.hide_ads, &[
                "ad-slot-renderer",
                "ytm-rich-item-renderer:has(> ad-slot-renderer)",
                "ytm-companion-slot",
                "ytm-companion-ad-renderer",
                "ytm-promoted-sparkles-web-renderer",
                "ytm-promoted-video-renderer",
                "ytm-mealbar.mealbar-promo-renderer",
                "ytm-merch-shelf-renderer",
                ".ytp-ad-overlay-container",
            ]);
            add(s.hide_comments, &[
                "ytm-comments-entry-point-header-renderer",
                "ytm-comments-entry-point-teaser-renderer",
                "ytm-item-section-renderer[section-identifier=\"comments-entry-point\"]",
            ]);
            add(s.hide_related, &[
                "ytm-item-section-renderer[section-identifier=\"related-items\"]",
                "ytm-watch-next-secondary-results-renderer",
                ".ytp-endscreen-content",
                ".ytp-ce-element",
            ]);
        }
    }
    out
}

/// Takes away the habits of a web page: tap flashes, text selection, link menus, jumpy controls.
const APP_FEEL: &str = "\
*{-webkit-tap-highlight-color:transparent!important}
html{-webkit-text-size-adjust:100%!important}
body{-webkit-touch-callout:none!important;-webkit-user-select:none!important;user-select:none!important}
input,textarea,[contenteditable]{-webkit-user-select:text!important;user-select:text!important}
a,button,[role=button]{touch-action:manipulation}
img{-webkit-user-drag:none}
[data-lull-bar],[data-lull-bar] *{visibility:hidden!important;pointer-events:none!important}
[data-lull-pin]{overflow-y:hidden!important;overscroll-behavior:none!important}
";

fn css(site: Site, s: &Settings) -> String {
    // One rule per selector: a browser drops a whole list if it dislikes a single entry.
    let mut css: String = selectors(site, s).iter().map(|sel| format!("{sel}{{display:none!important}}\n")).collect();
    css.push_str(APP_FEEL);
    if site == Site::Instagram && s.hide_explore {
        // Invisible but still there: an empty page would make Instagram load the grid for ever.
        css.push_str(
            "html[data-lull-page=\"explore\"] main :is(a[href*=\"/p/\"],a[href*=\"/reel/\"]){visibility:hidden!important;pointer-events:none!important}\n",
        );
    }
    css.push_str("[data-lull=\"gone\"]{display:none!important}\n");
    css.push_str("[data-lull=\"ai\"]>*{display:none!important}\n");
    css.push_str(
        "[data-lull=\"ai\"]::before{content:\"Looks AI-made \\00b7  tap to show\";display:block;padding:14px 16px;\
         font:500 13px -apple-system,system-ui,sans-serif;opacity:.55;text-align:center;cursor:pointer}\n",
    );
    if s.grayscale {
        css.push_str("html{filter:grayscale(1)!important}\n");
    }
    css
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn scripts_receive_their_config() {
        for site in [Site::Instagram, Site::Youtube] {
            let b = build(site, &Settings::default());
            for script in [&b.page_script, &b.guard_script] {
                assert!(!script.contains("/*CONFIG*/"));
                assert!(script.contains("\"hideAds\":true"));
            }
        }
    }

    #[test]
    fn rules_are_valid_for_webkit() {
        for hide_ads in [true, false] {
            let rules: Value = serde_json::from_str(&build(Site::Youtube, &Settings { hide_ads, ..Default::default() }).rules).unwrap();
            let rules = rules.as_array().unwrap();
            assert!(!rules.is_empty());
            for r in rules {
                let filter = r["trigger"]["url-filter"].as_str().unwrap();
                assert!(filter.is_ascii() && !filter.contains('|') && !filter.contains('{'), "{filter}");
            }
        }
    }

    #[test]
    fn rules_id_follows_the_rules() {
        let on = build(Site::Youtube, &Settings::default()).rules_id;
        assert_eq!(on, build(Site::Instagram, &Settings::default()).rules_id);
        assert_ne!(on, build(Site::Youtube, &Settings { hide_ads: false, ..Default::default() }).rules_id);
    }
}
