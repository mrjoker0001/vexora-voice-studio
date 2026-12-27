import unittest

from tools.facodec_model_fetch import validate_graph


def node(name, dtype, shape):
    return {"name": name, "type": dtype, "shape": list(shape)}


class FacodecDownloadedGraphContractTests(unittest.TestCase):
    def test_accepts_all_four_graph_contracts(self):
        cases = [
            ("content_encoder", [node("wav", "FLOAT", ["batch", 1, None])],
             [node("encoded", "FLOAT", ["batch", 256, None])]),
            ("timbre_encoder", [node("enc_feats", "FLOAT", ["batch", 256, 80])],
             [node("speaker", "FLOAT", ["batch", 256])]),
            ("prosody_quantizer", [
                node("enc_feats", "FLOAT", ["batch", 256, None]),
                node("mel_20", "FLOAT", ["batch", 20, None])],
             [node("codes", "INT64", [6, "batch", None])]),
            ("waveform_decoder", [
                node("vq_ids", "INT64", [6, "batch", None]),
                node("spk_embs", "FLOAT", ["batch", 256])],
             [node("wave", "FLOAT", ["batch", 1, None])]),
        ]
        for role, inputs, outputs in cases:
            with self.subTest(role=role):
                validate_graph(role, inputs, outputs)

    def test_accepts_symbolic_batch_but_keeps_other_axes_fixed(self):
        validate_graph("content_encoder",
            [node("wav", "FLOAT", ["batch", 1, None])],
            [node("encoded", "FLOAT", ["batch", 256, None])])
        with self.assertRaisesRegex(ValueError, "dimension 1"):
            validate_graph("content_encoder",
                [node("wav", "FLOAT", ["batch", "channels", None])],
                [node("encoded", "FLOAT", ["batch", 256, None])])

    def test_rejects_wrong_input_name(self):
        with self.assertRaisesRegex(ValueError, "expected inputs"):
            validate_graph("content_encoder",
                [node("audio", "FLOAT", [1, 1, None])],
                [node("encoded", "FLOAT", [1, 256, None])])

    def test_rejects_wrong_dtype_and_fixed_axis(self):
        with self.assertRaisesRegex(ValueError, "type must be FLOAT"):
            validate_graph("content_encoder",
                [node("wav", "DOUBLE", [1, 1, None])],
                [node("encoded", "FLOAT", [1, 256, None])])
        with self.assertRaisesRegex(ValueError, "dimension 1"):
            validate_graph("content_encoder",
                [node("wav", "FLOAT", [1, 2, None])],
                [node("encoded", "FLOAT", [1, 256, None])])

    def test_rejects_output_mismatch(self):
        with self.assertRaisesRegex(ValueError, "exactly one output"):
            validate_graph("timbre_encoder",
                [node("enc_feats", "FLOAT", [1, 256, None])],
                [node("a", "FLOAT", [1, 256]), node("b", "FLOAT", [1, 256])])
        with self.assertRaisesRegex(ValueError, "output dimension 1"):
            validate_graph("timbre_encoder",
                [node("enc_feats", "FLOAT", [1, 256, None])],
                [node("speaker", "FLOAT", [1, 192])])


if __name__ == "__main__":
    unittest.main()
