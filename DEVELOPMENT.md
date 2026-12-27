# AdaptiveWake · Watch guide and development

[Back to overview](README.md) · [Interactive demo](https://faizantabassum.github.io/AdaptiveWake/#demo)

**Builds and data** — The downloadable preview is signed with a release key. In `Watch.command`, **4** installs the locally signed build, and **3** copies a [Pulse lab summary](PULSE.md#compare-a-night-with-samsung-health) after you export it. **1** installs a development build signed with a different key so the raw sensor CSV can be read with ADB. Android will reject an in-place switch between the two signatures. Export any data you need before uninstalling a debug build. Uninstalling erases the app’s local history and alarm. Use the same build type for updates.

## Set an alarm

1. Tap the large time or scroll to **Edit latest time**. Swipe the hour and minute wheels, then tap **Done**. Check **Today** or **Tomorrow** on the main screen.
2. Tap the mode name or scroll down to switch modes. In Deadline, tap **Window** to cycle through 15, 30, 45 and 60 minutes. The default is 30 minutes. Recovery starts with a suggested time about 10 hours ahead. Each mode remembers the last time you edited.
3. Tap **Set alarm**. Enable notifications and exact alarm access if prompted, then retry if the watch sent you to Settings. Heart rate is optional for movement modes. Pulse lab needs it to estimate stages. Confirm the watch shows **Set** and the expected latest time.
4. **Cancel alarm** ends tracking and removes the wake plan. **Keep fixed alarm only** in the recording notification ends sensor tracking while leaving the backup armed. When the alarm rings, dismiss it on the watch or through the alarm notification. Dismissing also cancels that night's backup.

| Mode | When it rings |
| --- | --- |
| Deadline | First detected wake opportunity inside the chosen window. Otherwise the selected latest time. |
| Recovery | First detected wake opportunity after 8 hours of estimated sleep, or when the live estimate reaches 9 hours. The selected latest time takes priority even if fewer than 8 hours have accumulated. |
| [Pulse lab](PULSE.md) | Fixed time only. The watch records experimental pulse-based stages and a silent wake suggestion. |

In Deadline and Recovery, a wake opportunity means two consecutive active 30-second windows immediately after estimated sleep, with fresh accelerometer data and no reported loss of skin contact. Sensor batching, classification and the extra 30-second buffer delay live decisions. The nine-hour threshold refers to the **reported estimate**. These rules do not identify sleep stages.

The watch requests its system alarm tone and a repeating vibration. Alarm volume, watch settings and notification permissions affect delivery. If the full-screen view does not appear, open the app or its notification. Ringing times out after five minutes. An unanswered early ring leaves the later fixed alarm in place. If the fixed time arrives during an early ring, the timer restarts without layering two sounds.

## Install and test on the watch

1. Put the watch and Mac on the same Wi-Fi. On the watch, enable ADB debugging and Wireless debugging in Developer options. See [Google's pairing guide](https://developer.android.com/training/wearables/get-started/debug-wifi).
2. With a debug APK built, double-click `Watch.command` in Finder and choose **1**. For a new pairing, enter the address and port under **Pair new device**, then the pairing code. Return to the main Wireless debugging screen for the connection address and port. Turn wireless debugging off after installation.
3. **Check the backup first.** Set Deadline two or three minutes ahead. Use **Keep fixed alarm only** in the recording notification, leave the watch screen off, then verify the time, sound, vibration and dismiss action. Repeat with **Cancel alarm** and verify it stays silent.
4. **Check early waking.** Set Deadline 20 minutes ahead with a 30-minute window. Keep the watch on and sit still for 12 minutes. Move your wrist while walking for at least two minutes. An early ring is possible if the recorder classified the quiet period as sleep. Dismiss it and confirm no second ring at the original deadline. For an estimate-only session, choose **Test without alarm**, mark quiet wakefulness with **I’m awake**, then **Stop & save**.
5. On a debug build, to inspect the CSV locally, enable wireless debugging again and run `Watch.command` with **2**. Skip pairing if already paired. This copies the newest session to `sensor-data/` and prints its report. With the local Unity toolchain it also replays the sleep timeline and highlights mismatches with your taps. Turn off debugging after transfer.

If the watch is already connected, use `./Watch.command install SERIAL` or `./Watch.command report SERIAL` with its exact serial from `adb devices`. The Mac helper installs the debug build. Stop any session before reinstalling. The helper checks that the selected device is a watch.

**What to look for** — At the requested 5 Hz, ten minutes would yield about 3,000 motion samples. Hardware rates vary. Long gaps during screen-off time, no motion, no valid pulse or an incomplete log are useful findings. Heart rate can be reported only on changes, so pulse intervals alone do not prove data loss. Compare a longer test against a similar period without logging before judging battery cost. No watch measurements have been verified yet.

## How the movement estimate works

These are uncalibrated engineering defaults for testing. Stillness while reading, lying awake or leaving the watch on a desk can produce false sleep. Movement during sleep can cause false awakenings. These movement modes have no validated stage or accuracy measurements. See [Pulse lab](PULSE.md) for the separate experiment.

1. `SleepEstimator.kt` divides elapsed sensor time into 30-second windows. Each second is marked active if two adjacent accelerometer readings within one second differ by at least 0.45 m/s² in their three-axis vector. Each window needs valid samples in at least 24 distinct seconds.
2. A window with at most two active seconds is quiet. Twenty consecutive quiet windows confirm estimated sleep, backdated to the start of that ten-minute stretch. Shorter runs are labelled **Settling** and excluded from the total.
3. Two consecutive active windows after onset mark one wake event, backdated to the first. One active window followed by a quiet window is treated as a turn. An unresolved active window at the end remains **Unknown**. The same ten-minute rule applies to returning to sleep.
4. Poor motion coverage or explicit heart-sensor loss of contact resets the count. Those windows stay **Unknown** and add no sleep or wake events. After loss of contact, scoring resumes the window after the next valid pulse. Missing heart permission or infrequent BPM updates alone do not block motion scoring. Pulse values do not determine sleep depth.
5. Live details lag by one extra window for batching. Stop recalculates from all complete windows up to 12 hours. The final partial window is excluded. **I’m awake** adds a reference marker to the log without changing the estimate. A tap can itself cause movement.

Replay a CSV from any release with `./tools/offline-build.sh --replay sensor-data/FILENAME.csv`. For movement, the watch and Mac use the same Kotlin code. For Pulse lab, replay displays the stage timeline and any silent pick saved on the watch. Each displays clock times in its local time zone. The Mac prints the timeline without modifying the CSV. Mismatches are useful for calibration, and one matching tap does not validate an entire night.

## How it works

- `WakePolicy.kt` evaluates the live sleep estimate. `Alarms.kt` schedules a one-shot Android alarm clock event before tracking starts. It stores the active plan in device-protected preferences for boot recovery. The time is a fixed instant based on the local time zone when armed. Travel will change its displayed time. The next occurrence is used on a repeated clock hour, and nonexistent times shift forward across a daylight-saving gap.
- `RingService.kt` runs independently from `RecorderService.kt`. Early and fixed events have distinct identities. Each night has a unique ID to reject old intents. The boot and update receiver attempts to restore the fixed alarm, with a five-minute grace period for late delivery. Sensor recording never restarts automatically.
- The recorder stops after 12 hours. If the latest time is farther away, only the fixed alarm remains afterward. Force-stopping the app, losing exact alarm access, clearing storage, a flat battery or device-specific background restrictions can prevent delivery. Reopen the app and check the plan after a restart or permissions change.
- `RecorderService.kt` uses a foreground health service and a worker thread. It requests accelerometer data every 200 ms and optional heart rate every second with up to 30 seconds of batching. The service prefers wake-up sensors with a hardware buffer. It holds no continuous wake lock. Delivery depends on the watch.
- `SessionLog.kt` writes buffered CSV using sensor timestamps relative to session start. Unix time is anchored at start. Different streams can arrive out of order. Motion includes gravity in m/s². Pulse is in bpm. Unreliable and off-wrist events remain in the CSV but are excluded from valid counts.
- Battery and file flush checkpoints run on the next callback after a minute. Stop requests a final sensor flush with a three-second timeout. A 12-hour limit is checked on events and by a timer, so suspension can delay it. The service does not restart after process death.
- `tools/report.py` measures intervals separately per stream, including start and end gaps. Run `python3 tools/report.py sensor-data/FILENAME.csv` to revisit a recording.

The app requests no internet access and disables app backup. Files stay under the watch app's private `files/sessions/` directory until you clear its storage or uninstall. Export works via ADB with the debug build. Exported files contain personal data. Keep them private and outside Git. Clearing watch storage does not remove Mac copies.

## Build and test

**Android Studio or Gradle** — JDK 17, Android SDK 36 and internet access for the first dependency download. Set the SDK path in Android Studio or with `ANDROID_HOME`. Run `./gradlew :wear:assembleDebug`. Output is `wear/build/outputs/apk/debug/wear-debug.apk`.

**Offline Mac build** — Run `./tools/offline-build.sh`. It uses the Android SDK, JDK and Kotlin compiler bundled with Unity 6000.6.4f1 Android Build Support and Python 3. Set `UNITY_ANDROID_PLAYER` if installed elsewhere. It runs the host checks, builds and verifies `build/offline/AdaptiveWake-debug.apk`. The installer uses the newer of the Gradle and offline debug APKs.

**Host tests** — Run `./tools/offline-build.sh --test` for Kotlin checks, Python report tests and a simulated nine-hour CSV with an initial active period, one wake event, a 90-second outage and two reference markers. The tests verify the expected 8h 44m 30s estimate and the deliberate quiet-awake mismatch. Run `python3 -m unittest discover -s tests` for just the Python tests. Simulated readings cannot establish hardware compatibility, overnight reliability or power consumption.

The alarm tests exercise window boundaries, interrupted sleep, stale deliveries, overnight time selection, clock changes, live motion and the recovery cap. Verify fixed and early delivery on real hardware before relying on the alarm.

## Experimental light sleep alarm

This opt-in build pairs a phone and watch. The published 0.4.0 watch APK continues to work on its own. The paired build uses a separate application ID so the two versions can coexist. Check both apps for active alarms before testing.

1. Obtain [Android SDK sandbox access](https://sleepcycle.com/partnerships/sdk-sandbox-request) for `dev.adaptivewake.stage` with `realTimeSleepStaging` enabled. Follow the [vendor licence](https://sdk.sleepcycle.com/en/license/). Keep keys off GitHub and out of builds. Distribution requires separate authorization.
2. With the Android SDK, JDK 17 and internet access, run `./gradlew -PstageAlarm=true :wear:assembleStages :phone:assembleDebug`. Install `wear/build/outputs/apk/stages/wear-stages.apk` on the watch and `phone/build/outputs/apk/debug/phone-debug.apk` on its paired phone. Use the same debug signing key for both. The standalone Mac installer does not install these builds.
3. Choose **Light sleep** in **AdaptiveWake Stages** on the watch. Pick a latest time within 12 hours and set a 15, 30, 45 or 60 minute window. Set the alarm first. It schedules the fixed alarm locally and skips wrist recording.
4. Enter the authorized key on the phone for this session. Tap **Start microphone analysis** and allow the permissions. Check for a listening status. Keep the phone plugged in near the bed. Stop the microphone from the phone app or its notification. Cancelling the watch alarm also stops analysis on the next link check, normally within about a minute.

The phone uses [live predictions](https://sdk.sleepcycle.com/en/android/) with audio enabled and accelerometer input disabled. The app requests no audio clips, disables optional SDK analytics and error reporting, and clears SDK state when the session ends. Authorization uses the network. The paired apps exchange alarm identifiers, timing and control messages through the Wear OS Data Layer. No recordings or stage history are sent to the watch.

The initial experimental rule requires two consecutive light sleep estimates with probability at least 65% each. Both must end inside the window, 25–35 seconds apart, and the latest estimate must be at most 45 seconds old. Missing audio, other stages and low confidence interrupt the pair. The watch rechecks the alarm ID, times and window. Only one early ring can be scheduled per night. If the phone cannot confirm the link or the key is unavailable, the watch keeps its fixed alarm. Stopping the phone does not cancel that alarm.

Run `./tools/offline-build.sh --test` for simulated cases. On real devices, first try a fixed deadline two minutes ahead with the phone off, then test cancellation, denied permissions, disconnection, screen-off tracking and overnight battery use. Keep an independent backup. No live stage accuracy or alarm reliability has been verified.

## Artwork and packaging

The repository includes the artwork. To redraw the shared app and web backgrounds and rebuild the social card, install Node.js and the `sharp` package, then run `node tools/art.cjs` and `node tools/cover.cjs` from the project root. The card and interactive demo use the same watch mockup in `docs/assets/case.webp`. Its circular display is centered and spans 540/760 of the image width.

The maintainer's offline release command is `./tools/offline-build.sh --release`. It expects a local PKCS12 keystore in `.signing/wake.p12` with alias `adaptivewake` and its password in `.signing/password`. Neither belongs in Git. Use the debug build for development. The release script signs the non-debuggable APK and writes its SHA-256 checksum alongside it.
