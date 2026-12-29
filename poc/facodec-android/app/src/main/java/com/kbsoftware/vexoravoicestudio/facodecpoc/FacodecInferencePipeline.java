package com.kbsoftware.vexoravoicestudio.facodecpoc;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;
import java.io.File;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Isolated FACodec V2 CPU inference pipeline.
 * Inputs are caller-provided mono float samples already resampled to 16 kHz.
 * This class does not record, upload, download, or persist audio.
 */
final class FacodecInferencePipeline implements AutoCloseable {
    static final int SAMPLE_RATE = 16000;
    static final int MAX_AUDIO_SAMPLES = SAMPLE_RATE * 60;
    static final int MAX_OUTPUT_SAMPLES = SAMPLE_RATE * 65;
    private final OrtEnvironment environment;
    private final OrtSession encoder;
    private final OrtSession timbre;
    private final OrtSession quantizer;
    private final OrtSession decoder;

    static final class Conversion {
        final float[] waveform;
        final int sourceFrames;
        final int referenceFrames;
        Conversion(float[] waveform, int sourceFrames, int referenceFrames) {
            this.waveform = waveform;
            this.sourceFrames = sourceFrames;
            this.referenceFrames = referenceFrames;
        }
    }

    FacodecInferencePipeline(File modelDirectory) throws Exception {
        if (modelDirectory == null || !modelDirectory.isDirectory()) {
            throw new IllegalArgumentException("FACodec model directory is unavailable.");
        }
        File enc = required(modelDirectory, PinnedFacodecModelIntegrity.FILES[0], 0);
        File tim = required(modelDirectory, PinnedFacodecModelIntegrity.FILES[1], 1);
        File quant = required(modelDirectory, PinnedFacodecModelIntegrity.FILES[2], 2);
        File dec = required(modelDirectory, PinnedFacodecModelIntegrity.FILES[3], 3);
        environment = FacodecOrtRuntime.createOfflineEnvironment();
        OrtSession.SessionOptions options = new OrtSession.SessionOptions();
        options.setIntraOpNumThreads(1);
        options.setInterOpNumThreads(1);
        OrtSession e = null, t = null, q = null, d = null;
        try {
            e = environment.createSession(enc.getAbsolutePath(), options);
            t = environment.createSession(tim.getAbsolutePath(), options);
            q = environment.createSession(quant.getAbsolutePath(), options);
            d = environment.createSession(dec.getAbsolutePath(), options);
            // Validate while sessions are still local so every partially constructed
            // session is closed if any graph contract fails.
            validateSession(e, FacodecGraphContract.ENCODER);
            validateSession(t, FacodecGraphContract.TIMBRE);
            validateSession(q, FacodecGraphContract.QUANTIZER);
            validateSession(d, FacodecGraphContract.DECODER);
        } catch (Exception error) {
            closeQuietly(d); closeQuietly(q); closeQuietly(t); closeQuietly(e);
            throw error;
        } finally {
            options.close();
        }
        encoder = e; timbre = t; quantizer = q; decoder = d;
    }

    interface TensorObserver {
        /** Receives a defensive copy of a named intermediate tensor; implementations must not retain personal audio. */
        void onTensor(String name, String dtype, long[] shape, float[] values);
        /** Receives a defensive copy of an INT64 intermediate tensor. */
        void onLongTensor(String name, String dtype, long[] shape, long[] values);
    }

    /** Avoid allocating diagnostic tensor copies during ordinary user conversions. */
    private static void observeFloat(TensorObserver observer, String name, long[] shape, float[] values) {
        if (observer == NO_OBSERVER) return;
        observer.onTensor(name, "FLOAT", shape.clone(), values.clone());
    }

    private static void observeLong(TensorObserver observer, String name, long[] shape, long[] values) {
        if (observer == NO_OBSERVER) return;
        observer.onLongTensor(name, "INT64", shape.clone(), values.clone());
    }

    private static final TensorObserver NO_OBSERVER = new TensorObserver() {
        @Override public void onTensor(String name, String dtype, long[] shape, float[] values) {}
        @Override public void onLongTensor(String name, String dtype, long[] shape, long[] values) {}
    };

