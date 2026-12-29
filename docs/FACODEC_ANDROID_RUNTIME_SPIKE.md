# FACodec Android runtime spike

Updated: 2026-12-27

Current CI evidence (27 Dec 2026): Run #419 passed all six jobs. The API 35 x86_64 emulator opened all four exact pinned Q8 graphs through Android ONNX Runtime 1.32.0, then completed synthetic end-to-end conversion: 4,000 output samples, 20 source frames and 28 reference frames. The emulator log confirms each graph session passed and the inference test returned a waveform. This is synthetic-input runtime evidence only; it does not establish speech intelligibility, Urdu word preservation, natural female timbre, speaker similarity, or physical Galaxy A17 performance.

## Scope

This is a separate Android feasibility app at `poc/facodec-android/`. It does not alter the production app or the existing Urdu ASR POC.

- Android Java 17, min SDK 29, compile/target SDK 35.
- Uses the official Microsoft Android ONNX Runtime AAR, pinned to `com.microsoft.onnxruntime:onnxruntime-android:1.32.0`.
- The app starts the native runtime and reports its version.
- A user can select one local ONNX file through Android's document picker. The file is staged temporarily in app cache, opened as an ONNX session, and its input/output node names, tensor types and shapes are displayed.
- Temporary staged model files are deleted after inspection.
- The lab screen does not automatically download models or audio and does not upload or record audio. The user selects local model files and local WAV files.
- The selected-graph inspection screen remains available. A separate lab-only Java pipeline opens all four pinned graphs and processes a selected source/reference pair.

## Verified pinned Q8 model assets

The opt-in GitHub Actions inspection completed successfully for immutable revision `14d48bc77685c763692015f4518007d30eb4bcb1`. The four files were downloaded, byte-counted, SHA-256 hashed, parsed with ONNX 1.19.1, and checked against the adapter's tensor contracts. The exact values are now recorded in `examples/facodec-model-pack/manifest.template.json`.

| Graph | Bytes | SHA-256 |
|---|---:|---|
| Encoder | 4,979,562 | `db6c42b9d5e0ad10353ba5a193d7794ba6dfe039c958571ede56c1eb2777a658` |
| Timbre | 12,659,511 | `7102d36a9621de25a52a46c9b3ec1e7c731429d7140d7de22de8e57d0dcef73f` |
| Quantizer | 13,061,686 | `0db5c5243d08285f4609e623df202936a4bfab04bf1b338ba275b6e49132f8b2` |
| Decoder | 38,604,746 | `75316291882b9d14653ffc6da4c3f85ad724fe8a71f40f8096b039cdd09bda69` |

Total model weights: 67,305,505 bytes (about 64.2 MiB). These are actual pinned Q8 file sizes, not model-card estimates.

Actual graph metadata matched the adapter contract:
- Encoder: `wav FLOAT [batch,1,samples]` → `enc_feats FLOAT [batch,256,frames]`.
- Timbre: `enc_feats FLOAT [batch,256,frames]` → `spk_embs FLOAT [batch,256]`.
- Quantizer: `enc_feats FLOAT [batch,256,frames]` + `mel_20 FLOAT [batch,20,frames]` → `vq_ids INT64 [6,batch,frames]`.
- Decoder: `vq_ids INT64 [6,batch,frames]` + `spk_embs FLOAT [batch,256]` → `wav FLOAT [batch,1,samples]`.

The exported graphs use a symbolic batch dimension; validators permit that axis only and keep all feature/channel/codebook dimensions strict.

## Runtime compatibility risk

The graph report shows `ConvInteger` operators in all four Q8 graphs (59 encoder, 4 timbre, 4 quantizer, 55 decoder). A prior Python ONNX Runtime CPU session-creation attempt failed on `ConvInteger(10)` with `NOT_IMPLEMENTED`. Metadata inspection is not execution, so the successful graph-contract audit does not resolve this risk. The pinned four graphs now all create CPU sessions in Python ONNX Runtime 1.32.0. This is host-runtime evidence, not Android evidence; the Android AAR still needs a real emulator/device session test.

The FACodec Android runtime POC includes a four-graph Java inference pipeline and a synthetic-audio end-to-end instrumentation test. Run #419 passed all six workflow jobs. The emulator opened the exact pinned encoder, timbre, quantizer and decoder graphs, then completed synthetic conversion with 4,000 output samples (20 source frames; 28 reference frames). This confirms the Android x86_64 emulator runtime can execute this synthetic pipeline; it is not physical-device runtime proof.

## Current limits

