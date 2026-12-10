#!/usr/bin/env bash
# Runs the pure-logic tests on a plain JVM. org.json is a stub inside android.jar, so use the real one.
set -euo pipefail
cd "$(dirname "$0")/.."
JSON="${JSON_JAR:-/tmp/json-java.jar}"
# Maven Central sometimes answers 429 to shared CI runners, so retry and fall back to a mirror.
if [ ! -f "$JSON" ]; then
  P=org/json/json/20240303/json-20240303.jar
  for base in https://repo1.maven.org/maven2 https://maven-central.storage-download.googleapis.com/maven2 https://repo.maven.apache.org/maven2; do
    curl -fsSL --retry 3 --retry-delay 5 --retry-all-errors -o "$JSON.part" "$base/$P" && mv "$JSON.part" "$JSON" && break
  done
  [ -f "$JSON" ] || { echo "could not download org.json" >&2; exit 1; }
fi
OUT="$(mktemp -d)"
javac -d "$OUT" -cp "$JSON" src/com/elchanan/smarthome/{Device,Model,Weather,MetNo,SharedAlbum,Shabbat,NewsFeed,AdminPin,QuietHours,HolidayMode,YomTov,HolidayGreeting,HolidayCopies,TuyaClient,SchoolMenu,RedAlert,HebrewDate,CalendarHolidays,CalendarTimes,CalendarEvents,FamilyEvents,CalendarAgenda,SettingsBackup,MiotClient,DashLayout,AppLog,FaceFocus,AquaSim,AquaSfx,AquaSave,AquaMusic}.java test/ModelTest.java test/SchoolMenuTest.java test/RedAlertTest.java test/NewsTest.java test/CalendarTest.java test/FamilyEventsTest.java test/SettingsBackupTest.java test/MiotTest.java test/DashLayoutTest.java test/AppLogTest.java test/FaceFocusTest.java test/AquaSimTest.java
java -cp "$OUT:$JSON" ModelTest
java -cp "$OUT:$JSON" com.elchanan.smarthome.SchoolMenuTest
java -cp "$OUT:$JSON" com.elchanan.smarthome.RedAlertTest
java -cp "$OUT:$JSON" com.elchanan.smarthome.NewsTest
java -cp "$OUT:$JSON" com.elchanan.smarthome.CalendarTest
java -cp "$OUT:$JSON" com.elchanan.smarthome.FamilyEventsTest
java -cp "$OUT:$JSON" com.elchanan.smarthome.SettingsBackupTest
java -cp "$OUT:$JSON" com.elchanan.smarthome.MiotTest
java -cp "$OUT:$JSON" com.elchanan.smarthome.DashLayoutTest
java -cp "$OUT:$JSON" com.elchanan.smarthome.AppLogTest
java -cp "$OUT:$JSON" com.elchanan.smarthome.FaceFocusTest
java -cp "$OUT:$JSON" com.elchanan.smarthome.AquaSimTest
