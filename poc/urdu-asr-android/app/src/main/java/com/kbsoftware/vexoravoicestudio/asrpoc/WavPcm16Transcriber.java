package com.kbsoftware.vexoravoicestudio.asrpoc;

import com.k2fsa.sherpa.onnx.OnlineModelConfig;
import com.k2fsa.sherpa.onnx.OnlineRecognizer;
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OnlineStream;
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig;
import com.k2fsa.sherpa.onnx.FeatureConfig;

import java.io.IOException;
import java.io.InputStream;

/** Streaming PCM16 mono WAV reader and sherpa-onnx Urdu transcriber. */
public final class WavPcm16Transcriber {
    private static final int MODEL_SAMPLE_RATE = 16000;
    private static final int FEATURE_DIM = 80;
    private static final int FRAMES_PER_BLOCK = 8192;

    public interface SampleSink {
        void accept(float[] samples, int sampleRate);
    }

    public static final class WavInfo {
        public final int sampleRate;
        public final long frames;
        public final float rms;
        public final float peak;

        WavInfo(int sampleRate, long frames, float rms, float peak) {
            this.sampleRate = sampleRate;
            this.frames = frames;
            this.rms = rms;
            this.peak = peak;
        }

        public boolean isEffectivelySilent() {
            return peak < 0.001f && rms < 0.0001f;
        }

        public double getDurationMs() {
            return frames * 1000.0 / sampleRate;
        }
    }

    public static final class TranscriptionResult {
        public final String transcript;
        public final double audioDurationMs;
        public final long processingDurationMs;
        public final double realTimeFactor;

        TranscriptionResult(String transcript, double audioDurationMs,
                            long processingDurationMs) {
            this.transcript = transcript;
            this.audioDurationMs = audioDurationMs;
            this.processingDurationMs = processingDurationMs;
            this.realTimeFactor = audioDurationMs <= 0.0
                    ? Double.NaN : processingDurationMs / audioDurationMs;
        }
    }

    private WavPcm16Transcriber() {}

    public static OnlineRecognizer createRecognizer(String modelDirectory) {
        OnlineTransducerModelConfig transducer = new OnlineTransducerModelConfig();
        transducer.setEncoder(modelDirectory + "/640ms/encoder.int8.onnx");
        transducer.setDecoder(modelDirectory + "/640ms/decoder.int8.onnx");
        transducer.setJoiner(modelDirectory + "/640ms/joiner-ur.int8.onnx");

        OnlineModelConfig model = new OnlineModelConfig();
        model.setTransducer(transducer);
        model.setTokens(modelDirectory + "/640ms/tokens.txt");
        model.setModelType("zipformer");
        model.setNumThreads(1);
        model.setProvider("cpu");
        model.setDebug(false);

        FeatureConfig features = new FeatureConfig();
        features.setSampleRate(MODEL_SAMPLE_RATE);
        features.setFeatureDim(FEATURE_DIM);
        features.setDither(0.0f);

        OnlineRecognizerConfig config = new OnlineRecognizerConfig();
        config.setFeatConfig(features);
        config.setModelConfig(model);
        config.setDecodingMethod("greedy_search");
        config.setEnableEndpoint(false);

        return new OnlineRecognizer(null, config);
    }

    /**
     * Accepts only RIFF/WAVE PCM format 1, mono, signed 16-bit little-endian.
     * Audio is delivered in bounded blocks with its actual sample rate.
     */
    public static WavInfo readPcm16Wav(InputStream input, SampleSink sink)
            throws IOException {
        if (input == null || sink == null) {
            throw new IllegalArgumentException("Audio input and sample sink are required");
        }

        byte[] riffHeader = new byte[12];
        readFully(input, riffHeader, 0, riffHeader.length);
        if (!ascii(riffHeader, 0, "RIFF") || !ascii(riffHeader, 8, "WAVE")) {
            throw new IOException("Selected file is not a RIFF/WAVE file");
        }

        long riffRemaining = uint32le(riffHeader, 4) - 4L;
        if (riffRemaining < 8L) {
            throw new IOException("Invalid RIFF size");
        }

        int sampleRate = -1;
        int channels = -1;
        int bitsPerSample = -1;
        int audioFormat = -1;
        AudioStats audioStats = null;
        boolean foundData = false;

        while (!foundData) {
            if (riffRemaining < 8L) {
                throw new IOException("WAV RIFF boundary reached before audio data");
            }
            byte[] chunkHeader = new byte[8];
            readFully(input, chunkHeader, 0, chunkHeader.length);
            riffRemaining -= 8L;
            String chunkId = new String(chunkHeader, 0, 4, "US-ASCII");
            long chunkSize = uint32le(chunkHeader, 4);
            long paddedChunkSize = chunkSize + (chunkSize & 1L);
            if (paddedChunkSize > riffRemaining) {
                throw new IOException("WAV chunk exceeds the declared RIFF boundary");
            }

            if ("fmt ".equals(chunkId)) {
                if (chunkSize < 16 || chunkSize > 65536) {
                    throw new IOException("Unsupported WAV format chunk size");
                }
                byte[] format = new byte[16];
                readFully(input, format, 0, format.length);
                audioFormat = uint16le(format, 0);
                channels = uint16le(format, 2);
                sampleRate = (int) uint32le(format, 4);
                int blockAlign = uint16le(format, 12);
                bitsPerSample = uint16le(format, 14);
                skipFully(input, chunkSize - 16 + (chunkSize & 1L));
                riffRemaining -= paddedChunkSize;
                if (audioFormat != 1 || channels != 1 || bitsPerSample != 16
                        || blockAlign != 2 || sampleRate < 8000 || sampleRate > 96000) {
                    throw new IOException(
                            "Only mono PCM16 WAV from 8 kHz to 96 kHz is supported");
                }
            } else if ("data".equals(chunkId)) {
                if (sampleRate <= 0 || channels != 1 || audioFormat != 1
                        || bitsPerSample != 16) {
                    throw new IOException("WAV fmt chunk must precede its data chunk");
                }
                if (chunkSize < 2 || (chunkSize & 1L) != 0L) {
                    throw new IOException("WAV data chunk is empty or has a partial PCM16 sample");
                }
                foundData = true;
                audioStats = feedPcm16(input, chunkSize, sampleRate, sink);
                riffRemaining -= paddedChunkSize;
            } else {
                skipFully(input, paddedChunkSize);
                riffRemaining -= paddedChunkSize;
            }
        }

        if (audioStats == null || audioStats.frames == 0L) {
            throw new IOException("WAV contains no audio samples");
        }
        float rms = (float) Math.sqrt(audioStats.sumSquares / audioStats.frames);
        return new WavInfo(sampleRate, audioStats.frames, rms, audioStats.peak);
    }

