[![AdaptiveWake smart alarm on a Wear OS watch with a sunrise dial](docs/assets/cover.jpg)](https://faizantabassum.github.io/AdaptiveWake/)

# AdaptiveWake

**AdaptiveWake is a smart alarm for Wear OS watches.** Wear your watch to bed and set the latest time you want to wake up. The app uses wrist movement to decide whether to ring a little earlier. Everything runs on the watch.

Say you need to be up by **07:00** and choose a 30-minute window. From **06:30**, the watch looks for signs you’re starting to wake. If it detects sustained movement at **06:48**, it can ring then. If you stay still, it rings at **07:00**.

**[Try the interactive watch](https://faizantabassum.github.io/AdaptiveWake/#demo)** · **[Download the signed APK](https://github.com/FaizanTabassum/AdaptiveWake/releases/download/v0.4.0/AdaptiveWake-watch.apk)** · **[Setup](https://faizantabassum.github.io/AdaptiveWake/#install)** · **[Release notes & checksum](https://github.com/FaizanTabassum/AdaptiveWake/releases/tag/v0.4.0)**

> **Early preview · v0.4.0** — Alarm rules and simulated nights pass the automated tests. Overnight delivery, battery use and sleep estimates still need checking on real watches. Keep a separate backup alarm while testing.

**On this development branch** · [Pulse lab](PULSE.md) estimates four sleep stages using heart rate alone. It records a proposed wake time silently and rings at the fixed time. Version 0.6 adds optional beat timing and [offline comparison with Samsung Health](PULSE.md#compare-a-night-with-samsung-health). The 0.4.0 download above uses the two modes below.

## Two ways to wake

![Illustrated watch previews showing Deadline at 07:00 and Recovery at 09:00](docs/assets/modes.jpg)

| Mode | Try it when… | What happens |
| --- | --- | --- |
| **Deadline** | You need to be up by 07:00. | With a 30-minute window, the watch looks for waking movement from 06:30. Choose 15, 30, 45 or 60 minutes. |
| **Recovery** | You have a flexible morning. | The watch counts estimated sleep, excludes detected awakenings and looks for movement after 8 hours. It rings at 9 hours of estimated sleep if you haven't stirred. |

**Your latest time takes priority in both modes.** AdaptiveWake schedules it before recording starts. If tracking stops, the fixed alarm stays armed. Dismissing an early ring clears the backup for that night.

## Get started

1. Download [AdaptiveWake-watch.apk](https://github.com/FaizanTabassum/AdaptiveWake/releases/download/v0.4.0/AdaptiveWake-watch.apk). Use a Wear OS 3+ watch and [pair it with your computer over Wi-Fi](https://developer.android.com/training/wearables/get-started/debug-wifi).
2. With only your watch connected, run `adb install -r AdaptiveWake-watch.apk` from the download folder. Turn wireless debugging off afterwards.
3. Tap the mode name to change it, tap the time to edit it, then **Set alarm**. Allow notifications and exact alarms if prompted. Test a deadline two minutes ahead with the screen off.

No companion app, account or internet permission. Raw sensor records stay on the watch unless you export them from a development build. Pulse lab also lets you save a summary to the watch’s shared Downloads folder. The signed preview and debug versions use different keys. [Read before switching](DEVELOPMENT.md).

## Under the hood

Kotlin · Android SensorManager · AlarmManager · Wear OS

- [Sleep estimator](wear/src/main/java/dev/adaptivewake/SleepEstimator.kt) scores wrist motion in 30-second windows. Gaps stay unknown. Optional heart-rate readings help flag lost contact. Lying still while awake can look like sleep.
- [Wake policy](wear/src/main/java/dev/adaptivewake/WakePolicy.kt) checks the window, estimated sleep total and recent movement. It makes no sleep-stage claims.
- [Alarm service](wear/src/main/java/dev/adaptivewake/RingService.kt) requests the system alarm sound and repeating vibration independently of the recorder.

[Build, test and replay a night](DEVELOPMENT.md) · [Report a problem](https://github.com/FaizanTabassum/AdaptiveWake/issues)

If you test it, include your watch model, Wear OS version, mode, and whether it rang with the screen off. Please leave personal sensor logs out of public issues.

Made by [Faizan Tabassum](https://github.com/FaizanTabassum). Also on Wear OS · [GalaxyReels](https://faizantabassum.github.io/galaxyreels/).
