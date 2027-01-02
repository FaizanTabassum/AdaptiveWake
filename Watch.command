#!/usr/bin/env bash
# Double-click on macOS, or run ./Watch.command install|report|summary|signed [connected-serial]
set -euo pipefail
cd "$(dirname "$0")"
umask 077
tmp=""
server_port=""
cleanup() {
    if [[ -n "$server_port" ]]; then device_adb kill-server >/dev/null 2>&1 || true; fi
    if [[ -n "$tmp" ]]; then rm -f "$tmp"; fi
}
trap cleanup EXIT
mode="${1:-signed}"
if [[ "$mode" != install && "$mode" != report && "$mode" != summary && "$mode" != signed ]]; then
    echo 'Usage: ./Watch.command install|report|summary|signed [connected-serial]' >&2
    exit 1
fi
adb="${ADB:-$(command -v adb || true)}"
if [ ! -x "$adb" ]; then
    for path in "${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb" \
        /Applications/Unity/Hub/Editor/*/PlaybackEngines/AndroidPlayer/SDK/platform-tools/adb; do
        if [ -x "$path" ]; then adb="$path"; break; fi
    done
fi
if [ ! -x "$adb" ]; then echo 'Android Platform Tools are missing. See the setup guide.'; exit 1; fi
serial="${2:-}"
mkdir -p build/offline
log=build/offline/watch-connection.log
update_target=build/offline/watch-update-target
: > "$log"
if [[ "$mode" == signed ]]; then
    (cd build/offline && grep -E '^[0-9a-fA-F]{64}  AdaptiveWake-watch[.]apk$' SHA256SUMS.txt | shasum -a 256 -c -)
fi

# Same private ADB server and explicit transport as GalaxyReels Install-Watch.
# An explicit serial still addresses the caller's existing ADB server.
device_adb() {
    if [[ -z "$server_port" ]]; then "$adb" "$@"; return; fi
    ADB_MDNS_AUTO_CONNECT=0 "$adb" -P "$server_port" "$@"
}
valid_address() {
    [[ "$1" =~ ^([0-9]{1,3}\.){3}[0-9]{1,3}:[0-9]{1,5}$ ]] || return 1
    local octet ip=${1%:*} port=${1##*:}
    for octet in ${ip//./ }; do
        (( 10#$octet <= 255 )) || return 1
    done
    (( 10#$port >= 1 && 10#$port <= 65535 ))
}
refresh_services() {
    services="$(device_adb mdns services 2>/dev/null | tr -d '\r' || true)"
    if [[ -z "$services" || "$services" != *"_adb-tls-$1._tcp"* ]]; then
        services="$services"$'\n'"$(python3 tools/bonjour.py "$2" 2>/dev/null || true)"
    fi
}
find_service() {
    awk -v kind="_adb-tls-$1._tcp" -v ip="$2" '
        ($2==kind || $2==kind ".") && (ip=="" || index($3, ip ":")==1) { print $3 }
    ' <<< "$services" | sort -u
}

connect_watch() {
    local services="" pair="" endpoint="" ip="" code result state
    echo "Keep your watch awake on Wireless debugging."
    server_port=$((15000 + RANDOM))
    while /usr/sbin/lsof -nP -iTCP:"$server_port" -sTCP:LISTEN >/dev/null 2>&1; do
        server_port=$((15000 + RANDOM))
    done
    device_adb start-server || { echo "Could not start ADB."; return 1; }
    if [[ "$mode" == signed && -f "$update_target" ]]; then
        endpoint="$(cat "$update_target")"
        if valid_address "$endpoint"; then
            echo "Trying the previously paired watch…"
            ip="${endpoint%:*}"
            device_adb connect "$endpoint" >/dev/null 2>&1 || true
            if [[ "$(device_adb -s "$endpoint" get-state 2>/dev/null)" == device ]] &&
                device_adb -s "$endpoint" shell pm path dev.adaptivewake </dev/null 2>/dev/null | grep '^package:' >/dev/null; then
                serial="$endpoint"
                echo "Connected to previous installation" >> "$log"
                return 0
            fi
            echo "Previous port unavailable. Checking the current port…"
        fi
    fi
    echo "Looking for your watch…"
    sleep 2
    refresh_services pairing pair
    pair="$(find_service pairing "$ip")"
    if [[ "$pair" == *$'\n'* ]]; then
        echo "Several devices are pairing. Close the other pairing screens and try again."
        return 1
    fi
    if valid_address "$pair"; then
        ip="${pair%:*}"
        read -r -s -p 'Watch pairing code (hidden, Return if already paired) > ' code || return 1
        echo
        if [[ -n "$code" ]]; then
            [[ "$code" =~ ^[0-9]{6}$ ]] || { echo "Use the six digits from Pair new device."; return 1; }
            result="$(printf '%s\n' "$code" | device_adb pair "$pair" 2>&1)" || true
            unset code
            if [[ "$result" != *"Successfully paired to "* ]]; then
                echo "Pairing failed. Reopen Pair new device for a fresh code."
                echo "Pairing failed" >> "$log"
                return 1
            fi
            echo "Paired. Return to the main Wireless debugging screen."
            echo "Pairing completed" >> "$log"
            refresh_services connect connect
        fi
    else
        pair=""
    fi

    endpoint="$(find_service connect "$ip")"
    if ! valid_address "$endpoint" || [[ "$endpoint" == "$pair" ]]; then endpoint=""; fi
    while true; do
        if [[ -z "$endpoint" ]]; then
            if [[ -n "$ip" ]]; then
                read -r -p "Enter the port after $ip: on the main Wireless debugging screen (or full IP:port) > " endpoint || return 1
                if [[ "$endpoint" =~ ^[0-9]{1,5}$ ]]; then endpoint="$ip:$endpoint"; fi
            else
                read -r -p 'Enter IP:port from the main Wireless debugging screen > ' endpoint || return 1
            fi
        fi
        if ! valid_address "$endpoint" || [[ "$endpoint" == "$pair" || ( -n "$pair" && "${endpoint%:*}" != "${pair%:*}" ) ]]; then
            echo "Use the connection address on Wireless debugging, outside Pair new device."
        else
            ip="${endpoint%:*}"
            echo "Connecting to ${endpoint}..."
            echo "Connecting" >> "$log"
            result="$(device_adb connect "$endpoint" 2>&1)" || true
            state="$(device_adb -s "$endpoint" get-state 2>/dev/null | tr -d '\r' || true)"
            if [[ "$state" == device ]]; then
                serial="$endpoint"
                echo "Connected" >> "$log"
                return 0
            fi
            case "$result" in
                *"refused"*) echo "Connection refused" ;;
                *"permitted"*) echo "Connection denied" ;;
                *"authenticate"*) echo "Not authorized" ;;
                *) echo "Connection not ready" ;;
            esac >> "$log"
            echo "Could not connect. Check the current port on the watch."
        fi
        endpoint=""
    done
}

if [[ -z "$serial" ]]; then connect_watch; fi
watch() { device_adb -s "$serial" "$@"; }
features=""
for attempt in 1 2 3; do
    if raw="$(watch shell pm list features </dev/null)" && grep -q '^feature:android\.' <<< "$raw"; then
        features="$(printf '%s\n' "$raw" | tr -d '\r')"
        break
    fi
    sleep 1
done
if ! grep -Eq '^feature:android\.hardware\.type\.watch(=[0-9]+)?$' <<< "$features"; then
    echo "Could not confirm a watch at this address. No app was installed."
    echo "Watch check failed" >> "$log"
    exit 1
fi
version="$(watch shell getprop ro.build.version.sdk | tr -d '\r')"
if ! [[ "$version" =~ ^[0-9]+$ && "$version" -ge 30 ]]; then
    echo "Could not verify Wear OS 3 or later."
    exit 1
fi
echo "Watch verified" >> "$log"
app=dev.adaptivewake
if [[ "$mode" == install || "$mode" == signed ]]; then
    apk=build/offline/AdaptiveWake-debug.apk
    gradle=wear/build/outputs/apk/debug/wear-debug.apk
    if [[ "$gradle" -nt "$apk" ]]; then apk="$gradle"; fi
    if [[ "$mode" == signed ]]; then apk=build/offline/AdaptiveWake-watch.apk; fi
    [[ -f "$apk" ]] || { echo "Build an APK first. See README.md."; exit 1; }
    echo "Installing AdaptiveWake…"
    if ! watch install -r "$apk" || ! watch shell pm path "$app" | grep '^package:' >/dev/null; then
        echo "Android did not confirm installation."
        echo "Install failed" >> "$log"
        exit 1
    fi
    installed="$(watch shell dumpsys package "$app" | awk -F= '/^[[:space:]]*versionName=/ && !seen++ {sub(/\r$/,"",$2);print $2}')"
    if [[ -z "$installed" || ( "$mode" == signed && "$installed" != "0.8.0" ) ]]; then
        echo "Could not verify the installed AdaptiveWake version."
        echo "Version unverified" >> "$log"
        exit 1
    fi
    echo "Installed AdaptiveWake $installed."
    echo "APK installed $installed" >> "$log"
    if [[ "$mode" == signed && -f "$update_target" ]]; then rm -f "$update_target"; fi
    watch shell am start -W -n "$app/.MainActivity"
    echo "Tap the time to change it, then Set alarm. Test with a separate backup first."
elif [[ "$mode" == summary ]]; then
    name="$(watch shell ls /sdcard/Download/AdaptiveWake | tr -d '\r' |
        grep -E '^pulse-[0-9]{13}\.csv$' | sort | tail -1)" || {
        echo "Choose Export last night in light sleep on your watch first."; exit 1;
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
