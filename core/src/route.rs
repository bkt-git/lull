//! Decides what happens when a page (or an in-page navigation) is opened.

use crate::{Settings, Site};
use serde::Serialize;

#[derive(Clone, Debug, PartialEq, Eq, Serialize)]
#[serde(tag = "action", content = "url", rename_all = "lowercase")]
pub enum Decision {
    Allow,
    /// Load this address instead.
    Redirect(String),
    /// Not one of our sites: hand it to the system browser.
    External(String),
    /// A second reel in a row: show the "that's the end" screen.
    Lock,
    /// Never open (app-store redirects, native-app schemes).
    Block,
}

pub(crate) struct Url<'a> {
    pub host: &'a str,
    pub path: &'a str,
    pub query: &'a str,
}

pub(crate) fn parse(url: &str) -> Option<Url<'_>> {
    let (scheme, rest) = url.split_once("://")?;
    if !scheme.eq_ignore_ascii_case("https") && !scheme.eq_ignore_ascii_case("http") {
        return None;
    }
    let rest = rest.split('#').next().unwrap_or("");
    let (before_query, query) = rest.split_once('?').unwrap_or((rest, ""));
    let (authority, path) = match before_query.find('/') {
        Some(i) => before_query.split_at(i),
        None => (before_query, "/"),
    };
    // A user:pass@ prefix is only ever used to disguise the real host.
    if authority.contains('@') || authority.contains('\\') {
        return None;
    }
    Some(Url { host: authority.split(':').next().unwrap_or(""), path, query })
}

pub(crate) fn in_domain(host: &str, domain: &str) -> bool {
    let host = host.to_ascii_lowercase();
    host == domain || host.strip_suffix(domain).is_some_and(|h| h.ends_with('.'))
}

/// Google signs people in through their country's domain, e.g. accounts.google.co.in.
fn is_google_sign_in(host: &str) -> bool {
    let host = host.to_ascii_lowercase();
    let Some(tld) = host.strip_prefix("accounts.google.") else { return false };
    let letters = |s: &str, max| (2..=max).contains(&s.len()) && s.bytes().all(|b| b.is_ascii_lowercase());
    match tld.split_once('.') {
        None => tld == "com" || letters(tld, 2),
        Some((second, country)) => matches!(second, "co" | "com") && country.len() == 2 && letters(country, 2),
    }
}

fn is_support_host(host: &str) -> bool {
    is_google_sign_in(host)
        || ["facebook.com", "myaccount.google.com", "gds.google.com", "consent.google.com", "accountscenter.meta.com"]
            .iter()
            .any(|d| in_domain(host, d))
}

pub fn site_of(host: &str) -> Option<Site> {
    if in_domain(host, "instagram.com") {
        Some(Site::Instagram)
    } else if in_domain(host, "youtube.com") || in_domain(host, "youtu.be") {
        Some(Site::Youtube)
    } else {
        None
    }
}

pub(crate) fn percent_decode(s: &str) -> Option<String> {
    let mut out = Vec::with_capacity(s.len());
    let mut bytes = s.bytes();
    while let Some(b) = bytes.next() {
        match b {
            b'%' => {
                let hex = [bytes.next()?, bytes.next()?];
                out.push(u8::from_str_radix(std::str::from_utf8(&hex).ok()?, 16).ok()?);
            }
            b'+' => out.push(b' '),
            _ => out.push(b),
        }
    }
    String::from_utf8(out).ok()
}

pub(crate) fn query_value(query: &str, key: &str) -> Option<String> {
    query.split('&').find_map(|pair| {
        let (k, v) = pair.split_once('=')?;
        (k == key).then(|| percent_decode(v)).flatten()
    })
}

/// `/reel/ID`, `/reels/ID` and `/someone/reel/ID`.
fn reel_id(path: &str) -> Option<&str> {
    let parts: Vec<&str> = path.split('/').filter(|p| !p.is_empty()).collect();
    match parts.as_slice() {
        ["reel" | "reels", id] | [_, "reel" | "reels", id] if *id != "audio" => Some(id),
        _ => None,
    }
}

fn starts_with_segment(path: &str, segment: &str) -> bool {
    path.strip_prefix(segment).is_some_and(|rest| rest.is_empty() || rest.starts_with('/'))
}