    Conversion convert(float[] source16k, float[] reference16k) throws Exception {
        return convert(source16k, reference16k, NO_OBSERVER);
    }

    Conversion convert(float[] source16k, float[] reference16k, TensorObserver observer) throws Exception {
        if (observer == null) throw new IllegalArgumentException("Tensor observer is required.");
        validateAudio(source16k, "source");
        validateAudio(reference16k, "reference");
        observeFloat(observer, "source_waveform_16k", new long[]{source16k.length}, source16k);
        observeFloat(observer, "reference_waveform_16k", new long[]{reference16k.length}, reference16k);
        SourceCodes sourceCodes = encodeAndQuantizeSource(source16k, observer);
        SpeakerEmbedding referenceSpeaker = extractReferenceSpeaker(reference16k, observer);
        int sourceFrames = sourceCodes.frames;
        int referenceFrames = referenceSpeaker.frames;
        long[] sourceVq = sourceCodes.codes;
        float[] speaker = referenceSpeaker.embedding;
        if (sourceVq.length != 6L * sourceFrames || speaker.length != 256) {
            throw new IllegalStateException("Quantizer or timbre output dimensions are invalid.");
        }
        float[] waveform = runFloatWaveform(decoder, decoderInputs(sourceVq, sourceFrames, speaker));
        if (waveform.length == 0) throw new IllegalStateException("Decoder returned an empty waveform.");
        observeFloat(observer, "decoder_waveform", new long[]{1, 1, waveform.length}, waveform);
        for (float sample : waveform) {
            if (!Float.isFinite(sample)) throw new IllegalStateException("Decoder returned non-finite audio.");
        }
        return new Conversion(waveform, sourceFrames, referenceFrames);
    }

    private static final class SourceCodes {
        final long[] codes;
        final int frames;
        SourceCodes(long[] codes, int frames) { this.codes = codes; this.frames = frames; }
    }

    private static final class SpeakerEmbedding {
        final float[] embedding;
        final int frames;
        SpeakerEmbedding(float[] embedding, int frames) {
            this.embedding = embedding;
            this.frames = frames;
        }
    }

    /**
     * Keep source encoder features and mel tensors scoped to this stage. Returning
     * only the compact VQ codes avoids retaining source and reference encoder
     * feature arrays at the same time during conversion.
     */
    private SourceCodes encodeAndQuantizeSource(float[] source16k, TensorObserver observer) throws Exception {
        FloatOutput encoded = runFloatOutput(encoder, "wav",
                tensor(source16k, new long[]{1, 1, source16k.length}));
        int frames = checkedFrames(encoded.shape, "source encoder");
        observeFloat(observer, "source_encoder_features", encoded.shape, encoded.values);
        if (encoded.values.length != 256 * frames) {
            throw new IllegalStateException("Source encoder output size does not match its actual tensor shape.");
        }
        float[][] mel = FacodecProsodyMel.compute(source16k);
        if (observer != NO_OBSERVER) {
            observeFloat(observer, "source_mel_20", new long[]{1, 20, mel[0].length}, flattenMel(mel));
        }
        float[] alignedMel = alignMel(mel, frames);
        observeFloat(observer, "source_mel_aligned", new long[]{1, 20, frames}, alignedMel);
        LongOutput quantized = runLongOutput(quantizer, quantizerInputs(
                encoded.values, alignedMel, frames));
        long[] codeShape = quantized.shape;
        if (codeShape.length != 3 || codeShape[0] != 6 || codeShape[1] != 1
                || codeShape[2] != frames || quantized.values.length != 6L * frames) {
            throw new IllegalStateException("Source quantizer returned unexpected shape "
                    + java.util.Arrays.toString(codeShape));
        }
        observeLong(observer, "source_vq_ids", quantized.shape, quantized.values);
        return new SourceCodes(quantized.values, frames);
    }

