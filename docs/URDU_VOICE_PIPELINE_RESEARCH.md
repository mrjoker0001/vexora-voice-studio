# Urdu Voice Pipeline Research

Updated: 2026-12-26

## Decision

Do not integrate an unverified hosted speech-to-speech service as the default. The app remains offline-first and must never upload a recording without a clear user action and confirmation.

## Best offline candidate: Nawa Urdu TTS

Model card: https://huggingface.co/mahwizzzz/Nawa-TTS  
Source repository: https://github.com/mwzkhalil/nawa-tts

The published model card describes Nawa as an Urdu text-to-speech model with female and male voices, ONNX CPU inference, and INT8 weights listed at 8.6 MB. It reports faster-than-real-time CPU synthesis in its evaluation. The model card lists an MIT license.

Important limitations from the model card:
- Formal/religious Urdu dominates its training data.
- Latin-script English words are currently dropped; code-mixed Urdu/English is unsupported.
- Short unwritten vowels can be mispronounced.
- Published evaluation includes a small listening test and needs broader native-speaker validation.

### What this enables

A first offline milestone can add a natural Urdu female TTS voice without a cloud API, provided Android ONNX Runtime integration and licensing of all model assets are verified.

It is text-to-speech, not direct male-to-female voice conversion. A later "convert my recording" workflow could use:
1. Local Urdu speech recognition to transcribe the user's recording.
2. User review/edit of the transcript.
3. Nawa female-voice synthesis of the corrected text.

This preserves the words more reliably after transcript correction, but it does not preserve the original speaker's timing, emotion, or exact vocal performance. It is not a true timbre-preserving voice changer.

## Reference-conditioned Urdu synthesis candidate: F5-TTS OpenBible Urdu

Model card: https://huggingface.co/multilingual-tts/F5-TTS-OpenBible-Urdu

The model card describes Urdu synthesis conditioned on a 5–10 second reference clip plus its exact transcript. This may allow generation in a selected reference speaker's voice, but the model is not deployed through an inference provider and requires a Python/PyTorch inference stack. It is not currently a practical on-device Android integration. Evaluate only with a rights-cleared female reference recording and user consent.

## Experimental Pakistani Urdu speech-to-speech demo

Model card: https://huggingface.co/sufinity/urdu-s2s-mvp  
Space: https://huggingface.co/spaces/sufinity/urdu-s2s-mvp

This is an experimental assistant pipeline that accepts Urdu speech and returns a spoken Urdu assistant response in a warm female assistant style. It is not a word-preserving voice conversion model: the pipeline transcribes incoming speech, generates an assistant response, then synthesizes it. The model card says standalone fine-tuned checkpoint weights are not published, and the model is not deployed by an inference provider. Do not promise this as a free unlimited production endpoint.

## Existing Puter / ElevenLabs route

The ElevenLabs multilingual speech-to-speech model previously evaluated does not list Urdu among its supported languages. Keep it disabled for Pakistani Urdu conversion unless a later official model update explicitly adds Urdu.

## Android feasibility review: Nawa 1.0.1

Reviewed the upstream implementation and package metadata on 2026-12-26.

- Upstream inference is ONNX Runtime + NumPy; the Python package also uses Hugging Face Hub for first-time model retrieval and SoundFile for file output. This is not a drop-in Android library.
- The ONNX graph expects three inputs: integer token IDs, speaker ID (female 0 / male 1), and pace. It returns a 22.05 kHz waveform.
- The tokenizer is a small JSON symbol table plus either grapheme or aspirate splitting. The normalizer is a separate deterministic Urdu text-normalization implementation; both would need a carefully tested Java/Kotlin port or a supported embedded runtime.
- The upstream default model is FP16 (12.4 MB); INT8 is 8.6 MB but its published benchmark was slower on the test CPU (76× real time at one thread vs 125× for FP16). The headline 249× result is a four-thread FP16 result on an AMD Ryzen 5 8500G, not a Galaxy A17 measurement.
- Upstream lists code and training data as MIT-licensed. Before bundling any model snapshot, pin the exact Hugging Face revision and verify each downloaded artifact's license and SHA-256.
- A reasonable Android design is an optional, user-triggered model download into app-private storage, followed by hash verification; this avoids inflating the base APK and permits offline use after download. Never silently download over mobile data.
- Add the ONNX Runtime Android native dependency only after a small device benchmark proves ABI compatibility, memory use, and acceptable latency on the Galaxy A17. Keep the current Android TTS engine as fallback.
- This feature would provide offline female Urdu text-to-speech. It remains distinct from recording-to-recording voice conversion.

## Current recommendation

Proceed with a separate Nawa Android proof of concept for **female Urdu text-to-speech**, not a promise of voice conversion. First validate the model on the actual Galaxy A17; do not merge a large runtime or add a new voice-engine button until a real APK can synthesize and play a short Urdu sentence locally.

## Integration gates

Before integrating any candidate:
- Verify repository code license and model-weight license separately.
- Verify redistribution rights for bundled model files.
- Test Nastaliq Urdu, Roman Urdu, and common Urdu-English code switching separately.
- Test on the target Galaxy A17 4G for RAM, latency, battery, and app size.
- Keep the feature optional and removeable if it harms app performance.
- Never claim direct voice conversion when the implementation is ASR + TTS.
- No automatic cloud fallback, purchase, top-up, or paid provider switch.


## Android runtime implementation checkpoint

Official ONNX Runtime documentation confirms that Android Java/Kotlin apps can use the `com.microsoft.onnxruntime:onnxruntime-android` Maven artifact. Maven Central currently exposes the 1.32.0 artifact; pin an explicit tested version rather than using `latest.release`. The Android package is distinct from the desktop JVM artifact. See:
- Android installation: https://onnxruntime.ai/docs/install/
- Java API concepts and session/tensor flow: https://onnxruntime.ai/docs/get-started/with-java
- Maven Central Android artifact: https://central.sonatype.com/artifact/com.microsoft.onnxruntime/onnxruntime-android

This confirms a supported Android runtime path, but does **not** prove that this particular Nawa graph runs on the target phone. The integration spike must remain isolated until all of these checks pass:

