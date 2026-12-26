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
