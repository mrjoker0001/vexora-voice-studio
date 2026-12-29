package com.kbsoftware.vexoravoicestudio.facodecpoc;

import java.io.ByteArrayOutputStream;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.io.ByteArrayInputStream;
import org.junit.Test;

public final class FacodecWavAudioTest {
    @Test
    public void readsMono44100AndResamplesToSixteenKhz() throws Exception {
        float[] source = new float[4410];
        for (int i = 0; i < source.length; i++) {
            source[i] = (float) (0.25 * Math.sin(2.0 * Math.PI * 440.0 * i / 44100.0));
        }
        FacodecWavAudio.Audio decoded = FacodecWavAudio.decode(
                FacodecWavAudio.encodePcm16Mono(source, 44100));
        assertEquals(44100, decoded.sourceRate);
        assertEquals(1, decoded.sourceChannels);
        assertEquals(1600, decoded.samples16k.length);
        assertTrue(maxAbs(decoded.samples16k) > 0.20f);
    }

    @Test
    public void wavDecodeUsesPinnedPolyphaseResamplerFor44100Input() throws Exception {
        float[] source = tone(44100, 317.0, 4410);
        byte[] wav = FacodecWavAudio.encodePcm16Mono(source, 44100);
        float[] pcmDecoded = new float[source.length];
        for (int i = 0; i < pcmDecoded.length; i++) {
            int offset = 44 + i * 2;
            int sample = (short) ((wav[offset] & 255) | ((wav[offset + 1] & 255) << 8));
            pcmDecoded[i] = sample / 32768.0f;
        }
        float[] expected = FacodecWavAudio.resamplePolyphase(pcmDecoded, 44100, 16000);
        FacodecWavAudio.Audio decoded = FacodecWavAudio.decode(wav);
        assertEquals(expected.length, decoded.samples16k.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals("Polyphase WAV import sample " + i, expected[i],
                    decoded.samples16k[i], 0.0f);
        }
    }

    @Test
    public void readsWavFromInputStreamWithoutChangingDecodedSamples() throws Exception {
        byte[] wav = FacodecWavAudio.encodePcm16Mono(tone(44100, 440.0, 4410), 44100);
        FacodecWavAudio.Audio expected = FacodecWavAudio.decode(wav);
        FacodecWavAudio.Audio actual = FacodecWavAudio.read(new ByteArrayInputStream(wav));
        assertEquals(expected.samples16k.length, actual.samples16k.length);
        for (int i = 0; i < expected.samples16k.length; i++) {
            assertEquals(expected.samples16k[i], actual.samples16k[i], 0.0f);
        }
    }

    @Test
    public void inputStreamZeroLengthReadStillMakesProgress() throws Exception {
        byte[] wav = FacodecWavAudio.encodePcm16Mono(tone(16000, 440.0, 1600), 16000);
        InputStream unusual = new InputStream() {
            private final ByteArrayInputStream delegate = new ByteArrayInputStream(wav);
            private boolean firstBulkRead = true;

            @Override
            public int read() {
                return delegate.read();
            }

            @Override
            public int read(byte[] target, int offset, int length) {
                if (firstBulkRead) {
                    firstBulkRead = false;
                    return 0;
                }
                return delegate.read(target, offset, length);
            }
        };
        FacodecWavAudio.Audio expected = FacodecWavAudio.decode(wav);
        FacodecWavAudio.Audio actual = FacodecWavAudio.read(unusual);
        assertEquals(expected.samples16k.length, actual.samples16k.length);
        for (int i = 0; i < expected.samples16k.length; i++) {
            assertEquals("Zero-length stream read sample " + i,
                    expected.samples16k[i], actual.samples16k[i], 0.0f);
        }
    }

    @Test(expected = IOException.class)
    public void rejectsInputStreamLargerThanSixteenMiB() throws Exception {
        byte[] oversized = new byte[(int) FacodecWavAudio.MAX_INPUT_BYTES + 1];
        FacodecWavAudio.read(new ByteArrayInputStream(oversized));
    }

