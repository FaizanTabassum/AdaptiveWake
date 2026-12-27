#!/usr/bin/env bash
# Double-click on macOS, or run ./Watch.command install|report|summary|signed [connected-serial]
set -euo pipefail
cd "$(dirname "$0")"
umask 077
interactive=false
tmp=""
cleanup() {
    if [[ -n "$tmp" ]]; then rm -f "$tmp"; fi
    if $interactive; then read -rp "Press Return to close. " _ || true; fi
}
trap cleanup EXIT
if [[ $# -eq 0 ]]; then
    interactive=true
    printf 'AdaptiveWake   •   Wear OS\n\n1   Install debug build\n2   Copy the latest debug log and show its report\n3   Copy exported summary and compare if available\n4   Install signed Pulse lab build\n\n'
    read -rp 'Choose 1, 2, 3 or 4: ' choice
    case "$choice" in
        1) set -- install ;;
        2) set -- report ;;
        3) set -- summary ;;
        4) set -- signed ;;
        *) exit 1 ;;
    esac
fi
mode="$1"
if [[ "$mode" != install && "$mode" != report && "$mode" != summary && "$mode" != signed ]]; then
    echo 'Usage: ./Watch.command install|report|summary|signed [connected-serial]' >&2
    exit 1
fi
adb="$(command -v adb || true)"
if [[ -z "$adb" ]]; then
    adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"
    if [[ ! -x "$adb" ]]; then
        adb="/Applications/Unity/Hub/Editor/6000.6.4f1/PlaybackEngines/AndroidPlayer/SDK/platform-tools/adb"
    fi
fi
[[ -x "$adb" ]] || { echo "Install Android SDK Platform Tools first."; exit 1; }
serial="${2:-}"
endpoint() {
    [[ "$1" =~ ^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+:[0-9]+$ ]] || {
        echo "Enter the watch's IPv4 address and port, e.g. 192.168.1.20:39001"; exit 1;
    }
}
if [[ -z "$serial" ]]; then
    echo 'Use the same Wi-Fi on both devices. Open Developer options → Wireless debugging on your watch.'
    read -rp 'First connection? Tap Pair new device and enter pairing IP:port (Return if already paired): ' pair
    if [[ -n "$pair" ]]; then
        endpoint "$pair"
        "$adb" pair "$pair"
    fi
    read -rp 'Back on Wireless debugging, enter the main IP:port: ' serial
    endpoint "$serial"
    "$adb" connect "$serial"
fi
watch() { "$adb" -s "$serial" "$@"; }
features="$(watch shell pm list features)"
if ! grep -q '^feature:android.hardware.type.watch[[:space:]]*$' <<< "$features"; then
    echo "No connected Wear OS watch at that address."; exit 1
fi
app=dev.adaptivewake
if [[ "$mode" == install || "$mode" == signed ]]; then
    apk=build/offline/AdaptiveWake-debug.apk
    gradle=wear/build/outputs/apk/debug/wear-debug.apk
    if [[ "$gradle" -nt "$apk" ]]; then apk="$gradle"; fi
    if [[ "$mode" == signed ]]; then apk=build/offline/AdaptiveWake-watch.apk; fi
    [[ -f "$apk" ]] || { echo "Build an APK first. See README.md."; exit 1; }
    watch install -r "$apk"
    watch shell am start -n "$app/.MainActivity"
    echo "Tap the time to change it, then Set alarm. Test with a separate backup first."
elif [[ "$mode" == summary ]]; then
    name="$(watch shell ls /sdcard/Download/AdaptiveWake | tr -d '\r' |
        grep -E '^pulse-[0-9]{13}\.csv$' | sort | tail -1)" || {
        echo "Choose Export last night in Pulse lab on your watch first."; exit 1;
    }
    mkdir -p sensor-data
    tmp="$(mktemp sensor-data/download.XXXXXX)"
    watch exec-out cat "/sdcard/Download/AdaptiveWake/$name" > "$tmp"
    grep -q '^stop,' "$tmp" && grep -q '^stage,' "$tmp" || { echo "Incomplete summary."; exit 1; }
    mv "$tmp" "sensor-data/$name"
    echo "Saved to $PWD/sensor-data/$name"
    references=(sensor-data/*sleep_stage*.csv)
    if [[ ${#references[@]} == 1 && -f "${references[0]}" ]]; then
        python3 tools/report.py "sensor-data/$name" --samsung "${references[0]}"
    else
        python3 tools/report.py "sensor-data/$name"
        echo "For a comparison, keep one Samsung sleep_stage CSV in sensor-data/."
    fi
else
    echo 'For a complete report, stop and save the test on your watch first.'
    names="$(watch shell run-as "$app" ls files/sessions | tr -d '\r')"
    name="$(grep -E '^night-[0-9]+-[0-9]+\.csv$' <<< "$names" | sort | tail -1)" || {
        echo "No session files found."; exit 1;
    }
    mkdir -p sensor-data
    tmp="$(mktemp sensor-data/download.XXXXXX)"
    watch exec-out run-as "$app" cat "files/sessions/$name" > "$tmp"
    grep -q '^event,elapsed_ms,unix_ms,' "$tmp" || { echo "Unable to read this session."; exit 1; }
    mv "$tmp" "sensor-data/$name"
    echo "Saved to $PWD/sensor-data/$name"
    python3 tools/report.py "sensor-data/$name"
    player="${UNITY_ANDROID_PLAYER:-/Applications/Unity/Hub/Editor/6000.6.4f1/PlaybackEngines/AndroidPlayer}"
    if [[ -f "$player/Tools/gradle/lib/kotlin-stdlib-2.2.21.jar" ]]; then
        ./tools/offline-build.sh --replay "sensor-data/$name"
    else
        echo "Sleep replay requires the local Unity Kotlin toolchain. See README.md."
    fi
fi
echo 'You can now turn off wireless debugging on the watch.'