- Exact pinned Q8 graph sessions and synthetic inference have passed on an API 35 x86_64 emulator; Galaxy A17 ARM64 validation remains outstanding.
- WAV import/resampling/export is wired into the isolated lab screen, not the production app. It accepts PCM16 mono/stereo WAV, downmixes stereo, uses a windowed-sinc low-pass resampler to 16 kHz, and exports mono PCM16 WAV. Import is capped at 16 MiB and 60 seconds per clip to bound memory and inference work.
- Source/reference alignment and upstream tensor parity remain incomplete. WAV import now uses the SciPy-compatible polyphase path. Full-array SciPy 1.17.0 regression fixtures cover 8 kHz, 16 kHz, 32 kHz, 44.1 kHz, 48 kHz and 96 kHz rate conversions; WAV-import integration tests cover mono 8 kHz/44.1 kHz/96 kHz and stereo 44.1 kHz downmix followed by resampling. Runs #459–#463 passed their active build, dataset, Urdu ASR POC and FACodec POC jobs. These are deterministic regression tests, not speech-quality or device-performance evidence.
- The inference pipeline independently enforces the 60-second/16 kHz input ceiling and rejects silent, non-finite or out-of-range samples, even if called outside the WAV adapter. Unit tests cover these guards. Decoder output is also restricted to a mono waveform no longer than 65 seconds, with tensor-shape tests.
- No Urdu word-preservation, voice similarity, naturalness, latency, RAM, thermal or battery result exists.
- No FACodec weights are committed to the repository or embedded in the production app.
- Production app remains unchanged.

## Next engineering gates

1. **Complete:** obtain exact pinned Q8 graphs and verify file bytes and SHA-256; recorded above.
2. **Complete on emulator:** exact graph session creation and synthetic end-to-end inference passed through the Android ONNX Runtime 1.32.0 AAR in Run #419. Galaxy A17 ARM64 validation remains a separate gate.
3. Reproduce upstream preprocessing exactly and compare intermediate tensors against a pinned reference fixture, including 16 kHz waveform normalization, mel extraction, frame alignment and quantizer inputs.
4. Compare the Android preprocessing and intermediate encoder/quantizer tensors against pinned upstream reference fixtures across multiple lengths and real audio samples.
5. Improve resampling and source/reference validation, then test speech output quality with consented Pakistani Urdu samples.
6. Measure memory, latency, thermal behavior and battery impact on the Galaxy A17. Do not infer device results from CI.

## Opt-in exact-model inspection

`tools/facodec_model_fetch.py` downloads only the four allowlisted Q8 ONNX files from the immutable revision above, checks the final HTTPS download host, enforces an 80 MiB per-file limit, computes SHA-256 from downloaded bytes, parses actual graph metadata and operator inventories from ONNX protobufs, and runs the local model-pack integrity audit. It does not execute graph inference.

The acquisition is excluded from ordinary push CI. It can be run manually from GitHub Actions → Android Build → Run workflow by enabling `inspect_facodec_models`. The successful one-time run uploaded a seven-day artifact and did not commit model weights. The artifact is a temporary engineering output, not a production model release.

## Safety and privacy

Use an original fictional target voice or a voice whose owner has explicitly authorized synthetic reproduction and the intended use. The lab now asks the operator to confirm rights to both source and target-reference recordings before conversion and warns against impersonation or misleading listeners. The synthetic-tone test and lab pipeline are technical feasibility work only; no real person's voice sample, Pakistani Urdu benchmark or production voice feature is included.

## ONNX Runtime CPU compatibility probe

The opt-in model-inspection workflow also installs ONNX Runtime 1.32.0 and runs `tools/facodec_ort_session_probe.py` against all four pinned Q8 graphs. It records whether each graph can create a CPU inference session, plus any exact runtime error, in `runtime-session-probe.json`. This is session-creation only: it does not run inference and does not prove that the Android AAR or Galaxy A17 supports the same kernels.

The opt-in workflow now includes a separate ONNX Runtime 1.32.0 CPU session-creation probe for all four pinned graphs. The report is diagnostic only; no inference or Android-device result is claimed.

## Latest host runtime result

The opt-in run #277 successfully created CPU inference sessions for all four exact pinned Q8 graphs using Python ONNX Runtime 1.32.0. This resolves the earlier host CPU session-creation failure for this version. It does not execute graph inference, and does not prove the Android AAR or MediaTek device path.

An Android instrumentation test now opens all four graphs through the Android Java AAR, verifies input names and the same strict graph contracts, and is wired to an API 35 x86_64 emulator workflow. Emulator success will still not substitute for ARM64 Galaxy A17 validation.

## Java prosody-mel preprocessing port

The Android POC now contains a pure-Java implementation of the upstream FACodec V2 prosody feature: 16 kHz mono float input, reflect padding of 412 samples per side, symmetric 800-sample Hann window, 1024-point real FFT, 200-sample hop, 80 HTK triangular mel filters with Slaney area normalization, magnitude spectrum, log floor at 1e-5, and the first 20 bins. This is wired into the isolated lab inference pipeline.

JUnit tests compare deterministic output samples against a reference generated from the pinned upstream NumPy algorithm and verify silence-floor behavior. The expanded tests now compare additional selected bins/frames for 4,000, 16,000 and 32,000-sample inputs, alongside the original 1,600-sample fixture; these numerical tests passed in CI run #332. This is still limited selected-value preprocessing parity, not full tensor parity. Remaining work includes real reference audio fixtures, verifying exact resampling/loading behavior, and matching resulting encoder/quantizer tensors against upstream.


## Isolated Java inference pipeline (new)

`FacodecInferencePipeline.java` is a lab-only implementation of the upstream five-stage recipe. It creates the four ONNX sessions from a local model directory, runs the encoder separately for source and reference, derives the source frame count from the actual encoder output tensor shape (never from a guessed hop formula), computes the source's 20-bin mel features, trims or silence-pads mel to the encoder frame count, quantizes source features, extracts the reference timbre embedding, and decodes the waveform.

