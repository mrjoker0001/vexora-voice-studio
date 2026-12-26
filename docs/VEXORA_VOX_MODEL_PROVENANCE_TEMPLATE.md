# VEXORA VOX model provenance record

Complete one record for **every** model or runtime asset before downloading it into a release, training with it, or redistributing it. A source-code license does not automatically cover model weights, training data, speaker recordings, or third-party feature extractors.

## Model identity

- Display name:
- Model family / architecture:
- Intended task: (RVC voice conversion / ASR / TTS / F0 extraction / content features)
- Intended language and accent:
- Intended speaker description (non-identifying, e.g. adult female Urdu voice):
- Model owner / publisher:
- Canonical source URL:
- Exact immutable revision, commit, or repository snapshot:
- Date reviewed:
- Reviewer:

## Asset inventory

Record each file separately. Do not use moving `main` or `latest` references in a release manifest.

| Asset filename | Role | Exact revision | SHA-256 | File size | License / terms URL |
|---|---|---|---|---:|---|
| | | | | | |

## Rights and consent

- Code license and required notices:
- Weight license and redistribution permission:
- Training-data source and license:
- Speaker consent evidence location (private; do not commit identity documents):
- Consent explicitly covers model training: YES / NO
- Consent explicitly covers inference and intended use: YES / NO
- Consent explicitly covers distribution of the resulting model: YES / NO
- Geographic / time / purpose restrictions:
- Revocation and model-removal process:
- Any third-party voice, performer, character, or likeness restrictions:

A blank, ambiguous, or "unknown" answer is a **NO-GO** for training or redistribution. Never commit private consent forms, identity documents, or raw speaker audio to this public repository.

## Technical compatibility

- ONNX opset and runtime version:
- Graph input names, dtypes, ranks, and dimensions:
- Graph output names, dtypes, ranks, and sample rate:
- Required tokenizer / normalizer revision:
- Required F0 / content-feature extractor revisions:
- Supported Android ABI:
- Minimum Android API:
- Model memory estimate:
- Expected temporary disk space:
- Required sample rates and preprocessing:
- Known unsupported phonemes, accents, or code-switching:

## Pakistani Urdu validation

- Native-speaker reviewer(s):
- Test-set source and rights:
- Urdu-script test coverage:
- Roman Urdu test coverage:
- Urdu-English code-switch coverage:
- Aspirated and retroflex consonant coverage:
- Nasal vowels and loanwords coverage:
- Word-preservation review:
- Timbre / resonance / formant review:
- Prosody, breath, sibilance, and artifact review:
- Blind A/B test summary:
- Known failure cases:

## Device benchmark (Galaxy A17 4G)

- Device / Android build:
- Runtime and execution provider:
- Cold model-load time:
- Warm conversion time:
- Input audio duration:
- Real-time factor:
- Peak memory:
- Battery / thermal observations:
- Crash / long-session results:
- Output intelligibility and artifact notes:

## Release decision

- [ ] Source, weights, data, and speaker rights independently cleared.
- [ ] Exact revisions and SHA-256 hashes verified.
- [ ] All required notices included.
- [ ] Urdu validation passed by native listeners.
- [ ] Galaxy A17 benchmark passed.
- [ ] Synthetic output is clearly disclosed where required.
- [ ] Provenance / watermarking obligations are preserved.
- [ ] Model can be removed without breaking recording and clip-library features.

**Decision:** NO-GO / RESEARCH ONLY / APPROVED FOR INTERNAL TEST / APPROVED FOR RELEASE

**Approver and date:**

No model may be marked approved while any required field is unknown or any mandatory checkbox remains unchecked.