    /** Extract only the reference speaker embedding; do not retain its encoder features. */
    private SpeakerEmbedding extractReferenceSpeaker(float[] reference16k, TensorObserver observer) throws Exception {
        FloatOutput encoded = runFloatOutput(encoder, "wav",
                tensor(reference16k, new long[]{1, 1, reference16k.length}));
        int frames = checkedFrames(encoded.shape, "reference encoder");
        observeFloat(observer, "reference_encoder_features", encoded.shape, encoded.values);
        if (encoded.values.length != 256 * frames) {
            throw new IllegalStateException("Reference encoder output size does not match its actual tensor shape.");
        }
        float[] embedding = runFloat(timbre, Collections.singletonMap("enc_feats",
                tensor(encoded.values, new long[]{1, 256, frames})));
        if (embedding.length != 256) {
            throw new IllegalStateException("Reference timbre embedding dimensions are invalid.");
        }
        observeFloat(observer, "reference_speaker_embedding", new long[]{1, 256}, embedding);
        return new SpeakerEmbedding(embedding, frames);
    }

    private static final class FloatOutput {
        final float[] values;
        final long[] shape;
        FloatOutput(float[] values, long[] shape) { this.values = values; this.shape = shape; }
    }

    private FloatOutput runFloatOutput(OrtSession session, String inputName, OnnxTensor input) throws Exception {
        Map<String, OnnxTensor> inputs = Collections.singletonMap(inputName, input);
        try (OrtSession.Result result = session.run(inputs)) {
            TensorInfo info = (TensorInfo) result.get(0).getInfo();
            long[] shape = info.getShape();
            float[] values = flattenFloat(result.get(0).getValue());
            if (values.length != checkedElementCount(shape)) {
                throw new IllegalStateException("Float tensor data length does not match its declared shape.");
            }
            for (float value : values) {
                if (!Float.isFinite(value)) {
                    throw new IllegalStateException("Encoder returned a non-finite feature value.");
                }
            }
            return new FloatOutput(values, shape);
        } finally {
            input.close();
        }
    }

    private static int checkedFrames(long[] shape, String label) {
        if (shape.length != 3 || shape[0] != 1 || shape[1] != 256 || shape[2] < 1
                || shape[2] > Integer.MAX_VALUE) {
            throw new IllegalStateException(label + " returned unexpected shape " + java.util.Arrays.toString(shape));
        }
        return (int) shape[2];
    }

    private float[] runFloatWaveform(OrtSession session, Map<String, OnnxTensor> inputs) throws Exception {
        try (OrtSession.Result result = session.run(inputs)) {
            TensorInfo info = (TensorInfo) result.get(0).getInfo();
            int expectedSamples = checkedWaveformSamples(info.getShape());
            float[] values = flattenFloat(result.get(0).getValue());
            if (values.length != expectedSamples) {
                throw new IllegalStateException("Decoder waveform data length does not match tensor shape.");
            }
            return values;
        } finally {
            closeInputs(inputs);
        }
    }

    static int checkedWaveformSamples(long[] shape) {
        if (shape == null || shape.length != 3 || shape[0] != 1 || shape[1] != 1
                || shape[2] < 1 || shape[2] > MAX_OUTPUT_SAMPLES) {
            throw new IllegalStateException("Decoder returned an unexpected or oversized waveform shape.");
        }
        return (int) shape[2];
    }

    private float[] runFloat(OrtSession session, Map<String, OnnxTensor> inputs) throws Exception {
        try (OrtSession.Result result = session.run(inputs)) {
            TensorInfo info = (TensorInfo) result.get(0).getInfo();
            float[] values = flattenFloat(result.get(0).getValue());
            if (values.length != checkedElementCount(info.getShape())) {
                throw new IllegalStateException("Float tensor data length does not match its declared shape.");
            }
            for (float value : values) {
                if (!Float.isFinite(value)) {
                    throw new IllegalStateException("Model returned a non-finite float tensor value.");
                }
            }
            return values;
        } finally {
            closeInputs(inputs);
        }
    }

    private static final class LongOutput {
        final long[] values;
        final long[] shape;
        LongOutput(long[] values, long[] shape) {
            this.values = values;
            this.shape = shape;
        }
    }

    private LongOutput runLongOutput(OrtSession session, Map<String, OnnxTensor> inputs) throws Exception {
        try (OrtSession.Result result = session.run(inputs)) {
            TensorInfo info = (TensorInfo) result.get(0).getInfo();
            long[] values = flattenLong(result.get(0).getValue());
            long[] shape = info.getShape();
            if (values.length != checkedElementCount(shape)) {
                throw new IllegalStateException("INT64 tensor data length does not match its declared shape.");
            }
            return new LongOutput(values, shape);
        } finally {
            closeInputs(inputs);
        }
    }

