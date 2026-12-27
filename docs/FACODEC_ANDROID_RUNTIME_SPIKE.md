# FACodec Android runtime spike

Updated: 2026-12-27

## Scope

This is a separate Android feasibility app at `poc/facodec-android/`. It does not alter the production app or the existing Urdu ASR POC.

- Android Java 17, min SDK 29, compile/target SDK 35.
- Uses the official Microsoft Android ONNX Runtime AAR, pinned to `com.microsoft.onnxruntime:onnxruntime-android:1.32.0`.
- The app starts the native runtime and reports its version.
- A user can select one local ONNX file through Android's document picker. The file is staged temporarily in app cache, opened as an ONNX session, and its input/output node names, tensor types and shapes are displayed.
- Temporary staged model files are deleted after inspection.
- No model is downloaded, no network permission is declared, and no audio is recorded, uploaded or converted.
- The selected graph is inspected individually; the four-graph conversion pipeline is not implemented.

## Why this first step

The FACodec adapter documents four graph contracts, but these declarations must be checked against the actual pinned ONNX files. This spike establishes whether the Android ONNX Runtime package loads and can parse a selected graph on a supported device. CI additionally checks that the APK contains the ARM64 runtime libraries.

The official ONNX Runtime Java documentation describes session creation and inspection through `getInputInfo()` / `getOutputInfo()`; Microsoft publishes Java artifacts through Maven Central. See:
- https://onnxruntime.ai/docs/get-started/with-java.html
- https://central.sonatype.com/artifact/com.microsoft.onnxruntime/onnxruntime-android

## Current limits

The first downloaded encoder graph declares a symbolic `batch` dimension instead of a static `1`. The Python and Android contract validators now permit symbolic batch axes only and continue enforcing all fixed channel, feature and codebook dimensions.


- CI compilation and APK ABI inspection are not physical-device runtime proof.
- No FACodec weights are included or downloaded by this POC.
- The adapter-contract validator is now extracted into a pure Java class and covered by 9 JUnit test methods for all four roles, dynamic dimensions, fixed-axis enforcement on inputs and outputs, missing/extra inputs, type/rank mismatches, non-tensor nodes and output-count failures. CI runs these tests. Actual pinned graph metadata still must be checked on real model files.
- No preprocessing, mel feature extraction, quantizer tensor handling, decoder inference, WAV output or source/reference alignment is implemented.
- No Urdu word-preservation, voice similarity, naturalness, latency, RAM, thermal or battery result exists.
- Production app remains unchanged.

## Next engineering gates

1. Obtain the exact four Q8 graph files from the pinned immutable model revision; record exact byte counts and SHA-256 hashes from the downloaded file contents, never from approximate model-card sizes or Git LFS pointer hashes.
2. Run the Android graph inspector against each exact pinned graph and compare its real input/output metadata with the adapter contract; reject mismatches and reconcile the contract before proceeding.
3. Reproduce the upstream audio preprocessing and compare intermediate tensors against a pinned upstream reference fixture, including mel alignment and quantizer inputs.
4. Implement one offline source-plus-reference conversion pass only after graph and preprocessing parity pass.
5. Validate output WAV integrity and listening quality, then measure memory, latency, thermal behavior and battery impact on the Galaxy A17; do not infer device results from CI.

## Opt-in exact-model inspection

The repository now includes `tools/facodec_model_fetch.py`. It downloads only the four allowlisted Q8 ONNX files from the immutable revision above, checks the final HTTPS download host, enforces an 80 MiB per-file limit, computes SHA-256 from the downloaded bytes, parses actual graph metadata and operator inventories from ONNX protobufs, and fills a local model-pack manifest. It runs the existing local model-pack integrity audit afterward. Metadata parsing does not execute the graph or prove that ONNX Runtime has kernels for every operator.

The acquisition is deliberately excluded from ordinary push CI. It can be run manually from GitHub Actions → Android Build → Run workflow by enabling `inspect_facodec_models`; the repository also has a one-time, commit-message-gated run to validate this acquisition path. The job uploads the model pack and graph report as a short-lived seven-day artifact; it does not commit model weights. The inspection executes no audio inference and is not Android-device validation. An initial CPU ONNX Runtime session attempt failed on a `ConvInteger(10)` node with `NOT_IMPLEMENTED`; the inspector was changed to metadata-only ONNX parsing so graph contracts can be verified independently. This runtime-kernel failure remains an explicit compatibility risk to investigate before Android inference.

## Safety and privacy

Use an original fictional target voice or a voice whose owner has explicitly authorized synthetic reproduction and the intended use. This spike only inspects model files and does not clone or generate any voice.
