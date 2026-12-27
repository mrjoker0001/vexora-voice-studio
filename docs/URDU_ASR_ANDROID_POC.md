# Urdu ASR Android POC — implementation gate

Status: design approved for an isolated proof of concept; **not integrated into the production app**.

## Selected first test configuration

Use the Indic-Lekhan 640 ms INT8 Urdu configuration as the first candidate:

- 16 kHz mono input, 80-dimensional features
- Zipformer transducer, greedy decoding
- encoder + decoder + Urdu-specific joiner + shared tokens/BPE
- `joiner-ur.int8.onnx` only; never substitute `joiner-auto`
- upstream reports 28 MB for encoder, decoder and one joiner

The upstream model card reports Urdu WER/CER 9.0/4.2 for this configuration on the first 100 clips of its IndicVoices validation split. This is a development result, not a Pakistani Urdu benchmark and not a Galaxy A17 result. Treat it as a candidate selection signal only.

Upstream:
- https://huggingface.co/Henil1/indic-lekhan
- https://k2-fsa.github.io/sherpa/onnx/java-api/android.html
- https://github.com/k2-fsa/sherpa-onnx/tree/master/android/SherpaOnnxJavaDemo

## Do not fetch weights until all metadata is pinned

Before any model download, record:
1. Exact Hugging Face commit SHA (not the moving `main` alias).
2. Exact file list, byte sizes and SHA-256 for all five required assets.
3. License and attribution text for the model and each training dataset.
4. A reproducible download source and a matching manifest.

The manifest template intentionally contains placeholders. It is not a valid importable pack until exact hashes and sizes replace them. The pack auditor must pass before any app import.

## Isolated Android spike

Do not add sherpa-onnx to the production `:app` dependency graph yet. Create a separate temporary Android POC project/branch and:

1. Pin one sherpa-onnx Android Java release and use its matching AAR/native libraries, Java API and model configuration. Do not mix v1.13.5 guide snippets with v2.0.4 demo code.
2. Build an empty dependency-only APK for minSdk 29 and arm64-v8a; confirm package size and native library loading.
3. Import the five verified model assets into app-private storage using the Storage Access Framework or an explicit Wi-Fi-preferred download. Never download on first launch, silently use mobile data, or bundle the model into the base APK.
4. Configure the transducer recognizer for 16 kHz, feature dimension 80, greedy search, one CPU thread initially, and the Urdu joiner. Confirm the exact Java API field names from the pinned release before coding.
5. Convert source audio to mono 16 kHz float PCM. Preserve the original recording; recognition is diagnostic and must not overwrite it.
6. Display transcript as a review-only diagnostic. Never automatically feed transcript text into TTS or label ASR+TTS as voice conversion.

## Required device acceptance matrix

Test on the actual Samsung Galaxy A17 4G, not an emulator alone:

| Test | Acceptance evidence |
|---|---|
| Cold model load | completes without crash; elapsed time recorded |
| Warm transcription | Urdu sentence recognized and output shown |
| Pakistani Urdu | native-speaker review of at least 50 held-out clips |
| Urdu-English code-switch | separately scored; unsupported words visibly flagged |
| Noise / quiet speech | failure modes recorded, no invented transcript |
| Memory | peak Java + native memory recorded; no OOM |
| Thermal / battery | 10-minute repeated transcription test, temperature and battery delta recorded |
| Lifecycle | screen off, app background/foreground, activity recreation |
| Storage | insufficient space, cancelled import, corrupted hash, retry |
| Privacy | no audio network traffic; original clip unchanged |

Report WER and CER against human-reviewed transcripts. Preserve raw transcripts and normalization settings. Do not compare the published IndicVoices dev score directly with a different Pakistani test corpus.

## Release gates

The POC is not production-ready until:
- all model assets pass the local manifest audit;
- the exact sherpa version builds and loads on A17;
- held-out Pakistani Urdu results are reviewed by native speakers;
- code-switch performance is honestly documented;
- RAM, latency, thermal and battery results meet product targets;
- all attribution is included in the app's third-party notices.

