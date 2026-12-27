# VoiceClonNX / FACodec Android feasibility review

Updated: 2026-12-27

## Decision

Add **FACodec through voiceclonnx** to the genuine speech-to-speech voice-conversion research shortlist as the next candidate for a controlled prototype. Do not integrate it into the production Android app yet.

Project: https://github.com/TigreGotico/voiceclonnx  
Engine documentation: https://github.com/TigreGotico/voiceclonnx/blob/dev/docs/engines/facodec.md  
Upstream model family: NaturalSpeech 3 / Amphion.

## Why it is relevant

The project describes actual audio-to-audio conversion: it takes a source speech file and a separate target-speaker reference recording, then produces the source words using the target timbre. It is not ASR followed by TTS.

FACodec's documented conversion path is:
1. Encode source audio into speech features.
2. Encode the reference audio and extract a 256-dimensional target timbre embedding.
3. Preserve source content and prosody codes.
4. Decode those source features using the reference speaker's timbre embedding.

The documented sample rate is 16 kHz. The engine documentation identifies the FACodec model weights as Apache-2.0. The wrapper repository's code is also Apache-2.0. This is a materially better licensing starting point than an unlicensed Android RVC reference or a GPL-only model path, subject to checking every exact model asset and dependency before redistribution.

## Evidence and limits

The project's public demo verification uses faster-whisper `base.en` on a single English sentence of 26 words. Its published FACodec demo outputs scored 0% WER on that one sentence. Its quantization page also reports 0% for FACodec FP32 and INT8 on the same tiny English sample.

These figures are **not** a meaningful Urdu benchmark:
- one short English sentence is not a held-out corpus;
- the recognizer is English-specific;
- no Pakistani Urdu or Urdu-English code-switch evaluation is reported;
- WER alone does not measure target-speaker similarity, feminine voice quality, naturalness, prosody, or artifact levels;
- the quantization page explicitly warns that one sentence is too small to recommend INT8.

The repository says all engines run with ONNX Runtime and NumPy at runtime, but its user-facing implementation is a Python library. That does not prove an Android Java/Kotlin implementation exists. The feature extraction, mel calculation, codebook handling, model I/O, audio resampling and decoding glue would need to be mapped to Android-compatible code and exact ONNX graph signatures.

The repository currently shows a small community footprint. Treat it as a research lead, not a production-grade dependency.

## Candidate comparison within voiceclonnx

- **FACodec:** Apache-2.0 weights; 16 kHz; source content/prosody separated from target timbre; first candidate to prototype.
- **Chatterbox VC path:** MIT model licensing is documented, but its engine page notes a license disagreement between upstream and one export card. Resolve provenance before use.
- **OpenVoice:** MIT, but tone-colour transfer may not preserve all source performance details as desired; compare empirically.
- **CosyVoice:** Apache-2.0 weights, but 22.05 kHz and a more involved flow-matching runtime; defer until FACodec.
- **Bicodec:** weights are CC-BY-NC-SA 4.0; exclude from any commercial-capable build.
- Other engines have separate licenses and quality/performance risks; do not treat the wrapper's Apache license as covering all model weights.

## Android prototype gates

Before any production integration:
1. Pin the exact voiceclonnx commit and exact FACodec Hugging Face model revision.
2. Download only the FACodec assets needed for inference and record exact byte sizes, SHA-256 hashes, upstream owners and licenses.
3. Audit every ONNX graph input/output name, type, rank, dynamic dimension and sample-rate expectation.
4. Confirm the model can run through Android ONNX Runtime on arm64-v8a without Python, CUDA or network access at inference time.
5. Port the NumPy mel/prosody and audio preprocessing operations to tested Java/Kotlin or a small license-cleared native component, with parity tests against upstream outputs.
6. Test source/reference lengths, silence, clipping, mono/stereo, sample-rate conversion, and bounded-memory streaming.
7. Evaluate with consented Pakistani Urdu speakers and native transcript reviewers. Include Urdu-English code switching, names, numbers, aspirated/retroflex consonants, emotional delivery and varied speaking rates.
8. Separately score source-to-output word preservation, speaker similarity, natural feminine timbre, intelligibility, latency/RTF, peak memory, thermal behavior and battery on the Galaxy A17 4G.
9. Use only a fictional or explicitly authorized adult target voice. Do not imitate a real person without permission.

## Current status

- Research shortlist: **added; FACodec is the first Android feasibility candidate**.
- Model assets downloaded into VEXORA: no.
- Android ONNX integration: no.
- Urdu performance measured: no.
- Galaxy A17 inference measured: no.
- Production voice-conversion feature: no.

The existing Urdu ASR POC remains separate and is not a voice-conversion engine. No production UI should label ASR+TTS, pitch shifting or EQ as speech-to-speech voice conversion.

## Sources

- voiceclonnx repository and engine/license matrix: https://github.com/TigreGotico/voiceclonnx
- FACodec architecture and Apache-2.0 model note: https://github.com/TigreGotico/voiceclonnx/blob/dev/docs/engines/facodec.md
- English demo verification: https://github.com/TigreGotico/voiceclonnx/blob/dev/demo/VERIFICATION.md
- Quantization comparison and its one-sentence limitation: https://github.com/TigreGotico/voiceclonnx/blob/dev/docs/QUANTS.md