1. Pin a specific Nawa model repository revision and enumerate the exact ONNX, tokenizer, normalizer, and config files with SHA-256 values.
2. Inspect ONNX graph input/output names, dtypes, ranks, and dynamic dimensions from the pinned snapshot; do not assume the Python wrapper's argument names match graph node names.
3. Port tokenizer and normalizer with golden test cases generated from upstream Python. Compare token IDs exactly for Urdu Unicode, diacritics, aspirates, punctuation, numerals, and unsupported Latin/code-mixed text.
4. Add the Android ONNX dependency only in a temporary branch/POC, load the model from app-private storage, and run one short fixed sentence with CPU execution first. NNAPI acceleration is a later experiment, not a prerequisite.
5. Measure cold-start and warm inference latency, peak memory, output duration, audio clipping, and battery on the Galaxy A17. Do not infer phone performance from desktop benchmark figures.
6. Keep model acquisition explicit, Wi-Fi-preferred, resumable, hash-verified, and cancellable. Never download on first app launch or silently use mobile data. Delete partial downloads after cancellation or failed verification.
7. Only after a real on-device audio sample is intelligible and stable should the Nawa option appear in the production voice selector. Keep Android system TTS as the fallback.

The current production project intentionally has **no ONNX Runtime dependency and no Nawa model download yet**. This avoids adding a large native runtime or presenting an untested voice option as working.


## Priority shift: genuine Urdu male-to-female voice conversion

The product requirement is now explicitly **speech-to-speech voice conversion**, not just female text-to-speech. The target is a natural feminine Pakistani Urdu voice that preserves the speaker's words, timing, and expressive delivery as much as the model permits. Do not market a pitch slider, EQ, or Nawa TTS as this feature.

### Android implementation candidate: RVC-Android

Reference implementation: https://github.com/ouor/RVC-Android. The current GitHub repository metadata reports no declared license and its root has no LICENSE file, so treat its source as **all-rights-reserved / not cleared for reuse** unless the owner supplies explicit permission. It may be studied as a technical reference, but do not copy its code into VEXORA or redistribute its assets. Audit each dependency's license separately.

The project demonstrates an Android/Kotlin + ONNX Runtime pipeline for offline file-to-file RVC conversion. Its documented stages are:
1. Decode and resample source speech to 16 kHz mono.
2. ContentVec/HuBERT extracts linguistic content features.
3. RMVPE extracts fundamental-frequency features for F0 models.
4. Align/upsample features and run the RVC synthesizer.
5. Preview and export the converted audio.

Its documented Android app requires arm64-v8a, Android 12+, and three compatible ONNX assets (Synth, HuBERT/ContentVec, and RMVPE for F0 models). It accepts up to 60 seconds per conversion. The Synth must be exported in the expected voice-changer format with embedded metadata. This is a real voice-conversion architecture, unlike pitch/EQ or TTS.

### Important target-device limits

- The user's known test phone is Galaxy A17 4G, 6 GB RAM. The RVC-Android reference sets minSdk 31, targetSdk 36, arm64-v8a, and uses large ONNX models. The current VEXORA app targets SDK 35 and minSdk 29, so this cannot be pasted in without checking Android compatibility and merging dependencies deliberately.
- The user's phone is not the Snapdragon NPU test device used by some other RVC mobile projects. Do not assume Qualcomm QNN/NPU acceleration. Start with CPU-compatible ONNX Runtime and benchmark memory, latency, thermal load, and quality on the actual phone.
- No RVC ONNX model is bundled by this reference. Model conversion/export is normally performed using desktop tooling. The user currently has no personal PC, so the plan must not depend on them manually exporting models. Investigate lawful, already-exported ONNX model distribution or a separately maintained conversion/build pipeline.
- A model trained for another language/speaker may change timbre but can produce unnatural Urdu phonemes, prosody, or accent. The target voice must be evaluated on Pakistani Urdu, Roman Urdu/code-switching, short and long phrases, whispers, loud speech, and varied pitch.
- For convincing feminine output, target-model data must represent a clear, consistent, rights-cleared adult female voice. A few seconds of arbitrary sample audio is not a substitute for a properly trained/validated conversion model. Do not clone a real person's identity without permission.
- Keep all processing local by default. No recording upload, paid API fallback, or automatic cloud conversion. User-selected model downloads must show size, source, license, checksum, Wi-Fi preference, cancellation, and storage requirements before download.

### Quality gates before exposing a production control

1. Model provenance: record model owner, source URL, license, permission/consent, training language, sample rate, architecture, exact revision, and SHA-256 for every asset.
2. Urdu phonetics: validate retroflexes, aspirated consonants, nasal vowels, Urdu letter variants, loanwords, and Urdu-English code-switching with native-speaker review.
3. Voice realism: compare source and converted samples for feminine timbre/resonance/formants, pitch continuity, breath/noise, consonant clarity, sibilants, natural intonation, and absence of metallic/robotic artifacts.
4. Speech fidelity: verify words are not dropped or hallucinated and that pauses, emphasis, and emotional intent remain intelligible.
5. Device performance: on the actual Galaxy A17 4G, measure cold model load, warm conversion speed versus audio duration (RTF), peak RAM, thermal throttling, battery drain, and crash behavior. If CPU cannot sustain live conversion, ship high-quality offline file conversion first rather than claiming real-time.
6. A/B listening: use several Urdu sentences spoken at different rates and pitches; compare unprocessed, pitch-only, and RVC outputs blind. Do not claim indistinguishability unless independent listeners consistently rate the result as natural and fail to identify obvious artifacts.
7. Fallback: keep current recording and clip library fully functional if model files are missing, unsupported, or too large. Nawa remains an optional Urdu female TTS path and must be labelled separately.

### Scope sequence

- Phase A: finish and stabilize current recording/clip engine.
- Phase B: add a separate RVC model manager and file-to-file conversion proof of concept behind a feature flag; no impact on the stable recorder.
- Phase C: validate one properly licensed Urdu female RVC model and Android inference on the actual phone.
- Phase D: optimize chunking/crossfades/latency for live local monitoring only if Phase C passes. Do not promise injection into WhatsApp/Snapchat/cellular microphone paths; Android does not generally permit an ordinary app to replace another app's microphone input.
- Phase E: only after measured quality passes, expose the feature as a production voice-conversion engine.

