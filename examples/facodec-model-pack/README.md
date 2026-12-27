# FACodec V2 Q8 model-pack template

This is a **template only**, not an installable or audited model pack.

Pinned upstream repository: https://huggingface.co/OpenVoiceOS-Model-Exports/facodec  
Pinned immutable revision: `14d48bc77685c763692015f4518007d30eb4bcb1`  
License declared by the upstream model card: Apache-2.0.

The four assets are mapped to architecture-specific roles:
- `facodec_encoder_q8.onnx` → `content_encoder`
- `facodec_timbre_q8.onnx` → `timbre_encoder`
- `facodec_quantize_q8.onnx` → `prosody_quantizer`
- `facodec_decoder_q8.onnx` → `waveform_decoder`

Before running `tools/vc_model_audit.py`, download only from the pinned revision, then replace every placeholder `bytes: 1` and all-zero SHA-256 with the exact local file size and independently calculated SHA-256. Keep the license and provenance notices with the pack. Never point this manifest at files from `main` or a different revision.

The template intentionally does not pass the file-integrity audit as-is. No model weights are included in this repository. Device validation remains `not_tested`; the release gate must not be bypassed.

The Q8 graphs are a feasibility candidate, not a quality selection. Compare FP32 and Q8 on a consented Urdu evaluation set before deciding which precision, if any, is suitable.

## Android runtime caution

The Q8 graph export must pass an actual runtime-kernel check before it can be used on Android. A first CPU ONNX Runtime session attempt in CI reported `NOT_IMPLEMENTED` for a `ConvInteger(10)` node. The metadata-only inspector can verify graph structure and hashes, but it does not prove executable compatibility. Keep this as a blocking gate; do not ship the Q8 graphs based only on metadata inspection.

The exported graphs may declare a symbolic batch dimension. The validation contract accepts that symbol only on documented batch axes; all other fixed dimensions must match exactly.
