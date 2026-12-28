# FACodec Android numerical parity plan

Status: investigation only. The Android implementation is not yet proven numerically equivalent to the pinned upstream Python adapter.

## Confirmed implementation differences and current test strength

### Input resampling

The pinned upstream adapter calls `scipy.signal.resample_poly(audio, up, down)` when downsampling. The Android WAV importer currently uses a custom finite windowed-sinc resampler (`FacodecWavAudio.resampleSinc`) with a Blackman window and edge-weight renormalization. Both are band-limited approaches, but they are not the same filter or boundary treatment.

A local deterministic comparison using a 0.1-second 440 Hz, 44.1 kHz PCM16 sine input (round-tripped through the app's PCM16 scaling) and 44.1 kHz → 16 kHz conversion produced:
- 1,600 output samples in both implementations;
- maximum absolute sample difference: approximately 0.00449;
- RMS sample difference: approximately 0.000288.

The comparison reimplemented the Android Java resampler formula in Python and compared it with SciPy 1.17.0 `resample_poly`. It is a synthetic tone diagnostic, not a speech-quality result. The difference is especially visible at the signal boundaries. Do not describe the resamplers as equivalent.

### Prosody Mel

The Android Mel unit tests compare a small set of selected bins against pinned NumPy reference values for 1,600, 4,000, 16,000 and 32,000 sample synthetic signals. Their tolerance is 0.02. These tests are useful smoke checks but do not compare every value in the complete `[1,20,T]` tensor, and therefore do not establish full tensor parity.

### Model stages

The Android instrumentation currently verifies graph contracts, session creation and one synthetic end-to-end conversion. It does not export or compare reference tensors for:
- the normalized 16 kHz waveform;
- complete source prosody Mel tensor;
- source and reference encoder features;
- Mel alignment and quantizer inputs;
- exact INT64 VQ token IDs;
- reference speaker embedding;
- decoder waveform.

The current end-to-end smoke test checks positive frame counts, finite output and non-zero energy. It does not check equality against upstream outputs or intelligible speech.

## Required parity harness

Create deterministic, non-personal synthetic input fixtures in the pinned Python environment and record the upstream adapter revision, NumPy/SciPy versions, model revision and graph hashes. Compare Android and Python outputs stage-by-stage using shape, dtype, maximum absolute error, mean absolute error and RMS error. For discrete VQ IDs, require exact element equality. For floating-point model tensors, set tolerances only after understanding ONNX Runtime/provider numerical behavior; do not choose permissive thresholds just to make tests pass.

1. Compare PCM decoding, channel downmix, PCM16 scaling and 16 kHz resampling. Either port SciPy's polyphase filter semantics to Java or explicitly accept and document a validated alternative after comparing speech-relevant fixtures.
2. Compare the full Mel tensor and frame alignment, including silence and boundary cases.
3. Compare source and reference encoder tensors using the exact same pinned ONNX graphs and CPU execution settings.
4. Compare the full quantizer inputs and exact VQ IDs.
5. Compare the reference speaker embedding.
6. Compare decoder output shape and waveform statistics; numerical equality is not a substitute for listening tests.
7. Only after synthetic parity, evaluate consented Pakistani Urdu speech for word preservation, intelligibility, naturalness and target-speaker similarity.
8. Profile the final ARM64 build on the actual Galaxy A17. Emulator x86_64 timings and PSS snapshots are not device benchmarks.

## Current gate

No production-ready voice-conversion claim and no final APK release until full numerical parity is understood, consented Pakistani Urdu speech is evaluated, and target-device performance and stability are measured.


### Full-tensor Mel regression fixture

A deterministic synthetic input (1,600 samples at 16 kHz, composed of 220 Hz and 713 Hz sine components) now has a pinned NumPy reference fixture at:

`poc/facodec-android/app/src/test/resources/facodec_mel_numpy_reference_1600.csv`

The Android unit test compares all 20 output bands × 9 frames (180 float values), not only selected coordinates. It currently gates maximum absolute error at 0.02 and RMS error at 0.005. The test also validates the expected row/column dimensions. This is a stronger regression check for this one synthetic fixture, but it is not full-duration, multi-input parity and does not prove that the upstream model's complete production preprocessing is equivalent for speech.

The initial run that added the test before the CSV resource was present failed with a missing-reference assertion. The follow-up run containing the fixture completed successfully, including the FACodec Android unit-test job. Do not count the failed run as a model or runtime failure; it was a test-fixture ordering issue.


### SciPy polyphase resampler candidate

An isolated Java candidate, `FacodecWavAudio.resamplePolyphase`, now implements the default constant-padding `scipy.signal.resample_poly` path using a Kaiser(5.0) FIR design, rational up/down factors, filter centering, and zero extension. It is deliberately separate from the existing WAV import resampler: no production path was switched.

Pinned sample fixtures cover 44.1 kHz → 16 kHz, 48 kHz → 16 kHz, 16 kHz → 44.1 kHz, and same-rate identity. The first fixture initially had incorrect expected boundary values and failed; corrected SciPy-derived values were committed, and the subsequent full workflow passed. Additional rate fixtures were added after that run and must pass CI before this candidate is considered validated.

This remains a limited deterministic tone-fixture comparison, not a full waveform corpus or proof of bit-identical SciPy behavior. Before replacing the production resampler, expand to impulse, silence, deterministic noise, short clips, stereo/downmix integration, and multiple speech-like signals; compare full arrays with explicit max/RMS tolerances. Keep the existing path until that gate passes.


### Runtime tensor integrity checks

The Android inference pipeline now validates runtime tensor element counts against the ONNX-declared shapes for encoder, timbre, quantizer, and decoder outputs. Encoder/timbre float tensors are rejected if any value is non-finite. Quantizer output must be exactly `[6, 1, source_frames]`; decoder output must be a bounded `[1, 1, samples]` tensor, and its flattened sample count must match the declared shape. Unit tests cover accepted and malformed decoder shapes, including zero, negative, wrong-rank, wrong-channel, and oversized dimensions.

These are defensive correctness checks, not proof of model numerical parity or speech quality. They prevent malformed outputs from silently proceeding into conversion/export.


The resampler regression suite has been extended with SciPy 1.17.0 reference samples for a centered unit impulse and a constant 0.25 signal, including the boundary regions. The constant fixture deliberately checks edge transients rather than assuming a finite, zero-padded signal remains constant at the boundaries. These are deterministic point-sample checks with a 2e-4 absolute tolerance; they complement, but do not replace, full-array comparisons and broader sample-rate coverage.


### Tensor allocation-boundary tests

The FACodec adapter's tensor element-count guard is now directly unit-tested for valid rank-1/rank-3 shapes, null and scalar shapes, zero and negative dimensions, 64-bit multiplication overflow, and products larger than Java's supported array index range. The guard rejects invalid dimensions before any flattening or downstream decoder/export work. These tests validate defensive shape handling only; they do not establish model numerical parity.


### Full-array SciPy resampler regression fixtures

Three deterministic synthetic fixtures now store the complete SciPy 1.17.0 resample_poly output arrays as compressed little-endian float32 resources. They cover 44.1 kHz → 16 kHz (160 output samples), 48 kHz → 16 kHz (160 samples), and 16 kHz → 44.1 kHz (441 samples). The Android test decodes each complete reference array and compares every sample, gating maximum absolute error at 2e-6 and RMS error at 2e-7.

The Java candidate was independently mirrored against SciPy during fixture preparation; the observed synthetic-array differences were below 8e-8 maximum absolute error for these three cases. The committed Android tests, rather than that local comparison, are the regression gate. These short deterministic multi-tone fixtures materially strengthen coverage over selected point samples, but they are still not speech, full-length audio, or a proof of parity for all supported sample-rate pairs. The production WAV importer remains on the existing windowed-sinc implementation until broader validation and a deliberate migration decision.


### Fixture transport and test failure correction

The complete-array fixtures are stored as Base64 text wrapping gzip-compressed little-endian float32 arrays so they remain safe in text-based repository APIs. The first Android test revision passed the text bytes directly to GZIPInputStream, producing a ZipException before any numerical comparison. The test reader has now been corrected to Base64-decode the resource before gzip decompression. This was a fixture transport/reader mismatch, not a resampler parity failure. The corrected test is awaiting its CI run; do not mark full-array parity as passed until that run completes.


### Full-array resampler CI result

The corrected Base64-then-GZIP fixture reader was verified by GitHub Actions run #452 (workflow run ID 52254638082). The build, dataset audit, Urdu ASR Android POC, and FACodeC Android POC jobs all completed successfully. The FACodeC Android POC job includes the unit-test suite containing the three complete-array SciPy fixtures. Run #453 (workflow run ID 52254679784) also completed successfully for the documentation update; its build, dataset, Urdu ASR, and FACodeC POC jobs passed. Model-inspection and emulator-runtime jobs were skipped in both runs, so these results do not add fresh emulator or device evidence.

The complete-array checks therefore pass for the three short deterministic synthetic fixtures and the stated tolerances. They do not cover every supported input/output rate, long-form audio, speech, stereo downmix combined with resampling, or full FACodec model-stage parity. The production WAV importer still intentionally uses the prior windowed-sinc path; the polyphase candidate has not been promoted.



### Expanded rate coverage and production WAV-import migration

GitHub Actions runs #455–#458 completed successfully after adding full-array SciPy 1.17.0 fixtures for 8 kHz → 16 kHz, 32 kHz → 16 kHz, and 96 kHz → 16 kHz. The active build, dataset-audit, Urdu ASR Android POC, and FACodeC Android POC jobs passed in these runs. Model-inspection and emulator-runtime jobs were skipped. The fixture suite now checks complete arrays for the covered sample-rate pairs, but does not establish parity for every possible rate, long recordings, or speech.

After that regression coverage passed, the WAV import path was switched from the earlier custom windowed-sinc resampler to the SciPy-compatible polyphase candidate. The production-path integration test constructs a 44.1 kHz PCM16 WAV, independently decodes its PCM16 samples, applies the polyphase routine, then compares every imported model-rate sample against that expected result.

GitHub Actions run #459 (ID 52263244945) verified the migration commit; run #460 (ID 52263257323) verified the integration-test commit. Both completed successfully with build, dataset audit, Urdu ASR Android POC, and FACodeC Android POC jobs passing. Model-inspection and emulator-runtime jobs were skipped in both runs.

This is a verified migration of the isolated FACodeC WAV lab's resampling path, not proof that the complete Python and Android FACodec pipelines are numerically identical. It does not validate natural Pakistani Urdu speech, voice identity, intelligibility, ARM64 native runtime performance, or Galaxy A17 operation. The older windowed-sinc helper should not be described as the active WAV-import path; it remains in the source until a separate safe cleanup confirms there are no remaining callers.


### WAV-import integration coverage after migration

Run #463 (workflow ID 52263842325) completed successfully. The FACodeC Android POC unit-test job passed with additional end-to-end WAV-adapter checks for 8 kHz and 96 kHz mono imports and 44.1 kHz stereo downmix followed by polyphase resampling. Each integration test compares every imported output sample to the expected polyphase result generated from the exact decoded PCM16 samples. Runs #461 and #462 also completed successfully; their build, dataset audit, Urdu ASR POC and FACodeC POC jobs passed.

These tests establish the tested adapter wiring and rate/downmix combinations. They do not establish full upstream model parity, long-form speech fidelity, or performance on ARM64 hardware. The opt-in model inspection and emulator runtime jobs were skipped in runs #461–#463.


### Upstream resampling branch correction

A follow-up review of the pinned voiceclonnx FACodec adapter source found an important distinction that the earlier generic polyphase migration had not captured: its shared `audio.resample` function uses SciPy `resample_poly` only when downsampling. When upsampling (for example, 8 kHz input to 16 kHz), it uses NumPy `interp` over an endpoint-inclusive `linspace(0, len(audio)-1, n_out)`. The 16 kHz → 44.1 kHz polyphase fixture remains a valid test of the isolated candidate, but it is not the upstream FACodec input-resampling behavior for that direction.

The Android WAV importer has therefore been corrected to select:
- source rate above 16 kHz: the SciPy-compatible Kaiser polyphase path;
- source rate below 16 kHz: endpoint-inclusive linear interpolation matching the upstream NumPy path;
- source rate exactly 16 kHz: preserve the decoded mono samples without resampling.

A focused test checks the complete six-sample output for a three-sample 8 kHz input, distinguishing NumPy's endpoint-inclusive positions from the earlier input/output-ratio stepping. The 8 kHz WAV integration expectation now uses the linear path; 96 kHz and 44.1 kHz downsampling continue to use polyphase. This is a correction to the input-resampling branch selection, not a new speech-quality result. CI verification for this correction is pending.


The upsampling correction passed the FACodeC Android POC test suite in run #467 (ID 52266232036). Runs #468 (ID 52266243290) and #469 (ID 52266256456) also completed successfully with the build, dataset audit, Urdu ASR POC and FACodeC POC jobs passing. Run #466 failed because it checked out the intermediate implementation commit before the test expectation was updated to the new direction-specific upsampling path; the subsequent #467 run includes the corrected integration test and passed. Model-inspection and emulator-runtime jobs were skipped in these runs.


### Latest resampling correction verification

GitHub Actions runs #470 (ID 52266273116) and #471 (ID 52266530473) completed successfully after the upstream resampling branch correction and documentation updates. The active Android build, dataset-audit, Urdu ASR POC, and FACodeC Android POC jobs passed. The model-inspection and emulator-runtime jobs were skipped, so these runs add no new model-graph or emulator evidence.

The current Android WAV importer follows the pinned upstream direction-specific rule: identity at 16 kHz, endpoint-inclusive NumPy-style linear interpolation below 16 kHz, and the SciPy-compatible polyphase filter above 16 kHz. Tests cover the current integration branches and multiple deterministic synthetic rate fixtures. The polyphase helper's 16 kHz → 44.1 kHz test is a standalone helper regression, not the upstream FACodeC input path (which only resamples input down to 16 kHz).

### Remaining numerical-parity work

The next parity milestone is not another resampler-only test. It requires a reproducible Python reference runner pinned to the exact adapter and ONNX graph revisions, then deterministic synthetic fixtures for each intermediate tensor: decoded/resampled waveform, full source Mel tensor, source and reference encoder outputs, aligned quantizer inputs, exact VQ IDs, reference timbre embedding, and decoder waveform. Floating-point stages need documented max/RMS tolerances; VQ IDs must match exactly. Until that harness exists and passes, Android-vs-Python model parity remains unproven. No user speech should be used for these synthetic fixtures.


### Upstream source pin recorded

The direction-specific input-resampling rule above was checked against `voiceclonnx/audio.py` at adapter source revision `4c34ef6d84de50037f84e74ebf0709b87eb66186`. The fetched file blob is `2e4a799ff0813648dfb7d3f8997ec9b1e793cce1`. This records the source identity used for the rule; the FACodec ONNX graph pack remains separately pinned to its own Hugging Face revision and hashes.


### Mel alignment guard and regression result (run #478)

The Android alignMel helper now rejects malformed inputs before creating the quantizer tensor: the input must contain exactly 20 bands, each band must have the same non-zero frame count, the requested target frame count must be positive and bounded, and every feature value must be finite. Valid inputs are copied in band-major order; excess frames are truncated per band, and missing frames are padded with the upstream log-floor value ln(1e-5).

The first tests for this helper used two-band fixtures. Once the production guard correctly enforced the model's 20-band contract, those tests failed; this was a fixture defect, not evidence that valid 20-band alignment failed. A later malformed-input test commit also ran against the same two-band fixtures and therefore failed for the same reason. The fixture helper was corrected to generate 20 bands.

GitHub Actions run #478 (workflow ID 52270327656, commit cc575cad7d61) completed successfully. The build, dataset-audit, Urdu ASR Android POC and FACodeC Android POC jobs all passed. The FACodeC unit suite therefore verifies valid band-major alignment, per-band silence padding, per-band truncation, and rejection of null/wrong-band-count/ragged/non-finite/invalid-target inputs. Model-inspection and emulator-runtime jobs were skipped in this run.

Runs #475–#477 failed in the FACodeC unit-test job because the alignment tests still supplied two-band fixtures while the new guard required 20 bands. Those failures are retained in CI history; run #478 is the corrected passing revision. This result validates the Java alignment helper's tested contract only. It does not establish that the padding value or Mel computation is numerically identical to every detail of the pinned Python adapter, nor does it establish end-to-end Android/Python model parity.
