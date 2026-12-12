# smart-tv-remodeled

A fully custom home screen for TCL Android TVs, written from scratch with no Google TV or Play Store parts. It's built for 120 Hz and 4K.

## What it does
- **Home:** 4K wallpapers that follow the time of day, a frosted-glass interface, an app dock and a left side menu with Search, Apps, Inputs, Widgets, Phone and Settings.
- **Widgets:** 12 widgets, up to 3 on Home: Weather, Now playing, Clock, Family note, Photo frame, Countdown, Sun and moon, Air quality, World clocks, TV status, Quote of the day and Screen time. Weather and air quality come from Open-Meteo.
- **Phone link:** scan a QR code to send notes and photos, or to set the weather city, a countdown date and world clocks. It only works on your home Wi-Fi.
- **Customise:** wallpaper, clock style, dock, glass, text size, motion and sounds.
- **Quick panel:** the remote's settings button opens it, with volume, eye comfort, sleep timer, Who's watching, inputs and settings.
- **Eye comfort:** a dim, warm layer over every app, always on or after sunset.
- **People:** separate profiles, plus kids profiles with chosen apps, a daily time limit and a parent PIN.

## Layout
- `tv-home/`: the app source (Java, no Gradle). Build it with `VERSION_CODE=N bash tv-home/build.sh`; this needs the Android SDK build-tools and a JDK.
- `tv-backup/UNDO-commands.txt`: adb commands that undo every system change made on the TV.
- `design-plan/`: the design research and plan.

## Install
```
adb install -r tv-home/build/CustomHome.apk
adb shell cmd package set-home-activity --user 0 com.custom.home/.HomeActivity
```
Optional permissions (widgets, quick panel, sleep timer) are listed in `tv-backup/UNDO-commands.txt` together with how to undo them.
