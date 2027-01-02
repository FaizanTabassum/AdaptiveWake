# AdaptiveWake

A recurring Wear OS alarm with an optional Android companion. Set your latest wake time, let the watch look for light sleep, and see how long you took to get up.

[Try the demo](https://faizantabassum.github.io/AdaptiveWake/) · [v0.8.0 downloads](https://github.com/FaizanTabassum/AdaptiveWake/releases/tag/v0.8.0) · [Setup and build guide](DEVELOPMENT.md)

## Get started

1. Install [AdaptiveWake-watch.apk](https://github.com/FaizanTabassum/AdaptiveWake/releases/download/v0.8.0/AdaptiveWake-watch.apk) on a Wear OS 3+ watch. On a Mac with Android Platform Tools, extract [AdaptiveWake-Mac.zip](https://github.com/FaizanTabassum/AdaptiveWake/releases/download/v0.8.0/AdaptiveWake-Mac.zip) and open `Watch.command`. Open the app on the watch and allow alarms, notifications and heart rate.
2. Tap **Add alarm**. Turn the bezel to change hours, tap **Next**, set minutes, then tap **Done**. Pick your days and **Save alarm**. New alarms default to every day. Existing one-time alarms stay one-time until you edit them.
3. For automatic sleep tracking on recurring nights, tap **Auto tracking** and allow background heart rate if supported. Otherwise tap **Track now** before bed. The fixed alarm stays scheduled independently.
4. Optionally install [AdaptiveWake-phone.apk](https://github.com/FaizanTabassum/AdaptiveWake/releases/download/v0.8.0/AdaptiveWake-phone.apk) on your paired Android 11+ phone. Open the app, tap **Refresh** and wait for watch confirmation after saving an alarm. Use matching versions and signing keys on both devices.

## How a morning works

- **Before the alarm** the watch uses heart rate alone. Two consecutive confident light sleep estimates inside your 15–60 minute window can start an early ring. Without a match the fixed time is the fallback.
- **Dismiss** pauses the ring for a three-minute wake check. The watch looks for consecutive awake estimates and sustained wrist movement. Missing or uncertain readings cause another ring. Each retry requests maximum alarm sound and vibration. The watch restores the previous alarm volume after ringing unless you adjusted it.
- **Snooze** pauses for 5, 10 or 15 minutes. An earlier fixed deadline can shorten a pause. An unanswered alarm rings for five minutes and retries after a pause.
- **I’m awake** ends this occurrence immediately. Your next repeat stays set. Use this if you are awake but sitting still or the sensors are unavailable.
- **Mornings** on the phone shows the last 30 completed alarms, a seven-alarm average, first ring, first dismissal, snoozes and ring counts. Wake time is either your confirmation or the end of a successful check. It is an estimate of when you got up.

**Test release.** Try it while awake with the screen off and keep an independent backup alarm. Motion, sleep estimates, delivery, sync and battery use still need real hardware testing. Watch settings can limit volume, vibration and full-screen alerts.

## Data

The watch stores heart rate logs locally. It checks movement in memory only after Dismiss. The Wear OS Data Layer exchanges schedules and morning summaries with the companion. Neither release app requires a microphone, internet permission or account. Keep personal sensor files out of public issues.

[Model, evaluation and attribution](PULSE.md) · [Developer notes](DEVELOPMENT.md) · [Report an issue](https://github.com/FaizanTabassum/AdaptiveWake/issues)

Made by [Faizan Tabassum](https://github.com/FaizanTabassum). Also on Wear OS · [GalaxyReels](https://faizantabassum.github.io/galaxyreels/).