The app currently has **no RVC inference dependency or voice model installed**. This research checkpoint is a plan, not a claim that voice conversion is already working.


## Additional Pakistani Urdu female voice asset found: Aegis (TTS only)

Aegis is a separate, potentially useful **female Urdu text-to-speech** asset, not a voice-conversion model:
- Source: https://huggingface.co/mahwizzzz/piper-voice-ur-aegis-female
- Model: `ur_PK-aegis_female-medium.onnx` plus its Piper JSON config.
- Declared model license: MIT; preserve the author's copyright and license notice if redistributed.
- Declared profile: Urdu Pakistan (`ur_PK`), female, medium quality tier, 22.05 kHz, eSpeak Urdu phonemizer. The published model file is about 63.5 MB; a Piper catalog lists an INT8 variant around 19.3 MB, but its exact file revision and checksum must be pinned before use.
- Evaluation is not independently established for our target phone. The model card does not publish MOS/WER or code-switching benchmarks; training-data provenance is not fully documented in the model repository. The linked community article describes a distillation process, but it does not replace a full data-rights audit.
- It can improve a future offline female Urdu TTS option if Android Piper/ONNX integration and native-speaker listening tests pass. It cannot transform the user's recorded male speech and must never be presented as RVC.

The search for a ready-made Pakistani Urdu female RVC model did not surface a clearly documented, license-cleared ONNX bundle. This is the main blocker for genuine local conversion: the Android reference requires a compatible Synth + HuBERT/ContentVec + RMVPE set, and its own documentation expects the Synth export to carry specific metadata. Do not download or ship an unrelated English celebrity/singing model as a shortcut.

### Current decision

Keep RVC as the target architecture, but do not add a nonfunctional Convert button or large native dependencies yet. In parallel, evaluate Aegis strictly as a separately labelled female Urdu TTS path. The next engineering gate is to identify a complete, lawful, already-exported RVC asset set (or obtain explicit model-owner permission) and validate it on-device before adding runtime code.


## Follow-up asset search (26 December 2026)

A second search for ready-to-use Pakistani Urdu RVC assets found no complete, clearly licensed Urdu female RVC Synth + feature + F0 bundle. The following are useful but do not solve that gap:

- `ouor/RVC-Android` has a published v1.0.0 arm64 APK and documents fully on-device conversion, but it explicitly requires the user to supply three compatible ONNX models. Its Synth must be exported from the voice-changer desktop tooling with embedded metadata. This is a technical reference, not a ready-made Urdu voice package. The current repository metadata declares no license, so do not reuse its source without permission.
- `Kilvoctu/rvc` publishes MIT-licensed shared ONNX feature/pitch networks (HuBERT/ContentVec and RMVPE). These are common pipeline components, **not a female speaker Synth**, and do not contain an Urdu target identity. Their presence alone cannot perform conversion.
- `vctk_p226_v2_40k.onnx` is cited by the WOYS project as an Apache-2.0 sample RVC voice, but it is a VCTK English corpus speaker model, not a Pakistani Urdu female voice. It may serve only as a pipeline smoke-test asset after its exact source revision, file checksum, model metadata, and licence notice are independently verified. It must not be used as the product's Urdu target voice.
- Other Android RVC projects either need a desktop conversion step, large support models, root/special audio routing, or hardware not validated on the Galaxy A17. Do not adopt their real-time claims as A17 performance evidence.

### Practical implementation boundary

The VEXORA app should not bundle a random RVC Synth simply to make a Convert screen appear functional. A generic English voice model could demonstrate that the ONNX pipeline executes, but would not establish Urdu intelligibility, Pakistani accent, or natural female voice quality. If a generic smoke test is ever added, it must be clearly labelled as a developer-only pipeline test and must not appear as a selectable Urdu production voice.

The Aegis female Urdu TTS model is a more credible separate local speech-synthesis candidate. Its model card declares MIT and provides a sample, but it has no published MOS/WER, no measured code-switching coverage, and incomplete training-data provenance. It still needs a native-speaker listening review and an Android Piper/ONNX compatibility spike. Keep it distinct from RVC.

### Model download safety requirements

Before any model download is exposed in the app:
- Show exact model name, owner, source URL, declared licence, file size, SHA-256, sample rate, and intended use.
- Store model assets under app-private storage, not public shared storage by default.
- Prefer Wi-Fi; require a clear user tap to begin; show progress and cancellation.
- Download to a temporary file, verify SHA-256, then atomically publish into the model directory.
- Never delete a previously working model until the replacement passes verification.
- Do not silently fetch multi-hundred-megabyte support networks on launch.



## Third-party Urdu model audit: additional TTS candidate (26 December 2026)

A further search found `steptu/tiny-voca-urdu` and `oddadmix/tiny-voca-urdu`:
- Model card: https://huggingface.co/steptu/tiny-voca-urdu
- Model repository: https://huggingface.co/oddadmix/tiny-voca-urdu
- The model card describes male and female Urdu text-to-speech speakers, 4.54M parameters, 24 kHz output, and an Apache-2.0 model repository.
- It is text-conditioned speech synthesis, not speech-to-speech conversion. It cannot preserve a user's recorded voice performance or convert a recording into a female voice.
- The described training data is synthetic speech, and the inference path includes an eSpeak NG Urdu phonemizer. The phonemizer/package and model licenses must be audited independently before redistribution or native integration.
- No target Galaxy A17 Android benchmark or validated Java/Kotlin runtime path was established in this search. Treat it as another TTS research candidate only; do not add it to the production selector yet.

Aegis asset-size discrepancy also needs resolving before download: its source repository reports a 63,515,589-byte ONNX file, while a separate Piper quantized catalog lists an INT8 variant around 19.3 MB. These are different artifacts. Pin the exact repository/revision and compute SHA-256 for the exact file actually selected; do not copy the smaller catalog size onto the full-precision source asset or assume the quantized file is interchangeable without testing.

