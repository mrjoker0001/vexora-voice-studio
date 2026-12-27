# VoiceClonNX / FACodec Android feasibility review

Updated: 2026-12-28

## Decision

Keep **FACodec V2 through voiceclonnx** as the first genuine speech-to-speech conversion candidate for a controlled Android feasibility prototype. Do not integrate it into the production Android app yet.

Project: https://github.com/TigreGotico/voiceclonnx  
Engine documentation: https://github.com/TigreGotico/voiceclonnx/blob/dev/docs/engines/facodec.md  
ONNX model repository: https://huggingface.co/OpenVoiceOS-Model-Exports/facodec  
Pinned ONNX export revision: `14d48bc77685c763692015f4518007d30eb4bcb1` (the full immutable revision used by the adapter).  
Audited wrapper source revision: `4c34ef6d84de50037f84e74ebf0709b87eb66186`.  
Upstream model family: NaturalSpeech 3 / Amphion.

## Why it is relevant

This is audio-to-audio conversion: a source speech recording and a separate target-speaker reference recording produce converted speech. It is not ASR followed by TTS.

The documented conversion path:
1. Encode source audio into speech features.
2. Encode reference audio and extract a 256-dimensional target timbre embedding.
3. Compute factorized VQ codes for source prosody/content/acoustic detail.
4. Reconstruct using source codes and the reference timbre embedding. The documented VC recipe excludes residual codes to maximize timbre transfer.

The ONNX graphs are split into four components. The adapter source at the pinned wrapper revision declares these exact graph feeds and expected tensors:
- `facodec_encoder.onnx`: input `wav` float32 `(1, 1, N)` → encoded features `(1, 256, T)`.
- `facodec_timbre.onnx`: input `enc_feats` float32 `(1, 256, T)` → speaker embedding `(1, 256)`.
- `facodec_quantize.onnx`: inputs `enc_feats` `(1, 256, T)` and `mel_20` `(1, 20, T)` float32 → `vq_ids` int64 `(6, 1, T)`.
- `facodec_decoder.onnx`: inputs `vq_ids` int64 `(6, 1, T)` and `spk_embs` float32 `(1, 256)` → waveform `(1, 1, N)` float32.

These are adapter-declared names/shapes, not a substitute for inspecting the downloaded ONNX graph metadata. The Android spike must assert actual graph names, types and ranks at startup and fail closed on mismatch.

The model uses 16 kHz audio and a 200-sample encoder hop (80 feature frames/second). The adapter's prosody feature is generated from a 1024-point FFT, 200-sample hop, 800-sample Hann window, 80 HTK/Slaney-normalized mel filters from 0–8 kHz, log compression, then the first 20 bins. It reflect-pads audio before STFT and aligns mel frames to encoder frames by trimming or silence-value padding. This preprocessing must be reproduced exactly and parity-tested; a generic Android mel implementation is not automatically equivalent.

The model card and provenance identify upstream Amphion weights and ONNX exports as Apache-2.0. The voiceclonnx wrapper code is Apache-2.0. This is a promising licensing starting point, but final distribution still requires preserving notices and auditing the exact pinned assets and Android ONNX Runtime dependency license.

## Model footprint and export evidence

The Hugging Face model repository currently lists both FP32 and INT8/Q8 graphs. The four Q8 model-card sizes total approximately **66.1 MB** (4.7 + 12.1 + 12.5 + 36.8 MB). The repository file browser shows the four Q8 files as approximately 69.4 MB in decimal display (4.98 + 12.7 + 13.1 + 38.6 MB). The complete repository also contains FP32 alternatives, license, provenance, README and config; it is not necessary to ship both precision variants.

The published FP32-vs-ONNX Runtime parity report records:
- encoder max absolute difference: about 1.62e-05;
- timbre extractor: about 1.43e-06;
- quantizer: exact integer code match;
- decoder: about 7.50e-09.

The adapter documentation says the 20-bin log-mel prosody feature can be computed in NumPy using a 1024 FFT, 200 hop, 800 window, 80 mel bins at 16 kHz, then trimmed/padded to the encoder frame count. This is a practical porting target for Java/Kotlin, but it still needs parity tests against upstream.

The model repository config marks the pack distributable and records Apache-2.0, opset 14, 16 kHz output, six quantizers and component names. The provenance records the upstream Amphion repository and export script revision. The Hugging Face repository's current full commit SHA has not yet been independently pinned in this project; do not download or release assets until the exact immutable revision and each file's byte size/SHA-256 are recorded.

## Evidence and limits

The public demo reports 0% WER for two converted English reference voices, but the test uses edge-tts English source speech and Whisper base.en. It is a very small English demonstration, not a meaningful Urdu benchmark:
- no held-out Pakistani Urdu or Urdu-English code-switch evaluation is reported;
- English-specific recognition does not validate Urdu word preservation;
- WER does not measure target-speaker similarity, feminine voice quality, naturalness, prosody or artifacts;
- the Q8/INT8 result must be quality-tested on a proper corpus before choosing quantization.

