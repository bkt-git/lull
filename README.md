<div align="center">
  <img src="ios/Lull/Assets.xcassets/AppIcon.appiconset/icon.png" alt="Lull app icon" width="96">
  <h1>Lull</h1>
  <p><strong>Instagram and YouTube, without the noise.</strong></p>
  <p>No ads, no Reels, no Shorts, no suggested posts, no AI-made posts. For iPhone and Android, with a Rust engine inside.</p>

  <p>
    <a href="https://github.com/bkt-git/lull/releases/latest"><img src="https://img.shields.io/github/v/release/bkt-git/lull?style=flat-square&color=ff8257" alt="Latest release"></a>
    <a href="https://github.com/bkt-git/lull/releases"><img src="https://img.shields.io/github/downloads/bkt-git/lull/total?style=flat-square&color=ff8257" alt="Downloads"></a>
    <a href="https://github.com/bkt-git/lull/actions/workflows/build.yml"><img src="https://img.shields.io/github/actions/workflow/status/bkt-git/lull/build.yml?style=flat-square&color=216669" alt="Build"></a>
    <img src="https://img.shields.io/badge/platform-iPhone%20%7C%20Android-333?style=flat-square" alt="Platforms">
    <a href="LICENSE"><img src="https://img.shields.io/github/license/bkt-git/lull?style=flat-square&color=333" alt="License: GPL-3.0"></a>
  </p>

  <p>
    <a href="https://github.com/bkt-git/lull/releases/latest">Download</a> ·
    <a href="#features">Features</a> ·
    <a href="#installation">Installation</a> ·
    <a href="#updates">Updates</a> ·
    <a href="#building-from-source">Build from source</a> ·
    <a href="https://github.com/bkt-git/lull/issues">Issues</a>
  </p>
</div>

<p align="center">
  <img src="docs/hero.webp" alt="Lull's home screen, a video page and the settings, side by side" width="100%">
</p>

## Why Lull

You open Instagram to answer a friend and leave forty minutes later. Lull keeps the parts you came for and closes the ones that are made to keep you.

| | Lull | Official apps |
| --- | --- | --- |
| Ads | **Removed** | Shown |
| Reels and Shorts feeds | **Closed** | On the front page |
| A reel a friend sent you | **Opens, and ends there** | Leads into the feed |
| Posts that are marked or described as AI-made | **Hidden or collapsed** | Shown |
| YouTube with the phone locked | **Plays** | Needs Premium |
| Sponsor breaks inside videos | **Skipped** | Shown |
| Your time today | **The first thing you see** | In a menu |

It is small, too: the iPhone download is under 1 MB and the Android one under 3 MB.

## Table of contents

