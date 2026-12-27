# FACodec Android numerical parity plan

Status: investigation only. The Android implementation is not yet proven numerically equivalent to the pinned upstream Python adapter.

## Confirmed implementation differences and current test strength

### Input resampling

The pinned upstream adapter calls `scipy.signal.resample_poly(audio, up, down)` when downsampling. The Android WAV importer currently uses a custom finite windowed-sinc resampler (`FacodecWavAudio.resampleSinc`) with a Blackman window and edge-weight renormalization. Both are band-limited approaches, but they are not the same filter or boundary treatment.

A local deterministic comparison using a 0.1-second 440 Hz, 44.1 kHz PCM16 sine input (round-tripped through the app's PCM16 scaling) and 44.1 kHz → 16 kHz conversion produced:
- 1,600 output samples in both implementations;
- maximum absolute sample difference: approximately 0.00449;
- RMS sample difference: approximately 0.000288.

The comparison reimplemented the Android Java resampler formula in Python and compared it with SciPy 1.17.0 `resample_poly`. It is a synthetic tone diagnostic, not a speech-quality result. The difference is especially visible at the signal boundaries. Do not describe the resamplers as equivalent.

### Prosody Mel

The Android Mel unit tests compare a small set of selected bins against pinned NumPy reference values for 1,600, 4,000, 16,000 and 32,000 sample synthetic signals. Their tolerance is 0.02. These tests are useful smoke checks but do not compare every value in the complete `[1,20,T]` tensor, and therefore do not establish full tensor parity.

### Model stages

The Android instrumentation currently verifies graph contracts, session creation and one synthetic end-to-end conversion. It does not export or compare reference tensors for:
- the normalized 16 kHz waveform;
- complete source prosody Mel tensor;
- source and reference encoder features;
- Mel alignment and quantizer inputs;
- exact INT64 VQ token IDs;
- reference speaker embedding;
- decoder waveform.

The current end-to-end smoke test checks positive frame counts, finite output and non-zero energy. It does not check equality against upstream outputs or intelligible speech.

## Required parity harness

Create deterministic, non-personal synthetic input fixtures in the pinned Python environment and record the upstream adapter revision, NumPy/SciPy versions, model revision and graph hashes. Compare Android and Python outputs stage-by-stage using shape, dtype, maximum absolute error, mean absolute error and RMS error. For discrete VQ IDs, require exact element equality. For floating-point model tensors, set tolerances only after understanding ONNX Runtime/provider numerical behavior; do not choose permissive thresholds just to make tests pass.

1. Compare PCM decoding, channel downmix, PCM16 scaling and 16 kHz resampling. Either port SciPy's polyphase filter semantics to Java or explicitly accept and document a validated alternative after comparing speech-relevant fixtures.
2. Compare the full Mel tensor and frame alignment, including silence and boundary cases.
3. Compare source and reference encoder tensors using the exact same pinned ONNX graphs and CPU execution settings.
4. Compare the full quantizer inputs and exact VQ IDs.
5. Compare the reference speaker embedding.
6. Compare decoder output shape and waveform statistics; numerical equality is not a substitute for listening tests.
7. Only after synthetic parity, evaluate consented Pakistani Urdu speech for word preservation, intelligibility, naturalness and target-speaker similarity.
8. Profile the final ARM64 build on the actual Galaxy A17. Emulator x86_64 timings and PSS snapshots are not device benchmarks.

## Current gate

No production-ready voice-conversion claim and no final APK release until full numerical parity is understood, consented Pakistani Urdu speech is evaluated, and target-device performance and stability are measured.
