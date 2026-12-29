package com.kbsoftware.vexoravoicestudio.facodecpoc;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Bounded PCM16 WAV import, stereo downmix, band-limited resampling to 16 kHz, and PCM16 WAV export. */
final class FacodecWavAudio {
    static final int TARGET_RATE = 16000;
    static final long MAX_INPUT_BYTES = 16L * 1024L * 1024L;
    static final int MAX_AUDIO_DURATION_SECONDS = 60;

    static final class Audio {
        final float[] samples16k;
        final int sourceRate;
        final int sourceChannels;
        Audio(float[] samples16k, int sourceRate, int sourceChannels) {
            this.samples16k = samples16k;
            this.sourceRate = sourceRate;
            this.sourceChannels = sourceChannels;
        }
    }

    private FacodecWavAudio() {}

    static Audio read(InputStream input) throws IOException {
        if (input == null) throw new IllegalArgumentException("No WAV input stream.");
        BoundedWavBuffer bytes = new BoundedWavBuffer();
        byte[] buffer = new byte[32 * 1024];
        long total = 0;
        int count;
        while (true) {
            count = input.read(buffer);
            if (count < 0) break;
            if (count == 0) {
                // InputStream implementations may legally return zero for a non-empty
                // request. Fall back to a single-byte read to guarantee forward progress.
                int single = input.read();
                if (single < 0) break;
                total++;
                if (total > MAX_INPUT_BYTES) {
                    throw new IOException("WAV exceeds the 16 MiB import limit.");
                }
                bytes.write(single);
                continue;
            }
            total += count;
            if (total > MAX_INPUT_BYTES) throw new IOException("WAV exceeds the 16 MiB import limit.");
            bytes.write(buffer, 0, count);
        }
        return decode(bytes.data(), bytes.length());
    }

    /** Exposes the bounded internal buffer so WAV parsing avoids a second full-file copy. */
    private static final class BoundedWavBuffer extends ByteArrayOutputStream {
        byte[] data() { return buf; }
        int length() { return count; }
    }

    static Audio decode(byte[] wav) throws IOException {
        return decode(wav, wav == null ? 0 : wav.length);
    }

