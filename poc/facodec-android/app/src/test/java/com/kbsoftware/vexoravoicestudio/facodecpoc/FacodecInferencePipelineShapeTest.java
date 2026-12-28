package com.kbsoftware.vexoravoicestudio.facodecpoc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.junit.Test;

public final class FacodecInferencePipelineShapeTest {
    @Test
    public void acceptsBoundedDecoderWaveformShape() {
        assertEquals(16000, FacodecInferencePipeline.checkedWaveformSamples(
                new long[]{1, 1, 16000}));
    }

    @Test
    public void rejectsWrongDecoderRank() {
        expectInvalid(new long[]{1, 16000});
    }

    @Test
    public void rejectsWrongDecoderBatchOrChannel() {
        expectInvalid(new long[]{2, 1, 16000});
        expectInvalid(new long[]{1, 2, 16000});
    }

    @Test
    public void rejectsEmptyOrOversizedDecoderWaveform() {
        expectInvalid(new long[]{1, 1, 0});
        expectInvalid(new long[]{1, 1, FacodecInferencePipeline.MAX_OUTPUT_SAMPLES + 1L});
    }

    @Test
    public void rejectsNullAndNegativeDecoderDimensions() {
        expectInvalid(null);
        expectInvalid(new long[]{1, 1, -1});
    }

    private static void expectInvalid(long[] shape) {
        try {
            FacodecInferencePipeline.checkedWaveformSamples(shape);
            fail("Expected invalid decoder shape to be rejected.");
        } catch (IllegalStateException expected) {
            // Expected: malformed model output must never reach WAV export.
        }
    }

    @Test
    public void acceptsValidTensorElementCounts() {
        assertEquals(1, FacodecInferencePipeline.checkedElementCount(new long[]{1}));
        assertEquals(512, FacodecInferencePipeline.checkedElementCount(new long[]{1, 256, 2}));
        assertEquals(6L * 80L, FacodecInferencePipeline.checkedElementCount(new long[]{6, 1, 80}));
    }

    @Test
    public void rejectsMissingScalarZeroAndNegativeTensorShapes() {
        expectInvalidElementCount(null);
        expectInvalidElementCount(new long[0]);
        expectInvalidElementCount(new long[]{0, 10});
        expectInvalidElementCount(new long[]{1, -1, 10});
    }

    @Test
    public void rejectsTensorElementCountOverflowAndJavaArrayOversize() {
        expectInvalidElementCount(new long[]{Long.MAX_VALUE, 2});
        expectInvalidElementCount(new long[]{46341, 46341});
    }

    private static void expectInvalidElementCount(long[] shape) {
        try {
            FacodecInferencePipeline.checkedElementCount(shape);
            fail("Expected invalid tensor dimensions to be rejected.");
        } catch (IllegalStateException expected) {
            // Invalid model tensor sizes must not trigger allocation or decoding.
        }
    }


    @Test
    public void alignsMelInBandMajorOrderWithoutChangingValues() {
        float[][] mel = melFixture(3);
        float[] aligned = FacodecInferencePipeline.alignMel(mel, 3);
        assertEquals(60, aligned.length);
        for (int band = 0; band < 20; band++) {
            for (int frame = 0; frame < 3; frame++) {
                assertEquals(mel[band][frame], aligned[band * 3 + frame], 0.0f);
            }
        }
    }

    @Test
    public void padsShortMelWithUpstreamLogSilenceValuePerBand() {
        float[][] mel = melFixture(2);
        float silence = (float) Math.log(1.0e-5);
        float[] aligned = FacodecInferencePipeline.alignMel(mel, 3);
        assertEquals(60, aligned.length);
        for (int band = 0; band < 20; band++) {
            assertEquals(mel[band][0], aligned[band * 3], 0.0f);
            assertEquals(mel[band][1], aligned[band * 3 + 1], 0.0f);
            assertEquals(silence, aligned[band * 3 + 2], 0.0f);
        }
    }

    @Test
    public void truncatesLongMelIndependentlyForEachBand() {
        float[][] mel = melFixture(3);
        float[] aligned = FacodecInferencePipeline.alignMel(mel, 2);
        assertEquals(40, aligned.length);
        for (int band = 0; band < 20; band++) {
            assertEquals(mel[band][0], aligned[band * 2], 0.0f);
            assertEquals(mel[band][1], aligned[band * 2 + 1], 0.0f);
        }
    }

    private static float[][] melFixture(int frames) {
        float[][] mel = new float[20][frames];
        for (int band = 0; band < 20; band++) {
            for (int frame = 0; frame < frames; frame++) {
                mel[band][frame] = band * 10.0f + frame + 1.0f;
            }
        }
        return mel;
    }

    @Test
    public void rejectsMalformedMelBandCountAndFrameCount() {
        expectInvalidMel(null, 2);
        expectInvalidMel(new float[19][2], 2);
        expectInvalidMel(new float[20][2], 0);
        expectInvalidMel(new float[20][2], -1);
        expectInvalidMel(new float[20][2], FacodecInferencePipeline.MAX_AUDIO_SAMPLES / 200 + 3);
    }

    @Test
    public void rejectsRaggedAndNonFiniteMelBands() {
        float[][] ragged = new float[20][];
        for (int i = 0; i < ragged.length; i++) ragged[i] = new float[2];
        ragged[7] = new float[1];
        expectInvalidMel(ragged, 2);

        float[][] nonFinite = new float[20][2];
        nonFinite[3][1] = Float.NaN;
        expectInvalidMel(nonFinite, 2);
        nonFinite[3][1] = Float.POSITIVE_INFINITY;
        expectInvalidMel(nonFinite, 2);
    }

    private static void expectInvalidMel(float[][] mel, int frames) {
        try {
            FacodecInferencePipeline.alignMel(mel, frames);
            fail("Expected malformed FACodec mel input to be rejected.");
        } catch (IllegalArgumentException expected) {
            // Malformed feature tensors must not reach ONNX Runtime.
        }
    }

}
