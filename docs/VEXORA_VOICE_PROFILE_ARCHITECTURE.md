# VEXORA VOICE PROFILE — architecture proposal

Status: research/design only. No model is integrated and no cloning capability is currently shipped.

## Product goal

Allow a user to create a reusable synthetic speaker profile from a voice sample only when the speaker has explicitly authorized voice replication. The initial goal is Urdu text-to-speech with a selected reference voice. This is distinct from speech-to-speech voice conversion.

## User journey

1. Open Voice Profiles and choose Create profile.
2. Select Record sample or Import audio. Explain that a clean, single-speaker sample is needed; never scrape films, dramas, interviews, social accounts or other public recordings.
3. Complete an explicit authorization declaration:
   - I am the speaker; OR
   - I have the speaker's explicit permission for synthetic voice generation.
   - I am authorized for the intended personal/commercial use and distribution.
   - I understand outputs are synthetic and must not be presented as authentic recordings.
4. Give the profile a user-chosen label that does not falsely imply a celebrity identity.
5. Run audio-quality checks (duration, clipping, silence, sample rate, mono conversion as needed). Do not upload automatically.
6. Generate a short preview from neutral Urdu text.
7. Review intelligibility, Urdu accent, voice similarity, prosody, artifacts and disclosure. Save the profile only after review.
8. Generate text-to-speech, playback, trim, rename and export. Store model version and profile creation date with the profile.
9. Provide Delete profile and embedding and Delete source recording controls. If the profile is backed by a cloud provider, provide provider-side deletion instructions/API where available.

## Safety and consent gates

- A public recording is not consent. Do not create profiles of actresses, actors, politicians, influencers, private people or other identifiable speakers without explicit permission from the speaker and rights clearance for the intended use.
- Do not support deceptive impersonation, fake endorsements, fraudulent calls, or making synthetic speech appear to be an authentic recording.
- Keep a visible AI-generated voice disclosure in exported metadata and optional audible disclosure for public-facing content.
- Never upload reference audio to a cloud service without a separate, explicit per-operation confirmation.
- No automatic paid fallback, subscription, or cloud upload. Cloud provider use must be opt-in and cost/retention terms shown first.
- The local consent declaration is a product safeguard, not legal proof or identity verification. Do not store identity documents or private consent forms in this public Git repository.

## Model adapter contract

Each adapter must expose:
- immutable model ID, revision and SHA-256 manifest;
- code, weights, tokenizer, normalizer and third-party licenses;
- accepted reference audio formats, durations and sample rates;
- createSpeakerProfile(referenceAudio) returning a versioned local profile/embedding;
- synthesize(text, profile, language, controls) returning audio and generation metadata;
- cancellation, progress and bounded memory behavior;
- no hidden network calls;
- clear capability declaration: reference_voice_tts versus speech_to_speech_conversion.

Do not silently label TTS as voice conversion.

## ZONOS3-Mini evaluation plan

Current status: parallel original-voice TTS candidate, not Android-approved.

1. Pin the official model card and runtime to immutable revisions.
2. Inspect every GGUF/quantized artifact size, tokenizer, text normalizer and dependency license.
3. Run an Urdu-script test suite with clean, consented reference audio.
4. Evaluate Urdu text normalization, numbers, names, Urdu-English code switching, aspirated/retroflex consonants, nasalization and local pronunciation.
5. Compare voice similarity and naturalness with native Urdu listeners; include blind A/B tests.
6. Benchmark C++/ggml CPU/Vulkan on an actual Galaxy A17 4G: cold load, warm synthesis, real-time factor, peak RAM, thermal throttling, battery and long-session stability.
7. Test airplane mode after first explicit model download; ensure the model never downloads silently over mobile data.
8. Only after all gates pass, add an optional model pack to the Android app.

The upstream project documents CPU/CUDA/Metal/Vulkan ggml runtimes and WebGPU, but does not document a supported Android app target. Desktop/browser support is not proof of Android compatibility.

## Primary product requirement: speech-to-speech conversion