    private static Audio decode(byte[] wav, int length) throws IOException {
        if (wav == null || length < 12 || length > wav.length) throw new IOException("WAV file is too short.");
        if (!ascii(wav, 0, "RIFF") || !ascii(wav, 8, "WAVE")) {
            throw new IOException("File is not a RIFF/WAVE container.");
        }
        long riffEndLong = 8L + u32(wav, 4);
        if (riffEndLong < 12 || riffEndLong > length) throw new IOException("RIFF boundary exceeds file length.");
        int riffEnd = (int) riffEndLong;
        int sampleRate = -1, channels = -1, bits = -1, blockAlign = -1, format = -1;
        int dataOffset = -1, dataLength = -1;
        int offset = 12;
        boolean formatSeen = false;
        while (offset + 8 <= riffEnd) {
            long chunkLengthLong = u32(wav, offset + 4);
            long chunkEndLong = offset + 8L + chunkLengthLong;
            long paddedEndLong = chunkEndLong + (chunkLengthLong & 1L);
            if (chunkEndLong > riffEnd || paddedEndLong > riffEnd) {
                throw new IOException("WAV chunk exceeds the declared RIFF boundary.");
            }
            int chunkLength = (int) chunkLengthLong;
            if (ascii(wav, offset, "fmt ")) {
                if (formatSeen) throw new IOException("Multiple WAV fmt chunks are not supported.");
                formatSeen = true;
                if (chunkLength < 16) throw new IOException("WAV fmt chunk is incomplete.");
                format = u16(wav, offset + 8);
                channels = u16(wav, offset + 10);
                long rate = u32(wav, offset + 12);
                if (rate > Integer.MAX_VALUE) throw new IOException("Unsupported sample rate.");
                sampleRate = (int) rate;
                blockAlign = u16(wav, offset + 20);
                bits = u16(wav, offset + 22);
            } else if (ascii(wav, offset, "data")) {
                if (dataOffset != -1) throw new IOException("Multiple WAV data chunks are not supported.");
                dataOffset = offset + 8;
                dataLength = chunkLength;
            }
            offset = (int) paddedEndLong;
        }
        if (offset != riffEnd) throw new IOException("Trailing incomplete RIFF chunk header.");
        if (format != 1) throw new IOException("Only uncompressed integer PCM WAV is supported.");
        if (channels != 1 && channels != 2) throw new IOException("WAV must be mono or stereo.");
        if (bits != 16) throw new IOException("Only 16-bit PCM WAV is supported.");
        if (sampleRate < 8000 || sampleRate > 96000) throw new IOException("WAV sample rate must be 8–96 kHz.");
        if (blockAlign != channels * 2) throw new IOException("Invalid PCM block alignment.");
        if (dataOffset < 0 || dataLength <= 0 || dataLength % blockAlign != 0) {
            throw new IOException("WAV PCM data is missing or incomplete.");
        }
        int frames = dataLength / blockAlign;
        if ((long) frames > (long) sampleRate * MAX_AUDIO_DURATION_SECONDS) {
            throw new IOException("WAV duration exceeds the 60-second lab limit.");
        }
        if (frames < 2) throw new IOException("WAV must contain at least two audio frames.");
        float[] mono = new float[frames];
        int cursor = dataOffset;
        for (int i = 0; i < frames; i++) {
            int left = (short) u16(wav, cursor);
            cursor += 2;
            if (channels == 1) {
                mono[i] = left / 32768.0f;
            } else {
                int right = (short) u16(wav, cursor);
                cursor += 2;
                mono[i] = ((left / 32768.0f) + (right / 32768.0f)) * 0.5f;
            }
        }
        // At the model's native rate, the mono buffer is already the final input; avoid cloning it.
        float[] modelRateSamples;
        if (sampleRate == TARGET_RATE) {
            modelRateSamples = mono;
        } else if (sampleRate > TARGET_RATE) {
            // Upstream voiceclonnx.audio.resample uses scipy.signal.resample_poly only for downsampling.
            modelRateSamples = resamplePolyphase(mono, sampleRate, TARGET_RATE);
        } else {
            // Upstream uses numpy.interp with an endpoint-inclusive linspace for upsampling.
            modelRateSamples = resampleLinear(mono, sampleRate, TARGET_RATE);
        }
        return new Audio(modelRateSamples, sampleRate, channels);
    }

    static byte[] encodePcm16Mono(float[] samples, int sampleRate) throws IOException {
        if (samples == null || samples.length < 1) throw new IllegalArgumentException("No audio samples to export.");
        long dataBytes = (long) samples.length * 2L;
        if (dataBytes > Integer.MAX_VALUE - 44L) throw new IOException("Output WAV is too large.");
        ByteArrayOutputStream output = new ByteArrayOutputStream(44 + (int) dataBytes);
        writePcm16Mono(output, samples, sampleRate);
        return output.toByteArray();
    }

    /** Writes bounded PCM chunks so file export does not allocate a second full-size audio array. */
    static void writePcm16Mono(java.io.OutputStream output, float[] samples, int sampleRate)
            throws IOException {
        if (output == null) throw new IllegalArgumentException("No WAV output stream.");
        if (samples == null || samples.length < 1) throw new IllegalArgumentException("No audio samples to export.");
        if (sampleRate < 8000 || sampleRate > 96000) throw new IllegalArgumentException("Unsupported output sample rate.");
        long dataBytes = (long) samples.length * 2L;
        if (dataBytes > 0x7fffffffL - 36L) throw new IOException("Output WAV is too large.");
        int dataLength = (int) dataBytes;
        byte[] header = new byte[44];
        putAscii(header, 0, "RIFF");
        put32(header, 4, 36L + dataLength);
        putAscii(header, 8, "WAVE");
        putAscii(header, 12, "fmt ");
        put32(header, 16, 16);
        put16(header, 20, 1);
        put16(header, 22, 1);
        put32(header, 24, sampleRate);
        put32(header, 28, (long) sampleRate * 2L);
        put16(header, 32, 2);
        put16(header, 34, 16);
        putAscii(header, 36, "data");
        put32(header, 40, dataLength);
        output.write(header);
        byte[] chunk = new byte[16 * 1024];
        int used = 0;
        for (float sample : samples) {
            if (!Float.isFinite(sample)) throw new IllegalArgumentException("Audio contains non-finite samples.");
            float clipped = Math.max(-1.0f, Math.min(1.0f, sample));
            int value = clipped <= -1.0f ? -32768 : Math.round(clipped * 32767.0f);
            chunk[used++] = (byte) value;
            chunk[used++] = (byte) (value >>> 8);
            if (used == chunk.length) {
                output.write(chunk, 0, used);
                used = 0;
            }
        }
        if (used > 0) output.write(chunk, 0, used);
    }

