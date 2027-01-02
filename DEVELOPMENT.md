# AdaptiveWake · Watch guide and development

[Back to overview](README.md) · [Interactive demo](https://faizantabassum.github.io/AdaptiveWake/#demo)

**Builds and data** — Double-click `Watch.command` for the signed build. In Terminal, `./Watch.command summary` copies an exported [sleep summary](PULSE.md#compare-a-night-with-samsung-health). Use `./Watch.command install` for a debug build. Android will reject an in-place switch between the two signatures. Export any data you need before uninstalling a debug build. Uninstalling erases the app’s local history and alarm. Use the same build type for updates.

## Set an alarm

1. On the watch tap **Add alarm**. A bezel turn moves the highlighted number by one step. Tap **Next** for minutes, then **Done**. You can also tap the number you want and swipe it vertically.
2. Tap the repeat row to choose Once, Every day, Weekdays, Weekends or custom days. Scroll down for the light sleep window and snooze length. Tap **Save alarm**. Tap a saved time to edit it or its switch to turn it off. Up to 16 alarms are supported.
3. Once an alarm is on, **Auto tracking** requests background pulse access. Where granted, the watch tries to start tracking an hour before the sleep window. Otherwise open the watch app before bed and select **Track now**. Watch-created alarms within 11 hours also try to start monitoring immediately. The monitoring session is limited to 12 hours. Only the next alarm gets light sleep monitoring, each enabled alarm has a separate exact deadline.
4. Use **Dismiss** for a three-minute wake check, **Snooze** for a timed pause or **I’m awake** to finish the current occurrence. A pending earlier fixed deadline takes priority. If full-screen alerts are unavailable, open the watch app or notification. If left unanswered, the alarm pauses after five minutes and retries. Retries request maximum alarm volume and vibration. Device policies may constrain either.

## Android companion

Install the phone APK on the paired Android 11+ phone and the watch APK on Wear OS 3+. Both use the same application ID and must have the same signing certificate. Open the watch app to grant permissions. Open the phone app and tap **Refresh**. An alarm change completes only on a reply from the watch. If the connection drops during a save, refresh and verify the schedule before trying again.

The shared rules in [Schedule.kt](shared/Schedule.kt) use local calendar dates. The watch stores the next occurrence, alarm state and up to 30 reports in device-protected app storage. Each new occurrence has a fresh token. The phone caches the last snapshot privately. A Wear OS request synchronizes edits and retrieves the latest snapshot, including results from disconnected mornings. Data Layer events update the open companion. Raw pulse logs and movement samples never enter the sync payload.

## Wake check

The [wake check](shared/WakeCheck.kt) requires two consecutive awake estimates scoring at least 0.65 from after dismissal. The latest must be within 45 seconds. It also requires movement in three separate ten-second intervals, including recent movement within the last minute. The first five seconds are ignored to avoid counting motor vibration. Contact loss resets evidence. Missing readings cause a retry. These thresholds are experimental and are independent of the [early sleep alarm](PULSE.md).

## Install and test on the watch

1. Put the watch and Mac on the same Wi-Fi. On the watch, enable ADB debugging and Wireless debugging in Developer options. See [Google's pairing guide](https://developer.android.com/training/wearables/get-started/debug-wifi).
2. Double-click `Watch.command` in Finder. For first setup, tap **Pair new device** and enter the six-digit code on your Mac. If the Mac is already paired, keep the main **Wireless debugging** screen open. The installer tries the advertised connection port once. If prompted, enter the current port after the colon on the main **Wireless debugging** screen. If the address is missing or wrong, enter the full IP and port from that screen. The installer verifies the watch and the installed version. Turn off wireless debugging afterwards. The latest connection check is in `build/offline/watch-connection.log`. It omits addresses, device identifiers and codes.
3. **Check the backup first.** Set the alarm two or three minutes ahead. Use **Keep fixed alarm only** in the recording notification, leave the watch screen off, then verify the time, sound, vibration and dismiss action. Dismiss, leave it still and check the retry. End with **I’m awake** and verify that the next repeat is scheduled.
4. **Check early waking.** Keep an independent backup. Wear the watch overnight. Compare the light sleep candidate with actual alarm delivery. Confirm that a completed check ends only this occurrence. Try a snooze, a second dismissal, a reboot and a phone disconnect. Check the report after reconnecting.
5. On a debug build, to inspect the CSV locally, enable wireless debugging again and run `./Watch.command report`. This copies the newest session to `sensor-data/` and prints its report. With the local Unity toolchain it also replays the sleep timeline and highlights mismatches with your taps. Turn off debugging after transfer.

If the watch is already connected, use `./Watch.command install SERIAL` or `./Watch.command report SERIAL` with its exact serial from `adb devices`. Stop any session before reinstalling. The helper checks that the selected device is a watch.

Check pulse coverage, unknown periods and battery use with the screen off. The motion replay tools are for historical recordings only. Post-dismiss movement is never written to a sensor log.

## Build and test

**Android Studio or Gradle** — JDK 17, Android SDK 36 and internet access for the first dependency download. Set the SDK path in Android Studio or with `ANDROID_HOME`. Run `./gradlew :wear:assembleDebug :companion:assembleDebug`. Outputs are `wear/build/outputs/apk/debug/wear-debug.apk` and `companion/build/outputs/apk/debug/companion-debug.apk`.

**Offline Mac build** — Run `./tools/offline-build.sh`. It uses the Android SDK, JDK and Kotlin compiler bundled with Unity 6000.6.4f1 Android Build Support and Python 3. Set `UNITY_ANDROID_PLAYER` if installed elsewhere. The Wearable Play Services and AndroidX versions listed in the script must already be in the local Gradle cache. The script runs the host checks, builds and verifies `build/offline/AdaptiveWake-debug.apk` and `build/offline/AdaptiveWake-phone-debug.apk`. The installer uses the newer of the Gradle and offline debug APKs.

**Host tests** — Run `./tools/offline-build.sh --test` for Kotlin checks, Python report tests and a simulated nine-hour CSV with an initial active period, one wake event, a 90-second outage and two reference markers. The tests verify the expected 8h 44m 30s estimate and the deliberate quiet-awake mismatch. Run `python3 -m unittest discover -s tests` for just the Python tests. Simulated readings cannot establish hardware compatibility, overnight reliability or power consumption.

Run `bash tests/installer.sh` for a mock ADB installation and `node tests/demo.cjs` for the website flow. Alarm tests cover day masks, DST, stale actions, repeated dismissals and combined wake evidence. Verify fixed and early delivery on real hardware before relying on the alarm.

## Separate licensed microphone experiment

This optional developer experiment is excluded from the release apps. Its legacy module is named `phone`. The public Android app is `companion`. The paired build uses a separate application ID so the two versions can coexist. Check both apps for active alarms before testing.

1. Obtain [Android SDK sandbox access](https://sleepcycle.com/partnerships/sdk-sandbox-request) for `dev.adaptivewake.stage` with `realTimeSleepStaging` enabled. Follow the [vendor licence](https://sdk.sleepcycle.com/en/license/). Keep keys off GitHub and out of builds. Distribution requires separate authorization.
2. With the Android SDK, JDK 17 and internet access, run `./gradlew -PstageAlarm=true :wear:assembleStages :phone:assembleDebug`. Install `wear/build/outputs/apk/stages/wear-stages.apk` on the watch and `phone/build/outputs/apk/debug/phone-debug.apk` on its paired phone. Use the same debug signing key for both. The standalone Mac installer does not install these builds.
3. Choose **Mode · LIGHT** in the alarm editor for **AdaptiveWake Stages** on the watch. Pick a latest time within 12 hours and set a 15, 30, 45 or 60 minute window. Set the alarm first. It schedules the fixed alarm locally and skips wrist recording.
4. Enter the authorized key on the phone for this session. Tap **Start microphone analysis** and allow the permissions. Check for a listening status. Keep the phone plugged in near the bed. Stop the microphone from the phone app or its notification. Cancelling the watch alarm also stops analysis on the next link check, normally within about a minute.

The phone uses [live predictions](https://sdk.sleepcycle.com/en/android/) with audio enabled and accelerometer input disabled. The app requests no audio clips, disables optional SDK analytics and error reporting, and clears SDK state when the session ends. Authorization uses the network. The paired apps exchange alarm identifiers, timing and control messages through the Wear OS Data Layer. No recordings or stage history are sent to the watch.

The initial experimental rule requires two consecutive light sleep estimates with probability at least 65% each. Both must end inside the window, 25–35 seconds apart, and the latest estimate must be at most 45 seconds old. Missing audio, other stages and low confidence interrupt the pair. The watch rechecks the alarm ID, times and window. Only one early ring can be scheduled per night. If the phone cannot confirm the link or the key is unavailable, the watch keeps its fixed alarm. Stopping the phone does not cancel that alarm.

Run `./tools/offline-build.sh --test` for simulated cases. On real devices, first try a fixed deadline two minutes ahead with the phone off, then test cancellation, denied permissions, disconnection, screen-off tracking and overnight battery use. Keep an independent backup. No live stage accuracy or alarm reliability has been verified.

## Artwork and packaging

The repository includes the artwork. To redraw the shared app and web backgrounds and rebuild the social card, install Node.js and the `sharp` package, then run `node tools/art.cjs` and `node tools/cover.cjs` from the project root. The card and interactive demo use the same watch mockup in `docs/assets/case.webp`. Its circular display is centered and spans 540/760 of the image width.

The maintainer's offline release command is `./tools/offline-build.sh --release`. It expects a local PKCS12 keystore in `.signing/wake.p12` with alias `adaptivewake` and its password in `.signing/password`. Neither belongs in Git. Use the debug build for development. The release script signs both non-debuggable APKs and writes their SHA-256 checksums.
