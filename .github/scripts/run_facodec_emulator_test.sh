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

adb -s emulator-5554 install -r poc/facodec-android/app/build/outputs/apk/debug/app-debug.apk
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
exit "$test_status"
