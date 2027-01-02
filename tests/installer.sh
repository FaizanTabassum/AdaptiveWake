#!/bin/bash
# Exercise Watch.command with a simulated watch and no network access.
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
cp Watch.command "$tmp/"
cd "$tmp"
mkdir -p build/offline
(cd build/offline && echo test >AdaptiveWake-watch.apk && shasum -a 256 AdaptiveWake-watch.apk >SHA256SUMS.txt)
export ADB="$tmp/adb"
cat >"$ADB" <<'MOCK'
#!/bin/bash
[[ "$1" == -P && "$2" != 5037 && "$ADB_MDNS_AUTO_CONNECT" == 0 ]] || exit 2
echo "$2" >> ports
shift 2
echo "$*" >> calls
case "$*" in
    'mdns services') printf '%s\n' "$MDNS" ;;
    pair*) read -r code; [[ "$code" == 012345 && "$#" == 2 ]] || exit 1
           echo "Successfully paired to $2" ;;
    'connect '*:39000) echo 'failed to connect: Connection refused' ;;
    'connect '*) echo 'connected' ;;
    *':39000 get-state') echo offline ;;
    *' get-state') echo device ;;
    *'pm list features') echo "feature:android.hardware.type.${FORM:-watch}=1" ;;
    *'getprop ro.build.version.sdk') echo 34 ;;
    *'pm path dev.adaptivewake') echo 'package:/data/app/base.apk' ;;
    *'dumpsys package dev.adaptivewake') echo "    versionName=${VERSION:-0.8.0}" ;;
esac
MOCK
# Skip discovery delays and Bonjour in this fixture.
mkdir tools
touch tools/bonjour.py
printf '#!/bin/bash\nexit 0\n' > sleep
chmod +x adb sleep
export PATH="$tmp:$PATH"
run_mock() {
    : > calls
    : > ports
    printf '%s' "$1" | ./Watch.command > output 2>&1
}
check_install() {
    grep -q -- "-s $1 install -r build/offline/AdaptiveWake-watch.apk" calls
    grep -q -- "-s $1 shell am start -W" calls
    grep -q '^kill-server$' calls
    [[ $(sort -u ports | wc -l) -eq 1 ]]
    ! grep -q '012345' calls output build/offline/watch-connection.log
}
export MDNS='watch _adb-tls-connect._tcp. 192.168.1.9:39999'
target=build/offline/watch-update-target
echo 192.168.1.9:39998 > "$target"
run_mock ''
check_install 192.168.1.9:39998
[[ ! -f "$target" ]]
if grep -q '^mdns services' calls; then exit 1; fi
echo 192.168.1.9:39000 > "$target"
run_mock ''
check_install 192.168.1.9:39999
[[ ! -f "$target" ]]
run_mock ''
check_install 192.168.1.9:39999
if grep -q '^pair ' calls; then exit 1; fi
MDNS='watch _adb-tls-connect._tcp 192.168.1.9:39000'
run_mock $'39999\n'
check_install 192.168.1.9:39999
[[ $(grep -c '^connect ' calls) == 2 ]]
MDNS=''
run_mock $'192.168.1.9:39999\n'
check_install 192.168.1.9:39999
MDNS='watch _adb-tls-pairing._tcp 192.168.1.9:39001
watch _adb-tls-connect._tcp 192.168.1.9:39999
other _adb-tls-connect._tcp 192.168.1.90:39990'
run_mock $'012345\n'
check_install 192.168.1.9:39999
MDNS='watch _adb-tls-pairing._tcp 192.168.1.9:39001'
run_mock $'012345\n39001\n192.168.1.8:39999\n65536\n39999\n'
check_install 192.168.1.9:39999
[[ $(grep -c '^connect ' calls) == 1 ]]
MDNS='watch _adb-tls-connect._tcp 192.168.1.9:39999'
if FORM=phone run_mock '' || grep -q 'install -r' calls; then exit 1; fi
if VERSION=0.4.0 run_mock '' || grep -q 'am start' calls; then exit 1; fi
echo 'Installer simulations passed'
