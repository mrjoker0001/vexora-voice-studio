# Indic-Lekhan 640 ms INT8 snapshot fingerprint

Resolved from the public Hugging Face repository on 2026-12-27 using the
repository metadata API, then independently downloaded from the immutable
revision and SHA-256 hashed in GitHub Actions.

- Repository: https://huggingface.co/Henil1/indic-lekhan
- Requested revision: `main`
- Resolved immutable commit: `d13a34654cf84f5db266d3e36737f9f22e1183f4`
- Selected configuration: 640 ms INT8, Urdu-specific joiner, 16 kHz mono,
  80-dimensional features.
- Model card license: CC BY 4.0.
- Training data named by the model card: AI4Bharat IndicVoices, Kathbath and
  Shrutilipi. Their individual dataset cards must remain in the attribution
  notice; this report is not a substitute for reviewing each card.

## Exact files

| Role | Snapshot path | Exact bytes | SHA-256 |
|---|---|---:|---|
| Encoder | `640ms/encoder.int8.onnx` | 26,600,262 | `ff41c9251933ae3623b014ce42b502b9ade32d7646330286bdf3992d6aee85b9` |
| Decoder | `640ms/decoder.int8.onnx` | 1,052,689 | `ffd6830adb9da04c91dfea514a8a5b546ee55dd3b0d61e82cb61ed1966db4100` |
| Urdu joiner | `640ms/joiner-ur.int8.onnx` | 781,479 | `efa060b0ab8e8bdef184584445931b39d6f8a22b20d3796950a18dd655da9711` |
| Tokens | `640ms/tokens.txt` | 20,578 | `7b954984d94ed30f54a41e1f24e397f97c81d77bf0436f1102b05fe2d5605c67` |
| BPE | `bpe.model` | 266,347 | `d5eed0cf4ddfbd8afa7a435b6c9e575df6810efdd6569b17b62f0920803a540b` |

The sizes and hashes above were computed from the bytes downloaded by the
workflow; they are not rounded browser estimates. The updated
`examples/urdu-asr-pack/manifest.template.json` records this exact revision
and these five fingerprints. Note the tokens file is under `640ms/`, not at
the repository root.

## Automation evidence

Workflow: https://github.com/mrjoker0001/vexora-voice-studio/actions/runs/52004413141

The workflow downloads the five files into the temporary runner directory,
writes the JSON fingerprint report, and uploads **only the small report** as
an artifact. Model weights are not committed to the Git repository, bundled
into the APK, or sent to the user's phone.

## What this does and does not prove

It proves that an immutable model snapshot was resolved and that the exact
downloaded bytes were fingerprinted. It does not prove model-pack import,
ONNX graph compatibility, transcription accuracy on Pakistani Urdu, or
Galaxy A17 performance. The model is ASR-only and is not a voice-conversion
engine. Keep `device_validation: not_tested` until a real device test has
been completed.
