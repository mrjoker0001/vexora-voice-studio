# Android Urdu ASR device benchmark protocol

This protocol measures the isolated Indic-Lekhan Android POC. It is not a
voice-conversion benchmark and does not imply that any phone has been tested.

## Metrics shown by the POC

- Audio duration: PCM16 mono WAV frame count divided by the source sample rate.
- Recognizer initialization: wall-clock time to create the sherpa-onnx recognizer.
- Processing time: wall-clock time for WAV parsing, streaming audio into the
  recognizer, decoder completion and result retrieval.
- Real-time factor (RTF): processing time divided by source audio duration.
  Below 1.0 is faster than playback for that measured file; it is not a
  guarantee of continuous real-time microphone performance.
- Process PSS: Android process proportional set size sampled before
  initialization, after initialization and after inference. This is whole
  process memory, not model-only memory or peak native allocation.
- Thermal status: Android thermal status sampled after inference. It is a
  point-in-time system signal, not a measured CPU temperature.

## Repeatable test procedure

1. Record device model, RAM/storage variant, Android build, app commit, model
   revision, free storage, battery level and ambient conditions.
2. Use a fixed, locally stored, consented Pakistani Urdu PCM16 mono WAV set.
   Include clean speech, quiet speech, Urdu-English code-switching, names and
   numbers, and representative background noise. Keep reference transcripts
   reviewed by native speakers.
3. Verify the model pack before each test session. Keep the same audio files,
   device settings, power mode and network state across comparisons.
4. Run each clip at least three times. Record recognizer initialization,
   processing time, RTF, PSS snapshots and thermal status for every run.
5. Separate the first run from subsequent runs; do not combine cold and warm
   results into one average. Report median and range, not only the best result.
6. Run a longer repeated workload for thermal behavior. Stop if the device
   reports severe or higher thermal status, becomes unstable, or shows
   unexpected battery/temperature behavior.
7. Score transcripts with `tools/urdu_asr_eval.py` and report overall and
   category-wise WER/CER. A fast but inaccurate transcript is not a pass.
8. Repeat on the actual target handset. CI compilation, unit tests, ABI
   inspection and emulator results do not substitute for physical-device
   measurements.

## Release gate

Do not claim Galaxy A17 compatibility, real-time performance, acceptable
memory use, or Pakistani Urdu accuracy until results are collected on the
actual handset and reviewed. Keep raw benchmark logs and dataset consent
records private; publish only authorized, anonymized summaries.