The current Android instrumentation test synthesizes deterministic 16 kHz source and reference tones with different durations and executes all four graph stages. It checks that their encoder frame counts differ, then checks that decoded output is non-empty, finite, and not digital silence. It checks that the decoded output is non-empty, finite, and not digital silence. This proves only that the Android AAR can execute the graph pipeline for synthetic inputs if the test passes. It does not establish speech intelligibility, Urdu preservation, female voice quality, or real-device performance.

The Java mel unit tests have passed in CI on the synthetic reference fixture. Exact parity across multiple lengths and actual audio fixtures remains required before production integration.


## Latest corrected compile result

CI run #294 (commit `33491edcab687213df5906e38f0fe9504927bc1a`) passed the main Android build/APK audit, FACodec Android POC compile, FACodec graph-contract unit tests, Urdu ASR POC, and WAV/APK audit tests. The previous model-inspection-triggered emulator run #292 checked out an earlier commit that still contained the tensor-map compile defects; its emulator job is not a valid test of the corrected pipeline. A fresh pinned-model inspection and emulator run is required against the corrected commit. No Android inference pass is claimed yet.

### Emulator app-storage setup correction (27 Dec 2026)

The TCG-enabled emulator now boots successfully. The first booted run then failed before instrumentation because the workflow attempted to create the app-specific external-storage path before installing the target app; Android had not created the parent directory. The workflow now runs the FACodec POC installDebug task first, then creates the model directory and pushes the four pinned graphs before connectedDebugAndroidTest. This is a CI setup-order correction, not an inference result. A fresh exact-model emulator run is required.

### Emulator boot retry hardening (27 Dec 2026)

The first pinned Android emulator attempt did not reach Android boot: ADB repeatedly reported that `emulator-5554` was absent and the runner timed out before instrumentation began. Log inspection identified the actual cause: the Linux runner has no hardware CPU acceleration, and the current emulator refuses to start with `-accel off` unless `ANDROID_I_WANT_MY_TCG=yes` explicitly enables TCG software emulation. The workflow now sets that environment variable at the emulator-job level, retains 2 CPU cores, 2048 MiB RAM, a 1200-second boot timeout, headless SwiftShader, and disabled animations/camera. This is a test-infrastructure correction, not an inference result. No Android inference pass is claimed until instrumentation completes.


## PCM WAV adapter (27 Dec 2026)

A pure-Java lab adapter now imports bounded PCM16 RIFF/WAVE files, validates RIFF/chunk boundaries and PCM format, supports mono or stereo input, downmixes stereo to mono, and uses SciPy-compatible Kaiser polyphase downsampling above 16 kHz and NumPy-compatible endpoint-inclusive linear interpolation below 16 kHz; 16 kHz input is unchanged. It exports decoded samples as mono PCM16 WAV without peak normalization and clips only values outside the PCM range. Import is capped at 16 MiB and 60 seconds per clip to bound memory and inference work. Unit tests cover 44.1 kHz resampling, stereo cancellation/downmix, WAV export round-trip, invalid input, unsupported bit depth, truncated data and RIFF boundary violations. The adapter is wired into the isolated lab screen, not the production app. The polyphase downsampling path is covered by full-array synthetic SciPy reference fixtures, and the upsampling path now has a focused NumPy endpoint-interpolation regression test. WAV-import integration tests cover mono and stereo inputs. The latest branch-selection correction is awaiting CI. Broader speech-sample comparison and on-device performance checks are still required.


### WAV adapter test correction

The first WAV test run compiled successfully but one stereo fixture assertion expected four output frames from a fixture containing only two stereo frames. The parser/downmix path was not the failing assertion; the test expectation was corrected to two frames. The expected-frame assertion was corrected, and the complete WAV unit suite subsequently passed in CI runs #303–#307.


## Lab conversion screen wiring (27 Dec 2026)

The isolated FACodec POC screen offers separate source-WAV and target-reference-WAV pickers, runs the local four-graph pipeline on a worker thread, and exports the resulting 16 kHz mono PCM16 WAV through Android's document picker. Each input is limited to 16 MiB and 60 seconds. It expects the four pinned graph files in the app-private internal `filesDir/facodec` directory. The emulator workflow now stages them through `run-as` into that private directory; this avoids Android 15 restrictions on shell writes to `/sdcard/Android/data`. This is a manual lab workflow, not production integration. The exact-graph Android emulator result is still pending, and no Urdu speech quality or A17 performance result exists.


### Multi-duration Java mel reference coverage (27 Dec 2026)

The Java mel tests now compare selected output bins and frames against independently generated NumPy reference values for 4,000-, 16,000- and 32,000-sample synthetic inputs, in addition to the original 1,600-sample fixture. The new selected-value fixtures were cross-checked against the upstream-style NumPy calculation and passed in CI run #332. This increases confidence in the Java STFT/mel port across durations, but does not yet establish full intermediate-tensor parity, speech quality, or target-device performance.


### Manual model import workflow hardening (27 Dec 2026)

