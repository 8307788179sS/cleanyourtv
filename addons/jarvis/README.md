# Jarvis

A voice assistant for the TV in Hinglish: press OK on the card, speak, and Jarvis answers aloud in a sentence
or two, and can open an app, play or pause, change the volume, go Home or start the screensaver. Speech is
turned into text by Android's own speech service; the text is answered by Claude through the Anthropic API,
with your own API key. Without a key, the card simply opens Google Assistant.

![The Jarvis card on Home](screenshot.jpg)

- **The overlay:** a glossy sphere that swells with your voice, the live transcript, and the answer below it.
  Buttons: *Phir se poochho* (ask again), *Jarvis: On/Off*, *Google Assistant*. Back closes it.
- **Speech to text:** Android's `SpeechRecognizer` (on Android TV that is the Google app's recogniser), Hindi
  (`hi-IN`) first, Indian English (`en-IN`) if Hindi is not offered. The first time, Android asks for the
  microphone permission on screen.
- **The brain:** `claude-opus-5-5` at low effort, through the official Anthropic Java SDK, with the server-side
  refusal fallback on. The system prompt asks for short Hinglish, two sentences at most, and a JSON reply
  `{"say": ..., "action": ...}`.
- **Actions, and only these:** open an installed app by name, play / pause / next / previous, volume up / down
  / set 0-100 / mute / unmute, go Home, start the screensaver (the Ambient Clock add-on if it is set). Anything
  else the model puts in `action` is dropped (`Reply.java`, tested). None of them changes a setting, so there
  is nothing to confirm; a future action that does must ask first.
- **Renewals:** "Netflix kab renew hoga?" is answered from a Subscriptions add-on (`tv.subscriptions.addon`)
  when one is installed; otherwise Jarvis says it has no dates.
- **Errors are spoken and shown,** never a crash: no network, no microphone, no permission, a bad key, rate
  limits.
- **The remote's mic button stays with Google Assistant.** Catching a long press of it needs an accessibility
  key filter, and on this TV family that drops held-key repeats (`docs/TROUBLESHOOTING.md`); Jarvis does not
  install one.

## Privacy

Audio is never recorded or stored by Jarvis and never leaves the TV through it: the speech service returns
text. Only when you press OK, Jarvis sends that text plus a short description of the TV (local time, volume,
the names of the installed apps, and renewal dates if the Subscriptions add-on is there) to the Anthropic API.
No names, accounts or locations. The API key is kept in the app's private storage, written only by adb, and
cannot be read back.

## Set the API key (from a laptop)

Put the key in a file outside any git repository, then:

```bash
adb shell content write --uri content://tv.jarvis.config/key < jarvis-key.txt
adb shell content call  --uri content://tv.jarvis.config --method status      # "key set" / "no key"
adb shell content call  --uri content://tv.jarvis.config --method clear_key   # remove it
```

Writing needs `WRITE_SECURE_SETTINGS`, which only the adb shell holds, so no app on the TV can set or read it.
Never commit the key.

## Permissions

- `INTERNET`: the Anthropic API, only the transcript, only when you press OK.
- `RECORD_AUDIO`: asked on screen; used through Android's speech recogniser while the overlay listens.

No background service, no analytics.

## Build and install

```bash
cd addons/jarvis && ./gradlew testReleaseUnitTest assembleRelease && cd ../..
adb install -r addons/jarvis/app/build/outputs/apk/release/app-release.apk
```

The APK is about 8 MB, most of it the Anthropic SDK and its JSON and HTTP libraries; it only runs while the
overlay is open.

## Tested on

Nokia R4 (Realtek rt2851m), Android TV 11: the card prompt and card, and the no-key path (OK opens Google
Assistant). **Not yet run on a TV with an API key:** listening, the Claude answer, speaking and the actions are
built and their parsing and whitelist are unit-tested, but the full voice -> Claude -> action path has not been
tried on a real set. Expect to fix things the first time it runs.
