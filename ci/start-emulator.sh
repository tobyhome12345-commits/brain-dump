# Starts an Android emulator and waits until it's ready. Used with "source", after setting $memory. Sets $adb and $out.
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