Passing this ASR POC would only provide offline transcription for diagnostics and transcript review. It does not solve the core speech-to-speech voice-conversion requirement. MeanVC2/Seed-VC evaluation remains a separate research track, and no ASR text output can be substituted for a compatible VC content representation.


## Candidate file-layout verification (2026-12-27)

The Hugging Face repository browser was inspected. The 640 ms folder contains these required INT8 files:

- `640ms/encoder.int8.onnx` — browser displays 26.6 MB
- `640ms/decoder.int8.onnx` — browser displays 1.05 MB
- `640ms/joiner-ur.int8.onnx` — browser displays 781 kB
- `640ms/tokens.txt` — folder-level shared token file (browser displays 20.6 kB)
- `bpe.model` — repository-root shared BPE file (browser displays 266 kB)

The browser's rounded sizes are not byte-exact values and are not acceptable for the manifest. Obtain exact byte sizes and SHA-256 from the downloaded files before writing the import manifest. Do not substitute the similarly named `joiner-auto` or another language's joiner.

The repository history shows the 640 ms model files in commit `d3543d896ebd36c27b509b871d876809f2f14085`; the root currently displays main commit prefix `d13a346`. Resolve and pin the full repository commit SHA for the complete snapshot before download. The 640 ms folder commit alone is not a substitute for verifying the root-level BPE and shared files.

The model card describes roughly 252 hours of Urdu training audio from IndicVoices, Kathbath and Shrutilipi and asks users to cite the datasets. The model card's CC-BY-4.0 declaration and dataset attribution must be retained in third-party notices. This is a recognition model only, not a voice-conversion model.

## Source-audio preparation contract

The current recorder produces 44.1 kHz, mono, signed PCM16 WAV. The ASR candidate expects 16 kHz mono audio. Do not pass the 44.1 kHz samples to the recognizer while merely changing the declared sample-rate field, and do not downsample by dropping fixed samples without an anti-aliasing filter.

The POC audio adapter must:

1. Parse and validate the WAV header and actual PCM format; reject unsupported encodings rather than guessing.
2. Read PCM in bounded chunks; never load an entire long recording into a second in-memory buffer.
3. Convert PCM16 to normalized float samples and resample 44.1 kHz to 16 kHz with a documented band-limited low-pass resampler. Verify output sample count and duration against the source within one output sample.
4. Keep the original WAV byte-for-byte unchanged. Write any temporary recognition PCM only to app-private cache and delete it after recognition or cancellation.
5. Detect empty, truncated, non-finite, and near-silent input; show a clear diagnostic instead of presenting an empty or fabricated transcript.
6. Run the resampler and recognizer off the UI thread, support cancellation, and release native recognizer/audio buffers on every exit path.
7. Include deterministic adapter tests for a 1 kHz tone, a near-Nyquist tone that should be attenuated, silence, a truncated WAV, and a known-duration 44.1 kHz fixture. Record the resampler implementation/version in the POC report.

The first POC should use one recording at a time and a one-thread CPU recognizer. Streaming microphone recognition is a later milestone; first prove reliable file-to-transcript behavior without changing the existing recording workflow.

## Current status update (2026-12-27)

The repository's current production recorder remains 44.1 kHz mono PCM16. No resampler, sherpa-onnx dependency, model weights, or ASR screen has been integrated. This section is an implementation contract, not evidence that the adapter exists or has passed tests.

## sherpa-onnx version reconciliation (2026-12-27)

The official Java Android documentation page still shows the JitPack coordinate `com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.5`, while the upstream Android Java demo's current `app/build.gradle` and top-level build file show version `v2.0.4`. The current upstream Java demo uses Android Gradle Plugin 8.7.3 and Java 17, which is close to this repository's AGP 8.7.3 / Java 17 CI setup. The upstream Wear OS demo also uses `v1.13.8`, so the Java guide and demo are not synchronized.

Decision: use `v2.0.4` as the first isolated dependency-build candidate because it is what the current upstream Java Android demo declares. Do not treat this as a production dependency approval. The next spike must compile a minimal Java Android project against that exact coordinate, verify that the AAR supplies the expected native ABIs, and instantiate the Java recognizer API. If JitPack resolution or native loading fails, compare `v1.13.8` as a separate pinned candidate. Do not mix Java classes, AARs, JNI libraries, or model config examples across versions.