The FACodec lab's graph picker previously inspected a selected ONNX file in a temporary cache location and then deleted it. That meant a graph could pass inspection but would not be available to the conversion screen. The picker copies a graph into the app-private internal `filesDir/facodec` directory only after the selected role's graph contract passes, verifies the copied byte count, and activates the file from a staged `.part` path. The conversion button remains disabled until all four expected graph files and both audio selections are present. This makes the manual lab flow usable without automatic downloads or network access. The later internal-storage migration is included in commit `5d887c5`; its standard CI verification passed in run #348. The exact-model emulator check is separately running in run #349.


### Recoverable manual graph replacement (27 Dec 2026)

The graph-import activation path now uses a same-directory transaction helper. A fully copied `.part` file is activated only after its graph role passes the ONNX adapter contract. If a destination already exists, it is first renamed to a backup; if activation of the new graph fails, the previous graph is restored where possible. Startup recovery restores a backup when the destination is absent, or removes a stale backup when the new destination is already present. This is a best-effort filesystem rename transaction, not a guarantee against every storage or power-loss failure.

CI run #337 initially failed because `MainActivity` referenced the transaction helper before that helper had been added to the POC source set. The helper was added in run #338; the FACodec POC compile, graph-contract tests, and ARM64 native-library audit passed. Run #339 added automated transaction tests for replacing an existing graph, restoring after an interrupted swap, removing a stale backup, and first-time activation; the complete FACodec POC job passed again. The main app build/APK audit, Urdu ASR POC and dataset/APK audit jobs also passed in run #339.

The older exact-model API 35 emulator run #331 did not complete; it timed out after one instrumentation test completed. The fresh run #349 is now testing the pinned graphs after migrating model staging to app-private internal storage. Until that job returns a final result, exact-graph Android inference remains unverified. Galaxy A17 ARM64 testing and Pakistani Urdu speech-quality evaluation remain separate pending gates.


### Startup recovery and CI run #341 (27 Dec 2026)

The app now runs graph-import recovery during startup before loading ONNX Runtime. A final guard also fails clearly if the FACodec app-private storage directory cannot be obtained or prepared, instead of silently skipping recovery. Commit `40655c0` passed CI run #341 for the main build, FACodec POC compile, graph-contract tests and ARM64 native-library audit, Urdu ASR POC, and dataset/APK audit. The additional storage-availability guard was committed separately after run #341; its CI verification is pending.

The exact-model emulator test in run #331 did not complete. The runner booted, staged the pinned graphs, and reported 1 of 2 instrumentation tests completed with zero failures before the 35-minute action timeout. The remaining synthetic end-to-end inference test exceeded the available time on the software-emulated x86_64 runner. Next validation should reduce test workload or use a faster supported emulator/physical ARM64 device; the timeout must not be represented as a model failure or a successful inference result.


### Emulator smoke-test workload adjustment (27 Dec 2026)

The first exact-model emulator run #331 completed the graph-session test but timed out during the synthetic end-to-end inference test after 35 minutes on the software-emulated x86_64 runner. The synthetic test inputs were reduced from 1.5 s / 2.25 s to 0.25 s / 0.35 s. Both remain above the pipeline's 0.1-second minimum and retain different source/reference durations, so the smoke test still exercises separate source and reference encoding, timbre extraction, quantization and decoding while limiting unnecessary compute. This is only a test-runtime adjustment; it does not improve or establish speech quality. CI verification is pending.


### Shorter emulator smoke fixture verification (27 Dec 2026)

The reduced 0.25-second source / 0.35-second reference synthetic input fixture passed ordinary CI in run #344, including the FACodec Android POC compile, graph-contract tests and ARM64 native-library audit. Run #342 also passed the new startup-recovery storage guard; runs #343 and #345 passed their documentation/build checks. All four runs #342–#345 completed successfully. These standard CI jobs do not execute the exact-model emulator instrumentation test. A fresh opt-in pinned-model inspection and emulator run is therefore being triggered against this verified commit; no Android end-to-end inference pass is claimed until that job completes.


### Internal-storage instrumentation alignment and fresh verification (27 Dec 2026)

The emulator workflow stages the four pinned graphs into the app-private internal `filesDir/facodec` directory using `run-as`. A later code review found the instrumentation test still looked in the older app-specific external-storage location. Both instrumentation test lookups now use the target app's `filesDir/facodec` path, matching the workflow staging and the lab pipeline. Standard CI runs #351 and #352 completed successfully after this correction. Run #351 passed the main Android build/APK audit, FACodec POC compile, graph-contract tests, ARM64 native-library audit, Urdu ASR POC tests and dataset/APK audit tests. Run #352 also completed successfully. These standard jobs do not execute the exact-model emulator instrumentation.

A new opt-in exact-model inspection/emulator run is being triggered against the corrected instrumentation path. The earlier run #349 successfully completed pinned model inspection, host ONNX Runtime CPU session creation, and all standard CI jobs, but its Android emulator instrumentation step remained in progress at the last check; job-log retrieval returned a GitHub log-blob 404, so its final outcome is not confirmed here. Do not treat it as an Android inference pass. The fresh run is the next validation attempt. No Galaxy A17 result, Pakistani Urdu speech-quality result, or production integration is claimed.


### Input-resampling parity note (27 Dec 2026)

