//! Talks to SponsorBlock (https://sponsor.ajay.app) without telling it what is being watched: we send
//! the first four characters of the video's fingerprint and pick ours out of everything that matches.

use crate::Settings;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

#[derive(Debug, PartialEq, Serialize)]
pub struct Segment {
    pub start: f64,
    pub end: f64,
    pub kind: String,
}

#[derive(Deserialize)]
struct Found {
    #[serde(rename = "videoID")]
    video: String,
    segments: Vec<Raw>,
}

#[derive(Deserialize)]
struct Raw {
    segment: [f64; 2],
    category: String,
}

fn is_video_id(id: &str) -> bool {
    (6..=20).contains(&id.len()) && id.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
}

/// The address to ask, or None when there is nothing to skip.
pub fn query(video: &str, settings: &Settings) -> Option<String> {
    let kinds: Vec<&str> = [(settings.skip_sponsors, "%22sponsor%22"), (settings.skip_self_promo, "%22selfpromo%22")]
        .into_iter()
        .filter_map(|(on, kind)| on.then_some(kind))
        .collect();
    if kinds.is_empty() || !is_video_id(video) {
        return None;
    }
    let hash = Sha256::digest(video.as_bytes());
    Some(format!(
        "https://sponsor.ajay.app/api/skipSegments/{:02x}{:02x}?categories=%5B{}%5D",
        hash[0],
        hash[1],
        kinds.join(",")
    ))
}

/// Our video's segments, in order, with overlaps joined.
pub fn segments(video: &str, reply: &str) -> Vec<Segment> {
    let found: Vec<Found> = serde_json::from_str(reply).unwrap_or_default();
    let mut raw: Vec<Raw> = found.into_iter().filter(|f| f.video == video).flat_map(|f| f.segments).collect();
    raw.retain(|r| r.segment[0] >= 0.0 && r.segment[1] - r.segment[0] >= 1.0);
    raw.sort_by(|a, b| a.segment[0].total_cmp(&b.segment[0]));
    let mut out: Vec<Segment> = Vec::new();
    for Raw { segment: [start, end], category } in raw {
        match out.last_mut() {
            Some(last) if start <= last.end + 0.5 => last.end = last.end.max(end),
            _ => out.push(Segment { start, end, kind: category }),
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn asks_by_fingerprint_only() {
        let s = Settings::default();
        let q = query("jNQXAC9IVRw", &s).unwrap();
        let hash = Sha256::digest(b"jNQXAC9IVRw");
        assert!(q.contains(&format!("/skipSegments/{:02x}{:02x}?", hash[0], hash[1])));
        assert!(!q.contains("jNQXAC9IVRw"));
        assert!(q.ends_with("categories=%5B%22sponsor%22,%22selfpromo%22%5D"));
        assert_eq!(query("jNQXAC9IVRw", &Settings { skip_sponsors: false, skip_self_promo: false, ..s.clone() }), None);
        assert_eq!(query("../../x", &s), None);
    }

    #[test]
    fn picks_our_video_and_joins_overlaps() {
        let reply = r#"[
            {"videoID":"other_video","segments":[{"segment":[1,90],"category":"sponsor","UUID":"z"}]},
            {"videoID":"our_video","segments":[
                {"segment":[50.5,70],"category":"selfpromo","UUID":"b"},
                {"segment":[10,30],"category":"sponsor","UUID":"a"},
                {"segment":[28,40.25],"category":"sponsor","UUID":"c"},
                {"segment":[80,80.2],"category":"sponsor","UUID":"d"}]}]"#;
        let got = segments("our_video", reply);
        let spans: Vec<(f64, f64)> = got.iter().map(|s| (s.start, s.end)).collect();
        assert_eq!(spans, [(10.0, 40.25), (50.5, 70.0)]);
        assert!(segments("our_video", "Not Found").is_empty());
    }
}