Upstream references checked:
- https://k2-fsa.github.io/sherpa/onnx/java-api/android.html (documentation page currently says v1.13.5)
- https://github.com/k2-fsa/sherpa-onnx/tree/master/android/SherpaOnnxJavaDemo (current Java Android demo)
- https://github.com/k2-fsa/sherpa-onnx/blob/master/android/SherpaOnnxJavaDemo/app/build.gradle (current demo dependency v2.0.4)
- https://github.com/k2-fsa/sherpa-onnx/blob/master/android/SherpaOnnxSimulateStreamingAsrWearOs/app/build.gradle.kts (Wear OS sample v1.13.8)

This version reconciliation is research only. The production app's `:app` module remains unchanged and has no sherpa-onnx dependency.

## Isolated dependency POC result (2026-12-27)

GitHub Actions run #161 passed all three jobs. The isolated POC APK compiled
against sherpa-onnx Java v2.0.4 and passed a ZIP integrity/native-library
presence audit. The APK contains these native libraries for each ABI:

- `arm64-v8a`: `libonnxruntime.so`, `libsherpa-onnx-c-api.so`,
  `libsherpa-onnx-cxx-api.so`, `libsherpa-onnx-jni.so`
- `armeabi-v7a`: same four libraries
- `x86` and `x86_64`: same four libraries

This proves the AAR packages native libraries for the target 64-bit ARM ABI.
It does not prove the JNI library loads on the Galaxy A17 or that any model
can be initialized. The POC Activity now explicitly initializes the
`OnlineRecognizer` Java class and displays whether its static JNI loader
succeeds. That runtime result can only be established by installing and
opening the POC on a physical device (or a compatible emulator); CI only
compiles and audits the APK.

POC build record:
- https://github.com/mrjoker0001/vexora-voice-studio/actions/runs/52002291521
- Commit audited: `c46ad055c095c091ed0e6426db5a274ba43fa4ee`

The production application still has no sherpa-onnx dependency and no Urdu
ASR model bundled or downloaded.


## Explicit Wi-Fi-only model import POC (2026-12-27)

The isolated Android POC now has an explicit **Download verified model (Wi-Fi only)**
button. It does not fetch weights at startup. Before starting, the app checks that
the active network is Wi-Fi; if it is not, no request is made.

The installer downloads the five assets from the immutable Hugging Face revision
`d13a34654cf84f5db266d3e36737f9f22e1183f4` into an app-private staging folder.
It checks each exact byte count and SHA-256 while streaming in bounded 64 KiB
chunks. Only after all five files pass does it activate the completed model
directory. A partial or mismatched pack is not activated. Model weights are not
bundled into the APK and are not uploaded to any service.

The CI metadata test compares every embedded installer fingerprint and size
against `examples/urdu-asr-pack/manifest.template.json`. The model snapshot
workflow also downloads the exact assets and runs `tools/urdu_asr_pack_audit.py`
against that manifest before reporting success.

This is still a **model-import POC only**. It does not instantiate the recognizer
with the downloaded paths, execute ONNX inference, transcribe audio, or validate
runtime memory/performance. The app does not request microphone permission and
does not upload audio. Actual download and JNI behavior still require a physical
Galaxy A17 test.


## WAV-to-transcript inference path (2026-12-27)

The isolated POC now includes a file-to-transcript path, subject to CI and
physical-device validation:

- The user explicitly selects a local audio file through Android's document
  picker; the POC accepts RIFF/WAVE PCM format 1, mono, signed PCM16 only.
- The WAV reader validates the RIFF/WAVE header, format chunk, sample rate,
  channel count, bit depth, block alignment, data size and truncation.
- PCM is converted to normalized float samples in bounded 8,192-frame blocks;
  the complete recording is never copied into a second in-memory audio buffer.
- Each block is passed to the sherpa-onnx stream with its actual source sample
  rate. The v2.0.4 OnlineStream.acceptWaveform(float[], int) API passes that
  rate to the native feature pipeline, which can resample to the model's
  16 kHz feature rate. The app does not falsify the sample-rate metadata.
