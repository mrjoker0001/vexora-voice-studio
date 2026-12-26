# Urdu ASR evaluation harness

This tool scores already-produced ASR transcripts against human-checked reference
transcripts. It does not process or upload audio and does not evaluate voice
conversion quality.

## Input

Create a UTF-8 JSONL file with one record per utterance:

```json
{"id":"sample-001","reference":"السلام علیکم، آپ کیسے ہیں؟","hypothesis":"السلام علیکم آپ کیسے ہیں"}
```

## Run

```bash
python tools/urdu_asr_eval.py path/to/results.jsonl --output report.json
python -m unittest tests.test_urdu_asr_eval -v
```

The report includes corpus and per-utterance word error rate (WER) and character
error rate (CER), with substitution/deletion/insertion counts. Normalization
uses Unicode NFC, removes tatweel and combining marks, strips punctuation,
collapses whitespace, and excludes spaces from CER. It intentionally does not
fold Urdu letter variants (for example ی/ي or ہ/ه); decide any such equivalence
explicitly before comparing systems, and preserve the raw transcripts.

WER/CER are diagnostic only. Human review by native Pakistani Urdu speakers is
required, especially for names, numbers, dialect, code-switching, and meaning.
Keep a held-out test set; do not tune model selection on the final test split.