    /**
     * Windowed-sinc low-pass resampler. The cutoff follows the output Nyquist
     * frequency, preventing high-frequency content from folding into speech.
     * A Blackman window bounds the finite impulse response; edge weights are
     * renormalized to avoid an artificial gain drop at clip boundaries.
     */
    static float[] resampleSinc(float[] input, int inputRate, int outputRate) {
        if (input == null || input.length < 2) throw new IllegalArgumentException("Audio must contain at least two samples.");
        if (inputRate < 1 || outputRate < 1) throw new IllegalArgumentException("Sample rates must be positive.");
        if (inputRate == outputRate) return input.clone();
        long countLong = pythonCompatibleRound((double) input.length * outputRate / inputRate);
        if (countLong < 2 || countLong > Integer.MAX_VALUE) throw new IllegalArgumentException("Resampled audio length is invalid.");
        float[] output = new float[(int) countLong];
        double ratio = (double) inputRate / outputRate;
        double cutoff = 0.94 * Math.min(1.0, (double) outputRate / inputRate);
        int radius = (int) Math.ceil(16.0 / cutoff);
        for (int i = 0; i < output.length; i++) {
            double position = i * ratio;
            int center = (int) Math.floor(position);
            int first = Math.max(0, center - radius + 1);
            int last = Math.min(input.length - 1, center + radius);
            double weighted = 0.0;
            double weightSum = 0.0;
            for (int sample = first; sample <= last; sample++) {
                double distance = position - sample;
                double normalized = distance / radius;
                if (Math.abs(normalized) >= 1.0) continue;
                double window = 0.42 + 0.5 * Math.cos(Math.PI * normalized)
                        + 0.08 * Math.cos(2.0 * Math.PI * normalized);
                double argument = cutoff * distance;
                double sinc = Math.abs(argument) < 1.0e-12
                        ? 1.0 : Math.sin(Math.PI * argument) / (Math.PI * argument);
                double weight = cutoff * sinc * window;
                weighted += input[sample] * weight;
                weightSum += weight;
            }
            output[i] = (float) (Math.abs(weightSum) < 1.0e-12 ? 0.0 : weighted / weightSum);
        }
        return output;
    }


    /**
     * Candidate port of scipy.signal.resample_poly's default constant-padding
     * Kaiser(5.0) FIR path. Kept separate from production import until fixture
     * parity is established on representative signals.
     */
    static float[] resamplePolyphase(float[] input, int inputRate, int outputRate) {
        if (input == null || input.length < 2) throw new IllegalArgumentException("Audio must contain at least two samples.");
        if (inputRate < 1 || outputRate < 1) throw new IllegalArgumentException("Sample rates must be positive.");
        if (inputRate == outputRate) return input.clone();
        int gcd = gcd(inputRate, outputRate);
        int up = outputRate / gcd;
        int down = inputRate / gcd;
        int maxRate = Math.max(up, down);
        int halfLength = 10 * maxRate;
        int filterLength = 2 * halfLength + 1;
        double[] filter = new double[filterLength];
        double denominator = besselI0(5.0);
        double sum = 0.0;
        for (int i = 0; i < filterLength; i++) {
            int offset = i - halfLength;
            double sinc = offset == 0 ? 1.0
                    : Math.sin(Math.PI * offset / maxRate) / (Math.PI * offset / maxRate);
            double position = (double) offset / halfLength;
            double window = besselI0(5.0 * Math.sqrt(Math.max(0.0, 1.0 - position * position)))
                    / denominator;
            filter[i] = sinc / maxRate * window;
            sum += filter[i];
        }
        int prePad = down - (halfLength % down);
        int preRemove = (halfLength + prePad) / down;
        int outputLength = (int) (((long) input.length * up + down - 1) / down);
        int paddedFilterLength = prePad + filterLength;
        float[] output = new float[outputLength];
        for (int out = 0; out < outputLength; out++) {
            long upfirdnIndex = (long) (preRemove + out) * down;
            long firstN = Math.max(0L, ceilDiv(upfirdnIndex - (paddedFilterLength - 1L), up));
            long lastN = Math.min(input.length - 1L, upfirdnIndex / up);
            double accumulator = 0.0;
            for (long n = firstN; n <= lastN; n++) {
                long filterIndex = upfirdnIndex - n * up - prePad;
                if (filterIndex < 0 || filterIndex >= filterLength) continue;
                float coefficient = (float) ((filter[(int) filterIndex] / sum) * up);
                accumulator += input[(int) n] * coefficient;
            }
            output[out] = (float) accumulator;
        }
        return output;
    }