A comparison with the pinned upstream `voiceclonnx/audio.py` helper shows that its audio loader downmixes channels by arithmetic mean, then uses `scipy.signal.resample_poly` (default Kaiser window, beta 5) for downsampling and linear interpolation for upsampling. The Android WAV adapter currently downmixes PCM16 to float mono and uses a Blackman-windowed sinc resampler for both directions. The Android filter has focused passband and alias-rejection tests, but it is intentionally not numerically identical to the upstream SciPy resampler. Therefore, any future intermediate-tensor parity fixture must either use native 16 kHz PCM16 inputs (so no resampling is applied) or explicitly account for this resampler difference; do not interpret resampled-input tensor deltas as a FACodec graph mismatch. Exact parity for arbitrary input sample rates remains open.

The Java mel path itself mirrors the upstream reflect padding, Hann window, 1024-point magnitude STFT, 200-sample hop, 80-bin HTK/Slaney filterbank, log floor and first-20-bin selection. Existing unit tests cover selected mel values on synthetic lengths, not the full waveform-to-quantizer tensor chain. No claim of full preprocessing parity is made.


### Emulator diagnostic instrumentation (27 Dec 2026)

The Android instrumentation tests now emit stage markers for each graph session open and for synthetic conversion setup, session creation, conversion start, and conversion completion. These markers are diagnostic only and do not include audio samples or user content. They are intended to distinguish slow emulator initialization from a graph-specific execution stall when the connected Android test runs.


### Bounded emulator diagnostics (27 Dec 2026)

The connected Android instrumentation step now has an 18-minute inner timeout inside the 35-minute emulator job. Before the test it clears logcat; after completion or timeout it prints the `VEXORA_FACODEC_TEST` stage markers. This preserves diagnostic evidence even if ONNX inference stalls under software CPU emulation. A timeout is reported as an inconclusive runtime test, not as proof that the model graphs are invalid.


### First successful Android emulator inference (27 Dec 2026)

Run #363 (commit `f135339655c2a2724585b022a98ae8a20e38cfaa`) executed both FACodec Android instrumentation tests on an API 35 x86_64 software emulator. The exact four pinned Q8 graphs each opened successfully through ONNX Runtime Android 1.32.0. The synthetic end-to-end test then created all four sessions and completed source encoding, reference encoding, source prosody/quantization, target timbre extraction and decoding. The instrumentation log reported 4,000 output samples, 20 source frames and 28 reference frames; Gradle reported `BUILD SUCCESSFUL` and both instrumentation tests completed with zero test failures.

The workflow job was nevertheless marked failed after the test because the emulator action executed each script line in a separate shell, so the saved `test_status` variable was unavailable to the later `exit` command (shell error: `exit: Illegal number`). This is a CI result-propagation defect after successful inference, not an ONNX graph or inference failure. Commit `52067b97367b693108e104b68d7f1e8d0ab4c280` changes the status capture and log printing into one shell command; run #364 is the verification run.

Scope remains limited: synthetic tones are not speech. This does not prove Urdu intelligibility, word preservation, natural female timbre, voice similarity, or Galaxy A17 performance. The emulator run took several minutes for the very short synthetic conversion, so performance and memory profiling on a real ARM64 phone are high-priority gates before production integration. The production app remains unchanged and no intermediate APK is requested for installation.


### Pinned graph integrity enforcement (27 Dec 2026)

A code review found that the manual graph-import screen checked ONNX tensor contracts and copied byte counts, but did not prove the selected files were the exact audited Q8 weights. The lab now rejects each imported graph unless both its exact pinned byte count and SHA-256 match the immutable FACodec revision recorded above. The inference pipeline independently rechecks all four file sizes and SHA-256 values immediately before opening sessions, so a modified or substituted graph cannot pass merely because its tensor names and shapes look compatible. Hashing is streamed in bounded buffers. This hardening applies only to the isolated FACodec lab; production integration remains blocked on Android runtime, preprocessing parity, Urdu speech quality and Galaxy A17 tests.

The integrity checks were added after emulator runs #366 and #367 had already started, so those runs do not validate this latest change. Their emulator outcomes remain pending at the last status check. A new standard CI run is triggered by the integrity-check commits; inspect its results before treating this hardening as verified.


### Exact Android emulator result and model-file integrity tests (27 Dec 2026)

The earlier Run #363 result remains the first successful exact-graph Android emulator inference: all four pinned Q8 graphs executed through the Android ONNX Runtime 1.32.0 AAR and the synthetic conversion test completed with 4,000 output samples, 20 source frames and 28 reference frames. Run #364 subsequently verified the corrected CI exit-status handling and completed successfully.

A later repeat attempt, Run #367, did not reach instrumentation. Its software emulator became device offline during boot; after the emulator reported boot completion, ADB calls failed with Broken pipe, and the emulator runner exited with ADB code 224. This is an emulator/ADB infrastructure failure, not a graph execution result. Run #366 was still in progress at the last poll; its outcome is not claimed.

The exact model-file allowlist has now been centralized in PinnedFacodecModelIntegrity.java. Both the manual graph import path and FacodecInferencePipeline call the same verifier. It streams SHA-256 over each file and requires both the exact pinned byte count and SHA-256 for the selected role. The pipeline repeats verification immediately before opening sessions, so post-import replacement is rejected. PinnedFacodecModelIntegrityTest.java covers a valid known SHA-256 fixture, same-size altered bytes, wrong size, malformed hashes, missing files, wrong pinned role and unknown role. The new unit tests and shared verifier are being checked in CI runs #371–#373; do not treat them as passed until the FACodec POC job completes.

