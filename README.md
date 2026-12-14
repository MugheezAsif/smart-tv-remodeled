# smart-tv-remodeled

A fully custom home screen for TCL Android TVs, written from scratch to replace Google TV. It has no Google TV or Play Store parts, no ads and no recommendation rows. It runs at 120 Hz and uses genuine 4K wallpapers.

![The new home screen](docs/screenshots/after-home.jpg)

## Before and after

<table>
  <tr>
    <th width="50%">Before: Google TV</th>
    <th width="50%">After: smart-tv-remodeled</th>
  </tr>
  <tr>
    <td><img src="docs/screenshots/before-google-tv-home.jpg" alt="Google TV home screen"></td>
    <td><img src="docs/screenshots/after-home.jpg" alt="The new home screen"></td>
  </tr>
  <tr>
    <td>Rows of YouTube suggestions and "Continue watching" take up most of the screen, and apps sit in a scrolling row of circles.</td>
    <td>A full-screen 4K photo that follows the time of day, a large clock, glass widgets, and one dock of the apps you choose.</td>
  </tr>
</table>

Personal details (profile photo and viewing history) are blurred in the Google TV screenshot.

| | Google TV | smart-tv-remodeled |
|---|---|---|
| Home screen | Ads and recommendation rows | Your wallpaper, clock, widgets and dock |
| Apps on Home | Fixed scrolling row | A dock you arrange, per profile |
| Screensaver | Google's Backdrop | Art mode: photo, clock, weather and moon phase, dimmed late at night |
| Quick settings | System side panel | Glass panel: volume, eye comfort, sleep timer, profiles, inputs |
| Kids | Google kids profile, set up with a Google account | Kids profiles with chosen apps, daily limit and parent PIN |
| Look | Fixed | Frosted, Liquid glass, Clear or Solid; interface sounds |

## Screens

<table>
  <tr>
    <td width="50%"><img src="docs/screenshots/after-panel.jpg" alt="Quick settings panel"><br><b>Quick settings</b>: opens from the remote's settings button.</td>
    <td width="50%"><img src="docs/screenshots/after-customise.jpg" alt="Customise"><br><b>Customise</b>: every change shows at once in a live preview.</td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/after-apps.jpg" alt="Apps page"><br><b>Apps</b>: recently used apps, all apps and search.</td>
    <td><img src="docs/screenshots/after-art.jpg" alt="Art mode"><br><b>Art mode</b>: also the TV's screensaver.</td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/after-who.jpg" alt="Who's watching"><br><b>Who's watching</b>: profiles, including kids profiles.</td>
    <td></td>
  </tr>
</table>

## What it does
- **Home:** 4K wallpapers that follow the time of day (63 photos and Abstract 3D renders, all 3840 × 2160) or one of 48 live wallpapers, all 4K at 60 fps, glass widgets on the right, an app dock, and a pill bar at the top with Home, Apps, Inputs, Art and Settings plus Wi‑Fi, headphones and the profile picture.
- **Glass styles:** Frosted, Liquid glass (lens-style refraction, colour fringe and lit edges), Clear, or Solid for the fastest drawing.
- **Widgets:** 12 widgets, up to 3 on Home: Weather, Now playing, Clock, Family note, Photo frame, Countdown, Sun and moon, Air quality, World clocks, TV status, Quote of the day and Screen time. Weather and air quality come from Open-Meteo. Widgets come in three sizes: Small, Medium and Large.
- **Now playing:** the album cover and its colours, progress, and remote control: Left/Right pick previous, play/pause or next, and Down selects the seek bar for 10-second jumps. It works with Spotify and other media apps.
- **Phone link:** scan a QR code to send notes and photos, or to set the weather city, a countdown date and world clocks. It only works on your home Wi-Fi.
- **Customise:** a settings panel on the left, Home shrunk into a live preview, and a strip of choices underneath, with photos for wallpapers and samples for clock styles.
- **Wallpaper gallery:** every live wallpaper and photo in rows (mountains, ocean, deserts, forests, sky, city, abstract, then the photo sets and your own photos). The one in focus fills the screen behind the rows, and OK makes it the wallpaper.
- **Quick panel:** the remote's settings button opens it, with volume, eye comfort, sleep timer, Who's watching, inputs and settings. The Back or Home button closes it.
- **Eye comfort:** a dim, warm layer over every app, always on or after sunset.
- **People:** separate profiles, plus kids profiles with chosen apps, a daily time limit and a parent PIN.
- **Art mode:** a full-screen photo with a large clock, the weather and tonight's moon. It opens from the menu and is also the TV's screensaver. Late at night it turns dim and warm, and between photos it draws nothing, so it uses no CPU.
- **Sounds:** optional interface sounds (Soft, Tap or Bubble) and a short greeting when the TV is switched on.

## Layout
- `tv-home/`: the app source (Java, no Gradle). Build it with `VERSION_CODE=N bash tv-home/build.sh`; this needs the Android SDK build-tools and a JDK.
- `tv-backup/UNDO-commands.txt`: adb commands that undo every system change made on the TV.
- `design-plan/`: the design research and plan.
- `docs/screenshots/`: the images in this README, taken on the TV itself.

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

Wallpaper photos come from Unsplash through Lorem Picsum; each photo's author and source are listed in `tv-home/assets/wallpapers/wallpapers.json`. The Abstract 3D wallpapers were rendered for this project. Video wallpapers come from Pexels under the Pexels License and are listed in `tv-home/assets/videos.json`. Home downloads all of them in the background, so each plays as soon as it is chosen. They play in 4K (or HD, to save storage) through tunneled playback: the decoder hands frames straight to the TV's video hardware, which keeps Home smooth while a 4K clip runs.

Pexels serves its 4K 60 fps clips as H.264, which this TV's decoder only plays at about 40 fps. Re-encoded as HEVC, the same clips play at a full 60 fps. On a Mac, `bash tv-home/load-videos.sh <tv-ip:5555>` downloads every clip, converts it with `avconvert` and pushes it to the TV, and Home then skips its own download.
