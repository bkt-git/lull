# Lull

Instagram and YouTube on iPhone without ads, Reels, Shorts, suggested posts or AI-made posts.

| Part | Language | Job |
|---|---|---|
| `core/src` | Rust | Decides which pages open, judges AI wording, builds the filters |
| `core/js` | JavaScript | Removes ads and short video from the page's data, hides what is left |
| `ios/Lull` | SwiftUI | The app |
| `ios/Links` | JavaScript | Safari extension that sends YouTube and Instagram links to the app |

## Install

Every push builds an unsigned `Lull.ipa`. Pushes to the default branch also put it under **Releases**.
Open it on the iPhone in AltStore: **My Apps → + → Lull.ipa**.

To build it on a Mac, follow the steps in `.github/workflows/build.yml`, then open `ios/Lull.xcodeproj`.

## Test

```bash
(cd core && cargo test)
```

```bash
npm install --no-save playwright && npx playwright install && node --test tests/*.test.mjs
```

## When a site changes

Instagram and YouTube rename things often. If something slips through:

- on the page: `selectors` in `core/src/bundle.rs`, or the label lists in `core/js/guard.js`
- in the data: `reasonToDrop` in `core/js/page.js`
- addresses: `core/src/route.rs`

## Limits

- AI posts are found by Instagram's own marking and by what the author writes. Unmarked ones get through.
- Passkeys may not work when signing in; use a password.
- Both sites' terms forbid removing ads. Consider a second account.