### RVC search outcome

A fresh targeted search for Hugging Face Urdu / `ur_PK` RVC models did not reveal a documented, rights-cleared Pakistani Urdu female RVC Synth. The surfaced Urdu assets were TTS-only. Shared HuBERT/ContentVec and RMVPE ONNX files remain generic pipeline components, not target-speaker models. The Android reference still requires a compatible RVC Synth with embedded metadata, plus matching feature and F0 models.

**Decision remains unchanged:** no RVC dependency, no fake conversion UI, and no arbitrary English/celebrity model in the production app. Continue searching for a properly licensed Pakistani Urdu female Synth, or a model owner willing to grant redistribution permission. Keep the recorder and clip library stable while the model gate remains open.

## VEXORA VOX: custom Pakistani Urdu model strategy (26 December 2026)

The project decision is to pursue an original, consent-based Pakistani Urdu female target voice rather than ship an unrelated third-party speaker model. The work is split into two separate data tracks:

### 1. Urdu language/acoustic evaluation data (not speaker cloning)

- Mozilla Common Voice Urdu 28.0 is listed as CC0-1.0 and contains 295.16 hours / 251,090 clips / 509 contributors, including self-declared female and male groups. However, its dataset page explicitly forbids using the corpus to clone or imitate any speaker's voice. Therefore **do not use Common Voice recordings to train a target-speaker voice clone or RVC Synth**. It may be considered only for permitted language/ASR evaluation tasks, subject to its dataset terms. Source: https://mozilladatacollective.com/datasets/cmxnw61t500ct07o06hxm91cr
- Google FLEURS `ur_pk` is published under CC-BY-4.0 and is a small Pakistani Urdu speech/transcript resource. It can support pronunciation and language evaluation with attribution, after checking the upstream dataset card and split details. It is multispeaker and is **not** a substitute for a single consenting female target-speaker recording set. Source: https://huggingface.co/datasets/google/fleurs/tree/main/data/ur_pk
- The 156-hour UrduSpeech dataset declares CC-BY-4.0 and includes Pakistani Urdu, Urdu-English code-switching, gender and paralinguistic metadata. Its stated source mix includes YouTube and PTV archival material; despite the dataset's declared license, do not use it to clone a particular source speaker. It may be evaluated as general linguistic research data only after checking the upstream paper, dataset card, attribution and permitted-use boundaries. Source: https://huggingface.co/datasets/ASLP-lab/UrduSpeech
- The 2026 Common Voice Urdu Female Voices TTS Corpus is listed as a paid dataset (36.86 GB; $29,400 plus platform fee) and is out of scope for this free-first project. Source: https://mozilladatacollective.com/datasets/cmw6od0qp01pe06mo3ot0unri

### 2. Target-speaker data for the actual RVC voice

A genuine RVC target voice needs recordings from one speaker who has explicitly agreed to this use and to the intended distribution of the resulting model. Do not infer cloning permission from a dataset's general CC0/CC-BY label. RVC's own FAQ recommends roughly 10–50 minutes of clean, consistent target-speaker audio; quality and low background noise matter more than raw duration. Source: https://github.com/RVC-Project/Retrieval-based-Voice-Conversion-WebUI/wiki/FAQ-%28Frequently-Asked-Questions%29

Proposed recording specification once a consenting speaker is available:
- Aim initially for 30–45 minutes of clean, dry, mono speech, 44.1 or 48 kHz WAV; retain original masters.
- Capture varied but natural Pakistani Urdu: conversational statements, questions, longer sentences, aspirated consonants, retroflex sounds, nasalization, numbers, names, and a small Urdu-English code-switch set.
- Use multiple natural speaking styles and moderate pitch/emotion variation without shouting, whisper-only takes, music, reverb, compression, or background noise.
- Prepare exact Urdu-script transcripts and a speaker consent/release record covering training, model export, app use, and distribution. Keep the recordings private; do not upload without explicit consent.
- Split train/validation/test by utterance before training; never evaluate on memorized training lines.
- Train a research checkpoint first; compare against pitch-only and source audio using blinded native Urdu listeners. Check pronunciation, consonants, sibilants, breath, resonance, identity leakage, artifacts and intelligibility.
- Keep the model private until the speaker has approved the resulting voice and the license/consent permits the intended distribution.

### 3. Compute and training path

- First prototype the training recipe in a reproducible notebook using a free GPU runtime only when actually available. Free notebook GPU access is variable, can disconnect, and is not a guaranteed service; save checkpoints to user-controlled storage and make runs resumable.
- Do not make a paid GPU, paid API, or mandatory cloud account a product dependency. If no free GPU is available, pause training rather than silently incur charges.
- Use the RVC training pipeline for the target-speaker conversion model, then export the Synth and verify its metadata against the chosen Android runtime. Pin exact revisions, licenses and SHA-256 for all base networks and generated model files.
- Android integration remains a separate gate: test ONNX CPU inference, peak RAM, latency, thermal behavior and audio quality on the actual Galaxy A17 before enabling any production conversion feature.

### 4. Separate Urdu TTS research candidate

`AhsanTalal/urdu-matcha-tts-female` is an Apache-2.0 single-speaker Urdu female TTS checkpoint fine-tuned on a reported 4.73-hour female dataset. It may be a useful separate TTS baseline, but it synthesizes speech from text and does not convert the user's recorded speech. Audit its training-data rights, exact ONNX assets, dependencies and Android performance before integration. Source: https://huggingface.co/AhsanTalal/urdu-matcha-tts-female

### Decision and current state

The immediate path is to build the reproducible dataset-preparation/training specification and a consent-first target-speaker recording workflow. Public Urdu datasets can help evaluate language coverage, but they do not grant blanket permission to clone their contributors. No model has been trained yet; no RVC conversion feature is claimed to work. The first model is a research prototype until native-speaker tests and Galaxy A17 benchmarks pass.

## RVC training framework license and compute policy review (26 December 2026)