    static long checkedElementCount(long[] shape) {
        if (shape == null || shape.length == 0) {
            throw new IllegalStateException("Model returned a scalar or missing tensor shape.");
        }
        long count = 1;
        for (long dimension : shape) {
            if (dimension < 1 || count > Long.MAX_VALUE / dimension) {
                throw new IllegalStateException("Model returned an invalid or oversized tensor shape.");
            }
            count *= dimension;
        }
        if (count > Integer.MAX_VALUE) {
            throw new IllegalStateException("Model tensor exceeds the supported Java array size.");
        }
        return count;
    }

    private static float[] flattenFloat(Object value) {
        if (value instanceof float[][][]) {
            float[][][] a = (float[][][]) value;
            int n = 0; for (float[][] x : a) for (float[] y : x) n += y.length;
            float[] out = new float[n]; int p = 0;
            for (float[][] x : a) for (float[] y : x) { System.arraycopy(y, 0, out, p, y.length); p += y.length; }
            return out;
        }
        if (value instanceof float[][]) {
            float[][] a = (float[][]) value; int n = 0;
            for (float[] x : a) n += x.length;
            float[] out = new float[n]; int p = 0;
            for (float[] x : a) { System.arraycopy(x, 0, out, p, x.length); p += x.length; }
            return out;
        }
        throw new IllegalStateException("Expected float tensor output, got " + value.getClass().getName());
    }

    private static long[] flattenLong(Object value) {
        if (!(value instanceof long[][][])) {
            throw new IllegalStateException("Expected INT64 rank-3 quantizer output.");
        }
        long[][][] a = (long[][][]) value; int n = 0;
        for (long[][] x : a) for (long[] y : x) n += y.length;
        long[] out = new long[n]; int p = 0;
        for (long[][] x : a) for (long[] y : x) { System.arraycopy(y, 0, out, p, y.length); p += y.length; }
        return out;
    }

    private OnnxTensor tensor(float[] data, long[] shape) throws Exception {
        return OnnxTensor.createTensor(environment, FloatBuffer.wrap(data), shape);
    }

    private OnnxTensor tensor(long[] data, long[] shape) throws Exception {
        return OnnxTensor.createTensor(environment, LongBuffer.wrap(data), shape);
    }

    /** Build multi-input maps transactionally so a later tensor allocation cannot leak earlier tensors. */
    private Map<String, OnnxTensor> quantizerInputs(
            float[] encoded, float[] mel, int frames) throws Exception {
        Map<String, OnnxTensor> inputs = new LinkedHashMap<>();
        try {
            inputs.put("enc_feats", tensor(encoded, new long[]{1, 256, frames}));
            inputs.put("mel_20", tensor(mel, new long[]{1, 20, frames}));
            return inputs;
        } catch (Exception | Error error) {
            closeInputs(inputs);
            throw error;
        }
    }

    /** Build decoder inputs with the same all-or-cleaned-up ownership rule. */
    private Map<String, OnnxTensor> decoderInputs(
            long[] codes, int frames, float[] speaker) throws Exception {
        Map<String, OnnxTensor> inputs = new LinkedHashMap<>();
        try {
            inputs.put("vq_ids", tensor(codes, new long[]{6, 1, frames}));
            inputs.put("spk_embs", tensor(speaker, new long[]{1, 256}));
            return inputs;
        } catch (Exception | Error error) {
            closeInputs(inputs);
            throw error;
        }
    }

    /** Attempt every close even if one native tensor cleanup itself fails. */
    private static void closeInputs(Map<String, OnnxTensor> inputs) {
        for (OnnxTensor tensor : inputs.values()) {
            if (tensor == null) continue;
            try {
                tensor.close();
            } catch (Throwable ignored) {
                // Continue releasing the remaining native tensors.
            }
        }
    }

    private static float[] flattenMel(float[][] mel) {
        int frames = mel[0].length;
        float[] values = new float[20 * frames];
        for (int band = 0; band < 20; band++) {
            System.arraycopy(mel[band], 0, values, band * frames, frames);
        }
        return values;
    }