The main Android production app remains separate from the lab. No Galaxy A17 inference, Urdu speech-quality or naturalness result is claimed.


- 27 Dec 2026: hardened the emulator job before app installation: it now checks ADB device state and Android boot completion, attempts `adb reconnect offline` with bounded retries, and installs the already-built APK directly only after shell access is healthy. This targets the observed `device offline` / install failure; it does not claim the retry has passed until a fresh emulator run completes.

- Emulator workflow repair: corrected shell block quoting and made boot readiness checks explicit before APK installation. Fresh CI run required to validate.

- 27 Dec 2026: diagnosed Runs #376–#379 as workflow syntax failures: an orphaned duplicate emulator-script tail (including a second `facodec-model-inspection` job) had been appended after the valid job. Removed the entire duplicate suffix; the workflow now contains one model-inspection job and one emulator job. Fresh CI validation is still required.
### Emulator workflow APK build prerequisite

Review on 27 Dec 2026 found the emulator job used a fresh GitHub runner and downloaded only the pinned model-pack artifact, but then attempted to install `poc/facodec-android/app/build/outputs/apk/debug/app-debug.apk` without building or downloading that APK in the emulator job. The APK produced by the separate POC job is not shared between runners automatically. The emulator job now explicitly runs `gradle --no-daemon -p poc/facodec-android assembleDebug` and verifies the APK exists before starting the emulator instrumentation. This prevents a missing-APK install failure; it does not itself prove Android graph inference.

### Repeated Android emulator inference with expanded crash diagnostics (27 Dec 2026)

Run #391 (workflow run ID `52125688002`) completed successfully. The emulator job built and verified its own APK, installed it, staged the four exact pinned Q8 model graphs into the app-private directory, and ran the connected Android instrumentation suite on an API 35 x86_64 software emulator with Android ONNX Runtime 1.32.0. The log confirms each graph session opened successfully (encoder, timbre, quantizer and decoder). The end-to-end synthetic conversion completed and reported 4,000 output samples, 20 source frames and 28 reference frames. The emulator job and all five supporting workflow jobs concluded `success`.

Expanded logcat capture also surfaced an ONNX Runtime telemetry JNI warning (`HttpClient.isDeviceIdCollectionEnabled` native method unavailable). It did not prevent graph session creation or inference in this run. Android emulator Bluetooth service processes emitted unrelated SIGABRT messages; the FACodec instrumentation process continued and completed conversion. These warnings should be investigated separately before production packaging, especially telemetry initialization and confirmation that no network permission or audio upload is introduced.

This remains synthetic-signal inference only. It does not validate speech quality, Urdu word preservation, female voice naturalness, reference-voice similarity, real-device ARM64 compatibility, Galaxy A17 latency, peak memory, thermal behavior or battery impact. No production voice-conversion feature is enabled and no intermediate APK is requested for installation.

### Explicit offline telemetry control (27 Dec 2026)

The isolated FACodec Android lab now obtains its shared ONNX Runtime environment through `FacodecOrtRuntime.createOfflineEnvironment()`, which calls `OrtEnvironment.setTelemetry(false)` immediately after environment initialization. The main lab screen, inference pipeline and Android instrumentation use this same helper. This is an explicit application-level opt-out from ONNX Runtime telemetry; it complements the manifest's lack of the Android INTERNET permission and the lab's local-only audio workflow. It does not replace a network-traffic audit or guarantee that every third-party library is network-silent. The first three CI runs after the sequential edits intentionally captured intermediate commits before the helper file existed and failed compilation; Run #396 at commit `77fc1631efefb100c269193eafffef6b9864fcfd` includes the complete helper and all four standard jobs passed (main build, FACodec POC, Urdu ASR POC, dataset/APK audits). A fresh exact-model Android emulator run is required to confirm the telemetry-off call on the Android runtime and inspect whether the earlier telemetry JNI warning disappears.

The ONNX Runtime Java API documents `OrtEnvironment.setTelemetry(false)` as the telemetry control. Reference: https://onnxruntime.ai/docs/api/java/ai/onnxruntime/OrtEnvironment.html


### WAV import peak-buffer reduction (27 Dec 2026)

The offline WAV reader previously accumulated a bounded input in ByteArrayOutputStream and then called toByteArray(), temporarily retaining a second full copy of the file. It now uses a small private ByteArrayOutputStream subclass to pass its populated backing buffer and logical length directly to the existing strict RIFF parser. The parser validates the declared RIFF boundary against that logical length, so unused buffer capacity is not treated as file content. This removes the final duplicate full-file copy; it does not make WAV decoding fully streaming, and the mono/resampled float arrays are still allocated. The 16 MiB import cap, 60-second audio cap, PCM16-only validation and existing chunk-boundary checks remain in place.

New unit tests compare InputStream import samples exactly with byte-array decoding and reject an InputStream larger than 16 MiB. CI runs #399 and #400 were still in progress at the time of this note; their final results must be checked before treating the change as verified. The separate Run #398 emulator instrumentation was also still in progress, with all five supporting jobs passed; its final Android runtime result is not yet confirmed.


### WAV buffer reduction CI verification (27 Dec 2026)