- The current upstream `RVC-Project/Retrieval-based-Voice-Conversion-WebUI` repository declares MIT licensing. Preserve the upstream copyright and license notice if its code is incorporated. Source: https://github.com/RVC-Project/Retrieval-based-Voice-Conversion-WebUI/blob/main/LICENSE
- The RVC project documents the training stages as preprocessing, F0 extraction, HuBERT feature extraction, model training, and index building. It starts from pretrained weights rather than training the complete network from random initialization. Source: https://github.com/RVC-Project/Retrieval-based-Voice-Conversion-WebUI/blob/main/docs/en/cli.md and https://github.com/RVC-Project/Retrieval-based-Voice-Conversion-WebUI/blob/main/docs/en/training_tips_en.md
- MIT licensing of the RVC source does **not** automatically license every pretrained checkpoint, feature extractor, target-speaker recording, dataset, or exported voice model. Audit and pin each asset separately, including transitive libraries and model cards.
- Google Colab's current managed-runtime FAQ explicitly lists creating deepfakes among prohibited activities. Because voice conversion can produce synthetic impersonation media, do not use Colab managed runtimes for this project's RVC training. Its free GPU resources are also not guaranteed. Source: https://research.google.com/colaboratory/faq.html
- Therefore the current training route is **not** “run it on Colab by default.” Use only a compute provider whose current written terms explicitly permit consent-based voice-conversion research, with no paid/automatic billing, or wait until suitable hardware/compute is available. Never bypass provider restrictions.
- The repository's new `tools/vox_dataset_audit.py` is a local, standard-library-only WAV metadata/signal audit. It is a preparation utility, not an AI model and not a substitute for manual listening or speaker consent.

This review confirms the software framework is a plausible open-source starting point, but does not establish that a trained Pakistani Urdu model exists or that the Galaxy A17 can run it in real time.


## Zero-shot reference-voice TTS research (27 December 2026)

### New lead: Zyphra ZONOS3-Mini

Official model card: https://huggingface.co/Zyphra/ZONOS3-Mini  
Official runtime: https://github.com/Zyphra/ZONOS3-Mini

- The official model card lists Urdu among 43 supported languages and describes reference-audio voice cloning and voice design. The documented reference path uses a 5–10 second audio clip to derive a speaker embedding; this is zero-shot speaker conditioning, not training a new per-actress neural network. Source: https://huggingface.co/Zyphra/ZONOS3-Mini
- Model card declares Apache-2.0 weights. The official runtime repository declares MIT for its code and lists third-party notices/licenses; retain both sets of notices and audit every optional dependency independently. Sources: https://huggingface.co/Zyphra/ZONOS3-Mini and https://github.com/Zyphra/ZONOS3-Mini
- The runtime provides C++/ggml CPU, CUDA, Metal and Vulkan paths, plus WebGPU. This is a better portability lead than a Python-only TTS stack, but the official runtime documentation does not establish a supported Android build or Galaxy A17 performance. Source: https://github.com/Zyphra/ZONOS3-Mini
- The official repository says its default CUDA PyTorch weights are about 9 GB. That is not an Android package size, but it demonstrates why we must inspect quantized GGUF asset sizes and actual peak memory rather than assume “100M active parameters” means a tiny mobile model. Source: https://github.com/Zyphra/ZONOS3-Mini
- Urdu is listed as supported, but that is not proof of natural Pakistani Urdu, Nastaliq normalization, Roman Urdu, Urdu-English code-switching, or local accent quality. All require native-speaker listening tests.
- Candidate status: **TOP RESEARCH CANDIDATE FOR CONSENTED REFERENCE-VOICE URDU TTS; NOT APPROVED FOR ANDROID INTEGRATION YET.**

### OmniVoice: promising language coverage, unresolved constraints

Official model card: https://huggingface.co/FenomAI/OmniVoice

- The model card describes zero-shot cloning from reference audio plus its transcript, voice design, and 600+ languages; its inference example uses a 0.6B-parameter model and 24 kHz output. Source: https://huggingface.co/FenomAI/OmniVoice
- A separate model-card mirror explicitly states that the pretrained model is CC-BY-NC due to training-data constraints and prohibits unauthorized voice cloning/impersonation. This is a warning that code/model license claims across mirrors must not be conflated. Do not assume commercial redistribution rights from a repository badge or a fork. Source: https://huggingface.co/Infinix-ai/OmniVoice
- Candidate status: **RESEARCH ONLY** until canonical weight provenance, exact license and redistribution terms are confirmed. Its 0.6B parameter size also makes mobile memory/performance a serious unknown.

### Why this changes the product architecture

For a consenting voice owner, VEXORA should first support a **Voice Profile** workflow rather than immediately train a custom model:

1. User imports or records a clean 5–10 second reference clip and confirms they own the voice or have explicit permission for synthetic reproduction.
2. App creates a local speaker profile/embedding if the chosen model/runtime supports it; store the embedding and model revision locally, not a public raw voice sample by default.
3. User types Urdu text and generates a clearly labelled synthetic speech preview in that selected profile.
4. User compares intelligibility, Pakistani accent, speaker similarity and artifacts; only approved outputs can be exported.
5. A separate later phase may fine-tune a model on a longer consented dataset if the zero-shot result is insufficient and the training data/compute rights are cleared.

This workflow is **text-to-speech with a reference voice**, not male-recording-to-female-recording voice conversion. For the latter, we still need a dedicated speech-to-speech VC model and separate quality/consent gates. Never claim one feature implements the other.

### Actress/public-figure voice rule

Publicly available interviews, films, dramas or social-media clips are not evidence that the speaker consented to voice replication. Do not create an identifiable actress voice profile from public recordings without explicit permission covering synthetic voice generation and the intended distribution. Use an original fictional Pakistani female voice or a consenting voice actor instead. Every generated sample should be disclosed as synthetic when shared, and must not be presented as an authentic recording of the real person.


### Quantized GGUF footprint update (27 December 2026)

Official ggml runtime notes: https://github.com/Zyphra/ZONOS3-Mini/blob/main/servers/ggml/README.md

