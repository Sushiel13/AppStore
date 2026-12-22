#!/bin/sh
# Called by CI once the emulator is up: emulator.sh <apk> <output folder>
cd "$(dirname "$0")/.."
mkdir -p "$2" build/tv
javac -d build/tv app/src/main/java/com/appbucket/tvremote/core/*.java tests/ProtocolTest.java
java -cp build/tv ProtocolTest TLSv1.3 serve > "$2/pretend-tv.log" 2>&1 &
tv=$!
sleep 3
python3 -u tests/emulator.py "$1" "$2"
r=$?
kill $tv
[ $r = 0 ] || exit $r
sleep 1
python3 -u tests/fake_lg.py --yes 6 < /dev/null > "$2/pretend-lg.log" 2>&1 &
sleep 4
python3 -u tests/emulator.py "$1" "$2" lg
r=$?
pkill -f tests/fake_lg.py
[ $r = 0 ] || exit $r

# The file people really download must install on a clean phone and start.
store=../../apps/tv-remote/WiFiTVRemote.apk
pkg=com.appbucket.tvremote
echo "store APK over this build (refused unless both use the permanent key):"
adb install -r "$store" 2>&1 | tail -1
adb uninstall $pkg
adb install "$store" 2>&1 | tail -1
adb shell am start -W -n $pkg/.MainActivity
sleep 4
adb shell dumpsys package $pkg | grep versionName
adb shell pidof $pkg > /dev/null && echo "STORE APK OK" || { echo "FAIL store APK doesn't run"; exit 1; }