    @Test
    public void nativeSixteenKhzInputPreservesDecodedPcmSamples() throws Exception {
        float[] source = new float[]{-0.75f, -0.25f, 0.0f, 0.25f, 0.75f};
        byte[] wav = FacodecWavAudio.encodePcm16Mono(source, 16000);
        FacodecWavAudio.Audio decoded = FacodecWavAudio.decode(wav);
        assertEquals(source.length, decoded.samples16k.length);
        for (int i = 0; i < source.length; i++) {
            assertEquals(source[i], decoded.samples16k[i], 1.0f / 32768.0f);
        }
    }

    @Test
    public void resampledLengthMatchesUpstreamPythonTiesToEvenRounding() {
        float[] tieDown = new float[9603]; // 9603 * 16000 / 96000 = 1600.5 -> Python round = 1600
        float[] tieUp = new float[9609];   // 9609 * 16000 / 96000 = 1601.5 -> Python round = 1602
        assertEquals(1600, FacodecWavAudio.resampleSinc(tieDown, 96000, 16000).length);
        assertEquals(1602, FacodecWavAudio.resampleSinc(tieUp, 96000, 16000).length);
        assertEquals(1600, FacodecWavAudio.resampleLinear(tieDown, 96000, 16000).length);
        assertEquals(1602, FacodecWavAudio.resampleLinear(tieUp, 96000, 16000).length);
    }

    @Test
    public void bandLimitedResamplerPreservesSpeechBandTone() {
        float[] input = tone(44100, 1000.0, 44100);
        float[] output = FacodecWavAudio.resampleSinc(input, 44100, 16000);
        assertEquals(16000, output.length);
        assertTrue(rms(output) > 0.30);
    }

    @Test
    public void bandLimitedResamplerSuppressesAboveNyquistTone() {
        float[] input = tone(44100, 12000.0, 44100);
        float[] output = FacodecWavAudio.resampleSinc(input, 44100, 16000);
        assertTrue("Aliased high-frequency energy should be strongly attenuated: " + rms(output),
                rms(output) < 0.015);
    }

    @Test
    public void sameRateResamplingReturnsIndependentCopy() {
        float[] input = tone(16000, 440.0, 1600);
        float[] output = FacodecWavAudio.resampleSinc(input, 16000, 16000);
        assertEquals(input.length, output.length);
        assertTrue(input != output);
        assertEquals(input[100], output[100], 0.0f);
    }

    @Test
    public void downmixesStereoBeforeResampling() throws Exception {
        byte[] wav = stereoWav(new short[]{12000, -12000, 6000, -6000}, 16000);
        FacodecWavAudio.Audio decoded = FacodecWavAudio.decode(wav);
        assertEquals(2, decoded.sourceChannels);
        assertEquals(2, decoded.samples16k.length);
        for (float sample : decoded.samples16k) assertEquals(0.0f, sample, 1.0e-6f);
    }

    @Test
    public void exportedWaveHasPcmMonoHeaderAndClipsSamples() throws Exception {
        byte[] wav = FacodecWavAudio.encodePcm16Mono(new float[]{-1.2f, 0.0f, 1.2f}, 16000);
        assertEquals("RIFF", new String(wav, 0, 4, "US-ASCII"));
        assertEquals("WAVE", new String(wav, 8, 4, "US-ASCII"));
        assertEquals(50, wav.length);
        FacodecWavAudio.Audio decoded = FacodecWavAudio.decode(wav);
        assertEquals(3, decoded.samples16k.length);
        assertEquals(-1.0f, decoded.samples16k[0], 1.0e-5f);
        assertEquals(0.0f, decoded.samples16k[1], 1.0e-5f);
        assertTrue(decoded.samples16k[2] > 0.999f);
    }

    @Test(expected = IOException.class)
    public void rejectsAudioLongerThanSixtySeconds() throws Exception {
        FacodecWavAudio.decode(FacodecWavAudio.encodePcm16Mono(
                new float[16000 * 60 + 1], 16000));
    }

    @Test(expected = IOException.class)
    public void rejectsNonWavBytes() throws Exception {
        FacodecWavAudio.decode(new byte[128]);
    }

