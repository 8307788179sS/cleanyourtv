# Ambient Clock

A screensaver of a flat landscape that follows the real sky: a big clock with hills and pines in front of
its lower half, a greeting with your name and the date, and frosted glass pills for the weather and the
next sunrise or sunset. Drawn in code, about one frame a second.

![Ambient Clock at night](screenshot.jpg)

- **The sky follows your city's real sunrise and sunset**, worked out on the TV (NOAA's equations, no
  network): night is deep blue with twinkling stars and the moon in its real phase, dawn turns pink and
  orange, day is light blue with the sun crossing the sky, dusk goes purple and orange. The colours blend
  over about an hour, and the sun and moon move along an arc.
- **Top left:** "Good evening, <your name>" (morning, afternoon, evening or night by the clock), then the
  date in bold.
- **Bottom left:** "<CITY> / 28° Clear" from Open-Meteo (no key, no account; refreshed at most every 30
  minutes while the screensaver runs and cached on the TV), and "SUNRISE / 6:23 AM", which reads SUNSET
  once the sun is up. Without a connection the last weather stays; with none ever fetched the pill hides.
- **Top right, optional:** a "SUBSCRIPTIONS" panel - each installed streaming app and when it expires - read
  from the my-tv launcher fork (`com.gathin.tvhome.renewals`) or a Subscriptions add-on
  (`tv.subscriptions.addon`), whichever answers; hidden when neither is there or when switched off.
- **Light on a 1 GB TV:** no images except the font, no video. One redraw a second (measured 6 ms a frame
  and near 0 % CPU on a Realtek rt2851m); a short fade when the minute changes; every three minutes the
  whole layout drifts a few pixels against burn-in.

## Settings

The app tile and its card ("Ambient Clock · Preview") open the settings over the scene: your name, a city
search, 12 or 24-hour clock, the renewals panel, "Start after" (Android's idle time before the
screensaver), **Preview** (Left/Right step through real time, dawn, day, dusk and night) and **Set as
screensaver**.

Two of them change Android settings and need a one-time grant from a computer, since Android TV has no
screen for it:

```bash
adb shell pm grant tv.ambientclock android.permission.WRITE_SECURE_SETTINGS   # Set as screensaver
adb shell appops set tv.ambientclock WRITE_SETTINGS allow                      # Start after
```

Without them the buttons say what to run, and Set as screensaver opens Android's screensaver page.

Name and place can also be set from a computer (they stay on the TV; backups are off):

```bash
adb shell content call --uri content://tv.ambientclock.config --method set \
    --extra name:s:"Your Name" --extra city:s:"Your City" --extra lat:d:28.61 --extra lon:d:77.21
```

## Set it as the screensaver over ADB

```bash
adb shell settings put secure screensaver_components tv.ambientclock/.AmbientDream
adb shell settings put secure screensaver_enabled 1
adb shell am start -n com.android.systemui/.Somnambulator    # start it now, to look
```

Undo (back to the TV's own screensaver, or Android's default when the first value was empty):

```bash
adb shell settings put secure screensaver_components "<the value it had before>"
# or, to let Android pick its default again:
adb shell settings delete secure screensaver_components
```

Preview a time of day without waiting: `adb shell am start -n tv.ambientclock/.PreviewActivity --es mode night`
(`dawn`, `day`, `dusk`, `night`).

## Permissions

- `INTERNET`: Open-Meteo weather and the city search, nothing else. No analytics.
- `WRITE_SECURE_SETTINGS` (adb grant only): the Set as screensaver button.
- `WRITE_SETTINGS` (adb appops only): the Start after setting.

It reads the Subscriptions add-on's rows when that is installed, and nothing from other apps. No background
service: it only runs while the screensaver or its settings are on screen.

## Font

Outfit by Rodrigo Fuenzalida, SIL Open Font License 1.1 ([`FONT-LICENSE-OFL.txt`](FONT-LICENSE-OFL.txt)),
the same font the launcher uses.

## Build and install

```bash
cd addons/ambient-clock && ./gradlew testReleaseUnitTest assembleRelease && cd ../..
TV_HOST=<tv ip> tools/venv/bin/python -I tools/tv.py --push addons/ambient-clock/app/build/outputs/apk/release/app-release.apk /data/local/tmp/addon.apk
TV_HOST=<tv ip> tools/venv/bin/python -I tools/tv.py 'pm install -r /data/local/tmp/addon.apk; rm -f /data/local/tmp/addon.apk'
```

## Tested on

Nokia R4 (Realtek rt2851m), Android TV 11: the screensaver started with Somnambulator and from idle, the
real-time sky at midday, forced dawn, day, dusk and night previews, the card and the settings with the
remote.
