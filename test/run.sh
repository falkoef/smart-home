#!/usr/bin/env bash
# Runs the pure-logic tests on a plain JVM. org.json is a stub inside android.jar, so use the real one.
set -euo pipefail
cd "$(dirname "$0")/.."
JSON="${JSON_JAR:-/tmp/json-java.jar}"
[ -f "$JSON" ] || curl -fsSL -o "$JSON" https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar
OUT="$(mktemp -d)"
javac -d "$OUT" -cp "$JSON" src/com/elchanan/smarthome/{Device,Model,Weather}.java test/ModelTest.java
java -cp "$OUT:$JSON" ModelTest