Run #400 (workflow run ID `52135114484`) completed successfully for all five active jobs: main APK build/audit, FACodec Android POC compilation and unit tests, Urdu ASR POC and WAV adapter tests, dataset audit tests, and FACodec model inspection dependencies where applicable. The emulator and model-inspection conditional jobs were skipped on this ordinary commit trigger. This verifies the WAV buffer reduction and its new InputStream/16 MiB tests compile and pass; it is not an Android emulator inference result. Run #399's FACodec POC test step also completed successfully, while its job was still finishing post-build cleanup at the last poll.

Run #398's five supporting jobs all passed, including exact pinned graph inspection, but its Android emulator instrumentation step remained in progress at the last status poll. GitHub log retrieval returned BlobNotFound while that step was active. No final result is claimed until the emulator job reaches a terminal state.


### Native-rate WAV memory path verification (27 Dec 2026)

The WAV adapter now avoids an unnecessary sample-array copy when the input is already 16 kHz. Inputs at other supported sample rates continue through the existing windowed-sinc resampler. Dedicated tests verify that native-rate samples are preserved and the no-resample path remains valid. CI runs #403 (commit `ce312d96829e66777abf418ee2224d635a3f1897`) and #404 (commit `56403c975b51665e7b0e10c234c4bea85a06ce8b`) completed successfully. Run #404 also passed the main Android build/APK audit, FACodec Android POC compilation and unit tests, Urdu ASR POC tests, and dataset audit tests.

This reduces one avoidable allocation only; WAV import still buffers up to 16 MiB, and the conversion activity retains source/reference audio while inference allocates model tensors and output. Peak RAM on Android has not been measured. No Galaxy A17 or Urdu speech-quality result is implied by these CI checks.

### Outstanding emulator run status (27 Dec 2026)

Exact-model Android API 35 x86_64 emulator run #398 (run ID `52134390255`) remains reported by GitHub as `in_progress`, despite the last update timestamp being `2026-12-27T16:02:49Z`. Its five supporting jobs completed successfully, but the emulator job has not produced retrievable job logs (GitHub returned BlobNotFound). The emulator result is therefore unresolved; do not report it as pass or fail. Later ordinary CI runs #399–#404 did not execute the emulator job.

### FACodec temporary-output lifecycle and conversion-selection safeguards (27 Dec 2026)

The conversion lab now writes output WAV data directly to a temporary file and exports it in bounded chunks. Temporary output cleanup is serialized after queued conversion/export work when an Activity is destroyed. Startup cleanup removes only FACodec temporary WAV files older than 24 hours, avoiding deletion of a recent artifact that a previous Activity instance may still be exporting. A newly successful conversion replaces the previous artifact; a failed conversion retains the prior valid export.

The conversion action snapshots the selected source and reference document URIs before queuing work, then disables both selection controls until conversion succeeds or fails. This prevents the UI from changing the selected recordings while the worker is processing. It does not yet persist URI permissions across process restarts or prove conversion quality.

CI Run #415 (commit `321a623c6667efcd3a7e7a2677d0349ba447ba63`) passed all four active jobs for the 24-hour stale-file cleanup. Run #416 (commit `a865b414ea80bc22dc530af7c30640a9ab407248`) passed all four active jobs, including the source/reference selection-lock change: main Android build/APK audit, FACodec Android POC build and unit tests, Urdu ASR POC tests, and dataset audit tests. The model-inspection and Android-emulator jobs were skipped in both ordinary push runs. These CI results do not establish Urdu speech quality, naturalness, ARM64 runtime behavior, or Galaxy A17 performance.

The earlier exact-graph synthetic Android emulator inference in Run #391 succeeded on an API 35 x86_64 software emulator. That synthetic test is not a speech-quality benchmark and does not resolve the separate stale Run #398 emulator status. A fresh exact-model inspection and emulator run is required to re-check current source and pinned model assets.


## Run #419 emulator result (27 Dec 2026)

GitHub Actions run #419 (`52142098183`) completed successfully with all six jobs passing. In the API 35 x86_64 emulator, each exact pinned Q8 graph session passed. The instrumentation then ran the four-stage conversion pipeline on deterministic synthetic source/reference tones and logged: `conversion returned samples=4000 sourceFrames=20 referenceFrames=28`. The emulator emitted repeated Android system-service startup/ANR diagnostics during its slow software boot, but the FACodec instrumentation completed successfully. These logs do not constitute a speech-quality benchmark or a physical-device result.


### Polyphase WAV import and integration tests (28 Dec 2026)

The isolated FACodec WAV importer now uses the Java Kaiser(5.0) polyphase resampler intended to match the pinned SciPy `resample_poly` default path. Full-array synthetic reference tests cover 8 kHz → 16 kHz, 16 kHz → 44.1 kHz, 32 kHz → 16 kHz, 44.1 kHz → 16 kHz, 48 kHz → 16 kHz, and 96 kHz → 16 kHz. WAV-import integration tests compare every imported sample against the expected polyphase result for 44.1 kHz mono, 8 kHz mono, 96 kHz mono, and 44.1 kHz stereo after downmix.