/// `previous` is the last address that was shown in the same tab.
pub fn decide(url: &str, previous: Option<&str>, settings: &Settings) -> Decision {
    if url == "about:blank" {
        return Decision::Allow;
    }
    let Some(target) = parse(url) else { return Decision::Block };
    match site_of(target.host) {
        Some(Site::Instagram) => instagram(&target, previous, settings),
        Some(Site::Youtube) => youtube(&target, settings),
        None if is_support_host(target.host) => Decision::Allow,
        None => Decision::External(url.to_owned()),
    }
}

/// Follows a "you are leaving" link straight to where it points.
fn unwrap_link(target: &Url, key: &str) -> Decision {
    match query_value(target.query, key) {
        Some(to) if parse(&to).is_some_and(|u| site_of(u.host).is_none()) => Decision::External(to),
        Some(to) if parse(&to).is_some() => Decision::Redirect(to),
        _ => Decision::Block,
    }
}

fn instagram(target: &Url, previous: Option<&str>, s: &Settings) -> Decision {
    const HOME: &str = "https://www.instagram.com/";
    const INBOX: &str = "https://www.instagram.com/direct/inbox/";
    let path = target.path;

    if target.host.eq_ignore_ascii_case("l.instagram.com") {
        return unwrap_link(target, "u");
    }
    if s.hide_short_video {
        let first = path.split('/').find(|p| !p.is_empty());
        if first == Some("reels") && (reel_id(path).is_none()) {
            return Decision::Redirect(if s.messages_only { INBOX } else { HOME }.into());
        }
        if let Some(id) = reel_id(path) {
            // One reel that somebody sent you is fine. Swiping on to the next one is not.
            let before = previous.and_then(parse).and_then(|p| reel_id(p.path).map(str::to_owned));
            return match before {
                Some(b) if b != id => Decision::Lock,
                _ => Decision::Allow,
            };
        }
    }
    if s.messages_only {
        // Signing in and opening something from a chat still have to work.
        let from_chat = previous.and_then(parse).is_some_and(|p| starts_with_segment(p.path, "/direct"));
        let sign_in = ["/direct", "/accounts", "/challenge", "/auth_platform", "/oauth", "/consent"]
            .iter()
            .any(|p| starts_with_segment(path, p));
        if !(sign_in || (from_chat && path != "/")) {
            return Decision::Redirect(INBOX.into());
        }
    }
    // The Explore page itself stays, because search lives there: its grid is hidden with CSS.
    if s.hide_explore && ["/explore/tags", "/explore/locations"].iter().any(|p| starts_with_segment(path, p)) {
        return Decision::Redirect("https://www.instagram.com/explore/".into());
    }
    if s.hide_stories && starts_with_segment(path, "/stories") {
        return Decision::Redirect(HOME.into());
    }
    Decision::Allow
}

fn youtube(target: &Url, s: &Settings) -> Decision {
    let path = target.path;
    if path == "/redirect" {
        return unwrap_link(target, "q");
    }
    if s.hide_short_video && starts_with_segment(path, "/shorts") {
        // A shared Short opens as a normal video, without the feed behind it.
        let id = path.split('/').filter(|p| !p.is_empty()).nth(1);
        return Decision::Redirect(match id {
            Some(id) => format!("https://m.youtube.com/watch?v={id}"),
            None => "https://m.youtube.com/".into(),
        });
    }
    let main_host = ["m.youtube.com", "www.youtube.com", "youtube.com"]
        .iter()
        .any(|h| target.host.eq_ignore_ascii_case(h));
    if s.subscriptions_first && main_host && path == "/" {
        return Decision::Redirect("https://m.youtube.com/feed/subscriptions".into());
    }
    Decision::Allow
}

#[cfg(test)]
mod tests {
    use super::*;

    fn go(url: &str) -> Decision {
        decide(url, None, &Settings::default())
    }
    fn redirect(url: &str) -> Decision {
        Decision::Redirect(url.into())
    }

    #[test]
    fn reels_feed_goes_home() {
        for u in ["https://www.instagram.com/reels/", "https://www.instagram.com/reels", "https://www.instagram.com/reels/audio/12/"] {
            assert_eq!(go(u), redirect("https://www.instagram.com/"), "{u}");
        }
    }

    #[test]
    fn profile_reels_tab_is_not_the_feed() {
        assert_eq!(go("https://www.instagram.com/nasa/reels/"), Decision::Allow);
    }

