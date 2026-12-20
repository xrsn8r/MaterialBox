#!/usr/bin/env bash
# Checks a minified release APK for R8 problems unit tests can't see. Run after assembleRelease.
# Used by both CI and the Release workflow, so a broken build is never published.
set -uo pipefail
cd "$(dirname "$0")/.."
MAPPING=app/build/outputs/mapping/release/mapping.txt
status=0
for f in $(grep -rl --include=*.kt -A1 "@Serializable" app/src/main/java); do
  pkg=$(sed -n 's/^package \(.*\)$/\1/p' "$f")
  for cls in $(grep -A1 "^@Serializable" "$f" | sed -n 's/^enum class \([A-Za-z0-9_]*\).*/\1/p'); do
    name="$pkg.$cls"
    if ! grep -q "^$name -> $name:" "$MAPPING"; then
      echo "::error::R8 renamed $name; Navigation needs its real name (see proguard-rules.pro)"; status=1
    else
      echo "kept $name"
    fi
  done
done
# Classes created by reflection must keep their constructors (WorkManager's Room
# database crashed 0.10.0 at startup when R8 removed it).
APK=$(ls app/build/outputs/apk/release/*.apk | head -1)
ANALYZER=$(ls "$ANDROID_HOME"/cmdline-tools/*/bin/apkanalyzer | head -1)
DEX=$("$ANALYZER" dex packages --defined-only "$APK")
classes=$(awk '$1=="C" && $NF ~ /Database_Impl$/ {print $NF}' <<< "$DEX")
[ -n "$classes" ] || { echo "::error::no Room database classes found in the APK listing"; status=1; }
for cls in $classes; do
  if grep -qE "[[:space:]]${cls//./\\.} <init>\(\)$" <<< "$DEX"; then
    echo "constructor kept: $cls"
  else
    echo "::error::R8 removed the constructor of $cls; Room creates it by reflection"; status=1
  fi
done
exit $status
