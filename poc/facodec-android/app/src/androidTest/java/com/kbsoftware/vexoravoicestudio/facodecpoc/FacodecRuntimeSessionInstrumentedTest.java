package com.kbsoftware.vexoravoicestudio.facodecpoc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import ai.onnxruntime.NodeInfo;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;
import android.os.Debug;
import android.os.SystemClock;
import android.util.Log;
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

/** Opens the exact pinned Q8 graphs and runs a synthetic end-to-end inference smoke test with the Android AAR. */
@RunWith(AndroidJUnit4.class)
public final class FacodecRuntimeSessionInstrumentedTest {
    private static final String TAG = "VEXORA_FACODEC_TEST";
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
        File directory = new File(InstrumentationRegistry.getInstrumentation()
                .getTargetContext().getFilesDir(), "facodec");
        assertNotNull("External app files directory unavailable", directory);
        Log.i(TAG, "Session test: begin opening four pinned graphs");
        OrtEnvironment environment = FacodecOrtRuntime.createOfflineEnvironment();
        for (int i = 0; i < FILES.length; i++) {
            File graph = new File(directory, FILES[i]);
            Log.i(TAG, "Session test: opening " + FILES[i] + " bytes=" + graph.length());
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
                Log.i(TAG, "Session test: passed " + FILES[i]);
            }
        }
    }

    @Test
    public void pinnedGraphsRunEndToEndOnSyntheticAudio() throws Exception {
        File directory = new File(InstrumentationRegistry.getInstrumentation()
                .getTargetContext().getFilesDir(), "facodec");
        assertNotNull("External app files directory unavailable", directory);
        Log.i(TAG, "Inference test: creating short synthetic source/reference inputs");
        float[] source = tone(0.25, 220.0, 0.12f);
        float[] reference = tone(0.35, 173.0, 0.12f);
        long pssBeforeKb = Debug.getPss();
        long initStartedMs = SystemClock.elapsedRealtime();
        Log.i(TAG, "Resource snapshot: before sessions pssKb=" + pssBeforeKb);
        Log.i(TAG, "Inference test: creating four ONNX sessions");
        try (FacodecInferencePipeline pipeline = new FacodecInferencePipeline(directory)) {
            long initMs = SystemClock.elapsedRealtime() - initStartedMs;
            long pssAfterInitKb = Debug.getPss();
            Log.i(TAG, "Resource snapshot: sessions ready initMs=" + initMs
                    + " pssKb=" + pssAfterInitKb);
            Log.i(TAG, "Inference test: sessions ready; running conversion");
            long inferenceStartedMs = SystemClock.elapsedRealtime();
            File externalFiles = InstrumentationRegistry.getInstrumentation()
                    .getTargetContext().getExternalFilesDir(null);
            assertNotNull("App-specific external files directory must be available", externalFiles);
            File snapshotDirectory = new File(externalFiles, "facodec-tensor-snapshot");
            deleteRecursively(snapshotDirectory);
            FacodecTensorSnapshotWriter snapshotWriter = new FacodecTensorSnapshotWriter(snapshotDirectory);
            Set<String> observedTensors = new HashSet<>();
            FacodecInferencePipeline.TensorObserver observer = new FacodecInferencePipeline.TensorObserver() {
                @Override public void onTensor(String name, String dtype, long[] shape, float[] values) {
                    assertTrue("Duplicate diagnostic tensor: " + name, observedTensors.add(name));
                    assertEquals("FLOAT", dtype);
                    assertEquals("Tensor shape/value count mismatch: " + name,
                            FacodecInferencePipeline.checkedElementCount(shape), values.length);
                    for (float value : values) assertTrue("Non-finite diagnostic value: " + name, Float.isFinite(value));
                    snapshotWriter.onTensor(name, dtype, shape, values);
                    Log.i(TAG, "Tensor parity capture: " + name + " shape=" + Arrays.toString(shape)
                            + " dtype=" + dtype + " values=" + values.length);
                }
                @Override public void onLongTensor(String name, String dtype, long[] shape, long[] values) {
                    assertTrue("Duplicate diagnostic tensor: " + name, observedTensors.add(name));
                    assertEquals("INT64", dtype);
                    assertEquals("Tensor shape/value count mismatch: " + name,
                            FacodecInferencePipeline.checkedElementCount(shape), values.length);
                    snapshotWriter.onLongTensor(name, dtype, shape, values);
                    Log.i(TAG, "Tensor parity capture: " + name + " shape=" + Arrays.toString(shape)
                            + " dtype=" + dtype + " values=" + values.length);
                }
            };
            FacodecInferencePipeline.Conversion result = pipeline.convert(source, reference, observer);
            long inferenceMs = SystemClock.elapsedRealtime() - inferenceStartedMs;
            Set<String> expectedTensors = new HashSet<>(Arrays.asList(
                    "source_waveform_16k", "reference_waveform_16k", "source_encoder_features",
                    "source_mel_20", "source_mel_aligned", "source_vq_ids",
                    "reference_encoder_features", "reference_speaker_embedding", "decoder_waveform"));
            assertEquals("All Python-reference stages must be observed", expectedTensors, observedTensors);
            assertTrue("Tensor snapshot manifest must exist", new File(snapshotDirectory, "manifest.jsonl").isFile());
            Log.i(TAG, "Tensor parity capture directory: " + snapshotDirectory.getAbsolutePath());
            long pssAfterInferenceKb = Debug.getPss();
            double sumSquares = 0.0;
            float peak = 0.0f;
            for (float sample : result.waveform) {
                sumSquares += sample * sample;
                peak = Math.max(peak, Math.abs(sample));
            }
            double rms = Math.sqrt(sumSquares / result.waveform.length);
            double audioSeconds = (double) result.waveform.length / FacodecInferencePipeline.SAMPLE_RATE;
            double rtf = inferenceMs / (audioSeconds * 1000.0);
            Log.i(TAG, "Resource snapshot: inference complete inferenceMs=" + inferenceMs
                    + " pssKb=" + pssAfterInferenceKb + " outputRms=" + rms
                    + " outputPeak=" + peak + " inferenceRtf=" + rtf);
            Log.i(TAG, "Inference test: conversion returned samples=" + result.waveform.length
                    + " sourceFrames=" + result.sourceFrames + " referenceFrames=" + result.referenceFrames);
            assertTrue("Source encoder frames must be positive", result.sourceFrames > 0);
            assertTrue("Reference encoder frames must be positive", result.referenceFrames > 0);
            assertTrue("Different source/reference durations should produce independent frame counts",
                    result.sourceFrames != result.referenceFrames);
            assertTrue("Decoder output must contain audio samples", result.waveform.length > 1600);
            double energy = 0.0;
            for (float sample : result.waveform) {
                assertTrue("Output must be finite", Float.isFinite(sample));
                energy += sample * sample;
            }
            assertTrue("Decoder output must not be all digital silence", energy > 1.0e-8);
        }
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteRecursively(child);
        }
        if (!file.delete()) throw new IllegalStateException("Could not clear prior tensor snapshot: " + file);
    }

    private static float[] tone(double seconds, double frequency, float amplitude) {
        int count = (int) (seconds * FacodecProsodyMel.SAMPLE_RATE);
        float[] audio = new float[count];
        for (int i = 0; i < count; i++) {
            audio[i] = (float) (amplitude * Math.sin(2.0 * Math.PI * frequency * i
                    / FacodecProsodyMel.SAMPLE_RATE));
        }
        return audio;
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
