#!/bin/sh
# Tests the TV protocol code against pretend TVs. Needs a JDK, openssl and python3 with websockets.
set -e
cd "$(dirname "$0")/.."
out=$(mktemp -d)
javac -encoding UTF-8 --release 11 -Xlint:-options -d "$out" app/src/main/java/com/appbucket/tvremote/core/*.java tests/ProtocolTest.java tests/LgTest.java
java -Djava.io.tmpdir="$out" -cp "$out" ProtocolTest TLSv1.3
java -Djava.io.tmpdir="$out" -cp "$out" ProtocolTest TLSv1.2
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "$out" LgTest
if command -v openssl >/dev/null; then openssl x509 -inform der -in "$out/me.der" -noout -subject -dates -ext basicConstraints,subjectAltName; fi
