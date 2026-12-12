#!/usr/bin/env bash
set -eu

# Copy real UiAutomation screen captures before the emulator action shuts down.
mkdir -p build/android-screenshots
collect_screenshots() {
  ui_result=$?
  trap - EXIT
  ui_missing=0
  for ui_frame in 01-pull-request 02-diff 03-approved 04-changes-requested \
      05-merge-confirmation 06-merged 07-source-tree 08-source-file; do
    if ! adb exec-out run-as dev.pocketbucket.app cat "files/screenshots/$ui_frame.png" \
        > "build/android-screenshots/$ui_frame.png"; then
      rm -f "build/android-screenshots/$ui_frame.png"
      ui_missing=1
    fi
    if [ ! -s "build/android-screenshots/$ui_frame.png" ]; then ui_missing=1; fi
  done
  if [ "$ui_result" -eq 0 ] && [ "$ui_missing" -ne 0 ]; then exit 1; fi
  exit "$ui_result"
}
trap collect_screenshots EXIT
./gradlew :composeApp:connectedDebugAndroidTest --no-daemon \
  -Dorg.gradle.jvmargs=-Xmx1g -Pkotlin.compiler.execution.strategy=in-process --max-workers=2
