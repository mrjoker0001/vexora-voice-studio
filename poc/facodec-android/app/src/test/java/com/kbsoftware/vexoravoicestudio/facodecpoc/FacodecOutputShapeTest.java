package com.kbsoftware.vexoravoicestudio.facodecpoc;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public final class FacodecOutputShapeTest {
    @Test public void acceptsMonoDecoderWaveformWithinSafetyLimit() {
        assertEquals(32000, FacodecInferencePipeline.checkedWaveformSamples(new long[]{1, 1, 32000}));
    }
    @Test(expected = IllegalStateException.class) public void rejectsUnexpectedDecoderRank() {
        FacodecInferencePipeline.checkedWaveformSamples(new long[]{1, 32000});
    }
    @Test(expected = IllegalStateException.class) public void rejectsStereoDecoderOutput() {
        FacodecInferencePipeline.checkedWaveformSamples(new long[]{1, 2, 32000});
    }
    @Test(expected = IllegalStateException.class) public void rejectsOversizedDecoderOutput() {
        FacodecInferencePipeline.checkedWaveformSamples(new long[]{1, 1, FacodecInferencePipeline.MAX_OUTPUT_SAMPLES + 1L});
    }
}
