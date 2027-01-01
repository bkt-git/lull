//! The filters themselves: scripts, styles and block lists. One set is built into the app, and a newer
//! one can be downloaded, so a change on Instagram or YouTube doesn't need a new app.

use crate::{Settings, Site};
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

/// Goes up when an old app could not use a new pack.
pub const FORMAT: u32 = 1;

type Selectors = BTreeMap<String, Vec<String>>;

#[derive(Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Pack {
    pub format: u32,
    pub version: u32,
    pub page_script: String,
    pub guard_script: String,
    pub base_css: String,
    pub selectors: BTreeMap<String, Selectors>,
    pub block: Block,
}

#[derive(Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Block {
    pub hosts: Vec<String>,
    pub youtube_paths: Vec<String>,
}

impl Pack {
    pub fn built_in() -> Self {
        Self {
            format: FORMAT,
            version: option_env!("LULL_FILTERS_VERSION").and_then(|v| v.parse().ok()).unwrap_or(0),
            page_script: include_str!("../js/page.js").into(),
            guard_script: include_str!("../js/guard.js").into(),
            base_css: include_str!("../js/base.css").into(),
            selectors: serde_json::from_str(include_str!("../js/selectors.json")).expect("selectors.json"),
            block: serde_json::from_str(include_str!("../js/block.json")).expect("block.json"),
        }
    }

    /// Reads a downloaded pack, or says what is wrong with it.
    pub fn read(text: &str) -> Result<Self, String> {
        let pack: Self = serde_json::from_str(text).map_err(|e| e.to_string())?;
        if pack.format != FORMAT {
            return Err(format!("format {} needs another version of the app", pack.format));
        }
        if [&pack.page_script, &pack.guard_script].iter().any(|s| !s.contains(crate::bundle::CONFIG_MARK)) {
            return Err("a script is incomplete".into());
        }
        Ok(pack)
    }

    /// Whichever is newer: the downloaded pack, if it is usable, or the one in the app.
    pub fn best(downloaded: Option<&str>) -> Self {
        let built_in = Self::built_in();
        match downloaded.map(Self::read) {
            Some(Ok(pack)) if pack.version > built_in.version => pack,
            _ => built_in,
        }
    }

    pub fn selectors_for(&self, site: Site, settings: &Settings) -> Vec<&str> {
        let key = match site {
            Site::Instagram => "instagram",
            Site::Youtube => "youtube",
        };
        let on = serde_json::to_value(settings).unwrap_or_default();
        self.selectors
            .get(key)
            .into_iter()
            .flatten()
            .filter(|(setting, _)| on[setting.as_str()] == true)
            .flat_map(|(_, list)| list.iter().map(String::as_str))
            .collect()
    }

}

impl Block {
    /// For Android, which asks about every request instead of compiling a list.
    pub fn covers(&self, url: &str) -> bool {
        let Some(url) = crate::route::parse(url) else { return false };
        let host = url.host.to_ascii_lowercase();
        self.hosts.iter().any(|d| crate::route::in_domain(&host, d))
            || (crate::route::in_domain(&host, "youtube.com") && self.youtube_paths.iter().any(|p| url.path.starts_with(p.as_str())))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn newer(change: impl FnOnce(&mut Pack)) -> String {
        let mut pack = Pack::built_in();
        pack.version += 1;
        change(&mut pack);
        serde_json::to_string(&pack).unwrap()
    }

    #[test]
    fn a_newer_pack_wins() {
        let text = newer(|p| p.base_css = "x{}".into());
        assert_eq!(Pack::best(Some(&text)).base_css, "x{}");
    }

    #[test]
    fn broken_old_or_foreign_packs_are_ignored() {
        let built_in = Pack::built_in().base_css;
        let same_version = newer(|p| { p.version -= 1; p.base_css = "x{}".into() });
        let other_format = newer(|p| { p.format += 1; p.base_css = "x{}".into() });
        let no_mark = newer(|p| { p.guard_script = "alert(1)".into(); p.base_css = "x{}".into() });
        for text in ["", "{}", "<html>404", &same_version, &other_format, &no_mark] {
            assert_eq!(Pack::best(Some(text)).base_css, built_in);
        }
    }

    #[test]
    fn every_selector_list_belongs_to_a_setting() {
        let known = serde_json::to_value(Settings::default()).unwrap();
        for lists in Pack::built_in().selectors.values() {
            for key in lists.keys() {
                assert!(known.get(key).is_some(), "{key}");
            }
        }
    }

    #[test]
    fn blocks_ads_and_nothing_else() {
        let p = Pack::built_in().block;
        for u in ["https://ad.doubleclick.net/x", "https://m.youtube.com/pagead/x", "https://www.youtube.com/api/stats/ads?x=1"] {
            assert!(p.covers(u), "{u}");
        }
        for u in ["https://m.youtube.com/youtubei/v1/player?x", "https://notdoubleclick.net/", "https://example.com/pagead/", "https://rr1.googlevideo.com/videoplayback"] {
            assert!(!p.covers(u), "{u}");
        }
    }
}
