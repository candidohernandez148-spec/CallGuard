#!/usr/bin/env bash
# Only for a fresh disposable GitHub-hosted AVD.
set -euo pipefail
test "${GITHUB_ACTIONS:-}" = true
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
mkdir -p measurements
image='system-images;android-34;google_apis;x86_64'
sdkmanager --install "emulator" "platform-tools" "$image" >/dev/null
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p "$ANDROID_AVD_HOME"
echo no | avdmanager create avd --force --name guard --package "$image" --device pixel_6
if [[ ! -f "$ANDROID_AVD_HOME/guard.ini" ]]; then
  config=$(find "$HOME" -name guard.ini -print -quit)
  test -n "$config"
  export ANDROID_AVD_HOME="$(dirname "$config")"
fi
emulator -list-avds
sudo chgrp "$(id -gn)" /dev/kvm
sudo chmod g+rw /dev/kvm
export ANDROID_SERIAL=emulator-5554
adb start-server
emulator -avd guard -port 5554 -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader >measurements/emulator.log 2>&1 &
pid=$!
finish() {
  tail -25 measurements/emulator.log
  timeout 8 adb logcat -b crash -d > measurements/crash.log || true
  tail -40 measurements/crash.log
  kill "$pid" || true
}
trap finish EXIT
wait_boot() {
  sleep 4
  kill -0 "$pid"
  timeout 180 adb wait-for-device
  for i in {1..90}; do
    if [[ "$(timeout 8 adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]; then
      sleep 5
      adb shell input keyevent 82
      return
    fi
    sleep 2
  done
  exit 1
}
wait_boot
adb shell wm size 1080x2340
adb shell wm density 480
adb install apk/*.apk
for phase in first reboot; do
  if [[ $phase == reboot ]]; then
    adb reboot
    sleep 8
    wait_boot
  fi
  adb shell am start -W -n com.callguard/.MainActivity | tee "measurements/$phase-launch.txt"
  sleep 5
  adb shell pidof com.callguard
  python3 scripts/avd-ui.py "$phase"
  adb shell dumpsys meminfo com.callguard > "measurements/$phase-memory.txt"
  adb shell dumpsys cpuinfo > "measurements/$phase-cpu.txt"
  adb shell dumpsys gfxinfo com.callguard > "measurements/$phase-frames.txt"
  adb shell dumpsys batterystats com.callguard > "measurements/$phase-battery.txt"
done
