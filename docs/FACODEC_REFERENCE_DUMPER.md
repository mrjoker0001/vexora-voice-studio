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
