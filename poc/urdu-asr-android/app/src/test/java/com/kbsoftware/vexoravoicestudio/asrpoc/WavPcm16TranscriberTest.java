package com.kbsoftware.vexoravoicestudio.asrpoc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public class WavPcm16TranscriberTest {
    @Test
    public void readsMonoPcm16AndPreservesActualSampleRate() throws Exception {
        byte[] wav = wav(44100, 1, 16, new short[] {
                Short.MIN_VALUE, 0, Short.MAX_VALUE, 16384
        });
        List<Float> received = new ArrayList<>();
        List<Integer> rates = new ArrayList<>();

        WavPcm16Transcriber.WavInfo info = WavPcm16Transcriber.readPcm16Wav(
                new ByteArrayInputStream(wav),
                (samples, rate) -> {
                    rates.add(rate);
                    for (float sample : samples) received.add(sample);
                });

        assertEquals(44100, info.sampleRate);
        assertEquals(4L, info.frames);
        assertEquals(4.0 * 1000.0 / 44100.0, info.getDurationMs(), 0.000001);
        assertEquals(4, received.size());
        assertEquals(-1.0f, received.get(0), 0.00001f);
        assertEquals(0.0f, received.get(1), 0.00001f);
        assertEquals(32767.0f / 32768.0f, received.get(2), 0.00001f);
        assertEquals(0.5f, received.get(3), 0.00001f);
        assertEquals(Integer.valueOf(44100), rates.get(0));
    }

    @Test
    public void calculatesRealTimeFactorForDeviceBenchmark() {
        WavPcm16Transcriber.TranscriptionResult result =
                new WavPcm16Transcriber.TranscriptionResult("السلام", 4000.0, 1500L);
        assertEquals(0.375, result.realTimeFactor, 0.000001);
        assertEquals(4000.0, result.audioDurationMs, 0.0);
        assertEquals(1500L, result.processingDurationMs);
    }

    @Test
    public void undefinedRealTimeFactorForZeroDuration() {
        WavPcm16Transcriber.TranscriptionResult result =
                new WavPcm16Transcriber.TranscriptionResult("", 0.0, 20L);
        org.junit.Assert.assertTrue(Double.isNaN(result.realTimeFactor));
    }

    @Test
    public void skipsUnknownPaddedChunks() throws Exception {
        byte[] wav = wavWithJunkChunk(16000, new short[] {1000, -1000});
        List<Float> received = new ArrayList<>();
        WavPcm16Transcriber.WavInfo info = WavPcm16Transcriber.readPcm16Wav(
                new ByteArrayInputStream(wav),
                (samples, rate) -> {
                    for (float sample : samples) received.add(sample);
                });
        assertEquals(2L, info.frames);
        assertEquals(2, received.size());
    }

    @Test
    public void streamsLongAudioInBoundedBlocks() throws Exception {
        short[] samples = new short[9000];
        for (int i = 0; i < samples.length; i++) samples[i] = (short) (i % 1000);
        List<Integer> blockSizes = new ArrayList<>();

        WavPcm16Transcriber.WavInfo info = WavPcm16Transcriber.readPcm16Wav(
                new ByteArrayInputStream(wav(16000, 1, 16, samples)),
                (block, rate) -> blockSizes.add(block.length));

        assertEquals(9000L, info.frames);
        assertEquals(2, blockSizes.size());
        assertEquals(Integer.valueOf(8192), blockSizes.get(0));
        assertEquals(Integer.valueOf(808), blockSizes.get(1));
    }

    @Test
    public void measuresSignalAndFlagsDigitalSilence() throws Exception {
        byte[] silentWav = wav(16000, 1, 16, new short[1600]);
        WavPcm16Transcriber.WavInfo silent = WavPcm16Transcriber.readPcm16Wav(
                new ByteArrayInputStream(silentWav), (samples, rate) -> {});
        assertEquals(0.0f, silent.rms, 0.0f);
        assertEquals(0.0f, silent.peak, 0.0f);
        org.junit.Assert.assertTrue(silent.isEffectivelySilent());

        short[] speechLevel = new short[1600];
        for (int i = 0; i < speechLevel.length; i++) {
            speechLevel[i] = (short) ((i % 2 == 0) ? 1200 : -1200);
        }
        WavPcm16Transcriber.WavInfo audible = WavPcm16Transcriber.readPcm16Wav(
                new ByteArrayInputStream(wav(16000, 1, 16, speechLevel)),
                (samples, rate) -> {});
        org.junit.Assert.assertFalse(audible.isEffectivelySilent());
        org.junit.Assert.assertTrue(audible.peak > 0.03f);
    }

    @Test
    public void rejectsSampleRateBelowSupportedRange() throws Exception {
        byte[] wav = wav(16000, 1, 16, new short[] {100, -100});
        wav[24] = 0x3f;
        wav[25] = 0x1f;
        wav[26] = 0;
        wav[27] = 0;
        assertThrows(IOException.class, () -> WavPcm16Transcriber.readPcm16Wav(
                new ByteArrayInputStream(wav), (samples, rate) -> {}));
    }

    @Test
    public void rejectsNonPcmEncoding() throws Exception {
        byte[] wav = wav(16000, 1, 16, new short[] {100, -100});
        wav[20] = 3; // IEEE float format, not integer PCM.
        assertThrows(IOException.class, () -> WavPcm16Transcriber.readPcm16Wav(
                new ByteArrayInputStream(wav), (samples, rate) -> {}));
    }

    @Test
    public void rejectsInvalidBlockAlignment() throws Exception {
        byte[] wav = wav(16000, 1, 16, new short[] {100, -100});
        wav[32] = 4;
        wav[33] = 0;
        assertThrows(IOException.class, () -> WavPcm16Transcriber.readPcm16Wav(
                new ByteArrayInputStream(wav), (samples, rate) -> {}));
    }

    @Test
    public void rejectsStereoAudio() throws Exception {
        byte[] wav = wav(16000, 2, 16, new short[] {1, 2});
        assertThrows(IOException.class, () -> WavPcm16Transcriber.readPcm16Wav(
                new ByteArrayInputStream(wav), (samples, rate) -> {}));
    }

    @Test
    public void rejectsEightBitPcm() throws Exception {
        byte[] wav = wav(16000, 1, 8, new short[] {1, 2});
        assertThrows(IOException.class, () -> WavPcm16Transcriber.readPcm16Wav(
                new ByteArrayInputStream(wav), (samples, rate) -> {}));
    }

    @Test
    public void rejectsNonWaveInput() {
        assertThrows(IOException.class, () -> WavPcm16Transcriber.readPcm16Wav(
                new ByteArrayInputStream(new byte[] {1, 2, 3, 4}),
                (samples, rate) -> {}));
    }

    @Test
    public void rejectsChunkBeyondDeclaredRiffBoundary() throws Exception {
        byte[] wav = wav(16000, 1, 16, new short[] {1234, 2345});
        // The RIFF payload is shorter than the declared fmt + data chunks.
        wav[4] = 35;
        wav[5] = 0;
        wav[6] = 0;
        wav[7] = 0;
        assertThrows(IOException.class, () -> WavPcm16Transcriber.readPcm16Wav(
                new ByteArrayInputStream(wav), (samples, rate) -> {}));
    }

    @Test
    public void rejectsTruncatedDataChunk() throws Exception {
        byte[] wav = wav(16000, 1, 16, new short[] {1234});
        // Increase declared data length by one PCM16 sample without adding bytes.
        wav[wav.length - 4] = 4;
        wav[wav.length - 3] = 0;
        wav[wav.length - 2] = 0;
        wav[wav.length - 1] = 0;
        assertThrows(IOException.class, () -> WavPcm16Transcriber.readPcm16Wav(
                new ByteArrayInputStream(wav), (samples, rate) -> {}));
    }

    @Test
    public void rejectsOddPcmDataLength() throws Exception {
        byte[] wav = wav(16000, 1, 16, new short[] {1234});
        wav[wav.length - 4] = 1;
        wav[wav.length - 3] = 0;
        wav[wav.length - 2] = 0;
        wav[wav.length - 1] = 0;
        assertThrows(IOException.class, () -> WavPcm16Transcriber.readPcm16Wav(
                new ByteArrayInputStream(wav), (samples, rate) -> {}));
    }


    @Test
    public void acceptsMinimumSupportedSampleRate() throws Exception {
        byte[] wav = wav(8000, 1, 16, new short[] {1000, -1000});
        WavPcm16Transcriber.WavInfo info = WavPcm16Transcriber.readPcm16Wav(
                new ByteArrayInputStream(wav), (samples, rate) -> {});
        assertEquals(8000, info.sampleRate);
        assertEquals(0.25, info.getDurationMs(), 0.000001);
    }

    @Test
    public void acceptsMaximumSupportedSampleRate() throws Exception {
        byte[] wav = wav(96000, 1, 16, new short[] {1000, -1000});
        WavPcm16Transcriber.WavInfo info = WavPcm16Transcriber.readPcm16Wav(
                new ByteArrayInputStream(wav), (samples, rate) -> {});
        assertEquals(96000, info.sampleRate);
        assertEquals(2.0 * 1000.0 / 96000.0, info.getDurationMs(), 0.000001);
    }

    @Test
    public void rejectsSampleRateAboveSupportedRange() throws Exception {
        byte[] wav = wav(96000, 1, 16, new short[] {100, -100});
        wav[24] = (byte) 0x01;
        wav[25] = (byte) 0x77;
        wav[26] = 0x01;
        wav[27] = 0x00; // 96001 Hz
        assertThrows(IOException.class, () -> WavPcm16Transcriber.readPcm16Wav(
                new ByteArrayInputStream(wav), (samples, rate) -> {}));
    }

    private static byte[] wav(int sampleRate, int channels, int bits, short[] samples)
            throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int bytesPerSample = bits / 8;
        int dataSize = samples.length * bytesPerSample;
        writeAscii(out, "RIFF");
        write32(out, 36 + dataSize);
        writeAscii(out, "WAVE");
        writeAscii(out, "fmt ");
        write32(out, 16);
        write16(out, 1);
        write16(out, channels);
        write32(out, sampleRate);
        write32(out, sampleRate * channels * bytesPerSample);
        write16(out, channels * bytesPerSample);
        write16(out, bits);
        writeAscii(out, "data");
        write32(out, dataSize);
        for (short sample : samples) write16(out, sample & 0xffff);
        return out.toByteArray();
    }

    private static byte[] wavWithJunkChunk(int sampleRate, short[] samples) throws IOException {
        byte[] base = wav(sampleRate, 1, 16, samples);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeAscii(out, "RIFF");
        write32(out, base.length - 8 + 12);
        writeAscii(out, "WAVE");
        writeAscii(out, "JUNK");
        write32(out, 3);
        out.write(new byte[] {9, 8, 7, 0});
        out.write(base, 12, base.length - 12);
        return out.toByteArray();
    }

    private static void writeAscii(OutputStream out, String value) throws IOException {
        out.write(value.getBytes("US-ASCII"));
    }

    private static void write16(OutputStream out, int value) throws IOException {
        out.write(value & 0xff);
        out.write((value >>> 8) & 0xff);
    }

    private static void write32(OutputStream out, int value) throws IOException {
        out.write(value & 0xff);
        out.write((value >>> 8) & 0xff);
        out.write((value >>> 16) & 0xff);
        out.write((value >>> 24) & 0xff);
    }
}