GitHub Actions runs #459–#463 completed successfully. The active build, dataset audit, Urdu ASR POC and FACodeC Android POC jobs passed; model-inspection and emulator-runtime jobs were skipped. This verifies the code and tests in CI, not speech quality or target-device speed. The current app's production voice engine is still separate and does not yet include this experimental FACodec lab conversion pipeline.


### Correct upsampling branch from upstream adapter review (28 Dec 2026)

Review of the pinned upstream `voiceclonnx.audio.resample` implementation showed that upsampling does not use `scipy.signal.resample_poly`: it uses `numpy.interp` with endpoint-inclusive `linspace` positions. The Android WAV importer now mirrors this direction split (polyphase for downsampling, endpoint-inclusive linear interpolation for upsampling, identity at 16 kHz). The integration test includes a 8 kHz WAV and a direct small-signal test that checks every interpolated sample. This correction was made after runs #459–#463, so it is not covered by those results; the next CI run is pending.


### Emulator parity attempt and single-pass instrumentation (29 Dec 2026)

GitHub Actions Run #522 (run ID `52323486531`) completed with five supporting jobs successful and the emulator-runtime job failed. The API 35 x86_64 Google APIs emulator booted and instrumentation started two tests; the runner reported 1/2 tests completed, then the emulator action timed out after 35 minutes. The Android snapshot export and Python tensor comparison were skipped because no complete snapshot was produced. This is a timeout, not a confirmed graph numerical mismatch or a completed conversion result.

The instrumentation previously opened all four Q8 graphs in a standalone session-contract test and then opened them a second time in the end-to-end conversion test. The end-to-end pipeline already validates every graph contract when it creates its sessions, so the redundant session-only test has been removed. The next opt-in emulator run now performs one session initialization followed by the synthetic conversion and nine-tensor capture. This reduces duplicated model loading; it does not guarantee the software emulator will finish within its hosted-runner time budget.

The Android snapshot is written to app-specific external storage using `getExternalFilesDir(null)`, then pulled by ADB. The parity workflow documentation has been updated to reflect that path. Numerical parity remains unmeasured until a complete Android snapshot is compared with the Python reference. No Urdu speech-quality or physical ARM64 device result is claimed.


### Single-pass emulator parity rerun (29 Dec 2026)

GitHub Actions Run #525 (run ID `52443574335`, commit `8585c206ac9e04894cb1a5e088d4bbf772039941`) completed with all five supporting jobs successful: main Android build/APK audit, FACodeC Android POC build and unit tests, Urdu ASR POC, pinned model inspection, and dataset/tool audit. The API 35 x86_64 Google APIs emulator job failed after the hosted emulator action reached its 35-minute timeout. Gradle reported one instrumentation test started and zero of one completed; no `VEXORA_FACODEC_TEST` stage output or Android tensor snapshot artifact was produced. The ADB snapshot pull and Python tensor comparison therefore did not run. This is an incomplete emulator execution, not evidence of a tensor mismatch or a completed conversion failure. The one-pass instrumentation change removed the redundant second session initialization, but did not resolve the emulator timeout. Avoid treating repeated hosted-emulator retries as a substitute for ARM64 physical-device validation; first investigate emulator startup/instrumentation responsiveness or use a more reliable test environment. Numerical parity remains unmeasured.


The emulator job budget was increased after Run #525: the job timeout is now 70 minutes, the emulator action timeout is 60 minutes, and the emulator boot allowance is 30 minutes. This is a bounded diagnostic retry intended to give the slow hosted Google APIs image enough time to reach instrumentation and complete one inference. It does not change the model, relax any tensor checks, or convert emulator success into a device-validation claim.


## Local audio quality preflight (29 Dec 2026)

The isolated FACodec WAV lab now checks source and target-reference audio locally before loading the four ONNX sessions. It rejects missing/too-short clips, non-finite samples, near-silence, clips longer than the 60-second pipeline limit, and heavily clipped recordings. It reports duration, RMS, peak, silence ratio and clipped ratio for both inputs. The checks run on-device and do not upload audio.

The source minimum is 0.5 seconds; target-reference minimum is 1 second. These are basic signal-integrity safeguards, not voice-activity detection, speech recognition, language verification or a measure of naturalness. A tone can pass signal checks while containing no speech, so real speech listening and consented Urdu evaluation remain required. Unit tests cover clean synthetic signals, short/missing clips, silence, non-finite values, clipping and the duration cap. CI startup failure after the initial commits means the new tests are not yet verified by a completed workflow run.


### Skip diagnostic tensor copies during normal inference (29 Dec 2026)

The ordinary conversion path uses a no-op tensor observer. Previously, the pipeline still cloned the source waveform, reference waveform, encoder features, aligned mel tensor, VQ IDs, speaker embedding and decoder waveform before passing those copies to the no-op observer. It also flattened the full 20-band mel tensor for a diagnostic callback that did nothing. These allocations added avoidable memory pressure and copying to every normal conversion.

The pipeline now detects its internal no-op observer and skips those diagnostic copies and the unused mel flattening. When an explicit parity/diagnostic observer is supplied, defensive copies are still made so observers cannot mutate live inference tensors. This is a memory-allocation reduction only; it does not change model math, tensor shapes, model weights or inference thread settings. No latency or memory improvement percentage is claimed until measured on a device. The latest GitHub Actions runs are still returning startup_failure before job creation, so CI verification of this change remains pending.
