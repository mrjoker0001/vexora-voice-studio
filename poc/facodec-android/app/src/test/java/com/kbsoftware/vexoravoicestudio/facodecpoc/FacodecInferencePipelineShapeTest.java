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
}