    public static String transcribe(InputStream input, OnlineRecognizer recognizer)
            throws IOException {
        return transcribeDetailed(input, recognizer).transcript;
    }

    /** Measures end-to-end WAV reading and decoding time for on-device RTF reporting. */
    public static TranscriptionResult transcribeDetailed(
            InputStream input, OnlineRecognizer recognizer) throws IOException {
        if (input == null || recognizer == null) {
            throw new IllegalArgumentException("Audio input and recognizer are required");
        }

        long startedAt = System.nanoTime();
        OnlineStream stream = recognizer.createStream("");
        try {
            WavInfo info = readPcm16Wav(input,
                    (samples, sampleRate) -> stream.acceptWaveform(samples, sampleRate));

            if (info.isEffectivelySilent()) {
                throw new IOException("Audio is silent or too quiet to transcribe reliably");
            }

            // A short tail of silence gives the streaming decoder right context.
            stream.acceptWaveform(new float[info.sampleRate], info.sampleRate);
            stream.inputFinished();
            while (recognizer.isReady(stream)) {
                recognizer.decode(stream);
            }
            String transcript = recognizer.getResult(stream)
                    .getText().replace("<ur>", "").trim();
            long elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L;
            return new TranscriptionResult(transcript, info.getDurationMs(), elapsedMs);
        } finally {
            stream.release();
        }
    }

    private static final class AudioStats {
        long frames;
        double sumSquares;
        float peak;
    }

    private static AudioStats feedPcm16(InputStream input, long bytesRemaining,
                                        int sampleRate, SampleSink sink) throws IOException {
        byte[] bytes = new byte[FRAMES_PER_BLOCK * 2];
        AudioStats stats = new AudioStats();
        while (bytesRemaining > 0L) {
            int requested = (int) Math.min(bytes.length, bytesRemaining);
            readFully(input, bytes, 0, requested);
            float[] samples = new float[requested / 2];
            for (int i = 0, j = 0; i < requested; i += 2, j++) {
                int value = (bytes[i] & 0xff) | (bytes[i + 1] << 8);
                samples[j] = (short) value / 32768.0f;
                float magnitude = Math.abs(samples[j]);
                stats.peak = Math.max(stats.peak, magnitude);
                stats.sumSquares += (double) samples[j] * samples[j];
            }
            sink.accept(samples, sampleRate);
            stats.frames += samples.length;
            bytesRemaining -= requested;
        }
        return stats;
    }

    private static boolean ascii(byte[] bytes, int offset, String value) {
        for (int i = 0; i < value.length(); i++) {
            if (bytes[offset + i] != (byte) value.charAt(i)) return false;
        }
        return true;
    }

    private static int uint16le(byte[] bytes, int offset) {
        return (bytes[offset] & 0xff) | ((bytes[offset + 1] & 0xff) << 8);
    }

    private static long uint32le(byte[] bytes, int offset) {
        return ((long) bytes[offset] & 0xffL)
                | (((long) bytes[offset + 1] & 0xffL) << 8)
                | (((long) bytes[offset + 2] & 0xffL) << 16)
                | (((long) bytes[offset + 3] & 0xffL) << 24);
    }

    private static int readSome(InputStream input, byte[] buffer, int offset, int length)
            throws IOException {
        int count = input.read(buffer, offset, length);
        if (count != 0) return count;
        int one = input.read();
        if (one < 0) return -1;
        buffer[offset] = (byte) one;
        return 1;
    }

    private static void readFully(InputStream input, byte[] buffer, int offset, int length)
            throws IOException {
        int done = 0;
        while (done < length) {
            int count = readSome(input, buffer, offset + done, length - done);
            if (count < 0) throw new IOException("Unexpected end of WAV data");
            done += count;
        }
    }

    private static void skipFully(InputStream input, long count) throws IOException {
        long remaining = count;
        byte[] discard = new byte[4096];
        while (remaining > 0L) {
            long skipped = input.skip(remaining);
            if (skipped > 0L) {
                remaining -= skipped;
            } else {
                int read = readSome(input, discard, 0,
                        (int) Math.min(discard.length, remaining));
                if (read < 0) throw new IOException("Unexpected end of WAV chunk");
                remaining -= read;
            }
        }
    }
}
