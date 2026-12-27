import json
import tempfile
import unittest
from pathlib import Path

from tools.urdu_asr_eval import normalize, score, evaluate


class UrduAsrEvalTests(unittest.TestCase):
    def test_normalization_keeps_urdu_letters_and_removes_marks(self):
        self.assertEqual(normalize("آپ،  کِتابـ!"), "آپ کتاب")

    def test_identical_text_has_zero_error(self):
        self.assertEqual(score("السلام علیکم", "السلام علیکم", "word")["rate"], 0)

    def test_word_substitution_deletion_insertion(self):
        result = score("میں گھر جا رہا ہوں", "میں بازار جا ہوں", "word")
        self.assertEqual(result["substitutions"], 1)
        self.assertEqual(result["deletions"], 1)
        self.assertEqual(result["insertions"], 0)

    def test_all_words_deleted_are_deletions(self):
        result = score("ایک دو تین", "", "word")
        self.assertEqual(result["deletions"], 3)
        self.assertEqual(result["substitutions"], 0)

    def test_character_error_ignores_spaces(self):
        result = score("آپ کیسے ہیں", "آپکیسے ہیں", "char")
        self.assertEqual(result["rate"], 0)

    def test_corpus_aggregation(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "eval.jsonl"
            path.write_text(
                json.dumps({"id": "a", "reference": "سلام دنیا", "hypothesis": "سلام دنیا"}, ensure_ascii=False) + "\n" +
                json.dumps({"id": "b", "reference": "میرا نام علی", "hypothesis": "میرا نام"}, ensure_ascii=False) + "\n",
                encoding="utf-8")
            report = evaluate(path)
            self.assertEqual(report["utterances"], 2)
            self.assertAlmostEqual(report["corpus_wer"]["rate"], 1 / 5)
            self.assertEqual(report["corpus_cer"]["deletions"], 3)

    def test_category_stratified_metrics(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "eval.jsonl"
            path.write_text(
                json.dumps({"id": "a", "category": "pakistani_urdu",
                            "reference": "سلام دنیا", "hypothesis": "سلام دنیا"}, ensure_ascii=False) + "\n" +
                json.dumps({"id": "b", "category": "urdu_english_code_switch",
                            "reference": "میرا نام علی", "hypothesis": "میرا نام"}, ensure_ascii=False) + "\n",
                encoding="utf-8")
            report = evaluate(path)
            self.assertEqual(report["by_category"]["pakistani_urdu"]["utterances"], 1)
            self.assertEqual(report["by_category"]["pakistani_urdu"]["wer"]["rate"], 0)
            self.assertEqual(report["by_category"]["urdu_english_code_switch"]["wer"]["deletions"], 1)
            self.assertEqual(report["per_utterance"][0]["category"], "pakistani_urdu")

    def test_empty_reference_does_not_report_perfect_zero_wer(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "eval.jsonl"
            path.write_text(
                json.dumps({"id": "insert-only", "reference": "", "hypothesis": "سلام"}, ensure_ascii=False) + "\n",
                encoding="utf-8")
            report = evaluate(path)
            self.assertIsNone(report["corpus_wer"]["rate"])
            self.assertEqual(report["corpus_wer"]["insertions"], 1)
            self.assertIsNone(report["per_utterance"][0]["wer"]["rate"])

    def test_non_string_transcript_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "eval.jsonl"
            path.write_text(json.dumps({"reference": 123, "hypothesis": "سلام"}) + "\n", encoding="utf-8")
            with self.assertRaises(ValueError):
                evaluate(path)

    def test_empty_input_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "empty.jsonl"
            path.write_text("", encoding="utf-8")
            with self.assertRaises(ValueError):
                evaluate(path)


if __name__ == "__main__":
    unittest.main()
