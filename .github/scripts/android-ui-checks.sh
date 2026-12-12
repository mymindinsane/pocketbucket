#!/usr/bin/env bash
set -eu

# Copy real UiAutomation screen captures before the emulator action shuts down.
mkdir -p build/android-screenshots
trap 'adb pull /sdcard/Android/data/dev.pocketbucket.app/files/screenshots/. build/android-screenshots/ || true' EXIT
./gradlew :composeApp:connectedDebugAndroidTest --no-daemon \
  -Dorg.gradle.jvmargs=-Xmx1g -Pkotlin.compiler.execution.strategy=in-process --max-workers=2