- The official ggml README identifies `backbone-ptq.gguf` as the default Q4_0-expert/Q8_0-mixer backbone and gives its size as **0.66 GB**. The minimal documented speaker-embedding path also downloads `zac-keep2.gguf` and `spk-encoder.gguf`; the README does not state their individual sizes in the setup excerpt, so the complete minimum pack size remains unverified.
- Raw-reference cloning additionally needs `zac-encoder.gguf` and `ssl-teacher.gguf`. Voice design/direction controls may need `steer.gguf`.
- Downloading the whole `gguf/*` folder is documented as **9.3 GB**, including the full-size decoder `zac.gguf`. Do not bundle this entire folder in the APK.
- The separate ggml-org conversion card lists 8-bit Q8_0 at 855 MB and BF16 at 1.61 GB for its converted model. Prefer the official Zyphra GGUF runtime/assets for a reproducible mobile port; do not mix arbitrary converted weights and companion files.
- This is reference-conditioned TTS, not speech-to-speech conversion. It can help establish an original female speaker identity and create new speech from text, but it does not yet solve the app's primary male-recording-to-female-recording conversion requirement.
- Android port remains unproven. CPU/Vulkan availability on desktop does not establish Android NDK compatibility, Samsung GPU driver support, memory headroom, real-time factor or acceptable thermals on Galaxy A17 4G.

Decision: keep ZONOS3-Mini as a parallel original-voice TTS candidate. The release-critical research track remains a separately licensed speech-to-speech VC engine that preserves the source words and timing while converting to an original fictional Pakistani female target voice.

## Speech-to-speech voice conversion candidates (27 December 2026)

### Candidate A: Seed-VC — closest functional match, but important blockers

Official repository: https://github.com/Plachtaa/seed-vc  
Official weights: https://huggingface.co/Plachta/Seed-VC

- The project explicitly performs zero-shot speech-to-speech conversion: source speech plus a target reference recording, output in the reference speaker's timbre. It documents 1–30 second target references and a separate real-time mode. This is directly aligned with VEXORA's core requirement.
- Published model table: real-time v1 tiny has 25M parameters; offline v1 Whisper-small model has 98M; v2 voice/accent model has 67M CFM + 90M AR. Model architecture and checkpoints are distinct from the VEXORA app.
- Official HF checkpoint file sizes inspected: real-time DiT_uvit_tat_xlsr_ema.pth = 142 MB (SHA256 c853ea578b409f625f961bcb15d5cff1f8ef9a75f3209ec21d9b7c73ab422e88); offline v2 DiT_seed_v2_uvit_whisper_small_wavenet_bigvgan_pruned.pth = 440 MB (SHA256 8ec8841b20bb46df9f7e8e570a6946a4b87b940133c7f0e778487ff33841f720). These are not the complete runtime package; content encoders, vocoder, dependencies and configs must also be accounted for.
- Repository and HF model card declare GPL-3.0. The repo was archived on 21 Nov 2025. If VEXORA distributes derivative/integrated GPL components, licensing obligations need review; do not silently copy GPL code into a differently licensed app.
- Official performance table for the real-time model reports tests on an NVIDIA RTX 3060 Laptop GPU; the project itself recommends a GPU. This is not evidence of Android CPU or MediaTek Helio G99 performance.
- The repo does not establish Urdu-specific intelligibility, Pakistani Urdu accent quality, or reliable Urdu-English code-switching. Native-speaker evaluation is mandatory.
- Status: BEST CURRENT RESEARCH MATCH FOR FUNCTIONAL VC; NOT APPROVED FOR ANDROID OR PRODUCT INTEGRATION. A desktop/hosted proof of concept may be considered only if the runtime environment's terms permit consent-based voice conversion and no paid/automatic billing is enabled.

### Candidate B: RVC Android runtime reference

- ouor/RVC-Android demonstrates a native Android file-to-file offline RVC pipeline using ONNX Runtime, with Synth, HuBERT/ContentVec and RMVPE model slots, 60-second input limit and audio export. It requires arm64-v8a / Android 12+ and user-supplied compatible ONNX assets. Source: https://github.com/ouor/RVC-Android
- GitHub API currently reports no repository license metadata for this project. Do not copy its implementation until an explicit LICENSE and third-party dependency rights are confirmed. Its architecture can still inform independent requirements.
- It proves an Android RVC pipeline is technically possible in at least one app, but does not prove VEXORA's Galaxy A17 performance or provide a licensed Pakistani female voice model.
- ys05086/rvc-voice-studio-mobile declares MIT and supports on-device RVC but documents Snapdragon NPU-specific paths and a Windows PC conversion/calibration workflow. It is not a direct fit for a MediaTek Galaxy A17. Source: https://github.com/ys05086/rvc-voice-studio-mobile

### Candidate C: MeanVC

- ASLP-lab/MeanVC declares Apache-2.0 and describes lightweight streaming zero-shot VC. However its own README TODO still lists inference code, pretrained model release and Android deployment as pending. It is not currently a drop-in engine. Source: https://github.com/ASLP-lab/MeanVC
- Status: watchlist only; revisit after public inference code and checkpoint are released.

### Current engineering decision

1. Keep Seed-VC as the primary research benchmark for the required source-recording-to-target-female-reference conversion, with GPL and archived status treated as hard integration gates.
2. Independently assess whether an RVC ONNX pipeline can run on the actual A17; no third-party code is copied unless licensing is clear.
3. Do not use ZONOS3 as the conversion engine: it is reference-conditioned text-to-speech, not source speech conversion. Keep it only as an optional future original-voice TTS track.
4. Create one original Pakistani female target voice through a consenting voice actor or original licensed synthetic design; evaluate it as a reference prompt or as a trained RVC speaker only after rights and technical checks.
5. Product acceptance: source words remain intelligible and unchanged; timing and emotional delivery remain acceptably close; target timbre is clearly female and natural; no robotic/pitch-only effect; airplane-mode operation after explicit model download; bounded RAM/heat; no automatic cloud upload or billing.
6. No claim of live microphone injection into WhatsApp/Snapchat. The first conversion milestone is file-to-file conversion inside VEXORA, then save/share the converted recording using Android's normal share sheet.

### Candidate D: MeanVC2 — new lightweight zero-shot VC lead (27 December 2026)

