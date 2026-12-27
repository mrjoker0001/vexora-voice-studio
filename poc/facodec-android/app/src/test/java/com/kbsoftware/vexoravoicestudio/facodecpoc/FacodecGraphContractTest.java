package com.kbsoftware.vexoravoicestudio.facodecpoc;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Test;

public class FacodecGraphContractTest {
    private static FacodecGraphContract.NodeDescriptor tensor(
            String name, String type, long... shape) {
        return new FacodecGraphContract.NodeDescriptor(name, type, shape, true);
    }

    private static FacodecGraphContract.NodeDescriptor nonTensor(String name) {
        return new FacodecGraphContract.NodeDescriptor(name, "Sequence", new long[0], false);
    }

    private static Map<String, FacodecGraphContract.NodeDescriptor> nodes(
            FacodecGraphContract.NodeDescriptor... values) {
        Map<String, FacodecGraphContract.NodeDescriptor> result = new LinkedHashMap<>();
        for (FacodecGraphContract.NodeDescriptor value : values) result.put(value.name, value);
        return result;
    }

    @Test
    public void acceptsAllFourDocumentedGraphContracts() {
        assertNull(FacodecGraphContract.validate(FacodecGraphContract.ENCODER,
                nodes(tensor("wav", "FLOAT", 1, 1, -1)),
                nodes(tensor("encoded", "FLOAT", 1, 256, -1))));

        assertNull(FacodecGraphContract.validate(FacodecGraphContract.TIMBRE,
                nodes(tensor("enc_feats", "FLOAT", 1, 256, -1)),
                nodes(tensor("speaker", "FLOAT", 1, 256))));

        assertNull(FacodecGraphContract.validate(FacodecGraphContract.QUANTIZER,
                nodes(tensor("enc_feats", "FLOAT", 1, 256, -1),
                        tensor("mel_20", "FLOAT", 1, 20, -1)),
                nodes(tensor("codes", "INT64", 6, 1, -1))));

        assertNull(FacodecGraphContract.validate(FacodecGraphContract.DECODER,
                nodes(tensor("vq_ids", "INT64", 6, 1, -1),
                        tensor("spk_embs", "FLOAT", 1, 256)),
                nodes(tensor("waveform", "FLOAT", 1, 1, -1))));
    }

    @Test
    public void permitsDynamicDimensionsAndStaticSpecializations() {
        assertNull(FacodecGraphContract.validate(FacodecGraphContract.ENCODER,
                nodes(tensor("wav", "FLOAT", 1, 1, 32000)),
                nodes(tensor("encoded", "FLOAT", 1, 256, 160))));
    }

    @Test
    public void acceptsSymbolicBatchAxesFromExportedGraphs() {
        assertNull(FacodecGraphContract.validate(FacodecGraphContract.ENCODER,
                nodes(tensor("wav", "FLOAT", -1, 1, -1)),
                nodes(tensor("encoded", "FLOAT", -1, 256, -1))));
        assertNull(FacodecGraphContract.validate(FacodecGraphContract.QUANTIZER,
                nodes(tensor("enc_feats", "FLOAT", -1, 256, -1),
                        tensor("mel_20", "FLOAT", -1, 20, -1)),
                nodes(tensor("codes", "INT64", 6, -1, -1))));
        assertNull(FacodecGraphContract.validate(FacodecGraphContract.DECODER,
                nodes(tensor("vq_ids", "INT64", 6, -1, -1),
                        tensor("spk_embs", "FLOAT", -1, 256)),
                nodes(tensor("waveform", "FLOAT", -1, 1, -1))));
    }

    @Test
    public void rejectsUnknownDimensionForNonBatchContractAxis() {
        String issue = FacodecGraphContract.validate(FacodecGraphContract.ENCODER,
                nodes(tensor("wav", "FLOAT", -1, -1, -1)),
                nodes(tensor("encoded", "FLOAT", 1, 256, -1)));
        assertNotNull(issue);
        assertTrue(issue.contains("dimension 1"));
    }