    static float[] alignMel(float[][] mel, int targetFrames) {
        if (mel == null || mel.length != 20 || targetFrames < 1
                || targetFrames > MAX_AUDIO_SAMPLES / 200 + 2) {
            throw new IllegalArgumentException("FACodec mel tensor must contain 20 bands and a bounded positive frame count.");
        }
        if (mel[0] == null || mel[0].length < 1) {
            throw new IllegalArgumentException("FACodec mel tensor must contain at least one frame.");
        }
        int inputFrames = mel[0].length;
        for (int band = 0; band < mel.length; band++) {
            if (mel[band] == null || mel[band].length != inputFrames) {
                throw new IllegalArgumentException("FACodec mel bands must have equal frame counts.");
            }
            for (float value : mel[band]) {
                if (!Float.isFinite(value)) {
                    throw new IllegalArgumentException("FACodec mel tensor contains a non-finite value.");
                }
            }
        }
        float[] aligned = new float[20 * targetFrames];
        float silence = (float) Math.log(1.0e-5);
        java.util.Arrays.fill(aligned, silence);
        int copyFrames = Math.min(targetFrames, inputFrames);
        for (int band = 0; band < 20; band++) {
            System.arraycopy(mel[band], 0, aligned, band * targetFrames, copyFrames);
        }
        return aligned;
    }

    static void validateAudio(float[] audio, String label) {
        if (audio == null || audio.length < SAMPLE_RATE / 10) {
            throw new IllegalArgumentException(label + " audio must contain at least 0.1 seconds at 16 kHz.");
        }
        if (audio.length > MAX_AUDIO_SAMPLES) {
            throw new IllegalArgumentException(label + " audio exceeds the 60-second inference limit.");
        }
        double energy = 0.0;
        float peak = 0.0f;
        for (float sample : audio) {
            if (!Float.isFinite(sample) || Math.abs(sample) > 1.5f) {
                throw new IllegalArgumentException(label + " audio contains invalid or out-of-range samples.");
            }
            float magnitude = Math.abs(sample);
            if (magnitude > peak) peak = magnitude;
            energy += (double) sample * sample;
        }
        double rms = Math.sqrt(energy / audio.length);
        if (peak < 1.0e-4f || rms < 1.0e-5) {
            throw new IllegalArgumentException(label + " audio is silent or too quiet for conversion.");
        }
    }

    private static File required(File directory, String name, int role) throws Exception {
        File file = new File(directory, name);
        PinnedFacodecModelIntegrity.verify(file, role);
        return file;
    }

    private static void validateSession(OrtSession session, int role) throws Exception {
        Map<String, FacodecGraphContract.NodeDescriptor> inputs = new LinkedHashMap<>();
        Map<String, FacodecGraphContract.NodeDescriptor> outputs = new LinkedHashMap<>();
        describe(session.getInputInfo(), inputs);
        describe(session.getOutputInfo(), outputs);
        String issue = FacodecGraphContract.validate(role, inputs, outputs);
        if (issue != null) throw new IllegalStateException("FACodec graph contract failed: " + issue);
    }

    private static void describe(Map<String, ai.onnxruntime.NodeInfo> nodes,
                                 Map<String, FacodecGraphContract.NodeDescriptor> target) {
        for (Map.Entry<String, ai.onnxruntime.NodeInfo> entry : nodes.entrySet()) {
            ai.onnxruntime.NodeInfo node = entry.getValue();
            if (node.getInfo() instanceof TensorInfo) {
                TensorInfo info = (TensorInfo) node.getInfo();
                target.put(entry.getKey(), new FacodecGraphContract.NodeDescriptor(
                        entry.getKey(), info.type.name(), info.getShape(), true));
            } else {
                target.put(entry.getKey(), new FacodecGraphContract.NodeDescriptor(
                        entry.getKey(), node.getInfo().getClass().getSimpleName(), new long[0], false));
            }
        }
    }

    private static void closeQuietly(OrtSession session) {
        if (session != null) try { session.close(); } catch (Exception ignored) {}
    }

    @Override public void close() {
        closeQuietly(decoder); closeQuietly(quantizer); closeQuietly(timbre); closeQuietly(encoder);
    }
}
