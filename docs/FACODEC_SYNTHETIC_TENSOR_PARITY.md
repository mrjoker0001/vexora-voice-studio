# FACodec synthetic tensor parity workflow

## Purpose

The Android emulator instrumentation test and the Python ONNX reference use the same deterministic 16 kHz synthetic source and reference tones. The Android test writes its snapshot to app-specific external storage (`getExternalFilesDir(null)`); the workflow pulls that directory with ADB, downloads the independently generated Python reference, and compares all nine intermediate stages.

This is a numerical diagnostics workflow only. It does not validate speech quality, Pakistani Urdu word preservation, speaker similarity, or naturalness.

## Captured stages

- Source and reference waveforms
- Source and reference encoder features
- Source 20-band Mel tensor and aligned Mel tensor
- Source INT64 VQ IDs
- Reference speaker embedding
- Decoder waveform

The Android snapshot stores FLOAT values as little-endian float32 and VQ IDs as little-endian int64. The manifest file records tensor names, shapes, dtypes, element counts, and payload filenames.

## Automated workflow

When a commit message contains "Run FACodec emulator", GitHub Actions:
1. Downloads and verifies the four pinned Q8 model graphs.
2. Creates Python reference tensors with tools/facodec_reference_dump.py.
3. Builds and runs the Android instrumentation test on the API 35 x86_64 software emulator. The end-to-end test creates all four sessions once and checks their adapter contracts while converting the synthetic source/reference pair.
4. Pulls the synthetic Android tensor snapshot from app-specific external storage using ADB (no `run-as` package lookup is needed for export).
5. Runs tools/compare_facodec_tensors.py in report-only mode and uploads the comparison report plus raw synthetic snapshots as a short-retention artifact.

## Manual comparison

After extracting the Android snapshot artifact so that the manifest is at `android-snapshot/manifest.jsonl` (or copy that directory to `facodec-tensor-snapshot/`):

~~~bash
python tools/compare_facodec_tensors.py \
  --reference-npz facodec-reference-tensors/facodec_reference_tensors.npz \
  --android-snapshot-dir facodec-tensor-snapshot \
  --report-json facodec-tensor-comparison.json
~~~

The default run is report-only. FLOAT stages report maximum absolute error, RMS error, maximum relative error, and allclose using the displayed tolerances. INT64 VQ IDs require exact element equality. The --strict option returns a nonzero exit code if any FLOAT tensor exceeds tolerance or any VQ ID differs.

The default tolerance is diagnostic, not an approved production acceptance threshold. Do not enable strict CI gating until observed differences have been investigated, especially resampling and Mel preprocessing. A passing shape check or graph execution is not numerical parity.

## Privacy and limitations

Only deterministic synthetic tones are used by this CI path. Do not place personal recordings in CI artifacts. Snapshots and reports have seven-day retention. The emulator is x86_64 software emulation, not a Galaxy A17 ARM64 device. No consented Pakistani Urdu speech has been evaluated by this workflow.


## First automated run

The first successful emulator run is used to validate artifact transport and produce a diagnostic tensor report. A numerical mismatch must remain visible in the report, not be hidden by a green build. The report must be reviewed before any tolerance is promoted to a release gate. A timeout or missing Android snapshot means no numerical comparison has occurred.


The workflow trigger is intentionally explicit so model downloads and emulator inference do not run on every ordinary documentation or UI commit.

## Snapshot parser hardening (29 Dec 2026)

The Android snapshot comparator now requires each payload filename to match its tensor name and declared dtype, rejects duplicate payload filenames, and bounds each tensor to 10,000,000 elements using Python integer arithmetic before reading binary data. Regression tests cover oversized dimensions and path-like filenames. These checks protect the diagnostic parser; they do not establish tensor parity.
