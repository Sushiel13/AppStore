#!/bin/sh
# Tests the TV protocol code against a pretend TV. Needs only a JDK.
set -e
cd "$(dirname "$0")/.."
out=$(mktemp -d)
javac --release 11 -Xlint:-options -d "$out" app/src/main/java/com/appbucket/tvremote/core/*.java tests/ProtocolTest.java
java -Djava.io.tmpdir="$out" -cp "$out" ProtocolTest TLSv1.3
java -Djava.io.tmpdir="$out" -cp "$out" ProtocolTest TLSv1.2
if command -v openssl >/dev/null; then openssl x509 -inform der -in "$out/me.der" -noout -subject -dates -ext basicConstraints,subjectAltName; fi
