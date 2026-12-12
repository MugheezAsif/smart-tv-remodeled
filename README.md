# smart-tv-remodeled

A fully custom home screen for TCL Android TVs, written from scratch with no Google TV or Play Store parts. It's built for 120 Hz and 4K.

## What it does
- **Home:** 4K wallpapers that follow the time of day, a frosted-glass interface, an app dock, widgets on the right, and a pill bar at the top with Home, Apps, Inputs, Art and Settings plus Wi‑Fi, headphones and the profile picture.
- **Widgets:** 12 widgets, up to 3 on Home: Weather, Now playing, Clock, Family note, Photo frame, Countdown, Sun and moon, Air quality, World clocks, TV status, Quote of the day and Screen time. Weather and air quality come from Open-Meteo.
- **Phone link:** scan a QR code to send notes and photos, or to set the weather city, a countdown date and world clocks. It only works on your home Wi-Fi.
- **Customise:** a settings panel on the left, Home shrunk into a live preview, and a strip of choices underneath, with photos for wallpapers and samples for clock styles; every change shows in the preview at once.
- **Quick panel:** the remote's settings button opens it, with volume, eye comfort, sleep timer, Who's watching, inputs and settings.
- **Eye comfort:** a dim, warm layer over every app, always on or after sunset.
- **People:** separate profiles, plus kids profiles with chosen apps, a daily time limit and a parent PIN.
- **Art mode:** a full-screen photo with a large clock, the weather and tonight's moon. It opens from the menu and is also the TV's screensaver. Late at night it turns dim and warm, and between photos it draws nothing, so it uses no CPU.
- **Start-up:** a short greeting when the TV is switched on, with a soft chime if interface sounds are on.

## Layout
- `tv-home/`: the app source (Java, no Gradle). Build it with `VERSION_CODE=N bash tv-home/build.sh`; this needs the Android SDK build-tools and a JDK.
- `tv-backup/UNDO-commands.txt`: adb commands that undo every system change made on the TV.
- `design-plan/`: the design research and plan.

## Install on a TV
Switch on network debugging in the TV's developer options, build the app, then run:
```
VERSION_CODE=1 bash tv-home/build.sh
bash install-on-tv.sh 192.168.0.50
```
The script first saves the TV's settings and app list to `tv-backup/<address>/`, with an `UNDO.txt`. It disables and deletes nothing. To go back to the TV's own home screen:
```
bash install-on-tv.sh 192.168.0.50 --undo
```
`tv-backup/UNDO-commands.txt` lists everything changed on the test TV, which also had some Google and TCL apps disabled by hand.

## Credits

The "Tap" interface sound is "Soft App Button Tap Sound #5" by Vadim_Makes_Sound on Pixabay (https://pixabay.com/sound-effects/film-special-effects-soft-app-button-tap-sound-5-547873/), used under the Pixabay Content License, trimmed to its first 83 ms.
