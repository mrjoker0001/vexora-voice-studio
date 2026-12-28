#!/usr/bin/env bash
set -euo pipefail

# Recover ADB if the emulator reports offline after boot, then verify shell access.
adb start-server
ready=0
for attempt in $(seq 1 60); do
  state="$(adb -s emulator-5554 get-state 2>/dev/null || true)"
  boot="$(adb -s emulator-5554 shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
  if [[ "$state" == "device" && "$boot" == "1" ]]; then
    ready=1
    break
  fi
  adb reconnect offline >/dev/null 2>&1 || true
  sleep 5
done
if [[ "$ready" -ne 1 ]]; then
  adb devices -l || true
  echo "Emulator did not become ADB-ready after recovery attempts"
  exit 1
fi

# Run FACodec emulator: recover Package Manager if boot-complete arrives before it is ready.
# Retry installation after reconnecting ADB and probing the package service.
apk="poc/facodec-android/app/build/outputs/apk/debug/app-debug.apk"
installed=0
for attempt in $(seq 1 4); do
  echo "APK install attempt $attempt/4"
  if adb -s emulator-5554 install -r "$apk"; then
    installed=1
    break
  fi

  echo "APK install failed; checking emulator and Package Manager health"
  adb -s emulator-5554 logcat -d -t 250 -v time 2>/dev/null | grep -E "PackageManager|installd|system_server|FATAL EXCEPTION|Fatal signal" | tail -n 80 || true
  adb kill-server >/dev/null 2>&1 || true
  adb start-server
  adb reconnect offline >/dev/null 2>&1 || true

  recovered=0
  for probe in $(seq 1 30); do
    state="$(adb -s emulator-5554 get-state 2>/dev/null || true)"
    boot="$(adb -s emulator-5554 shell getprop sys.boot_completed 2>/dev/null | tr -d '\\r' || true)"
    if [[ "$state" == "device" && "$boot" == "1" ]] && adb -s emulator-5554 shell pm path android >/dev/null 2>&1; then
      recovered=1
      break
    fi
    sleep 3
  done
  if [[ "$recovered" -ne 1 ]]; then
    echo "Emulator Package Manager did not recover after install failure"
    adb devices -l || true
    exit 1
  fi
done
if [[ "$installed" -ne 1 ]]; then
  echo "APK installation failed after four attempts"
  adb -s emulator-5554 logcat -d -b all -v time | tail -n 500 || true
  exit 1
fi
adb -s emulator-5554 shell run-as com.kbsoftware.vexoravoicestudio.facodecpoc mkdir -p files/facodec
adb -s emulator-5554 push facodec-pack/facodec_encoder_q8.onnx /data/local/tmp/facodec_encoder_q8.onnx
adb -s emulator-5554 push facodec-pack/facodec_timbre_q8.onnx /data/local/tmp/facodec_timbre_q8.onnx
adb -s emulator-5554 push facodec-pack/facodec_quantize_q8.onnx /data/local/tmp/facodec_quantize_q8.onnx
adb -s emulator-5554 push facodec-pack/facodec_decoder_q8.onnx /data/local/tmp/facodec_decoder_q8.onnx
adb -s emulator-5554 shell run-as com.kbsoftware.vexoravoicestudio.facodecpoc cp /data/local/tmp/facodec_encoder_q8.onnx files/facodec/
adb -s emulator-5554 shell run-as com.kbsoftware.vexoravoicestudio.facodecpoc cp /data/local/tmp/facodec_timbre_q8.onnx files/facodec/
adb -s emulator-5554 shell run-as com.kbsoftware.vexoravoicestudio.facodecpoc cp /data/local/tmp/facodec_quantize_q8.onnx files/facodec/
adb -s emulator-5554 shell run-as com.kbsoftware.vexoravoicestudio.facodecpoc cp /data/local/tmp/facodec_decoder_q8.onnx files/facodec/
adb -s emulator-5554 shell rm -f /data/local/tmp/facodec_encoder_q8.onnx /data/local/tmp/facodec_timbre_q8.onnx /data/local/tmp/facodec_quantize_q8.onnx /data/local/tmp/facodec_decoder_q8.onnx

adb logcat -G 16M || true
adb logcat -c
test_status=0
timeout --signal=TERM --kill-after=30s 18m gradle --no-daemon -p poc/facodec-android connectedDebugAndroidTest || test_status=$?
echo "===== FACodec Android instrumentation diagnostics ====="
adb -s emulator-5554 logcat -d -b all -v time > /tmp/facodec-emulator-logcat.txt || true
grep -E "VEXORA_FACODEC_TEST|FATAL EXCEPTION|AndroidRuntime|Fatal signal|SIGABRT|SIGSEGV|libonnxruntime|onnxruntime|am_crash|am_anr|lowmemorykiller|lmkd|OutOfMemory|Process .*crashed|INSTRUMENTATION_RESULT|INSTRUMENTATION_CODE" /tmp/facodec-emulator-logcat.txt | tail -n 300 || tail -n 300 /tmp/facodec-emulator-logcat.txt
echo "===== End FACodec Android instrumentation diagnostics ====="
if [[ "$test_status" -eq 0 ]]; then
  mkdir -p facodec-android-tensor-artifact
  mkdir -p facodec-android-tensor-artifact/android-snapshot
  adb -s emulator-5554 pull "/sdcard/Android/data/com.kbsoftware.vexoravoicestudio.facodecpoc/files/facodec-tensor-snapshot/." facodec-android-tensor-artifact/android-snapshot/
  test -s facodec-android-tensor-artifact/android-snapshot/manifest.jsonl
  echo "Pulled and verified synthetic Android tensor snapshot files from app-specific external storage."
else
  echo "Instrumentation failed; no parity snapshot artifact will be exported."
fi
exit "$test_status"
