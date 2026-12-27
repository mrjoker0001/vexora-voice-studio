# FACodec emulator resource telemetry

The Android instrumentation test records diagnostic measurements around the synthetic end-to-end pipeline:

- elapsed time to initialize all four ONNX sessions;
- elapsed time for one synthetic source/reference conversion;
- process PSS snapshots before session creation, after session creation, and after inference;
- decoded output RMS and peak amplitude;
- output duration and inference real-time factor (RTF).

These values are emitted to Logcat under `VEXORA_FACODEC_TEST` by the opt-in emulator workflow.

## Interpretation limits

This is an API 35 x86_64 software-emulator test using synthetic tones. PSS is a sampled process-memory snapshot, not peak memory. Initialization time includes session setup in the test process; inference time is one short synthetic conversion. RTF is not a Galaxy A17 benchmark. RMS and peak only indicate numeric output level; they do not measure speech quality, intelligibility, Urdu preservation, naturalness, or speaker similarity.

A passing run is runtime feasibility evidence only. Physical ARM64 validation and consented Pakistani Urdu speech evaluation remain mandatory before any production voice-conversion claim.
