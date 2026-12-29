# VEXORA Voice Studio — project closeout

Updated: 2026-12-29

## Closeout decision

The current repository remains an engineering foundation / preview build. Development is continuing, but it is not declared a finished speech-to-speech voice-conversion product. The core requested feature—natural audio-to-audio conversion of the user's recorded speech into an original fictional Pakistani Urdu female voice while preserving words, timing and delivery—is not yet production-integrated or validated.

Do not market, sell, or describe the current APK as a completed voice converter.

## What is implemented

- Native Android app foundation with offline Android TextToSpeech and optional explicitly enabled Azure Urdu Neural TTS.
- Local microphone recording, foreground recording service, pause/resume, WAV finalization, playback, clip library, rename/delete/export and batch tooling.
- Local settings, pitch/rate controls, basic WAV tonal EQ, storage safeguards and privacy-conscious handling.
- Automated Android builds, APK structural audit, dataset-audit tests and Urdu ASR evaluation/POC.
- Separate FACodec Android feasibility lab with pinned Q8 graph assets, graph-contract checks, Java preprocessing, WAV import/export, consent confirmation and synthetic audio inference instrumentation.
- ARM64 and x86_64 ONNX Runtime native-library packaging checks.

## Verified CI status

On 2026-12-29, workflow run #528 completed with five supporting jobs successful:
- Main Android build and APK structural audit.
- FACodec Android POC build/tests and ABI library audit.
- Urdu ASR Android POC.
- Dataset and tensor-audit Python tests.
- Pinned FACodec model inspection and Python reference tensor generation.

The FACodec Android emulator job failed before app installation because the Android emulator/system services became unavailable (ADB offline, Package Manager/activity services unavailable, broken pipe). No Android tensor snapshot was exported and no Python-vs-Android numerical parity comparison was produced. This is an infrastructure failure, not proof of a graph mismatch or a successful parity result.

Earlier x86_64 emulator runs executed synthetic FACodec inference, but observed very slow execution and memory use. Those measurements are emulator-only and do not predict ARM64 phone performance.

## Remaining blockers before a true final release

1. Complete numerical parity between the Android pipeline and pinned Python reference across all nine intermediate tensors, including exact INT64 VQ IDs.
2. Validate inference on physical ARM64 Android devices, including Galaxy A17 and at least one other representative Android device.
3. Measure real-device latency, peak memory, thermal behavior, battery impact and stability.
4. Evaluate speech quality with adult Pakistani Urdu speakers who explicitly consent to the source recording, target voice reproduction, evaluation and any intended sharing. Measure word preservation, naturalness, timing/prosody and target-voice similarity; do not fabricate scores.
5. Optimize the model/runtime if the real-device performance is not acceptable.
6. Only then integrate a supported conversion path into the main app and prepare a release APK.

## Privacy and cost

No real participant recordings or voice model weights are committed in this repository. The FACodec lab does not automatically upload selected audio. The production app's optional Azure TTS is a separate text-to-speech feature and may incur charges depending on the user's Azure resource and quota; it is not voice conversion.

## Latest development update (29 Dec 2026)

The FACodec Android lab now performs a local source/reference audio preflight before loading the four ONNX sessions. It checks clip duration, finite samples, near-silence and heavy clipping, and reports RMS/peak/silence/clipping metrics. The check is a signal-integrity gate only; it cannot identify speech or certify naturalness. Unit tests were added for clean synthetic signals, missing/short audio, silence, non-finite values, clipping and the 60-second cap. A standalone Java smoke check passed locally for valid source/reference signals and rejection of missing audio, silence, NaN, clipping and over-limit duration. The normal inference path was also optimized to skip diagnostic tensor copies and unused mel flattening when no parity observer is attached; diagnostic runs still receive defensive copies. This reduces avoidable allocations but has no measured device-performance claim yet. GitHub Actions runs triggered by the recent commits continue returning `startup_failure` with no jobs created, so Android Gradle CI verification of these latest changes is still pending.

## Handoff

Continue development from this foundation. Avoid repeated cloud-emulator retries until the runner is stable; they have become a poor use of time. Prioritize reliable local/CI unit verification, numerical parity, and physical ARM64 device validation when hardware and consented evaluation samples are available.

## Latest CI checkpoint (29 Dec 2026, workflow #554)

The latest workflow for commit 7a3a98b45d27 completed successfully. The main Android build, FACodec Android POC build/tests, dataset-audit/tensor-comparator tests, and Urdu ASR Android POC all passed. The pinned-model inspection and Android emulator parity jobs were skipped in this run. The zero-length WAV stream regression test now compares recovered samples against the decoded PCM16 WAV reference, avoiding an invalid comparison against pre-quantized source floats.

This is a successful supporting CI checkpoint only. It does not close the nine-stage Python-versus-Android tensor parity gate, prove exact VQ-ID parity, or validate conversion quality/performance on a physical ARM64 phone. The product therefore remains an engineering preview, not a finished voice-conversion release.
