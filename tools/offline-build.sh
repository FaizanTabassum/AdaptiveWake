#!/usr/bin/env bash
# Offline debug build for a Mac with Unity Android Build Support installed.
set -euo pipefail
cd "$(dirname "$0")/.."
player="${UNITY_ANDROID_PLAYER:-/Applications/Unity/Hub/Editor/6000.6.4f1/PlaybackEngines/AndroidPlayer}"
export JAVA_HOME="${JAVA_HOME:-$player/OpenJDK}"
sdk="${ANDROID_HOME:-$player/SDK}"
export PATH="$JAVA_HOME/bin:$sdk/build-tools/36.0.0:$PATH"
lib="$player/Tools/gradle/lib"
stdlib="$lib/kotlin-stdlib-2.2.21.jar"
android="$sdk/platforms/android-36/android.jar"
src=wear/src/main
out=build/offline
mkdir -p "$out"
compile() {
    java -cp "$lib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 "$@"
}

core="$src/java/dev/adaptivewake"
if [[ ${1:-} == --train-pulse ]]; then
    compile -cp "$stdlib" "$core/SleepEstimator.kt" "$core/PulseStages.kt" "$core/BeatWindows.kt" "$core/SessionLog.kt" shared/*.kt tools/PulseStudy.kt -d "$out/study.jar"
    exec python3 tools/train_pulse.py "${2:?Pass sleep-accel-1.0.0.zip}" "$out/study.jar:$stdlib"
fi
if [[ ${1:-} == --replay ]]; then
    compile -cp "$stdlib" "$core/SleepEstimator.kt" tools/Replay.kt -d "$out/replay.jar"
    exec java -cp "$out/replay.jar:$stdlib" ReplayKt "${2:?Pass a session CSV path}"
fi
compile -cp "$stdlib" "$core/WakePolicy.kt" "$core/SessionLog.kt" "$core/SleepEstimator.kt" "$core/PulseStages.kt" "$core/BeatWindows.kt" shared/*.kt tools/Replay.kt tests/*.kt -d "$out/tests.jar"
java -cp "$out/tests.jar:$stdlib" BeatTestKt
java -cp "$out/tests.jar:$stdlib" PulseTestKt
java -cp "$out/tests.jar:$stdlib" ReplayKt "$out/pulse-simulated.csv" > "$out/pulse-replay.txt"
grep -Fq 'Silent pick' "$out/pulse-replay.txt"
grep -Fq 'LIGHT  3m 30s' "$out/pulse-replay.txt"
java -cp "$out/tests.jar:$stdlib" StageTestKt
java -cp "$out/tests.jar:$stdlib" WakeTestKt
java -cp "$out/tests.jar:$stdlib" SleepTestKt
java -cp "$out/tests.jar:$stdlib" SessionTestKt "$out/simulated.csv"
python3 -m unittest discover -s tests
python3 tools/report.py "$out/simulated.csv"
java -cp "$out/tests.jar:$stdlib" ReplayKt "$out/simulated.csv" | tee "$out/replay.txt"
grep -Fq 'Est. sleep  8h 44m 30s' "$out/replay.txt"
grep -Fq 'Marked awake • estimate: Likely asleep (mismatch)' "$out/replay.txt"
grep -Fq 'Marked awake • estimate: Awake' "$out/replay.txt"
if [[ ${1:-} == --test ]]; then exit 0; fi

# Release and development packages use separate keys. No debug flag in the release.
sed 's/<manifest /<manifest package="dev.adaptivewake" /' "$src/AndroidManifest.xml" > "$out/AndroidManifest.xml"
if [[ ${1:-} != --release ]]; then
    sed 's/<application$/<application android:debuggable="true"/' "$out/AndroidManifest.xml" > "$out/debug.xml"
    mv "$out/debug.xml" "$out/AndroidManifest.xml"
fi
aapt2 compile --dir "$src/res" -o "$out/resources.zip"
aapt2 link -I "$android" --manifest "$out/AndroidManifest.xml" --min-sdk-version 30 \
    --target-sdk-version 36 --version-code 6 --version-name 0.6.0-pulse -A "$src/assets" \
    --java "$out/generated" -o "$out/base.apk" "$out/resources.zip"
javac --release 17 -d "$out/classes" "$out/generated/dev/adaptivewake/R.java"
compile -cp "$android:$stdlib:$out/classes" "$src/java" shared/*.kt -d "$out/app.jar"
jar uf "$out/app.jar" -C "$out/classes" dev
d8 --min-api 30 --lib "$android" --output "$out" "$out/app.jar" "$stdlib"
(
    cd "$out"
    zip -q -0 base.apk classes.dex
    zipalign -f 4 base.apk aligned.apk
    if [[ ${1:-} == --release ]]; then
        keys=../../.signing
        apksigner sign --ks "$keys/wake.p12" --ks-key-alias adaptivewake \
            --ks-pass "file:$keys/password" --out AdaptiveWake-watch.apk aligned.apk
        apksigner verify --verbose AdaptiveWake-watch.apk
        if aapt2 dump badging AdaptiveWake-watch.apk | grep '^application-debuggable'; then exit 1; fi
        shasum -a 256 AdaptiveWake-watch.apk > SHA256SUMS.txt
        exit 0
    fi
    key="$HOME/.android/debug.keystore"
    if [[ ! -f "$key" ]]; then
        key="$PWD/debug.keystore"
        if [[ ! -f "$key" ]]; then
            keytool -genkeypair -keystore "$key" -alias androiddebugkey -keyalg RSA \
                -storepass android -keypass android -dname 'CN=Android Debug' -validity 10000
        fi
    fi
    apksigner sign --ks "$key" --ks-key-alias androiddebugkey --ks-pass pass:android \
        --key-pass pass:android --out AdaptiveWake-debug.apk aligned.apk
    apksigner verify --verbose AdaptiveWake-debug.apk
)
if [[ ${1:-} == --release ]]; then
    echo "$PWD/$out/AdaptiveWake-watch.apk"
else
    echo "$PWD/$out/AdaptiveWake-debug.apk"
fi
