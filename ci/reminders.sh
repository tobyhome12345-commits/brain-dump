#!/usr/bin/env bash
# Checks on a real Android system that reminders arrive when the app is closed, the phone is asleep, restarted, and so on.
# Usage: ci/reminders.sh <part 1 to 3>
set -euo pipefail
memory=4096
source ci/start-emulator.sh
"$adb" install -r app/build/outputs/apk/debug/app-debug.apk
ADB="$adb" OUT="$out" python3 ci/reminders.py "$1"
