#!/usr/bin/env bash
# Runs one instrumented test class on an Android emulator and collects screenshots.
# Usage: ci/emulator.sh <TestClass> <memory MB>
set -euo pipefail
test_class="app.braindump.$1"
memory="$2"
image="system-images;android-36;google_apis;x86_64"
sdkmanager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
out="$PWD/emulator-output"
export ANDROID_AVD_HOME="$HOME/avd"
mkdir -p "$out" "$ANDROID_AVD_HOME"

echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm.rules
sudo udevadm control --reload-rules
sudo udevadm trigger --name-match=kvm

(yes || true) | "$sdkmanager" "emulator" "platform-tools" "$image" > /dev/null
echo no | "$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager" create avd -n test -k "$image" -d pixel_7_pro --force
echo "disk.dataPartition.size=8G" >> "$ANDROID_AVD_HOME/test.avd/config.ini"

"$ANDROID_HOME/emulator/emulator" -avd test -memory "$memory" -cores 4 -no-window -no-audio -no-boot-anim \
  -no-snapshot -gpu swiftshader_indirect > "$out/emulator.log" 2>&1 &

adb="$ANDROID_HOME/platform-tools/adb"
timeout 600 "$adb" wait-for-device shell 'until [ "$(getprop sys.boot_completed)" = 1 ]; do sleep 2; done'
"$adb" shell settings put global window_animation_scale 0
"$adb" shell settings put global transition_animation_scale 0
"$adb" shell settings put global animator_duration_scale 0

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
  "$adb" shell screencap -p /data/local/tmp/new.png && "$adb" pull /data/local/tmp/new.png "$out/update-2-version-1.2.png"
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
