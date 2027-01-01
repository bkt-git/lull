//! Turns settings and a filter pack into what a web view needs: network rules and two scripts.

use crate::pack::{Block, Pack};
use crate::{Settings, Site};
use serde::Serialize;
use serde_json::{json, Value};

/// Where a script receives its settings.
pub(crate) const CONFIG_MARK: &str = "/*CONFIG*/ null";

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Bundle {
    pub filters_version: u32,
    /// WebKit content-blocker JSON.
    pub rules: String,
    /// Changes with the rules, so the app can reuse WebKit's compiled copy.
    pub rules_id: String,
    /// The same for Android, or nothing when ads are allowed.
    pub block: Option<Block>,
    /// Runs in the page's own world, before anything else: strips data before it is drawn.
    pub page_script: String,
    /// Runs in an isolated world the page cannot see: hides whatever is left.
    pub guard_script: String,
}

pub fn build(site: Site, settings: &Settings, pack: &Pack) -> Bundle {
    let rules = network_rules(settings, pack).to_string();
    Bundle {
        filters_version: pack.version,
        rules_id: format!("lull-{:016x}", fnv1a(rules.as_bytes())),
        rules,
        block: settings.hide_ads.then(|| pack.block.clone()),
        page_script: inject(&pack.page_script, &json!({ "site": site, "settings": settings })),
        guard_script: inject(&pack.guard_script, &json!({ "site": site, "settings": settings, "css": css(site, settings, pack) })),
    }
}

fn inject(script: &str, config: &Value) -> String {
    script.replacen(CONFIG_MARK, &config.to_string(), 1)
}

/// Stable across builds, unlike the standard library's hasher.
fn fnv1a(bytes: &[u8]) -> u64 {
    bytes.iter().fold(0xcbf2_9ce4_8422_2325, |h, b| (h ^ u64::from(*b)).wrapping_mul(0x0100_0000_01b3))
}

fn network_rules(s: &Settings, pack: &Pack) -> Value {
    let block = |filter: String| json!({ "trigger": { "url-filter": filter }, "action": { "type": "block" } });
    if !s.hide_ads {
        // WebKit refuses an empty list.
        return json!([block("^https?://lull\\.invalid/".into())]);
    }
    // WebKit's filters have no "a|b", so everything gets its own rule.
    let hosts = pack.block.hosts.iter().map(|h| format!("^https?://([^/]+\\.)?{}/", h.replace('.', "\\.")));
    let paths = pack.block.youtube_paths.iter().map(|p| format!("^https?://[^/]+\\.youtube\\.com{p}"));
    Value::Array(hosts.chain(paths).map(block).collect())
}

fn css(site: Site, s: &Settings, pack: &Pack) -> String {
    // One rule per selector: a browser drops a whole list if it dislikes a single entry.
    let mut css: String = pack.selectors_for(site, s).iter().map(|sel| format!("{sel}{{display:none!important}}\n")).collect();
    css.push_str(&pack.base_css);
    if s.grayscale {
        css.push_str("html{filter:grayscale(1)!important}\n");
    }
    css
}

#[cfg(test)]
mod tests {
    use super::*;

    fn build(site: Site, settings: &Settings) -> Bundle {
        super::build(site, settings, &Pack::built_in())
    }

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