- The recognizer uses the 640 ms INT8 encoder, decoder, Urdu joiner, 16 kHz /
  80-dimension features, CPU provider, one thread and greedy decoding.
- A short silence tail is added before input completion to flush the final
  streaming tokens. The stream and recognizer are released after processing.
- Transcript appears as review-only diagnostic text. It is not automatically
  spoken, rewritten, or used as a substitute for speech-to-speech VC.

The POC does not request microphone permission and does not send the selected
audio or transcript to a server. MP3, stereo, float WAV, compressed WAV and
other encodings are deliberately rejected in this first pass rather than
silently interpreted as PCM16.

Upstream API references:
- https://github.com/k2-fsa/sherpa-onnx/blob/v2.0.4/sherpa-onnx/kotlin-api/OnlineStream.kt
- https://github.com/k2-fsa/sherpa-onnx/blob/v2.0.4/sherpa-onnx/kotlin-api/OnlineRecognizer.kt
- https://huggingface.co/Henil1/indic-lekhan

CI can verify compilation and static APK contents only. It cannot prove the
model initializes, WAV parsing behaves on every Android content provider,
Urdu recognition quality, or acceptable Galaxy A17 CPU/RAM/thermal performance.
Those remain explicit device-test gates.


## Automated WAV adapter verification (2026-12-27)

The isolated POC's Java unit-test task passed in GitHub Actions run #194
(commit `394f0e7047ffb1d56d08de4ac460df94c1f8dc59`) after correcting two
checked-exception declarations in the test class. Run #195 (commit
`15475eeb77c838d77e70daaf528c754d5b5716b3`) also passed the main Android
build, dataset/APK audit tests, POC APK compilation, WAV adapter unit tests,
and ARM64 native-library audit.

The WAV tests include valid PCM16 parsing, padded unknown chunks, unsupported
stereo/8-bit/non-WAV input, truncated and odd-sized PCM data, plus a 9,000-frame
fixture that verifies bounded 8,192 + 808 frame delivery rather than a
whole-recording buffer.

RIFF-boundary hardening is now implemented and verified: every chunk is
checked against the RIFF-declared payload length before it is skipped or read.
The regression test rejects a chunk that exceeds the declared RIFF boundary.
The WAV parser tests also cover valid PCM16 input, padded unknown chunks,
unsupported stereo/8-bit/non-WAV input, truncated and odd-sized PCM data, and
bounded 8,192 + 808 frame delivery for a 9,000-frame fixture.

GitHub Actions runs #196, #197, #198 and #199 all completed successfully.
Each run passed the main Android build, dataset/APK audit tests, and isolated
Urdu ASR POC job. Run #197 includes the RIFF-boundary regression test; run
#199 includes the JNI-load safety gate. The Activity enables transcription
only when the JNI Java class initializes successfully and the installed model
passes its local integrity verification.

These CI results establish source compilation, deterministic parser tests,
and packaging/static checks only. They do not establish model download on a
phone, successful JNI initialization on the Galaxy A17, Urdu recognition
accuracy, or acceptable device CPU/RAM/thermal performance. Those remain
physical-device acceptance gates.

## Signal-level validation and latest CI gates (2026-12-27)

The WAV adapter now accumulates peak amplitude and RMS while streaming PCM16
blocks to the recognizer. It rejects effectively silent / near-silent audio
before adding the decoder's silence tail, so an empty or extremely quiet file
is not presented as a valid transcript. The original recording remains
untouched; the statistics are computed from the samples already being read.

The unit suite now includes digital-silence and audible-signal fixtures to
verify the measured RMS/peak values and the silence gate. GitHub Actions runs
#200, #201 and #202 all completed successfully across the main app build,
dataset/APK audit tests, and isolated Urdu ASR POC. Run #202 includes the
signal-level implementation and its new unit test; its testDebugUnitTest
task completed successfully.

These results are automated build and parser/unit-test evidence. The ASR
model has not yet been downloaded and exercised on the Galaxy A17, so no
device-level transcription accuracy, latency, memory, thermal or battery
claim is made. The production app remains separate from this isolated POC.
