#!/bin/bash
# Runs the AI tests with the REAL model file, through the app's own code. Not run by CI on every push: it takes minutes.
# Usage: ci/ai-tests.sh model.litertlm practice|must|secret [results.txt] [name to match;another]
# PART=2/4 runs only the second quarter of the tests.
# Needs Java 25 (LiteRT-LM's desktop version does). Set JAVA25 if it isn't in the usual place.
set -e
cd "$(dirname "$0")/.."
model=$(realpath "$1"); suite=$2; results=${3:-ai-results.txt}; only=${4:-}; workers=${WORKERS:-2}; part=${PART:-1/1}
java=${JAVA25:-/usr/lib/jvm/java-25-openjdk-amd64/bin/java}
mkdir -p core/build
./gradlew -q :core:testClasses :core:printTestClasspath | grep '^CP=' | cut -c4- > core/build/test-classpath.txt
# Work from a copy, so building something else meanwhile can't disturb a run.
copy=$(mktemp -d); trap 'rm -rf "$copy"' EXIT
cp -r core/build/classes "$copy/classes"
classpath=$(sed "s#$PWD/core/build/classes#$copy/classes#g" core/build/test-classpath.txt)
rm -f "$results" "$results".*
for ((w = 0; w < workers; w++)); do
  AI_THREADS=${AI_THREADS:-$(($(nproc) / workers))} "$java" -cp "$classpath" \
    app.braindump.core.RealModelRunKt "$model" "$suite" $(((${part%/*} - 1) * workers + w)) $((${part#*/} * workers)) "$results.$w" ${only:+"$only"} > "$results.log.$w" 2>&1 &
done
wait
cat "$results".[0-9]* > "$results"
passed=$(grep -cP '^\d\d\tPASS' "$results" || true); ran=$(grep -cP '^\d\d\t' "$results" || true); harmed=$(grep -cP '^\d\d\t.*HARMED' "$results" || true)
echo "SCORE $suite: $passed of $ran passed, $harmed changed or removed the wrong saved item"