    #[test]
    fn one_shared_reel_plays_but_the_next_locks() {
        let s = Settings::default();
        let chat = Some("https://www.instagram.com/direct/t/1/");
        let a = "https://www.instagram.com/reel/AAA/";
        let b = "https://www.instagram.com/reels/BBB/";
        assert_eq!(decide(a, chat, &s), Decision::Allow);
        assert_eq!(decide(a, Some(a), &s), Decision::Allow);
        assert_eq!(decide(b, Some(a), &s), Decision::Lock);
        assert_eq!(decide(b, chat, &s), Decision::Allow);
    }

    #[test]
    fn shorts_become_videos() {
        assert_eq!(go("https://m.youtube.com/shorts/abc?feature=share"), redirect("https://m.youtube.com/watch?v=abc"));
        assert_eq!(go("https://m.youtube.com/shorts/"), redirect("https://m.youtube.com/"));
        assert_eq!(go("https://m.youtube.com/shortsleeve"), Decision::Allow);
    }

    #[test]
    fn explore_keeps_search() {
        assert_eq!(go("https://www.instagram.com/explore/"), Decision::Allow);
        assert_eq!(go("https://www.instagram.com/explore/tags/cats/"), redirect("https://www.instagram.com/explore/"));
        assert_eq!(go("https://www.instagram.com/explore/search/"), Decision::Allow);
        assert_eq!(go("https://www.instagram.com/explore/search/keyword/?q=cats"), Decision::Allow);
    }

    #[test]
    fn messages_only() {
        let s = Settings { messages_only: true, ..Default::default() };
        let inbox = "https://www.instagram.com/direct/inbox/";
        let chat = Some("https://www.instagram.com/direct/t/1/");
        assert_eq!(decide("https://www.instagram.com/", None, &s), redirect(inbox));
        assert_eq!(decide("https://www.instagram.com/", chat, &s), redirect(inbox));
        assert_eq!(decide("https://www.instagram.com/accounts/login/", None, &s), Decision::Allow);
        assert_eq!(decide("https://www.instagram.com/p/X/", chat, &s), Decision::Allow);
        assert_eq!(decide("https://www.instagram.com/reels/", None, &s), redirect(inbox));
    }

    #[test]
    fn redirects_settle() {
        // No setting may send a page to another page that redirects again.
        let mut s = Settings { hide_stories: true, subscriptions_first: true, ..Default::default() };
        for messages_only in [false, true] {
            s.messages_only = messages_only;
            for u in ["https://www.instagram.com/", "https://www.instagram.com/reels/", "https://www.instagram.com/explore/tags/x/",
                      "https://www.instagram.com/stories/a/1/", "https://m.youtube.com/", "https://m.youtube.com/shorts/x"] {
                let mut at = u.to_owned();
                for _ in 0..4 {
                    match decide(&at, None, &s) {
                        Decision::Redirect(next) => at = next,
                        d => { assert_eq!(d, Decision::Allow); break }
                    }
                }
                assert_eq!(decide(&at, None, &s), Decision::Allow, "{u} never settles");
            }
        }
    }

    #[test]
    fn outside_links_leave_and_lose_the_tracker() {
        assert_eq!(go("https://example.com/a"), Decision::External("https://example.com/a".into()));
        assert_eq!(go("https://l.instagram.com/?u=https%3A%2F%2Fexample.com%2Fa&e=xyz"), Decision::External("https://example.com/a".into()));
        assert_eq!(go("https://www.youtube.com/redirect?event=x&q=https%3A%2F%2Fexample.com"), Decision::External("https://example.com".into()));
        assert_eq!(go("https://l.instagram.com/?u=javascript%3Aalert(1)"), Decision::Block);
    }

    #[test]
    fn lookalike_hosts_are_not_trusted() {
        assert_eq!(go("https://accounts.google.co.in/signin"), Decision::Allow);
        assert_eq!(go("https://accounts.google.com/signin"), Decision::Allow);
        for u in ["https://accounts.google.evil.com/", "https://notinstagram.com/", "https://instagram.com.evil.io/", "https://accounts.google.com.evil.io/"] {
            assert!(matches!(go(u), Decision::External(_)), "{u}");
        }
        assert_eq!(go("https://instagram.com@evil.io/"), Decision::Block);
        assert_eq!(go("instagram://user?username=x"), Decision::Block);
    }

    #[test]
    fn odd_input_does_not_panic() {
        for u in ["", "://", "https://", "https://m.youtube.com", "https://l.instagram.com/?u=%", "https://l.instagram.com/?u=%F0%9F", "https://é.com/é"] {
            let _ = go(u);
        }
    }
}
