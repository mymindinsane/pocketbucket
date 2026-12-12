#!/usr/bin/env bash
set -euo pipefail

mkdir -p build/ci

run_logged() {
  local name="$1"
  shift
  set +e
  "$@" 2>&1 | tee "build/ci/$name.log"
  local status=${PIPESTATUS[0]}
  set -e
  if (( status != 0 )); then
    python3 - "$name" <<'PYTHON'
import os, re, sys
from pathlib import Path
name = sys.argv[1]
lines = Path(f"build/ci/{name}.log").read_text(errors="replace").splitlines()
# Kotlin errors can precede a long Gradle stack trace. Keep them in the summary
# and in an annotation so the cause is visible without downloading private logs.
errors = [line for line in lines if re.search(r"(^e: |error:|FAILURE:|What went wrong|^> (?!Task ))", line)]
diagnostic = "\n".join(dict.fromkeys(errors + lines[-60:]))[-30000:]
with open(os.environ.get("GITHUB_STEP_SUMMARY", "build/ci/summary.md"), "a") as summary:
    summary.write(f"## Failed iOS check: {name}\n\n```text\n{diagnostic}\n```\n")
if os.environ.get("GITHUB_ACTIONS") == "true":
    escaped = diagnostic.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
    print(f"::error title={name} failed::{escaped}")
PYTHON
  fi
  return "$status"
}

case "${1:-}" in
  build)
    # Simulator-only identity. An unsigned install can launch but cannot read its Keychain.
    # Give Xcode the entitlements before linking so it embeds the simulated access group.
    cat > build/ios-simulator.entitlements <<'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<plist version="1.0"><dict>
    <key>application-identifier</key><string>FAKETEAMID.dev.pocketbucket.app</string>
    <key>keychain-access-groups</key>
    <array><string>FAKETEAMID.dev.pocketbucket.app</string></array>
</dict></plist>
PLIST
    run_logged ios-build xcodebuild \
      -project iosApp/iosApp.xcodeproj \
      -scheme iosApp -configuration Debug \
      -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' \
      -derivedDataPath build/ios -resultBundlePath build/ci/ios-build.xcresult \
      CODE_SIGNING_ALLOWED=YES CODE_SIGN_IDENTITY=- ARCHS=arm64 \
      CODE_SIGN_ENTITLEMENTS="$PWD/build/ios-simulator.entitlements" build
    ;;
  test)
    : "${IOS_SIMULATOR_ID:?Select and boot the CI simulator first}"
    run_logged ios-tests ./gradlew \
      :core:iosSimulatorArm64Test :composeApp:iosSimulatorArm64Test --stacktrace
    python3 - <<'PY'
from pathlib import Path
import xml.etree.ElementTree as ET
for module in ("core", "composeApp"):
    reports = list(Path(module, "build/test-results/iosSimulatorArm64Test").glob("TEST-*.xml"))
    totals = dict(tests=0, failures=0, errors=0, skipped=0)
    for report in reports:
        suite = ET.parse(report).getroot()
        for key in totals:
            totals[key] += int(suite.get(key, 0))
    if totals["tests"] - totals["skipped"] <= 0 or totals["failures"] or totals["errors"]:
        raise SystemExit(f"{module}: native tests did not pass with executed tests: {totals}")
    print(f"{module}: {totals}")
PY
    ;;
  screenshot)
    : "${IOS_SIMULATOR_ID:?Select and boot the CI simulator first}"
    # Use the freshly created CI device so the real app starts without an account.
    app="$PWD/build/ios/Build/Products/Debug-iphonesimulator/PocketBucket.app"
    bundle_id=$(plutil -extract CFBundleIdentifier raw "$app/Info.plist")
    xcrun simctl install "$IOS_SIMULATOR_ID" "$app"
    launch=$(xcrun simctl launch "$IOS_SIMULATOR_ID" "$bundle_id")
    echo "$launch"
    pid=${launch##* }
    [[ "$pid" =~ ^[1-9][0-9]*$ ]]
    # Allow a cold Compose launch and the initial Keychain lookup to finish.
    sleep 8
    kill -0 "$pid"
    frame=build/ios/login.png
    xcrun simctl io "$IOS_SIMULATOR_ID" screenshot --type=png "$frame"
    kill -0 "$pid"
    sips -g format "$frame" | grep -q 'format: png'
    mv "$frame" build/ci/ios-login.png
    ;;
  *) printf 'Usage: %s build|test|screenshot\n' "$0" >&2; exit 2 ;;
esac