Male recording to an original fictional Pakistani female voice is the release-critical feature. It requires a dedicated speech-to-speech VC model that preserves the spoken words, timing, emotion and expressive intent while changing speaker timbre. It is not implemented by reference-voice TTS.

Required user flow: import or record the user's own voice; preview and confirm the source; select the built-in original fictional female target voice; run conversion locally where feasible; compare source and converted playback; export with a synthetic-audio label. Never require a celebrity reference clip. The original target voice must have documented model/data provenance and be distinct from identifiable real speakers.

The VC engine adapter must expose: source audio input; target speaker/model ID; language profile (Pakistani Urdu plus Urdu-English mixing); cancellation/progress; output WAV; word/speech preservation metrics; and bounded RAM/thermal behavior. It must not silently upload audio. Conversion must be disabled when the model pack is missing or device capability checks fail.

Current candidates remain research-only until checkpoint and feature-extractor licenses, target-voice data rights, Urdu quality, Android runtime compatibility and actual A17 performance are proven. No RVC Android implementation or weight bundle has yet passed these gates.

## Current release decision

NO-GO for shipping voice cloning or voice conversion in the Android app. The primary milestone is now explicitly speech-to-speech conversion; reference-voice TTS remains a secondary feature. Continue research and tests only. Existing recording, playback, clip management and offline TTS remain independent and must continue to work without model downloads or network access.


## Speech-to-speech engine evaluation update

- Seed-VC is the closest current research match because it accepts a source recording plus a target reference voice and performs zero-shot speech-to-speech conversion. Its source and model card declare GPL-3.0, its upstream repository is archived, and published speed tests are on an RTX 3060 laptop GPU. It is not approved for app integration or A17 deployment until licensing, Urdu quality and device performance are resolved.
- An Android RVC implementation demonstrates file-to-file ONNX inference with user-supplied Synth, HuBERT/ContentVec and RMVPE assets. Its repository currently has no declared license metadata, so do not copy its code until rights are explicit. The MIT Snapdragon-oriented RVC mobile project is not a direct fit for the Galaxy A17's MediaTek platform.
- MeanVC is Apache-2.0 but its repository still lists inference code, pretrained weights and Android deployment as TODOs; it is watchlist-only.
- ZONOS3 remains optional reference-voice TTS only. It cannot convert the user's existing male recording.
- First deliverable is local file-to-file conversion in VEXORA. Live WhatsApp/Snapchat microphone replacement is explicitly out of scope until a lawful, technically supported Android audio-routing path exists.


## MeanVC2 research update (27 December 2026)

MeanVC2 is now a high-priority research candidate for the primary speech-to-speech conversion feature. Its official workflow accepts a source WAV and target-reference WAV and produces a converted WAV; its authors report an 18M-parameter VC network, single-core CPU RTF below 0.633, and 110 ms first-packet latency. The model card declares Apache-2.0.

Important limits: the published model card tags English and Chinese, not Urdu. Its recognition encoder is language-dependent, so Pakistani Urdu intelligibility and Urdu-English code-switching are unproven. The HF model repository lists 669 MB total assets (two ASR JIT encoders, two 70.8 MB VC safetensors checkpoints, one 33.2 MB Vocos JIT vocoder); one configuration is roughly 350 MB from those listed files, but this excludes Microsoft's separately downloaded WavLM-Large, a manually fetched fine-tuned WavLM/ECAPA checkpoint, and FunASR models that auto-download at first use. The complete footprint is materially larger and unmeasured. Upstream setup is Python/PyTorch, not an Android runtime. The Windows CPU executable guidance asks for 8 GB RAM and about 4 GB disk. None of these numbers demonstrate Galaxy A17 compatibility.

Decision: investigate MeanVC2 before Seed-VC because its Apache-2.0 declaration and reported CPU path may be a better engineering fit, but do not integrate or bundle it yet. First prove Urdu word preservation with the actual ASR frontend, inspect all dependency/model licenses, then prototype an Android-compatible inference route and benchmark the actual A17. If its ASR frontend cannot handle Urdu reliably, it is rejected for this product regardless of decoder speed.