Official repository: https://github.com/ASLP-lab/MeanVC2  
Official model card and weights: https://huggingface.co/ASLP-lab/MeanVC2

- This is genuine zero-shot speech-to-speech voice conversion: the documented end-to-end inference takes a source WAV and a target-reference WAV and writes a converted WAV. It is therefore a direct functional match for the required file-to-file conversion flow.
- The authors report an 18M-parameter VC network, 110 ms first-packet latency, and full-pipeline real-time factor below 0.633 on a single CPU core. These are upstream-reported results, not independent VEXORA benchmarks and not Galaxy A17 measurements.
- The public HF repository currently lists 669 MB total assets: two Fast-U2++ JIT ASR encoders (246 MB each), two VC safetensors checkpoints (70.8 MB each), and a Vocos JIT vocoder (33.2 MB), plus configs/docs. A single selected configuration would use one ASR encoder, one VC checkpoint and the vocoder (roughly 350 MB from listed HF assets), but this is not the full pack: initialization.py separately downloads Microsoft's WavLM-Large and requires a manually obtained fine-tuned WavLM/ECAPA checkpoint from Google Drive; FunASR models also auto-download from ModelScope at first use. The full dependency and storage footprint is therefore materially larger and remains unmeasured.
- Model card tags list English and Chinese, not Urdu. The pipeline's recognition encoder is a critical language-dependent component; no Pakistani Urdu or Urdu-English evaluation is published in the inspected model card. This is the central blocker for our use case: a fast VC model that fails to preserve Urdu words is not acceptable.
- The repository declares Apache-2.0 for MeanVC2. The upstream runtime is Python/PyTorch-based (Torch 2.5.1 / torchaudio 2.5.1 in the documented setup), and the repo's Windows CPU executable guidance asks for Windows 10+, 8 GB RAM and about 4 GB free disk. There is no documented Android/ONNX/MediaTek deployment path. The small 18M decoder does not represent total runtime memory or model-pack size.
- The model card lists safetensors for the VC checkpoints, but also JIT .pt ASR/vocoder assets. Audit upstream code and every component dependency/model license separately before distribution.
- Status: HIGH-PRIORITY RESEARCH CANDIDATE; NOT APPROVED FOR URDU OR ANDROID. Next validation should first test Urdu speech preservation on a permitted CPU environment, then inspect the ASR encoder replacement/finetuning route, and only then investigate Android runtime feasibility. Do not download the full pack to the user's phone or bundle it until the language and memory gates are passed.


### MeanVC2 language-gate review — Fast-U2++ evidence (27 December 2026)

- Follow-up review of the official MeanVC2 README and inference script confirms that its source-content path uses the bundled Fast-U2++ JIT encoder to produce bottleneck features before voice synthesis. The end-to-end script does not bypass this recognition/content encoder. Sources: https://github.com/ASLP-lab/MeanVC2 and https://github.com/ASLP-lab/MeanVC2/blob/main/src/infer/infer_e2e.py
- The public MeanVC2 model card tags the project for English and Chinese; it does not list Urdu. The underlying WeNet U2++ literature reports experiments on Mandarin and English corpora (AISHELL, LibriSpeech, GigaSpeech, WenetSpeech), not Urdu. A commonly surfaced WeNet U2++ online checkpoint is explicitly a Chinese model. Sources: https://huggingface.co/ASLP-lab/MeanVC2 ; https://arxiv.org/abs/2203.15455 ; https://www.modelscope.cn/models/wenet/u2pp_conformer-asr-cn-16k-online
- This does not prove that every possible Fast-U2++ checkpoint is incapable of Urdu; it does mean the currently published MeanVC2 package has no verified Urdu support. Treat Urdu and Urdu-English code-switch as a HARD LANGUAGE GATE, not a minor quality concern.
- Decision: do not integrate the published MeanVC2 bundle as-is. Keep it on the research shortlist only if the authors provide an Urdu-capable content encoder/checkpoint or a validated replacement path. Any replacement must match the expected bottleneck-feature interface and be tested against real Pakistani Urdu, Roman Urdu/code-switching, names, numbers, and common English insertions. Compare source transcript with converted speech using native-speaker listening plus WER/CER where a trustworthy Urdu recognizer is available; automatic metrics alone are not sufficient.
- A candidate only passes if it preserves every spoken word without hallucination/deletion, while retaining timing and natural prosody. If an Urdu-capable encoder cannot be supplied and validated, reject MeanVC2 for VEXORA rather than shipping degraded conversion.
- Android remains a separate hard gate: even after language validation, port/build feasibility, model/dependency licenses, peak RAM, latency, thermal behavior and battery use must be measured on the actual Galaxy A17 before release. Upstream CPU claims are not device benchmarks.


### ONNX deployment and Urdu ASR alternatives — follow-up review (27 December 2026)

#### MeanVC2-ONNX community conversion

- A community ONNX Runtime port now exists at https://huggingface.co/moonbox-dev/MeanVC2-ONNX. It packages the MeanVC2 content encoder, DiT, speaker encoder and vocoder as ONNX graphs with a Python/NumPy file-to-file pipeline. This is materially closer to a native Android ONNX prototype than the upstream PyTorch-only path, but it is not an Android application or an Android benchmark.
- The published INT8 folder is reported as 0.55 GB. The speaker graph alone is 352.6 MB; the content graph is 75.8 MB and each DiT 18.4 MB. The content graphs are still the original Fast-U2++ content encoder and emit 256-dimensional bottleneck features. Therefore this ONNX port does NOT solve the Urdu language-support problem.
- Its published conversion evaluation uses English LibriSpeech and Chinese AISHELL-1, not Pakistani Urdu. The reported RTF in the table is CUDA, not Galaxy A17 CPU. Do not interpret the word 'on-device' or ONNX support as proof of Android/MediaTek viability.
- The model card surfaces a combined Apache-2.0 and CC-BY-SA-3.0 license label; its license section says the model files are derivative and carry the stated license. Audit exact per-file and pipeline obligations, notices, attribution and share-alike implications before bundling or distributing. Do not treat the original MeanVC2 Apache license alone as covering every port artifact.
- Decision: keep as a technical portability reference only. No model download to the user's phone and no product integration until language, license, Android execution provider, memory and thermal gates pass.

