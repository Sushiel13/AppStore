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
exit $r