    @Test
    public void rejectsMissingAndUnexpectedInputs() {
        String missing = FacodecGraphContract.validate(FacodecGraphContract.QUANTIZER,
                nodes(tensor("enc_feats", "FLOAT", 1, 256, -1)),
                nodes(tensor("codes", "INT64", 6, 1, -1)));
        assertTrue(missing.contains("Expected 2 input(s)"));

        String extra = FacodecGraphContract.validate(FacodecGraphContract.ENCODER,
                nodes(tensor("wav", "FLOAT", 1, 1, -1),
                        tensor("unused", "FLOAT", 1)),
                nodes(tensor("encoded", "FLOAT", 1, 256, -1)));
        assertTrue(extra.contains("Expected 1 input(s)"));
    }

    @Test
    public void rejectsTypeRankAndFixedDimensionMismatches() {
        assertTrue(FacodecGraphContract.validate(FacodecGraphContract.ENCODER,
                nodes(tensor("wav", "DOUBLE", 1, 1, -1)),
                nodes(tensor("encoded", "FLOAT", 1, 256, -1))).contains("type mismatch"));

        assertTrue(FacodecGraphContract.validate(FacodecGraphContract.ENCODER,
                nodes(tensor("wav", "FLOAT", 1, 1)),
                nodes(tensor("encoded", "FLOAT", 1, 256, -1))).contains("rank mismatch"));

        assertTrue(FacodecGraphContract.validate(FacodecGraphContract.ENCODER,
                nodes(tensor("wav", "FLOAT", 1, 2, -1)),
                nodes(tensor("encoded", "FLOAT", 1, 256, -1))).contains("dimension 1"));
    }

    @Test
    public void rejectsWrongOutputAndNonTensorNodes() {
        assertTrue(FacodecGraphContract.validate(FacodecGraphContract.QUANTIZER,
                nodes(tensor("enc_feats", "FLOAT", 1, 256, -1),
                        tensor("mel_20", "FLOAT", 1, 20, -1)),
                nodes(tensor("codes", "FLOAT", 6, 1, -1))).contains("type mismatch"));

        assertTrue(FacodecGraphContract.validate(FacodecGraphContract.ENCODER,
                nodes(nonTensor("wav")),
                nodes(tensor("encoded", "FLOAT", 1, 256, -1))).contains("not a tensor"));
    }

    @Test
    public void requiresExactlyOneOutputAndRejectsUnknownRole() {
        String multiple = FacodecGraphContract.validate(FacodecGraphContract.ENCODER,
                nodes(tensor("wav", "FLOAT", 1, 1, -1)),
                nodes(tensor("a", "FLOAT", 1, 256, -1),
                        tensor("b", "FLOAT", 1, 256, -1)));
        assertTrue(multiple.contains("Expected one output"));

        assertTrue(FacodecGraphContract.validate(99, nodes(), nodes()).contains("Unknown"));
    }

    @Test
    public void rejectsUnknownAndIncorrectFixedOutputDimensions() {
        String unknown = FacodecGraphContract.validate(FacodecGraphContract.TIMBRE,
                nodes(tensor("enc_feats", "FLOAT", 1, 256, -1)),
                nodes(tensor("speaker", "FLOAT", 1, -1)));
        assertNotNull(unknown);
        assertTrue(unknown.contains("dimension 1"));

        String incorrect = FacodecGraphContract.validate(FacodecGraphContract.TIMBRE,
                nodes(tensor("enc_feats", "FLOAT", 1, 256, -1)),
                nodes(tensor("speaker", "FLOAT", 1, 192)));
        assertTrue(incorrect.contains("dimension 1"));
    }

    @Test
    public void rejectsOutputRankMismatch() {
        String issue = FacodecGraphContract.validate(FacodecGraphContract.ENCODER,
                nodes(tensor("wav", "FLOAT", 1, 1, -1)),
                nodes(tensor("encoded", "FLOAT", 1, 256)));
        assertTrue(issue.contains("rank mismatch"));
    }

}
