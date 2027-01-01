#!/bin/bash
# Takes pictures of the app in an emulator, for a look at each build.
set -x
mkdir -p shots
adb shell settings put global sysui_demo_allowed 1
adb shell cmd uimode night yes
picture() { # name, page, seconds
  adb shell am force-stop app.lull.android
  adb shell am start -n app.lull.android/.MainActivity ${2:+--es page "'$2'"}
  sleep "$3"
  adb exec-out screencap -p > "shots/android-$1.png"
}
adb logcat -c
# The app people get, with everything the optimiser did to it.
adb install out/Lull.apk
picture home "" 25
adb shell am start -a android.intent.action.VIEW -d "https://youtu.be/jNQXAC9IVRw" app.lull.android
sleep 50
adb exec-out screencap -p > shots/android-youtube-video.png
adb uninstall app.lull.android
adb install app/build/outputs/apk/debug/app-debug.apk
picture home-sample sample 30
picture settings settings 20
picture youtube-search "https://m.youtube.com/results?search_query=ocean+waves" 50
picture instagram "https://www.instagram.com/" 45
adb logcat -d -s AndroidRuntime:E chromium:W Lull:V | tail -150 > shots/android-log.txt
