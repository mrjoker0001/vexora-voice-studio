# VEXORA speech-to-speech model pack format

Status: validation tooling added; no model pack is currently approved or bundled.

VEXORA's primary conversion feature is speech-to-speech voice conversion. A TTS model, pitch effect, EQ preset, or ASR+TTS chain must not be labelled as this capability.

## Required pack manifest

Each candidate pack must include a UTF-8 manifest.json beside its model assets. See examples/vc-model-pack/manifest.template.json for the exact structure. The manifest pins:

- immutable model ID and revision, source URL, code license and weights license;
- task identifier speech_to_speech_voice_conversion and Pakistani Urdu language tag ur-PK;
- an original synthetic target voice or a separately documented explicitly authorized/licensed voice;
- every required binary asset with relative path, exact byte count and SHA-256;
- Galaxy A17 device-validation state and evidence reference.

The initial required asset roles are content_encoder, voice_model, and vocoder. A model may need more files; add each as a separately hashed asset. Paths must remain inside the model-pack directory.

## Audit

Run:

    python tools/vc_model_audit.py path/to/model-pack/manifest.json
    python tools/vc_model_audit.py path/to/model-pack/manifest.json --require-device-validation
    python -m unittest discover -s tests -v

The normal audit is suitable for research candidates. The release gate additionally requires passed device validation and evidence fields. Neither mode certifies the legal sufficiency of a license or consent declaration, model quality, Urdu pronunciation, safety, or performance; those require human review and device testing.

## Release gates

A model cannot be bundled merely because its repository is open source. Verify the source code, checkpoint, tokenizer, feature extractor, vocoder, training data and target-voice provenance independently. Pin exact revisions and hashes. Test intelligibility, naturalness, preservation of words and prosody, output artifacts, cold/warm latency, peak RAM, heat, battery and long-session stability on the actual Galaxy A17 4G.

No candidate currently meets all these gates. The audit tool intentionally does not download models, make network requests, or modify user recordings.