    private static long ceilDiv(long value, long divisor) {
        return -Math.floorDiv(-value, divisor);
    }

    private static int gcd(int a, int b) {
        while (b != 0) {
            int remainder = a % b;
            a = b;
            b = remainder;
        }
        return a;
    }

    private static double besselI0(double value) {
        double sum = 1.0;
        double term = 1.0;
        double quarter = value * value / 4.0;
        for (int k = 1; k < 40; k++) {
            term *= quarter / ((double) k * k);
            sum += term;
            if (term <= sum * 1.0e-16) break;
        }
        return sum;
    }

    /** Python round() uses ties-to-even; Math.rint mirrors that rule for positive lengths. */
    private static long pythonCompatibleRound(double value) {
        return (long) Math.rint(value);
    }

    /** Matches upstream numpy.interp(np.linspace(0, len(input)-1, n_out), ...). */
    static float[] resampleLinear(float[] input, int inputRate, int outputRate) {
        if (input == null || input.length < 2) throw new IllegalArgumentException("Audio must contain at least two samples.");
        if (inputRate < 1 || outputRate < 1) throw new IllegalArgumentException("Sample rates must be positive.");
        if (inputRate == outputRate) return input.clone();
        long countLong = pythonCompatibleRound((double) input.length * outputRate / inputRate);
        if (countLong < 2 || countLong > Integer.MAX_VALUE) throw new IllegalArgumentException("Resampled audio length is invalid.");
        float[] output = new float[(int) countLong];
        double step = output.length == 1 ? 0.0
                : (double) (input.length - 1) / (output.length - 1);
        for (int i = 0; i < output.length; i++) {
            double position = i * step;
            int left = Math.min((int) position, input.length - 1);
            int right = Math.min(left + 1, input.length - 1);
            double fraction = position - left;
            output[i] = (float) (input[left] + (input[right] - input[left]) * fraction);
        }
        return output;
    }

    private static boolean ascii(byte[] data, int offset, String value) {
        if (offset < 0 || offset + value.length() > data.length) return false;
        for (int i = 0; i < value.length(); i++) if (data[offset + i] != (byte) value.charAt(i)) return false;
        return true;
    }
    private static int u16(byte[] data, int offset) {
        return (data[offset] & 255) | ((data[offset + 1] & 255) << 8);
    }
    private static long u32(byte[] data, int offset) {
        return (data[offset] & 255L) | ((data[offset + 1] & 255L) << 8)
                | ((data[offset + 2] & 255L) << 16) | ((data[offset + 3] & 255L) << 24);
    }
    private static void putAscii(byte[] data, int offset, String value) {
        for (int i = 0; i < value.length(); i++) data[offset + i] = (byte) value.charAt(i);
    }
    private static void put16(byte[] data, int offset, int value) {
        data[offset] = (byte) value; data[offset + 1] = (byte) (value >>> 8);
    }
    private static void put32(byte[] data, int offset, long value) {
        data[offset] = (byte) value; data[offset + 1] = (byte) (value >>> 8);
        data[offset + 2] = (byte) (value >>> 16); data[offset + 3] = (byte) (value >>> 24);
    }
}
