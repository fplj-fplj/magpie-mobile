#!/usr/bin/env bash
# Invoked inside the emulator action, while adb and the device are still alive.
set -euo pipefail
cd "$(dirname "$0")/.."

collect_network_evidence() {
  mkdir -p build-tmp/android-plugin-runtime
  {
    timeout 10s adb shell ip route || true
    timeout 10s adb shell dumpsys connectivity || true
    timeout 10s adb shell dumpsys dnsresolver || true
  } > "build-tmp/android-plugin-runtime/network-$1.txt" 2>&1
}

collect_runtime_evidence() {
  collect_network_evidence after
  mkdir -p build-tmp/android-plugin-runtime
  timeout 20s adb pull /data/local/tmp/magpie-plugin-runtime \
    build-tmp/android-plugin-runtime || true
  timeout 20s adb logcat -d -s AndroidRuntime:E > build-tmp/android-plugin-runtime/android-errors.txt || true
}
trap collect_runtime_evidence EXIT
collect_network_evidence before
adb shell rm -rf /data/local/tmp/magpie-plugin-runtime
adb shell settings put global hidden_api_policy 1
gradle :app:connectedDebugAndroidTest -PmagpieTestAbi=x86_64 --no-daemon --stacktrace

mkdir -p build-tmp/android-plugin-runtime/full-suite
cp -R app/build/outputs/androidTest-results build-tmp/android-plugin-runtime/full-suite/
cp -R app/build/reports/androidTests build-tmp/android-plugin-runtime/full-suite/
for replay in 1 2 3; do
  replay_reports="build-tmp/android-plugin-runtime/provider-panel-replay-$replay"
  mkdir -p "$replay_reports"
  set +e
  gradle :app:connectedDebugAndroidTest -PmagpieTestAbi=x86_64 \
    -Pandroid.testInstrumentationRunnerArguments.class=cc.fplj.magpiemobile.ProviderPanelInstrumentedTest \
    --rerun --no-daemon --stacktrace
  replay_status=$?
  set -e
  cp -R app/build/outputs/androidTest-results "$replay_reports/"
  cp -R app/build/reports/androidTests "$replay_reports/"
  if [ "$replay_status" -ne 0 ]; then
    exit "$replay_status"
  fi
done