#### Urdu-capable ASR models for evaluation (not drop-in VC encoders)

- Henil1/indic-lekhan (https://huggingface.co/Henil1/indic-lekhan) is a 25.8M-parameter streaming Zipformer transducer intended for low-end phones and sherpa-onnx. Its model card lists Urdu, ONNX FP32 and INT8 graphs, a 28 MB INT8 encoder/decoder/Urdu-joiner set, and development-set Urdu WER/CER figures. The card says the reported development set is not the official test set and ONNX figures use 100 clips. License label: CC-BY-4.0; training datasets and attribution must be carried through.
- mahwizzzz/Urdu-Streaming-Zipformer-20M (https://huggingface.co/mahwizzzz/Urdu-Streaming-Zipformer-20M) provides ONNX FP32 and INT8 encoder/decoder/joiner artifacts with a pinned v1.2.0-rc1 release. The repository requires accepting its access conditions to retrieve artifacts; model card labels CC-BY-4.0 and says upstream/data licenses still apply. Inspect exact release files and inference requirements before adoption.
- Hami23/hamnawa-ears-urdu-v4 (https://huggingface.co/Hami23/hamnawa-ears-urdu-v4) specifically targets Pakistani Urdu and Urdu-English code-switching, with reported WER improvements on FLEURS Pakistani Urdu and an UrduSpeech split. It is a Whisper-large-v3-turbo fine-tune, not a lightweight Android model or a VC content encoder. Its model card labels CC-BY-SA-4.0 and documents evaluation caveats; treat it as an offline/desktop transcript reference benchmark only until its runtime footprint and license are audited.
- Critical interface warning: these ASR models output token/text recognition or their own transducer/encoder states. MeanVC2's decoder was trained against its Fast-U2++ 256-dimensional bottleneck-feature distribution and timing. Replacing Fast-U2++ with Zipformer or Whisper outputs is not a plug-compatible substitution; it would require a compatible feature adapter and likely VC model retraining/fine-tuning, followed by Urdu speech-preservation tests.
- New validation path: (1) create a consented, held-out Pakistani Urdu/Urdu-English test set with reference transcripts; (2) benchmark candidate ASR models separately on the A17/desktop to select a strong Urdu recognizer; (3) ask whether MeanVC2 authors or a compatible training pipeline can provide Urdu Fast-U2++ weights/interface; (4) only if not, investigate retraining MeanVC2 with an Urdu encoder while preserving the BNF feature contract; (5) compare output WER/CER and native-speaker listening before any integration decision.
- Current decision: Henil1/indic-lekhan is the best low-footprint Urdu ASR evaluation candidate discovered in this pass, not a voice-conversion engine. MeanVC2-ONNX is the best new ONNX porting reference, not yet an approved VEXORA engine. No claim of Pakistani Urdu voice conversion is made.



### Android runtime feasibility — sherpa-onnx / ONNX Runtime (27 December 2026)

- sherpa-onnx officially documents Java-based Android demos and a JitPack dependency, so the Java Android app can technically host a separate on-device Urdu ASR diagnostic path without introducing a Python runtime. Official Android Java guide: https://k2-fsa.github.io/sherpa/onnx/java-api/android.html
- The small indic-lekhan Zipformer is documented for sherpa-onnx with 16 kHz mono input and a sherpa transducer API. This makes it a realistic candidate for a standalone ASR benchmark module on Android, subject to pinned dependency/version and model-artifact license review. It is NOT a replacement for MeanVC2's Fast-U2++ BNF content encoder.
- ONNX Runtime's official mobile guidance lists Android Java/C/C++, CPU as the default, and NNAPI/XNNPACK as Android execution providers. It specifically requires measuring APK/model size, latency and power on the target device; execution-provider gains are model/device-specific. Official guide: https://onnxruntime.ai/docs/tutorials/mobile/
- Proposed engineering sequence: create a separate non-release Android proof-of-concept branch/module using sherpa-onnx Java API; load the Urdu INT8 model from app-private storage after explicit user-initiated model download/import; transcribe a small consented test set offline; record cold-start time, real-time factor, peak memory, CPU load, battery/thermal behavior and transcription quality. Do not bundle the ASR model into the main APK by default.
- This proof-of-concept is a QA instrument to measure Urdu speech recognition on the Galaxy A17 and to produce evidence for the VC language gate. It does not convert a voice, does not upload audio, and must not be marketed as the requested female voice feature.
- The MeanVC2-ONNX graphs would need a separate ONNX Runtime Java integration. The supplied Python/NumPy pipeline is not directly callable from Android Java; its fbank extraction, streaming cache handling, resampling, flow steps and inverse STFT would need a carefully tested native/Java port. The 0.55 GB model set and 352.6 MB speaker graph are a substantial storage/RAM concern for a 6 GB device. No A17 performance claim is authorized until tested on-device.


### Urdu ASR evaluation tooling added to VEXORA repository (27 December 2026)

- Added `tools/urdu_asr_eval.py`, a standard-library-only JSONL transcript evaluator reporting corpus/per-utterance WER and CER plus substitution, deletion and insertion counts. It applies conservative Unicode normalization (NFC, tatweel/combining-mark removal, punctuation removal and whitespace collapse) and deliberately does not fold Urdu letter variants.
- Added unit tests covering normalization, exact matches, substitutions/deletions, spacing, empty hypotheses and corpus aggregation. These metrics are for selecting/diagnosing ASR only; they do not prove converted speech quality and must be paired with native Pakistani Urdu listening review.
- Usage and dataset-split guidance: `docs/URDU_ASR_EVALUATION.md`. This harness does not load an ASR model, process audio, upload user recordings, or integrate a VC model.
- Indic-Lekhan's current model-card development results report Urdu WER/CER around 9.0/4.2 for the 640 ms INT8 variant on 100 clips, but these are development-set results and are not an independent Pakistani Urdu A17 benchmark. Keep it as an ASR diagnostic candidate only. Source: https://huggingface.co/Henil1/indic-lekhan
