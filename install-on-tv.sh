#!/bin/bash
# Installs the custom home screen on a TCL Android TV over the network.
#
#   bash install-on-tv.sh 192.168.0.50            install and switch Home over
#   bash install-on-tv.sh 192.168.0.50 --undo     go back to the TV's own home screen
#
# Before anything changes, the TV's settings and app list are saved to tv-backup/<address>/,
# together with an UNDO.txt for that TV. Nothing is disabled or removed: Google's home screen
# stays installed, it just stops being the one the Home button opens.
#
# The TV needs "Network debugging" (or USB debugging) switched on in its developer options,
# and you must accept the "Allow debugging?" prompt on the TV the first time.
set -euo pipefail
cd "$(dirname "$0")"

TV="${1:?Give the address of the TV, for example: bash install-on-tv.sh 192.168.0.50}"
[[ "$TV" == *:* ]] || TV="$TV:5555"
APK=tv-home/build/CustomHome.apk
DIR="tv-backup/${TV%%:*}"
PKG=com.custom.home
A() { adb -s "$TV" "$@"; }

adb connect "$TV" >/dev/null
A get-state >/dev/null || { echo "Can't reach the TV at $TV. Is network debugging on, and did you accept the prompt?"; exit 1; }

if [ "${2:-}" = "--undo" ]; then
    [ -f "$DIR/UNDO.txt" ] || { echo "No saved state for this TV in $DIR"; exit 1; }
    grep -v '^#' "$DIR/UNDO.txt" | grep -v '^$' | while read -r cmd; do A shell "$cmd" || true; done
    A uninstall "$PKG" || true
    echo "Back to the TV's own home screen."
    exit 0
fi

[ -f "$APK" ] || { echo "Build the app first: VERSION_CODE=1 bash tv-home/build.sh"; exit 1; }

# 1. Save how the TV is set up now.
mkdir -p "$DIR"
if [ ! -f "$DIR/UNDO.txt" ]; then
    for ns in global secure system; do A shell settings list "$ns" > "$DIR/settings-$ns.txt"; done
    A shell pm list packages > "$DIR/packages-all.txt"
    HOME_NOW=$(A shell cmd package resolve-activity --brief -c android.intent.category.HOME -a android.intent.action.MAIN | tail -1 | tr -d '\r')
    SAVER_NOW=$(A shell settings get secure screensaver_components | tr -d '\r')
    {
        echo "# Undo for $TV, saved $(date)"
        [ -n "$HOME_NOW" ] && echo "cmd package set-home-activity --user 0 $HOME_NOW"
        echo "settings put secure screensaver_components $SAVER_NOW"
        echo "settings put secure enabled_accessibility_services null"
        echo "settings put secure accessibility_enabled 0"
        echo "dpm remove-active-admin --user 0 $PKG/.Admin"
        echo "appops set $PKG WRITE_SETTINGS default"
        echo "settings put system sound_effects_enabled $(A shell settings get system sound_effects_enabled | tr -d '\r')"
        MINR=$(A shell settings get system min_refresh_rate | tr -d '\r')
        if [ "$MINR" = "null" ]; then echo "settings delete system min_refresh_rate"; else echo "settings put system min_refresh_rate $MINR"; fi
    } > "$DIR/UNDO.txt"
    echo "Saved the TV's current setup to $DIR"
fi

# 2. Install and make it the home screen.
A install -r "$APK"
A shell cmd package set-home-activity --user 0 "$PKG/.HomeActivity"

# 3. Permissions, each one optional and each one undone by UNDO.txt or by uninstalling.
A shell appops set "$PKG" GET_USAGE_STATS allow                       # recent apps, screen time
A shell cmd notification allow_listener "$PKG/$PKG.MediaListener"     # Now playing widget
A shell pm grant "$PKG" android.permission.BLUETOOTH_CONNECT || true   # TV status widget
A shell pm grant "$PKG" android.permission.WRITE_SECURE_SETTINGS       # art mode as the screensaver
A shell appops set "$PKG" WRITE_SETTINGS allow                        # brightness in the quick panel
A shell settings put secure enabled_accessibility_services "$PKG/$PKG.TvService"   # quick panel, eye comfort, kids
A shell settings put secure accessibility_enabled 1
A shell dpm set-active-admin --user 0 "$PKG/.Admin" || true          # sleep timer may turn the screen off
# Home runs at 120 Hz. If the TV has 100/120 Hz modes, keep every app in that mode group so
# coming back to Home never switches display modes (a switch blanks the picture for a moment).
# 24/30/60 fps video still plays at 120 Hz and 25/50 fps at 100 Hz.
if A shell dumpsys display | grep -qE 'refreshRate=1[0-9]{2}\.'; then
    A shell settings put system min_refresh_rate 100.0
fi

A shell input keyevent KEYCODE_HOME
echo "Done. To go back: bash install-on-tv.sh ${TV%%:*} --undo"
