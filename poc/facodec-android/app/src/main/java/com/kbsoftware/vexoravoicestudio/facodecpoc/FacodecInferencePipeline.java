package com.kbsoftware.vexoravoicestudio.facodecpoc;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;
import java.io.File;
import java.io.FileInputStream;
import java.security.MessageDigest;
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
        File enc = required(modelDirectory, "facodec_encoder_q8.onnx", 0);
        File tim = required(modelDirectory, "facodec_timbre_q8.onnx", 1);
        File quant = required(modelDirectory, "facodec_quantize_q8.onnx", 2);
        File dec = required(modelDirectory, "facodec_decoder_q8.onnx", 3);
        environment = OrtEnvironment.getEnvironment();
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

    Conversion convert(float[] source16k, float[] reference16k) throws Exception {
        validateAudio(source16k, "source");
        validateAudio(reference16k, "reference");
        FloatOutput sourceEncoded = runFloatOutput(encoder, "wav",
                tensor(source16k, new long[]{1, 1, source16k.length}));
        FloatOutput referenceEncoded = runFloatOutput(encoder, "wav",
                tensor(reference16k, new long[]{1, 1, reference16k.length}));
        int sourceFrames = checkedFrames(sourceEncoded.shape, "source encoder");
        int referenceFrames = checkedFrames(referenceEncoded.shape, "reference encoder");
        float[] sourceFeatures = sourceEncoded.values;
        float[] referenceFeatures = referenceEncoded.values;
        if (sourceFeatures.length != 256 * sourceFrames
                || referenceFeatures.length != 256 * referenceFrames) {
            throw new IllegalStateException("Encoder output size does not match its actual tensor shape.");
        }

        float[][] mel = FacodecProsodyMel.compute(source16k);
        float[] alignedMel = alignMel(mel, sourceFrames);
        long[] sourceVq = runLong(quantizer, namedInputs(
                "enc_feats", tensor(sourceFeatures, new long[]{1, 256, sourceFrames}),
                "mel_20", tensor(alignedMel, new long[]{1, 20, sourceFrames})));
        float[] speaker = runFloat(timbre, namedInputs("enc_feats",
                tensor(referenceFeatures, new long[]{1, 256, referenceFrames})));
        if (sourceVq.length != 6L * sourceFrames || speaker.length != 256) {
            throw new IllegalStateException("Quantizer or timbre output dimensions are invalid.");
        }
        float[] waveform = runFloatWaveform(decoder, namedInputs(
                "vq_ids", tensor(sourceVq, new long[]{6, 1, sourceFrames}),
                "spk_embs", tensor(speaker, new long[]{1, 256})));
        if (waveform.length == 0) throw new IllegalStateException("Decoder returned an empty waveform.");
        for (float sample : waveform) {
            if (!Float.isFinite(sample)) throw new IllegalStateException("Decoder returned non-finite audio.");
        }
        return new Conversion(waveform, sourceFrames, referenceFrames);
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
            return new FloatOutput(flattenFloat(result.get(0).getValue()), info.getShape());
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
            checkedWaveformSamples(info.getShape());
            return flattenFloat(result.get(0).getValue());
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
            return flattenFloat(result.get(0).getValue());
        } finally {
            closeInputs(inputs);
        }
    }

    private long[] runLong(OrtSession session, Map<String, OnnxTensor> inputs) throws Exception {
        try (OrtSession.Result result = session.run(inputs)) {
            return flattenLong(result.get(0).getValue());
        } finally {
            closeInputs(inputs);
        }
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

    private static OnnxTensor tensor(float[] data, long[] shape) throws Exception {
        return OnnxTensor.createTensor(OrtEnvironment.getEnvironment(), FloatBuffer.wrap(data), shape);
    }

    private static OnnxTensor tensor(long[] data, long[] shape) throws Exception {
        return OnnxTensor.createTensor(OrtEnvironment.getEnvironment(), LongBuffer.wrap(data), shape);
    }

    private static Map<String, OnnxTensor> namedInputs(Object... pairs) {
        Map<String, OnnxTensor> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], (OnnxTensor) pairs[i + 1]);
        return map;
    }

    private static void closeInputs(Map<String, OnnxTensor> inputs) {
        for (OnnxTensor tensor : inputs.values()) if (tensor != null) tensor.close();
    }

    private static float[] alignMel(float[][] mel, int targetFrames) {
        float[] aligned = new float[20 * targetFrames];
        float silence = (float) Math.log(1.0e-5);
        java.util.Arrays.fill(aligned, silence);
        int copyFrames = Math.min(targetFrames, mel[0].length);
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

    private static final long[] PINNED_SIZES = {
            4979562L, 12659511L, 13061686L, 38604746L
    };
    private static final String[] PINNED_SHA256 = {
            "db6c42b9d5e0ad10353ba5a193d7794ba6dfe039c958571ede56c1eb2777a658",
            "7102d36a9621de25a52a46c9b3ec1e7c731429d7140d7de22de8e57d0dcef73f",
            "0db5c5243d08285f4609e623df202936a4bfab04bf1b338ba275b6e49132f8b2",
            "75316291882b9d14653ffc6da4c3f85ad724fe8a71f40f8096b039cdd09bda69"
    };

    private static File required(File directory, String name, int role) throws Exception {
        File file = new File(directory, name);
        if (!file.isFile() || file.length() != PINNED_SIZES[role]) {
            throw new IllegalArgumentException("Missing or wrong-sized pinned model graph: " + name);
        }
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[1024 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte value : digest.digest()) {
            hex.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
        }
        if (!PINNED_SHA256[role].equals(hex.toString())) {
            throw new IllegalArgumentException("Pinned model SHA-256 mismatch: " + name);
        }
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
