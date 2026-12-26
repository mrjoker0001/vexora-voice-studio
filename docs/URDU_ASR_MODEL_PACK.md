# Urdu ASR model-pack import gate

This format is for the Indic-Lekhan-style Urdu Zipformer transducer diagnostic
model only. It is deliberately separate from the voice-conversion model-pack
format: ASR is a QA instrument, not speech-to-speech voice conversion.

## Required assets

- INT8 Zipformer encoder and decoder ONNX graphs
- Urdu-specific joiner (do not use joiner-auto)
- tokens.txt and bpe.model
- 16 kHz mono float audio at inference time

## Manifest and audit

See `examples/urdu-asr-pack/manifest.template.json`. Pin an exact upstream
revision and record exact file sizes and SHA-256 values. Run:

```bash
python tools/urdu_asr_pack_audit.py path/to/manifest.json
```

The audit rejects path traversal, symlink escapes, missing/duplicate roles,
wrong task/language/sample rate, unreviewed license labels and hash/size
mismatches. It streams hashes in bounded 1 MiB chunks.

## Important limitations

A passing audit proves only pack metadata and file integrity. It does not load
ONNX, verify model graph compatibility, prove transcript quality, or establish
performance on Galaxy A17. The model card's published Urdu WER/CER values are
development-set results on IndicVoices, not independent Pakistani Urdu A17
results. Test Pakistani Urdu and Urdu-English code-switching with held-out
consented audio and native-speaker review before using the model for QA.

No model is bundled into the APK by default. No audio is uploaded by this tool.


## Android runtime integration notes

The official sherpa-onnx Java Android guide documents a JitPack Java demo and currently shows the v1.13.5 dependency coordinate. The upstream Java demo source/build files have also moved forward to v2.0.4. Do not mix snippets, native AARs, Java API signatures or model configurations across these versions. Pin one tested release and build a tiny dependency-only APK before adding the ASR UI. Official references:
- https://k2-fsa.github.io/sherpa/onnx/java-api/android.html
- https://github.com/k2-fsa/sherpa-onnx/tree/master/android/SherpaOnnxJavaDemo

The Java demo shown in the official guide is a streaming recognizer, and its sample model is Chinese-English, not Urdu. Indic-Lekhan documents its own 16 kHz, 80-dimensional feature configuration and language-specific Urdu joiner. Confirm the exact Java API's transducer config mapping and 640 ms model graph names before wiring the app. Keep the model in app-private files storage and load it only after explicit user import/download. Do not add the model to APK assets or increase the APK size by ~28 MB by default.

No runtime dependency has been added to the production app yet. The next safe step is a separate Android proof-of-concept with the exact model revision and matching sherpa-onnx version; only after a clean build and actual device inference should the dependency be considered for the main app.
