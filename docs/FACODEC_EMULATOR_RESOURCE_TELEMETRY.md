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

## Latest captured run — GitHub Actions Run #423 (27 Dec 2026)

The emulator runtime job completed successfully on commit `6ad667060e9ba515cdbb0abac91693f37ac966ea`. The test ran synthetic 16 kHz tones (0.25 s source and 0.35 s reference), not speech.

| Measurement | Observed value |
|---|---:|
| PSS before creating sessions | 73,111 KB |
| Four-session initialization | 67,315 ms |
| PSS after sessions were ready | 157,704 KB |
| Synthetic conversion inference | 624,422 ms |
| PSS after inference | 174,447 KB |
| Output samples | 4,000 (0.25 s at 16 kHz) |
| Source / reference encoder frames | 20 / 28 |
| Output RMS / peak | 0.08251 / 0.15839 |
| Inference RTF | 2,497.688 |

The inference time is approximately 10.4 minutes for 0.25 seconds of synthetic output on this software-emulated x86_64 runner. This is a serious performance warning for this emulator configuration, not a measurement of expected Galaxy A17 speed. The large PSS increase also warrants physical ARM64 memory profiling. The instrumentation test passed because it verifies graph execution and a finite, non-silent waveform; it does not enforce a latency or memory threshold.

Run #423 had all six workflow jobs completed successfully, including the Android emulator runtime job. The result supersedes earlier statements that emulator logs were unavailable for this run.

## Next gates

1. Generate deterministic reference tensors using the pinned upstream Python adapter and compare the Android implementation at each stage: normalized 16 kHz waveform, complete mel tensor, encoder features, aligned quantizer input, exact INT64 VQ IDs, reference speaker embedding, and decoder waveform.
2. Repeat parity with representative real speech only after the source and reference recordings have documented permission for this use.
3. Measure session startup, conversion latency, memory, thermal behavior and battery on the actual Galaxy A17 ARM64 device. Emulator RTF and PSS must not be presented as device benchmarks.

