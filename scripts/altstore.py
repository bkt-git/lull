"""Writes the source that AltStore and SideStore read to offer updates: altstore.py Lull.ipa > altstore.json"""
import datetime, json, os, plistlib, sys, zipfile

REPO = "https://github.com/bkt-git/lull"
RAW = "https://raw.githubusercontent.com/bkt-git/lull/main"

ipa = sys.argv[1]
with zipfile.ZipFile(ipa) as z:
    info = plistlib.loads(z.read("Payload/Lull.app/Info.plist"))
version = info["CFBundleShortVersionString"]

json.dump({
    "name": "Lull",
    "identifier": "app.lull.source",
    "subtitle": "Instagram and YouTube, without the noise",
    "iconURL": f"{RAW}/ios/Lull/Assets.xcassets/AppIcon.appiconset/icon.png",
    "website": REPO,
    "tintColor": "#FF8257",
    "apps": [{
        "name": "Lull",
        "bundleIdentifier": info["CFBundleIdentifier"],
        "developerName": "bkt-git",
        "subtitle": "No Reels, no Shorts, no ads",
        "localizedDescription": "Instagram and YouTube without ads, Reels, Shorts, suggested posts or AI-made posts.",
        "iconURL": f"{RAW}/ios/Lull/Assets.xcassets/AppIcon.appiconset/icon.png",
        "tintColor": "#FF8257",
        "category": "social",
        "screenshots": [f"{RAW}/docs/{name}.png" for name in ("home", "instagram", "youtube")],
        "versions": [{
            "version": version,
            "buildVersion": info["CFBundleVersion"],
            "date": datetime.date.today().isoformat(),
            "localizedDescription": f"What changed: {REPO}/releases/tag/v{version}",
            "downloadURL": f"{REPO}/releases/download/v{version}/Lull.ipa",
            "size": os.path.getsize(ipa),
            "minOSVersion": info["MinimumOSVersion"],
        }],
        # AltStore compares these with the app and refuses it if they differ.
        "appPermissions": {"entitlements": [], "privacy": {k: v for k, v in info.items() if k.endswith("UsageDescription")}},
    }],
    "news": [],
}, sys.stdout, indent=2, ensure_ascii=False)
