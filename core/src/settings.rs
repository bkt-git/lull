use serde::{Deserialize, Serialize};

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Site {
    Instagram,
    Youtube,
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Strictness {
    /// Only posts the platform itself marks as AI.
    Labelled,
    #[default]
    Balanced,
    Strict,
}

/// Field names are shared with `FilterSettings` in the Swift app.
#[derive(Clone, Debug, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Settings {
    pub hide_ads: bool,
    pub hide_short_video: bool,
    pub hide_suggested: bool,
    pub hide_explore: bool,
    pub hide_stories: bool,
    pub messages_only: bool,
    pub hide_comments: bool,
    pub hide_related: bool,
    pub subscriptions_first: bool,
    pub hide_ai: bool,
    pub ai_strictness: Strictness,
    pub grayscale: bool,
    pub background_play: bool,
    pub skip_sponsors: bool,
    pub skip_self_promo: bool,
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            hide_ads: true,
            hide_short_video: true,
            hide_suggested: true,
            hide_explore: true,
            hide_stories: false,
            messages_only: false,
            hide_comments: false,
            hide_related: false,
            subscriptions_first: false,
            hide_ai: true,
            ai_strictness: Strictness::Balanced,
            grayscale: false,
            background_play: true,
            skip_sponsors: true,
            skip_self_promo: true,
        }
    }
}
