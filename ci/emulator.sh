#!/usr/bin/env bash
# Runs one instrumented test class on an Android emulator and collects screenshots.
# Usage: ci/emulator.sh <TestClass> <memory MB>
set -euo pipefail
test_class="app.braindump.$1"
memory="$2"
source ci/start-emulator.sh

# Updating from version 1.0: install the old app, give it saved items, then install the new one on top.
if [ -n "${OLD_APK:-}" ]; then
  app=app.braindump; data=files/brain-dump.json
  "$adb" install "$OLD_APK"
  "$adb" shell am start -W -n $app/.MainActivity; sleep 8
  "$adb" shell am force-stop $app
  sed "s/SAVED_AT/$(date +%s)000/g" ci/version-1.0-data.json | "$adb" shell "run-as $app sh -c 'cat > $data'"
  "$adb" shell am start -W -n $app/.MainActivity; sleep 8
  "$adb" shell screencap -p /data/local/tmp/old.png && "$adb" pull /data/local/tmp/old.png "$out/update-1-version-1.0.png"
  "$adb" shell am force-stop $app
  "$adb" install -r app/build/outputs/apk/debug/app-debug.apk
  "$adb" shell am start -W -n $app/.MainActivity; sleep 8
  "$adb" shell screencap -p /data/local/tmp/new.png && "$adb" pull /data/local/tmp/new.png "$out/update-2-this-version.png"
  "$adb" shell run-as $app cat $data > "$out/updated-data.json"
  python3 ci/check-update.py "$out/updated-data.json"
  "$adb" uninstall $app
fi

"$adb" install -r app/build/outputs/apk/debug/app-debug.apk
"$adb" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
"$adb" logcat -c
"$adb" shell am instrument -w -e class "$test_class" \
  app.braindump.test/androidx.test.runner.AndroidJUnitRunner | tee "$out/result.txt" || true

"$adb" logcat -d > "$out/logcat.txt" || true
grep -E 'RealAiTest|FATAL|Fatal signal|litert' "$out/logcat.txt" | tail -80 || true
"$adb" pull /data/local/tmp/shots "$out/" || true
grep -q '^OK (' "$out/result.txt"