    @Test(expected = IOException.class)
    public void rejectsEightBitPcm() throws Exception {
        byte[] wav = FacodecWavAudio.encodePcm16Mono(new float[]{0.1f, 0.2f}, 16000);
        wav[34] = 8;
        FacodecWavAudio.decode(wav);
    }

    @Test(expected = IOException.class)
    public void rejectsRiffBoundaryBeyondFile() throws Exception {
        byte[] wav = FacodecWavAudio.encodePcm16Mono(new float[]{0.1f, 0.2f}, 16000);
        wav[4] = (byte) 0xff; wav[5] = (byte) 0xff;
        wav[6] = (byte) 0xff; wav[7] = 0x7f;
        FacodecWavAudio.decode(wav);
    }

    @Test(expected = IOException.class)
    public void rejectsTrailingPartialChunkHeader() throws Exception {
        byte[] valid = FacodecWavAudio.encodePcm16Mono(new float[]{0.1f, 0.2f}, 16000);
        byte[] malformed = java.util.Arrays.copyOf(valid, valid.length + 1);
        malformed[4] = (byte) (malformed.length - 8);
        FacodecWavAudio.decode(malformed);
    }

    @Test(expected = IOException.class)
    public void rejectsTruncatedDataChunk() throws Exception {
        byte[] wav = FacodecWavAudio.encodePcm16Mono(new float[]{0.1f, 0.2f}, 16000);
        wav[40] = 100;
        FacodecWavAudio.decode(wav);
    }

