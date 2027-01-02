# Light sleep alarm · watch-only sleep staging

AdaptiveWake estimates **awake, light, deep and REM** from wrist heart rate every 30 seconds. A qualifying light sleep pair can trigger an early alarm. Keep an independent backup during testing.

## Try it

1. Use the 0.8.0 watch build. On the development Mac, double-click `Watch.command` to install the signed APK.
2. Choose **Test without alarm** for a short recording, or set a fixed time and a wake window. Grant heart rate access and wear the watch snugly. Keep an independent backup during overnight testing.
3. After at least two minutes, scroll to **Session details**. Check that pulse arrives with the screen off. Sparse readings, lost contact and warm-up time can leave intervals unknown. Tap **Mark awake** to record an independent reference.
4. Stop the test or finish the alarm with **I’m awake**. Read the estimated time in each stage, unknown time, battery change and any light sleep candidate. Compare the pick to how you felt and the recording quality. A watch app's retrospective stage chart cannot establish ground truth.

Sleep staging uses only heart rate. After Dismiss the temporary [wake check](DEVELOPMENT.md#wake-check) also uses wrist movement. The optional phone companion receives morning summaries. A denied permission or failed sensor leaves a successfully armed fixed alarm in place. Local CSV files contain heart rate, available heartbeat timestamps and confidence, sensor status, stage estimates, model scores, awake markers and any light sleep candidate. Keep personal logs private.

## Check beat timing

**Session details** shows **BPM only** when Android cannot register its optional [heartbeat sensor](https://developer.android.com/reference/android/hardware/Sensor#TYPE_HEART_BEAT). **Waiting for beats** means registration succeeded but intervals have yet to arrive. A rising count means the watch is delivering individual peaks. The [Samsung Health Sensor SDK](https://developer.samsung.com/health/sensor/process.html) is a separate partner integration and is absent from this APK.

[BeatWindows](wear/src/main/java/dev/adaptivewake/BeatWindows.kt) calculates the root mean square of successive interval differences (RMSSD) in milliseconds. Each 30-second window needs a valid pulse, at least 20 seconds of beat coverage and 12 successive interval pairs. Missing contact, peak confidence below 0.8, intervals outside 300–2,000 ms or adjacent changes over 20% invalidate the window. The watch waits for both sensor batches before reporting the median of accepted windows. These are experimental quality checks. Wrist pulse variability can differ from ECG measurements.

The staging model still uses BPM alone. The training data lacks individual beat timings. No beat intervals are inferred from BPM, and the new measurements cannot trigger an alarm. **Awake checks** counts one check per distinct tapped interval and reports unknown intervals separately.

## Compare a night with Samsung Health

1. Before starting a new session, tap **Export last night** in Light sleep and confirm **Save**. The watch writes a CSV to shared `Download/AdaptiveWake`. It contains timestamps, stage estimates and scores, RMSSD summaries, battery levels, awake markers and the light sleep candidate. Raw sensor readings stay in the app.
2. On the Mac, put one Samsung Health `*sleep_stage*.csv` file in the ignored `sensor-data/` directory. Run `./Watch.command summary` in Terminal to copy the newest exported summary and compare. Without a matching reference file you still get a signal report. Delete shared CSV copies after transfer and turn off wireless debugging.
3. To compare two files already on the Mac, run the command below with their actual names.

```sh
python3 tools/report.py sensor-data/pulse-EXAMPLE.csv --samsung sensor-data/com.samsung.health.sleep_stage.EXAMPLE.csv
```

The reader accepts [Samsung stage codes](https://developer.samsung.com/health/android/data/api-reference/com/samsung/android/sdk/healthdata/HealthConstants.SleepStage.html) 40001–40004 or the text labels awake, light, deep and REM. Times may be Unix milliseconds or ISO dates. Dates without an explicit offset are read as UTC. Check that your export uses this convention. The report measures agreement by overlapping duration and shows Samsung's estimate at the light sleep candidate. Gaps and unknown stages are excluded. Conflicting reference intervals are rejected. Agreement with another wearable cannot establish clinical accuracy.

## What the model sees

[PulseWindows](wear/src/main/java/dev/adaptivewake/PulseStages.kt) averages reliable 30–200 BPM readings into five-second bins. Each decision uses only completed bins, with no interpolation. It requires at least two occupied bins in the last 30 seconds, six in the last two minutes and a reading within 15 seconds of the boundary. Unreliable contact or a gap over one minute restarts warm-up.

The model uses elapsed time and 35 features from the preceding 30 seconds, 2, 5, 15 and 30 minutes. These describe sample coverage, pulse relative to the wearer's recent baseline, spread, changes and trend. The input is BPM. It does not provide raw optical waveforms or beat-to-beat heart rate variability. A 24-unit hidden layer produces four scores. Each update blends 55% new scores with 45% previous scores and resets after unknown intervals. Scores are uncalibrated.

[LightDetector](shared/StageWindow.kt) requires two consecutive light estimates scoring at least 0.65 inside the selected window. They must be 25–35 seconds apart and at most 45 seconds old when processed. The first eligible pair creates one candidate. The watch rechecks the timestamps and active plan before scheduling the early alarm. A logged candidate does not prove delivery.

## Benchmark

Exploratory five-fold cross-validation on 31 participants in the [PhysioNet Sleep-Accel study](https://doi.org/10.13026/hmhs-py35). Each participant and both versions of their data stay in a single fold. Normalization and fitting only use training participants. The final bundled model was refit on all 31 after evaluation. These results informed development and still need independent replication.

The reference is laboratory polysomnography. Scores 0, 1+2, 3 and 5 correspond to awake, light, deep and REM. The 438 intervals coded −1 and 356 coded 4 were excluded from training targets and metrics. Neither code is assigned to a stage in the dataset's published mapping. The wrist recordings came from Apple Watches. Device differences, timing of session start and user population can affect results.

| Method | Coverage of 26,417 labelled intervals | Accuracy on scored intervals | Balanced accuracy | Macro F1 |
| --- | ---: | ---: | ---: | ---: |
| Always light, same intervals | 96.06% | 56.63% | 25.00% | 0.181 |
| Elapsed time only, same intervals | 96.06% | 55.26% | 40.31% | 0.388 |
| Light sleep, original timestamps | 96.06% | 67.12% | 62.89% | 0.618 |

Of 25,375 scored intervals, light sleep precision was 75.0% and recall was 71.1%. Just over half of awake intervals were detected. The largest error was mistaking light sleep for REM.

| Lab stage ↓ / prediction → | Awake | Light | Deep | REM |
| --- | ---: | ---: | ---: | ---: |
| Awake | 1,091 | 709 | 52 | 313 |
| Light | 748 | 10,224 | 1,574 | 1,824 |
| Deep | 15 | 1,002 | 2,125 | 67 |
| REM | 257 | 1,704 | 78 | 3,592 |

**Sparse signal test.** Android's [heart rate sensor](https://source.android.com/docs/core/interaction/sensors/sensor-types#heart_rate) reports changes. Training includes a second pass dropping consecutive equal BPM readings. Replaying that pattern with a simulated 30-second delivery delay produced **65.05% coverage and 63.72% accuracy**. This stress test approximates one possible delivery pattern. It cannot establish Galaxy Watch coverage or battery life.

**Silent alarm simulation.** The watch recorder replayed held-out nights with a deadline at the end of each recording and a 30-minute window. Both timestamp scenarios produced the same aggregate counts. There were 21 picks and 10 nights without a pick. At the simulated delivery instant, 14 picks landed in light sleep, 4 in REM and 3 in wakefulness. A uniformly sampled eligible time on the same nights would be light about 48% of the time. This small sample cannot establish that waking there feels better.

## Reproduce locally

Download the [v1.0.0 archive](https://physionet.org/content/sleep-accel/1.0.0/#files) outside the repository. Use the [offline Mac toolchain](DEVELOPMENT.md) and NumPy (tested with 2.5.2).

```sh
./tools/offline-build.sh --train-pulse ~/Downloads/sleep-accel-1.0.0.zip
./tools/offline-build.sh --test
./tools/offline-build.sh
```

[PulseStudy.kt](tools/PulseStudy.kt) checks archive hashes and reads only heart rate and labels. [train_pulse.py](tools/train_pulse.py) evaluates participant folds, replays the watch policy, compares Kotlin and NumPy scores within 1e-8 and replaces the model asset once checks pass. No recordings are bundled. The APK runs locally without Python.

## Attribution

Contains information from O. Walch (2019), [Motion and heart rate from a wrist-worn wearable and labeled sleep from polysomnography, version 1.0.0](https://doi.org/10.13026/hmhs-py35), PhysioNet, made available under the [Open Data Commons Attribution License v1.0](https://opendatacommons.org/licenses/by/1-0/).

- Walch, Huang, Forger & Goldstein (2019), [original study](https://doi.org/10.1093/sleep/zsz180), SLEEP.
- Pollard et al. (2026), [PhysioNet as a global platform for biomedical research](https://doi.org/10.1038/s44360-026-00096-z), Nature Health.
