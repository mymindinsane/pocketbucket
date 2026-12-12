#!/usr/bin/env bash
set -eu

# Copy real UiAutomation screen captures before the emulator action shuts down.
mkdir -p build/android-screenshots
collect_screenshots() {
  ui_result=$?
  trap - EXIT
  ui_missing=0
  for ui_frame in 01-pull-request 02-diff 03-approved 04-changes-requested \
      05-merge-confirmation 06-merged 07-source-tree 08-source-file 09-diff-dark 10-review; do
    if ! adb exec-out run-as dev.pocketbucket.app cat "files/screenshots/$ui_frame.png" \
        > "build/android-screenshots/$ui_frame.png"; then
      rm -f "build/android-screenshots/$ui_frame.png"
      ui_missing=1
    fi
    if [ ! -s "build/android-screenshots/$ui_frame.png" ]; then ui_missing=1; fi
  done
  if [ "$ui_result" -eq 0 ] && [ "$ui_missing" -ne 0 ]; then exit 1; fi
  if [ "$ui_result" -eq 0 ]; then
    python3 - <<'PY'
from pathlib import Path
frames = list(Path("build/android-screenshots").glob("*.png"))
assert len(frames) == 10
for frame in frames:
    assert frame.read_bytes().startswith(b"\x89PNG\r\n\x1a\n"), f"Invalid screen capture: {frame}"
PY
  fi
  exit "$ui_result"
}
trap collect_screenshots EXIT
./gradlew :composeApp:connectedDebugAndroidTest --no-daemon \
  -Dorg.gradle.jvmargs=-Xmx1g -Pkotlin.compiler.execution.strategy=in-process --max-workers=2 \
  -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