    @Test
    public void streamingWavWriterMatchesByteArrayEncoder() throws Exception {
        float[] samples = new float[12000];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = (float) (0.8 * Math.sin(2.0 * Math.PI * 330.0 * i / 16000.0));
        }
        byte[] expected = FacodecWavAudio.encodePcm16Mono(samples, 16000);
        ByteArrayOutputStream streamed = new ByteArrayOutputStream();
        FacodecWavAudio.writePcm16Mono(streamed, samples, 16000);
        org.junit.Assert.assertArrayEquals(expected, streamed.toByteArray());
    }

    @Test(expected = IllegalArgumentException.class)
    public void streamingWavWriterRejectsNonFiniteSamples() throws Exception {
        FacodecWavAudio.writePcm16Mono(new ByteArrayOutputStream(),
                new float[]{0.0f, Float.NaN}, 16000);
    }


    @Test
    public void scipyPolyphaseCandidateMatchesCompleteReferenceArrays() throws Exception {
        assertFullResampleFixture("facodec_scipy_resample_44100_to_16000.f32.gz",
                441, 44100, 16000, 160);
        assertFullResampleFixture("facodec_scipy_resample_48000_to_16000.f32.gz",
                480, 48000, 16000, 160);
        assertFullResampleFixture("facodec_scipy_resample_16000_to_44100.f32.gz",
                160, 16000, 44100, 441);
        assertFullResampleFixture("facodec_scipy_resample_8000_to_16000.f32.gz.b64",
                80, 8000, 16000, 160);
        assertFullResampleFixture("facodec_scipy_resample_32000_to_16000.f32.gz.b64",
                320, 32000, 16000, 160);
        assertFullResampleFixture("facodec_scipy_resample_96000_to_16000.f32.gz.b64",
                960, 96000, 16000, 160);
    }

    private static void assertFullResampleFixture(String resource, int inputCount,
            int inputRate, int outputRate, int expectedCount) throws Exception {
        float[] input = new float[inputCount];
        for (int i = 0; i < input.length; i++) {
            double time = (double) i / inputRate;
            input[i] = (float) (0.16 * Math.sin(2.0 * Math.PI * 317.0 * time)
                    + 0.07 * Math.sin(2.0 * Math.PI * 2400.0 * time));
        }
        InputStream raw = FacodecWavAudioTest.class.getClassLoader().getResourceAsStream(resource);
        org.junit.Assert.assertNotNull("Missing SciPy fixture " + resource, raw);
        byte[] encoded;
        try (InputStream source = raw; ByteArrayOutputStream text = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            int count;
            while ((count = source.read(buffer)) != -1) text.write(buffer, 0, count);
            encoded = text.toByteArray();
        }
        // GitHub text files store the compressed binary fixture as Base64 text.
        byte[] compressed = java.util.Base64.getDecoder().decode(encoded);
        byte[] bytes;
        try (InputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed));
                ByteArrayOutputStream decoded = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            int count;
            while ((count = gzip.read(buffer)) != -1) decoded.write(buffer, 0, count);
            bytes = decoded.toByteArray();
        }
        assertEquals(expectedCount * 4, bytes.length);
        ByteBuffer referenceBuffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        float[] reference = new float[expectedCount];
        for (int i = 0; i < reference.length; i++) reference[i] = referenceBuffer.getFloat();

        float[] actual = FacodecWavAudio.resamplePolyphase(input, inputRate, outputRate);
        assertEquals(expectedCount, actual.length);
        double squaredError = 0.0;
        float maxError = 0.0f;
        for (int i = 0; i < reference.length; i++) {
            float error = Math.abs(actual[i] - reference[i]);
            maxError = Math.max(maxError, error);
            squaredError += (double) error * error;
        }
        double rmsError = Math.sqrt(squaredError / reference.length);
        assertTrue("Maximum full-array error for " + resource + ": " + maxError,
                maxError <= 2.0e-6f);
        assertTrue("RMS full-array error for " + resource + ": " + rmsError,
                rmsError <= 2.0e-7);
    }

    private static float[] tone(int rate, double frequency, int count) {
        float[] values = new float[count];
        for (int i = 0; i < count; i++) {
            values[i] = (float) (0.5 * Math.sin(2.0 * Math.PI * frequency * i / rate));
        }
        return values;
    }

    private static double rms(float[] values) {
        double energy = 0.0;
        for (float value : values) energy += value * value;
        return Math.sqrt(energy / values.length);
    }

    private static float maxAbs(float[] values) {
        float max = 0;
        for (float value : values) max = Math.max(max, Math.abs(value));
        return max;
    }

    private static byte[] stereoWav(short[] interleaved, int rate) {
        int dataLength = interleaved.length * 2;
        byte[] wav = new byte[44 + dataLength];
        putAscii(wav, 0, "RIFF"); put32(wav, 4, 36 + dataLength); putAscii(wav, 8, "WAVE");
        putAscii(wav, 12, "fmt "); put32(wav, 16, 16);
        put16(wav, 20, 1); put16(wav, 22, 2); put32(wav, 24, rate);
        put32(wav, 28, rate * 4L); put16(wav, 32, 4); put16(wav, 34, 16);
        putAscii(wav, 36, "data"); put32(wav, 40, dataLength);
        for (int i = 0; i < interleaved.length; i++) put16(wav, 44 + i * 2, interleaved[i]);
        return wav;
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

    @Test
    public void scipyPolyphaseCandidateMatchesPinned44100To16000ToneSamples() {
        float[] input = new float[4410];
        for (int i = 0; i < input.length; i++) {
            input[i] = (float) (0.22 * Math.sin(2.0 * Math.PI * 440.0 * i / 44100.0));
        }
        float[] actual = FacodecWavAudio.resamplePolyphase(input, 44100, 16000);
        assertEquals(1600, actual.length);
        int[] indices = {0, 1, 2, 100, 101, 102, 1597, 1598, 1599};
        float[] expected = {
                0.00337158f, 0.03731577f, 0.07468706f,
                -0.22017795f, -0.21689862f, -0.20716299f,
                -0.10892815f, -0.07468705f, -0.03731579f
        };
        for (int i = 0; i < indices.length; i++) {
            assertEquals("Sample index " + indices[i], expected[i], actual[indices[i]], 0.0002f);
        }
    }


    @Test
    public void scipyPolyphaseCandidateMatches48000To16000Fixture() {
        float[] input = new float[4800];
        for (int i = 0; i < input.length; i++) {
            double time = (double) i / 48000.0;
            input[i] = (float) (0.16 * Math.sin(2.0 * Math.PI * 317.0 * time)
                    + 0.07 * Math.sin(2.0 * Math.PI * 2400.0 * time));
        }
        float[] actual = FacodecWavAudio.resamplePolyphase(input, 48000, 16000);
        int[] indices = {0, 1, 2, 400, 800, 1200, 1597, 1598, 1599};
        float[] expected = {
                0.008116397f, 0.075372614f, 0.106471837f, -0.072670035f,
                -0.129498988f, -0.158098832f, -0.148904875f, -0.196257994f,
                -0.212715596f
        };
        assertEquals(1600, actual.length);
        for (int i = 0; i < indices.length; i++) {
            assertEquals("48k->16k sample " + indices[i], expected[i],
                    actual[indices[i]], 0.0002f);
        }
    }

    @Test
    public void scipyPolyphaseCandidateMatches16000To44100Fixture() {
        float[] input = new float[1600];
        for (int i = 0; i < input.length; i++) {
            double time = (double) i / 16000.0;
            input[i] = (float) (0.16 * Math.sin(2.0 * Math.PI * 317.0 * time)
                    + 0.07 * Math.sin(2.0 * Math.PI * 2400.0 * time));
        }
        float[] actual = FacodecWavAudio.resamplePolyphase(input, 16000, 44100);
        int[] indices = {0, 1, 2, 1102, 2205, 3307, 4407, 4408, 4409};
        float[] expected = {
                0.0f, 0.022498785f, 0.053698227f, -0.087845757f,
                -0.129530102f, -0.170573890f, -0.213320702f,
                -0.150760069f, -0.067329332f
        };
        assertEquals(4410, actual.length);
        for (int i = 0; i < indices.length; i++) {
            assertEquals("16k->44.1k sample " + indices[i], expected[i],
                    actual[indices[i]], 0.0002f);
        }
    }

    @Test
    public void scipyPolyphaseCandidatePreservesSameRateSamples() {
        float[] input = {0.0f, 0.25f, -0.5f, 0.75f, -1.0f};
        float[] actual = FacodecWavAudio.resamplePolyphase(input, 16000, 16000);
        assertEquals(input.length, actual.length);
        for (int i = 0; i < input.length; i++) {
            assertEquals("Same-rate sample " + i, input[i], actual[i], 0.0f);
        }
    }


    @Test
    public void scipyPolyphaseCandidateKeepsSilenceFiniteAndSilent() {
        float[] input = new float[4410];
        float[] output = FacodecWavAudio.resamplePolyphase(input, 44100, 16000);
        assertEquals(1600, output.length);
        for (int i = 0; i < output.length; i++) {
            assertTrue("Silence output must be finite", Float.isFinite(output[i]));
            assertEquals("Silence sample " + i, 0.0f, output[i], 1.0e-7f);
        }
    }

    @Test
    public void scipyPolyphaseCandidateImpulseResponseIsFiniteAndBounded() {
        float[] input = new float[4410];
        input[2205] = 1.0f;
        float[] output = FacodecWavAudio.resamplePolyphase(input, 44100, 16000);
        assertEquals(1600, output.length);
        float max = 0.0f;
        for (float sample : output) {
            assertTrue("Impulse response must be finite", Float.isFinite(sample));
            max = Math.max(max, Math.abs(sample));
        }
        assertTrue("Impulse response must not be all zero", max > 0.01f);
        assertTrue("Impulse response must remain bounded", max <= 1.1f);
    }


    @Test
    public void scipyPolyphaseCandidateMatchesCenteredImpulseReference() {
        float[] input = new float[4410];
        input[2205] = 1.0f;
        float[] actual = FacodecWavAudio.resamplePolyphase(input, 44100, 16000);
        assertEquals(1600, actual.length);
        int[] indices = {0, 100, 399, 400, 799, 800, 801, 1200, 1599};
        float[] expected = {
                0.0f, 0.0f, 0.0f, 0.0f, 0.0f,
                0.363056719f, 0.0f, 0.0f, 0.0f
        };
        for (int i = 0; i < indices.length; i++) {
            assertEquals("Impulse response sample " + indices[i], expected[i],
                    actual[indices[i]], 0.0002f);
        }
    }

    @Test
    public void scipyPolyphaseCandidateMatchesConstantSignalReferenceIncludingEdges() {
        float[] input = new float[4410];
        java.util.Arrays.fill(input, 0.25f);
        float[] actual = FacodecWavAudio.resamplePolyphase(input, 44100, 16000);
        assertEquals(1600, actual.length);
        int[] indices = {0, 1, 2, 100, 400, 800, 1200, 1597, 1598, 1599};
        float[] expected = {
                0.170376852f, 0.269199759f, 0.240310803f, 0.250008017f,
                0.250014395f, 0.249989480f, 0.250014395f, 0.256028831f,
                0.240310803f, 0.269199789f
        };
        for (int i = 0; i < indices.length; i++) {
            assertEquals("DC response sample " + indices[i], expected[i],
                    actual[indices[i]], 0.0002f);
        }
    }


    @Test
    public void wavImportUsesUpstreamResamplerAt8000And96000Hz() throws Exception {
        assertWavImportMatchesPolyphase(8000, 800);
        assertWavImportMatchesPolyphase(96000, 9600);
    }

    @Test
    public void upsamplingMatchesNumpyEndpointInclusiveInterpolation() {
        float[] input = {0.0f, 1.0f, 0.0f};
        float[] actual = FacodecWavAudio.resampleLinear(input, 8000, 16000);
        float[] expected = {0.0f, 0.4f, 0.8f, 0.8f, 0.4f, 0.0f};
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals("numpy.interp output " + i, expected[i], actual[i], 1.0e-6f);
        }
    }

    @Test
    public void stereoWavImportDownmixesBeforePolyphaseResampling() throws Exception {
        int rate = 44100;
        short[] interleaved = new short[4410 * 2];
        float[] expectedMono = new float[4410];
        for (int i = 0; i < expectedMono.length; i++) {
            short left = (short) Math.round(12000.0 * Math.sin(2.0 * Math.PI * 440.0 * i / rate));
            short right = (short) Math.round(6000.0 * Math.sin(2.0 * Math.PI * 880.0 * i / rate));
            interleaved[i * 2] = left;
            interleaved[i * 2 + 1] = right;
            expectedMono[i] = ((left / 32768.0f) + (right / 32768.0f)) * 0.5f;
        }
        byte[] wav = stereoWav(interleaved, rate);
        FacodecWavAudio.Audio decoded = FacodecWavAudio.decode(wav);
        float[] expected = FacodecWavAudio.resamplePolyphase(expectedMono, rate, 16000);
        assertEquals(2, decoded.sourceChannels);
        assertEquals(expected.length, decoded.samples16k.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals("Stereo downmix/resample sample " + i, expected[i],
                    decoded.samples16k[i], 0.0f);
        }
    }

    private static void assertWavImportMatchesPolyphase(int rate, int frames) throws Exception {
        float[] source = tone(rate, 523.25, frames);
        byte[] wav = FacodecWavAudio.encodePcm16Mono(source, rate);
        float[] pcmDecoded = new float[frames];
        for (int i = 0; i < frames; i++) {
            int offset = 44 + i * 2;
            int sample = (short) ((wav[offset] & 255) | ((wav[offset + 1] & 255) << 8));
            pcmDecoded[i] = sample / 32768.0f;
        }
        float[] expected = rate > 16000
                ? FacodecWavAudio.resamplePolyphase(pcmDecoded, rate, 16000)
                : FacodecWavAudio.resampleLinear(pcmDecoded, rate, 16000);
        FacodecWavAudio.Audio actual = FacodecWavAudio.decode(wav);
        assertEquals(rate, actual.sourceRate);
        assertEquals(1, actual.sourceChannels);
        assertEquals(expected.length, actual.samples16k.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(rate + " Hz WAV import sample " + i, expected[i],
                    actual.samples16k[i], 0.0f);
        }
    }


}