The repository's runtime is Python using ONNX Runtime and NumPy. That does not prove Android Java/Kotlin integration. Android must supply a compatible ONNX Runtime build and a tested implementation of preprocessing, mel extraction, graph I/O, codebook conversion, audio resampling and output decoding. No A17 inference benchmark exists.

## Android prototype gates

Before production integration:
1. Pin the exact voiceclonnx source commit and full immutable Hugging Face model revision.
2. Record SHA-256 and exact byte size for the four chosen Q8 or FP32 graphs, plus LICENSE, provenance and config.
3. Audit all ONNX graph input/output names, element types, ranks, dynamic dimensions and sample-rate expectations from the actual graph metadata.
4. Confirm Android ONNX Runtime loads and executes all four graphs on arm64-v8a without Python, CUDA or network access during inference.
5. Port NumPy preprocessing and log-mel calculation to tested Java/Kotlin and compare intermediate tensors and output against upstream.
6. Test source/reference lengths, silence, clipping, mono/stereo, resampling, chunking, cancellation and bounded-memory behavior.
7. Evaluate with consented Pakistani Urdu speakers and native transcript reviewers, including code-switching, names, numbers, aspirated/retroflex sounds, emotion and speaking-rate variation.
8. Separately score word preservation, target speaker similarity, natural feminine timbre, intelligibility, latency/RTF, peak memory, thermal behavior, battery and stability on Galaxy A17 4G.
9. Use a fictional or explicitly authorized adult target voice. Do not imitate a real person without permission.

## Current status (27 Dec 2026)

- Research shortlist: **FACodec V2 remains the first Android feasibility candidate**.
- Exact pinned Q8 ONNX assets downloaded into an opt-in CI artifact and inspected: yes; not committed to the repository or embedded in the production APK.
- Immutable model revision: `14d48bc77685c763692015f4518007d30eb4bcb1`.
- Exact four-graph byte counts and SHA-256 recorded: yes, in `examples/facodec-model-pack/manifest.template.json` and the runtime spike report.
- Actual ONNX graph input/output names, types, ranks and shapes inspected: yes; strict adapter contracts pass.
- Host ONNX Runtime 1.32.0 CPU session creation for all four pinned Q8 graphs: yes.
- Isolated Android ONNX Runtime 1.32.0 POC: yes; Java pipeline, graph-contract tests, WAV import/resampling/export and manual lab UI exist outside the production app.
- Android API 35 x86_64 emulator exact-graph synthetic end-to-end inference: passed in GitHub Actions Run #419 (all six jobs successful). All four exact pinned Q8 graph sessions opened, and synthetic conversion returned 4,000 samples (20 source frames, 28 reference frames). This is not speech-quality or physical-device evidence.
- Java prosody-mel numerical comparison: selected NumPy-reference values pass for 1,600-, 4,000-, 16,000- and 32,000-sample synthetic inputs in CI Run #332. Full intermediate-tensor parity remains open.
- Urdu performance measured: no.
- Galaxy A17 ARM64 inference measured: no.
- Female target voice naturalness, speaker similarity and word preservation evaluated with consenting Pakistani Urdu speakers: no.
- Production voice-conversion feature: no.

The existing Urdu ASR POC remains separate and is not a voice-conversion engine. Do not label ASR+TTS, pitch shifting or EQ as speech-to-speech voice conversion.

## Sources

- voiceclonnx repository and runtime description: https://github.com/TigreGotico/voiceclonnx
- FACodec adapter, graph contract, prosody mel and conversion recipe: https://github.com/TigreGotico/voiceclonnx/blob/dev/docs/engines/facodec.md
- ONNX model card and parity report: https://huggingface.co/OpenVoiceOS-Model-Exports/facodec
- Model file list and approximate Q8 sizes: https://huggingface.co/OpenVoiceOS-Model-Exports/facodec/tree/main
- Exact pinned revision and graph I/O declarations: https://github.com/TigreGotico/voiceclonnx/blob/4c34ef6d84de50037f84e74ebf0709b87eb66186/voiceclonnx/engines/facodec.py
- Model provenance: https://huggingface.co/OpenVoiceOS-Model-Exports/facodec/blob/main/PROVENANCE.md
- Upstream FACodec architecture and 16 kHz support: https://huggingface.co/amphion/naturalspeech3_facodec


## Emulator milestone update (28 Dec 2026)

Run #419 (`52142098183`) completed successfully: all six CI jobs passed, including the API 35 x86_64 emulator test. The emulator opened all four pinned Q8 ONNX graphs and executed the synthetic source/reference conversion path, returning 4,000 output samples. The emulator was slow and logged Android system-service startup/ANR diagnostics, but the FACodec instrumentation itself completed and the workflow passed. The next gates are upstream intermediate-tensor parity, consented Pakistani Urdu speech evaluation, and then ARM64/Galaxy A17 performance and stability. No production integration or real-speech quality claim is made.
