# FACodec Python reference tensor dumper

## Purpose

`tools/facodec_reference_dump.py` creates a reproducible Python-side tensor reference for the pinned FACodec V2 Q8 graph pack. It uses deterministic synthetic 16 kHz signals only. It does not record, upload, download, or process participant speech.

The tool checks the byte size and SHA-256 of all four ONNX graphs against the values in `examples/facodec-model-pack/manifest.template.json` before creating sessions. It records the adapter revision, model revision, NumPy and ONNX Runtime versions, graph hashes, and tensor shapes/dtypes alongside a compressed NPZ archive.

## Run

Install NumPy and ONNX Runtime in an isolated Python environment, place the four verified Q8 graph files in one directory, then run:

```bash
python -m pip install numpy onnxruntime
python tools/facodec_reference_dump.py \
  --model-dir ./verified-facodec-q8 \
  --output-dir ./facodec-reference
```

The output contains:

- `facodec_reference_tensors.npz`
- `facodec_reference_metadata.json`

The NPZ archive includes deterministic source/reference waveforms, source 20-band Mel tensor, aligned Mel tensor, source/reference encoder features, source VQ IDs, reference speaker embedding, and decoder waveform.

## Interpretation and limitations

- The script follows the pinned Python adapter's FACodec stage order and Mel preprocessing for a synthetic diagnostic.
- It is not currently part of the normal Android CI job and has not been executed in that job.
- Its NPZ output is a Python reference artifact; the Android POC does not yet export matching intermediate tensors for automated array-by-array comparison.
- Exact VQ-ID comparison is required. Floating-point tensors need stage-specific max-absolute and RMS tolerances established from measured runtime behavior.
- A passing reference dump does not prove Android/Python parity, Pakistani Urdu intelligibility, naturalness, target voice similarity, or Galaxy A17 performance.
- Do not put personal or participant audio into these synthetic reference fixtures. Consent-based speech evaluation is a separate, controlled validation stage.

## Next parity step

Add an Android diagnostic export for the same intermediate stages and deterministic inputs, then compare matching tensor names, shapes and values. Keep synthetic numerical parity separate from later consented Pakistani Urdu listening and word-preservation evaluation.


## Android-side tensor observation

The isolated Android inference pipeline now offers an optional in-memory TensorObserver overload. It reports the source and reference 16 kHz waveforms, source/reference encoder features, source Mel tensor before and after alignment, exact INT64 source VQ IDs, reference speaker embedding, and decoder waveform. Every callback receives defensive array copies and shape/dtype metadata. The default conversion overload uses a no-op observer and preserves the normal path without retaining diagnostic copies.

The synthetic Android instrumentation test now asserts that all nine named stages are emitted once, their array lengths match declared shapes, floating-point values are finite, and the VQ tensor is INT64. This is a diagnostic plumbing check, not yet a numerical comparison: the current instrumentation logs stage names/shapes/counts but does not persist or compare full arrays with the Python NPZ reference. The next step is a controlled binary snapshot/export and stage-wise comparator, followed by actual Android ARM64 device validation.


## Matching Android synthetic fixture and binary snapshots

The Python reference input has been aligned with the Android instrumentation fixture: source is a 0.25-second 220 Hz tone at amplitude 0.12 and reference is a 0.35-second 173 Hz tone at amplitude 0.12, both generated at 16 kHz and cast to float32. This removes random-number-generator differences from the first parity fixture. It is a deterministic synthetic test signal, not a voice sample.

Android's optional TensorObserver now emits all nine pipeline stages. The instrumentation test writes local little-endian snapshots through FacodecTensorSnapshotWriter: FLOAT tensors use .f32le, INT64 VQ IDs use .i64le, and manifest.jsonl records each tensor's name, dtype, shape, element count and file. The writer rejects malformed shapes, non-finite float values, unsafe names, oversized arrays and overwrites. Snapshots are created only in the instrumentation app's private files directory; the normal app conversion path uses a no-op observer. Treat snapshots as sensitive if real audio is ever used. Current fixtures are synthetic.

The snapshot writer and Android stage capture are now implemented, but a passing Android build/unit test alone does not establish stage-wise numerical parity. The next validation step is to retrieve the emulator-generated snapshot and compare every tensor against this Python NPZ reference, requiring exact INT64 VQ IDs and measured tolerances for float stages.

Android snapshot export uses `adb exec-out run-as <applicationId> cat <private-relative-path>` directly, avoiding an extra shell wrapper while preserving the binary tensor payload on stdout. The exporter application ID must remain identical to the FACodec Android POC Gradle `applicationId`.
