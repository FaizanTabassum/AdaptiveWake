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
compile -cp "$stdlib" "$core/Bezel.kt" "$core/WakePolicy.kt" "$core/SessionLog.kt" "$core/SleepEstimator.kt" "$core/PulseStages.kt" "$core/BeatWindows.kt" shared/*.kt tools/Replay.kt tests/*.kt -d "$out/tests.jar"
java -cp "$out/tests.jar:$stdlib" BezelTestKt
java -cp "$out/tests.jar:$stdlib" BeatTestKt
java -cp "$out/tests.jar:$stdlib" PulseTestKt
java -cp "$out/tests.jar:$stdlib" ReplayKt "$out/pulse-simulated.csv" > "$out/pulse-replay.txt"
grep -Fq 'Light sleep candidate' "$out/pulse-replay.txt"
grep -Fq 'LIGHT  3m 30s' "$out/pulse-replay.txt"
java -cp "$out/tests.jar:$stdlib" StageTestKt
java -cp "$out/tests.jar:$stdlib" ScheduleTestKt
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

# Build with cached Play Services artifacts and the same signing key on both devices.
cache="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
dest="$PWD/$out"
out="$(mktemp -d "$dest/compile-XXXXXXXX")"
trap 'rm -rf "$out"' EXIT
mkdir -p "$out/libs" build
resources=()
packages=()
library() {
    local file name
    file=$(find "$cache/$1/$2/$3" -name "$2-$3.$4" | head -1)
    test -f "$file" || { echo "Need $2-$3.$4 in Gradle cache"; exit 1; }
    name="$out/libs/$2"
    if [[ "$4" = jar ]]; then cp "$file" "$name.jar"; return; fi
    unzip -q "$file" -d "$name"
    cp "$name/classes.jar" "$name.jar"
    packages+=("$(sed -n 's/.*package="\([^"]*\)".*/\1/p' "$name/AndroidManifest.xml" | head -1)")
    if [[ -d "$name/res" ]]; then
        aapt2 compile --dir "$name/res" -o "$name.zip"
        resources+=(-R "$name.zip")
    fi
}
library com.google.android.gms play-services-wearable 18.2.0 aar
library com.google.android.gms play-services-base 18.5.0 aar
library com.google.android.gms play-services-basement 18.4.0 aar
library com.google.android.gms play-services-tasks 18.2.0 aar
library androidx.core core 1.2.0 aar
library androidx.activity activity 1.0.0 aar
library androidx.arch.core core-runtime 2.0.0 aar
library androidx.arch.core core-common 2.1.0 jar
library androidx.collection collection 1.1.0 jar
library androidx.annotation annotation 1.1.0 jar
library androidx.fragment fragment 1.1.0 aar
library androidx.customview customview 1.0.0 aar
library androidx.lifecycle lifecycle-common 2.1.0 jar
library androidx.lifecycle lifecycle-livedata 2.0.0 aar
library androidx.lifecycle lifecycle-livedata-core 2.0.0 aar
library androidx.lifecycle lifecycle-runtime 2.1.0 aar
library androidx.lifecycle lifecycle-viewmodel 2.1.0 aar
library androidx.loader loader 1.0.0 aar
library androidx.savedstate savedstate 1.0.0 aar
library androidx.versionedparcelable versionedparcelable 1.1.0 aar
library androidx.viewpager viewpager 1.0.0 aar
classpath="$(printf ':%s' "$out"/libs/*.jar)"
for platform in watch phone; do
    dir="$out/$platform"
    mkdir -p "$dir/classes" "$dir/dex" "$dir/gen"
    src=companion/src/main
    assets=()
    debug=AdaptiveWake-phone-debug.apk
    if [[ "$platform" == watch ]]; then
        src=wear/src/main
        assets=(-A "$src/assets")
        debug=AdaptiveWake-debug.apk
    fi
    aapt2 compile --dir "$src/res" -o "$dir/local.zip"
    sed -e 's/<manifest /<manifest package="dev.adaptivewake" /' \
        -e 's|</application>|<activity android:name="com.google.android.gms.common.api.GoogleApiActivity" android:theme="@android:style/Theme.Translucent.NoTitleBar" android:exported="false"/><meta-data android:name="com.google.android.gms.version" android:value="@integer/google_play_services_version"/></application>|' \
        "$src/AndroidManifest.xml" >"$dir/AndroidManifest.xml"
    if [[ ${1:-} != --release ]]; then
        sed 's/<application/<application android:debuggable="true"/' "$dir/AndroidManifest.xml" > "$dir/debug.xml"
        mv "$dir/debug.xml" "$dir/AndroidManifest.xml"
    fi
    aapt2 link -I "$android" --manifest "$dir/AndroidManifest.xml" --min-sdk-version 30 \
        --target-sdk-version 36 --version-code 10 --version-name 0.8.0 ${assets[@]+"${assets[@]}"} \
        --auto-add-overlay --java "$dir/gen" --extra-packages "$(IFS=:;echo "${packages[*]}")" \
        -o "$dir/resources.apk" "${resources[@]}" -R "$dir/local.zip"
    find "$dir/gen" -name '*.java' > "$dir/src.list"
    javac --release 17 -d "$dir/classes" @"$dir/src.list"
    compile -cp "$android:$stdlib:$dir/classes$classpath" "$src/java" common/java shared/*.kt -d "$dir/app.jar"
    jar uf "$dir/app.jar" -C "$dir/classes" .
    d8 --release --min-api 30 --lib "$android" --output "$dir/dex" "$dir/app.jar" "$stdlib" "$out"/libs/*.jar
    (cd "$dir/dex"; zip -q -0 "$dir/resources.apk" classes*.dex)
    zipalign -f -p 4 "$dir/resources.apk" "$dir/aligned.apk"
    if [[ ${1:-} == --release ]]; then
        apk="$dest/AdaptiveWake-$platform.apk"
        apksigner sign --ks .signing/wake.p12 --ks-key-alias adaptivewake \
            --ks-pass file:.signing/password --out "$apk" "$dir/aligned.apk"
        if aapt2 dump badging "$apk" | grep '^application-debuggable'; then exit 1; fi
    else
        key="$HOME/.android/debug.keystore"
        if [[ ! -f "$key" ]]; then
            key="$dest/debug.keystore"
            if [[ ! -f "$key" ]]; then
                keytool -genkeypair -keystore "$key" -alias androiddebugkey -keyalg RSA \
                    -storepass android -keypass android -dname 'CN=Android Debug' -validity 10000
            fi
        fi
        apk="$dest/$debug"
        apksigner sign --ks "$key" --ks-key-alias androiddebugkey --ks-pass pass:android \
            --key-pass pass:android --out "$apk" "$dir/aligned.apk"
    fi
    apksigner verify --verbose "$apk"
    echo "$apk"
done
if [[ ${1:-} == --release ]]; then
    (cd "$dest"; shasum -a 256 AdaptiveWake-watch.apk AdaptiveWake-phone.apk > SHA256SUMS.txt)
fi
