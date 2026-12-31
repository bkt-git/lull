//! Finds an Instagram or YouTube link in whatever another app handed us, and tidies it.

use crate::route::{parse, percent_decode, query_value, site_of, Url};
use crate::Site;
use serde::Serialize;

#[derive(Debug, PartialEq, Eq, Serialize)]
pub struct Link {
    pub site: Site,
    pub url: String,
}

/// Accepts a bare link, a message with a link in it, or `lull://open?url=…`.
pub fn find(text: &str) -> Option<Link> {
    if let Some(query) = text.trim().strip_prefix("lull://open?") {
        return first_link(&query_value(query, "url")?);
    }
    first_link(text)
}

fn first_link(text: &str) -> Option<Link> {
    text.split(|c: char| c.is_whitespace() || matches!(c, '<' | '>' | '"' | '(' | ')')).find_map(tidy)
}

fn tidy(word: &str) -> Option<Link> {
    let word = word.trim_end_matches(['.', ',', '!', '?', ';', ':', '\'']);
    let url = parse(word)?;
    // The rest of the app only ever sees plain characters.
    percent_decode(url.path)?;
    let site = site_of(url.host)?;
    let url = match site {
        Site::Youtube => youtube(&url)?,
        Site::Instagram => format!("https://www.instagram.com{}{}", url.path, kept_query(&url, &["igsh", "igshid"])),
    };
    Some(Link { site, url })
}

/// Straight to the mobile page, which saves a redirect or two.
fn youtube(url: &Url) -> Option<String> {
    let mut parts = url.path.split('/').filter(|p| !p.is_empty());
    let video = if url.host.eq_ignore_ascii_case("youtu.be") {
        Some(parts.next()?)
    } else {
        match parts.next() {
            Some("shorts" | "live") => parts.next(),
            _ => None,
        }
    };
    let query = kept_query(url, &["si", "feature", "pp"]);
    Some(match video {
        Some(id) => format!("https://m.youtube.com/watch?v={id}{}", query.replacen('?', "&", 1)),
        None => format!("https://m.youtube.com{}{query}", url.path),
    })
}

/// The query without tracking.
fn kept_query(url: &Url, dropped: &[&str]) -> String {
    let kept: Vec<&str> = url
        .query
        .split('&')
        .filter(|pair| {
            let key = pair.split('=').next().unwrap_or("");
            !key.is_empty() && !dropped.contains(&key) && !key.starts_with("utm_")
        })
        .collect();
    if kept.is_empty() { String::new() } else { format!("?{}", kept.join("&")) }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn url(text: &str) -> Option<String> {
        find(text).map(|l| l.url)
    }

    #[test]
    fn youtube_links_become_mobile_video_pages() {
        for (from, to) in [
            ("https://youtu.be/abc?si=TRACK&t=42", "https://m.youtube.com/watch?v=abc&t=42"),
            ("https://youtube.com/shorts/xyz?feature=share", "https://m.youtube.com/watch?v=xyz"),
            ("https://www.youtube.com/watch?v=q&pp=zz", "https://m.youtube.com/watch?v=q"),
            ("https://youtube.com/live/L1?si=x", "https://m.youtube.com/watch?v=L1"),
            ("https://www.youtube.com/@nasa", "https://m.youtube.com/@nasa"),
            ("Dekho yaar 😂 https://youtu.be/abc.", "https://m.youtube.com/watch?v=abc"),
            ("lull://open?url=https%3A%2F%2Fyoutu.be%2Fabc%3Ft%3D5", "https://m.youtube.com/watch?v=abc&t=5"),
        ] {
            assert_eq!(url(from).as_deref(), Some(to), "{from}");
        }
    }

    #[test]
    fn instagram_links_lose_the_tracker() {
        assert_eq!(url("https://www.instagram.com/reel/AAA/?igsh=abc&utm_source=x").as_deref(), Some("https://www.instagram.com/reel/AAA/"));
        assert_eq!(find("https://instagram.com/p/B/").unwrap().site, Site::Instagram);
    }

    #[test]
    fn nothing_else_gets_in() {
        for t in ["", "hello", "https://example.com/", "lull://open", "lull://open?url=javascript%3Aalert(1)", "lull://open?url=https%3A%2F%2Fevil.io",
                  "https://youtu.be/", "https://youtube.com@evil.io/watch?v=1", "youtube"] {
            assert_eq!(find(t), None, "{t}");
        }
    }
}
