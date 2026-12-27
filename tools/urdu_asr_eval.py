#!/usr/bin/env python3
"""Evaluate ASR hypotheses against reference transcripts without changing audio.

Input: UTF-8 JSONL, one object per line with id, reference, hypothesis.
Normalization is deliberately conservative: NFC, remove tatweel/Arabic
combining marks, remove punctuation, and collapse whitespace. Letter variants
are NOT folded together. Reports corpus and per-utterance WER/CER.
"""
import argparse
import json
import unicodedata
from pathlib import Path


def normalize(text):
    text = unicodedata.normalize("NFC", str(text))
    chars = []
    for ch in text:
        if ch == "\u0640" or unicodedata.category(ch) == "Mn":
            continue
        if unicodedata.category(ch).startswith("P"):
            chars.append(" ")
        else:
            chars.append(ch)
    return " ".join("".join(chars).split())


def edit_counts(reference, hypothesis):
    """Return substitutions, deletions, insertions using a memory-bounded DP."""
    prev = [(j, 0, 0, j) for j in range(len(hypothesis) + 1)]
    for i, r in enumerate(reference, 1):
        curr = [(i, 0, i, 0)]
        for j, h in enumerate(hypothesis, 1):
            if r == h:
                curr.append(prev[j - 1])
                continue
            candidates = [
                (prev[j - 1][0] + 1, prev[j - 1][1] + 1, prev[j - 1][2], prev[j - 1][3]),
                (prev[j][0] + 1, prev[j][1], prev[j][2] + 1, prev[j][3]),
                (curr[j - 1][0] + 1, curr[j - 1][1], curr[j - 1][2], curr[j - 1][3] + 1),
            ]
            curr.append(min(candidates, key=lambda x: x[0]))
        prev = curr
    _, subs, dels, ins = prev[-1]
    return subs, dels, ins


def score(reference, hypothesis, unit):
    ref = normalize(reference)
    hyp = normalize(hypothesis)
    if unit == "word":
        ref_units, hyp_units = ref.split(), hyp.split()
    else:
        ref_units, hyp_units = list(ref.replace(" ", "")), list(hyp.replace(" ", ""))
    s, d, i = edit_counts(ref_units, hyp_units)
    n = len(ref_units)
    return {"reference_units": n, "substitutions": s, "deletions": d,
            "insertions": i, "errors": s + d + i,
            "rate": (s + d + i) / n if n else (0.0 if not hyp_units else 1.0)}


def evaluate(path):
    rows = []
    for line_no, line in enumerate(Path(path).read_text(encoding="utf-8").splitlines(), 1):
        if not line.strip():
            continue
        item = json.loads(line)
        if not isinstance(item, dict) or not all(k in item for k in ("reference", "hypothesis")):
            raise ValueError(f"line {line_no}: expected reference and hypothesis fields")
        if not isinstance(item["reference"], str) or not isinstance(item["hypothesis"], str):
            raise ValueError(f"line {line_no}: reference and hypothesis must be strings")
        if "category" in item and not isinstance(item["category"], str):
            raise ValueError(f"line {line_no}: category must be a string")
        category = str(item.get("category", "unspecified")).strip() or "unspecified"
        rows.append({"id": str(item.get("id", line_no)), "category": category,
                     "wer": score(item["reference"], item["hypothesis"], "word"),
                     "cer": score(item["reference"], item["hypothesis"], "char")})
    if not rows:
        raise ValueError("input contains no evaluation rows")
    def aggregate_rows(source_rows, key):
        total = {"reference_units": 0, "substitutions": 0, "deletions": 0, "insertions": 0}
        for row in source_rows:
            for field in total:
                total[field] += row[key][field]
        errors = total["substitutions"] + total["deletions"] + total["insertions"]
        total["errors"] = errors
        n = total["reference_units"]
        # WER/CER are undefined when the reference contains no units.
        # None avoids presenting an insertion-only corpus as a perfect 0% score.
        total["rate"] = errors / n if n else None
        return total

    def aggregate(key):
        return aggregate_rows(rows, key)
    categories = {}
    for category in sorted({row["category"] for row in rows}):
        subset = [row for row in rows if row["category"] == category]
        categories[category] = {
            "utterances": len(subset),
            "wer": aggregate_rows(subset, "wer"),
            "cer": aggregate_rows(subset, "cer"),
        }
    return {"utterances": len(rows), "normalization": "NFC; remove tatweel, combining marks and punctuation; collapse whitespace; CER excludes spaces",
            "corpus_wer": aggregate("wer"), "corpus_cer": aggregate("cer"),
            "by_category": categories, "per_utterance": rows}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jsonl", help="JSONL file with id/reference/hypothesis")
    parser.add_argument("--output", help="optional JSON report path")
    args = parser.parse_args()
    report = evaluate(args.jsonl)
    rendered = json.dumps(report, ensure_ascii=False, indent=2)
    if args.output:
        Path(args.output).write_text(rendered + "\n", encoding="utf-8")
    print(rendered)


if __name__ == "__main__":
    main()
