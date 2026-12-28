#!/bin/sh
# The reading, scheduling and speaking logic, in plain Java. Needs only a JDK.
set -e
cd "$(dirname "$0")"
O=$(mktemp -d)
javac --release 11 -Xlint:-options -d "$O" ../app/src/main/java/com/appbucket/remindercall/core/*.java CoreTest.java
java -cp "$O" CoreTest