- [Features](#features)
- [Screenshots](#screenshots)
- [Installation](#installation)
- [Updates](#updates)
- [How it works](#how-it-works)
- [Building from source](#building-from-source)
- [Notes](#notes)
- [Contributing](#contributing)
- [License](#license)
- [Acknowledgements](#acknowledgements)

## Features

**YouTube**
- **No ads, no Shorts:** both are taken out of the page's data before anything is drawn. A Shorts link opens as a normal video.
- **Plays in the background:** lock the phone or switch to another app and the sound goes on, with controls on the lock screen.
- **Skips sponsors and self-promotion:** with times from the [SponsorBlock](https://sponsor.ajay.app) community. Go back into a part to watch it anyway.
- **Turn the phone, fill the screen:** sideways, the video is all there is.
- **Starts with sound:** no "tap to unmute" after opening a link.
- Start on your subscriptions, hide related videos or hide comments, if you like.

**Instagram**
- **Your friends, not the feed:** ads, suggested posts and the Reels tab are gone. The Explore grid is closed, search still works.
- **One reel at a time:** a reel from a chat opens and stays. Swiping on does nothing.
- **Messages only:** a switch for when even the feed is too much.

**AI-made posts**
- Posts that Instagram itself marks as AI are hidden. Posts whose caption or title says so are collapsed to one line, and a tap shows them.
- Three levels of care. Someone explaining or criticising AI is left alone.

**Your time**
- **A tide that rises:** the home screen is a sea that climbs towards the sun as you use up your day.
- A daily limit, a look back at the week and a count of what was kept out.

**The app**
- Its own tab bar and one floating control that you can drag anywhere.
- Opens YouTube and Instagram links from other apps, such as WhatsApp.
- No account, no server, no tracking. Everything stays on the phone.

## Screenshots

<table>
  <tr>
    <td width="33%"><img src="docs/home.png" alt="Home screen on iPhone"></td>
    <td width="33%"><img src="docs/youtube.png" alt="YouTube in Lull"></td>
    <td width="33%"><img src="docs/android.png" alt="Home screen on Android"></td>
  </tr>
  <tr>
    <td align="center"><sub>Home, iPhone</sub></td>
    <td align="center"><sub>YouTube, iPhone</sub></td>
    <td align="center"><sub>Home, Android</sub></td>
  </tr>
</table>

## Installation

### iPhone

Needs iOS 17 or newer, and [AltStore](https://altstore.io) or [SideStore](https://sidestore.io). Lull is not in the App Store.

1. In AltStore, open **Sources**, tap **+** and paste this address:

   ```text
   https://github.com/bkt-git/lull/releases/latest/download/altstore.json
   ```

2. Open the new source and install **Lull**.

To open links from other apps in Lull, go to **Settings → Apps → Safari → Extensions → Lull**, turn it on and allow both sites. This works while the YouTube and Instagram apps are not installed.

### Android

Needs Android 8 or newer.

1. Download [`Lull.apk`](https://github.com/bkt-git/lull/releases/latest/download/Lull.apk) and open it.
2. Allow your browser to install apps if Android asks.

If the file isn't there yet, try the test version, `Lull-test.apk`, under [Newest build](https://github.com/bkt-git/lull/releases/tag/pictures). Test versions can't be updated: uninstall one before you install the real app.

To open links from other apps in Lull, go to **Settings → Open links in Lull** inside the app and add the YouTube and Instagram addresses. You can also share any link to Lull.

## Updates

**Filters arrive by themselves.** Instagram and YouTube change often. When a fix is published, Lull downloads it in the background, without a new version of the app.

**New versions of the app** show up in AltStore or SideStore, or as a button on Android's home screen. They install over the old one: nothing to delete, and you stay signed in.

## How it works

Lull shows the real websites and takes things out of them. It uses no private APIs and never sees your password.

| Part | Language | Job |
| --- | --- | --- |
| [`core/src`](core/src) | Rust | Decides which pages open, judges AI wording, works out sponsor breaks, builds the filters |
| [`core/js`](core/js) | JavaScript | Removes ads and short video from the page's data and hides what is left |
| [`ios/Lull`](ios/Lull) | Swift, SwiftUI | The iPhone app |
| [`ios/Links`](ios/Links) | JavaScript | Safari extension that sends links to the app |
| [`android`](android) | Kotlin, Compose | The Android app |

Both apps talk to the same engine, so a fix for one is a fix for both.

## Building from source

**Tests** need Rust and Node:

```bash
(cd core && cargo test)
```

```bash
npm install --no-save playwright && npx playwright install && node --test tests/*.test.mjs
```

**iPhone**, on a Mac with Xcode and [XcodeGen](https://github.com/yonaskolb/XcodeGen):

```bash
(cd core && cargo build --release --target aarch64-apple-ios --target aarch64-apple-ios-sim) && (cd ios && xcodegen && open Lull.xcodeproj)
```

**Android**, with the Android SDK, its NDK and Gradle 8.14:

```bash
ANDROID_NDK_HOME=/path/to/ndk android/engine.sh && (cd android && gradle assembleDebug)
```

Every push to `main` is built and tested on GitHub, and new filters are published at once. Changing [`VERSION`](VERSION) publishes a new version of the app.

## Notes

- AI-made posts are found by Instagram's own marking and by what the author writes. Unmarked ones get through.
- Passkeys may not work when signing in. Use a password.
- Instagram and YouTube forbid removing ads in their terms. Nobody can promise that an account is safe, so consider using a second one.
- Lull asks SponsorBlock about a video with the first four characters of a fingerprint, which dozens of videos share. It never sends the video itself.
- Lull is not connected to Instagram, Meta, YouTube or Google.

## Contributing

Something slipped through? Leave the page as it is, go to Lull's home screen and choose **Settings → Copy report**. It describes the page's structure, without words, names or pictures. Paste it into an [issue](https://github.com/bkt-git/lull/issues).

To fix it yourself, look here first:

- something visible on the page: [`core/js/selectors.json`](core/js/selectors.json), or the label lists in [`core/js/guard.js`](core/js/guard.js)
- something in the page's data: `reasonToDrop` in [`core/js/page.js`](core/js/page.js)
- an address that should or shouldn't open: [`core/src/route.rs`](core/src/route.rs)

## License

[GPL-3.0](LICENSE). You may use, change and share Lull, as long as your version stays open too.

## Acknowledgements

- [SponsorBlock](https://sponsor.ajay.app) and everyone who marks segments there. Its data is licensed under [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/).
- [Lucide](https://lucide.dev) for the icons on Android.
- [Aeri](https://github.com/grapedjuice/aeri), whose README this one is modelled on.
