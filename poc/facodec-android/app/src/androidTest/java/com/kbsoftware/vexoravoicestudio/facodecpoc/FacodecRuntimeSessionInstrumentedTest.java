package com.kbsoftware.vexoravoicestudio.facodecpoc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import ai.onnxruntime.NodeInfo;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Opens the exact pinned Q8 graphs with the Android AAR; session creation only, no inference. */
@RunWith(AndroidJUnit4.class)
public final class FacodecRuntimeSessionInstrumentedTest {
    private static final String[] FILES = {
            "facodec_encoder_q8.onnx",
            "facodec_timbre_q8.onnx",
            "facodec_quantize_q8.onnx",
            "facodec_decoder_q8.onnx"
    };
    private static final int[] ROLES = {
            FacodecGraphContract.ENCODER,
            FacodecGraphContract.TIMBRE,
            FacodecGraphContract.QUANTIZER,
            FacodecGraphContract.DECODER
    };
    private static final String[][] EXPECTED_INPUTS = {
            {"wav"},
            {"enc_feats"},
            {"enc_feats", "mel_20"},
            {"vq_ids", "spk_embs"}
    };

    @Test
    public void allPinnedGraphsCreateAndroidSessionsAndMatchContracts() throws Exception {
        File directory = InstrumentationRegistry.getInstrumentation()
                .getTargetContext().getExternalFilesDir("facodec");
        assertNotNull("External app files directory unavailable", directory);
        OrtEnvironment environment = OrtEnvironment.getEnvironment();
        for (int i = 0; i < FILES.length; i++) {
            File graph = new File(directory, FILES[i]);
            assertTrue("Missing test graph: " + graph, graph.isFile() && graph.length() > 1024);
            try (OrtSession.SessionOptions options = new OrtSession.SessionOptions();
                 OrtSession session = environment.createSession(graph.getAbsolutePath(), options)) {
                assertEquals("Unexpected inputs for " + FILES[i],
                        new HashSet<>(Arrays.asList(EXPECTED_INPUTS[i])), session.getInputInfo().keySet());
                assertEquals("Expected exactly one output for " + FILES[i],
                        1, session.getOutputInfo().size());
                String contractIssue = FacodecGraphContract.validate(
                        ROLES[i], describe(session.getInputInfo()), describe(session.getOutputInfo()));
                assertNull("Adapter contract failed for " + FILES[i] + ": " + contractIssue, contractIssue);
            }
        }
    }

    private static Map<String, FacodecGraphContract.NodeDescriptor> describe(
            Map<String, NodeInfo> nodes) {
        Map<String, FacodecGraphContract.NodeDescriptor> result = new LinkedHashMap<>();
        for (Map.Entry<String, NodeInfo> entry : nodes.entrySet()) {
            NodeInfo node = entry.getValue();
            if (node.getInfo() instanceof TensorInfo) {
                TensorInfo tensor = (TensorInfo) node.getInfo();
                result.put(entry.getKey(), new FacodecGraphContract.NodeDescriptor(
                        entry.getKey(), tensor.type.name(), tensor.getShape(), true));
            } else {
                result.put(entry.getKey(), new FacodecGraphContract.NodeDescriptor(
                        entry.getKey(), node.getInfo().getClass().getSimpleName(),
                        new long[0], false));
            }
        }
        return result;
    }
}
