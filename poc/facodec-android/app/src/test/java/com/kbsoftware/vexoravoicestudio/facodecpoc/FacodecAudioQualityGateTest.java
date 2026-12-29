package com.kbsoftware.vexoravoicestudio.facodecpoc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

public final class FacodecAudioQualityGateTest {
    @Test
    public void acceptsCleanSpeechLikeSourceAndReferenceSignals() {
        float[] source = tone(16000, 0.25, 3.0);
        float[] reference = tone(16000, 0.18, 5.0);
        FacodecAudioQualityGate.Metrics sourceMetrics =
                FacodecAudioQualityGate.validate(source, FacodecAudioQualityGate.Role.SOURCE);
        FacodecAudioQualityGate.Metrics referenceMetrics =
                FacodecAudioQualityGate.validate(reference, FacodecAudioQualityGate.Role.TARGET_REFERENCE);
        assertEquals(3.0, sourceMetrics.durationSeconds, 1.0e-9);
        assertEquals(5.0, referenceMetrics.durationSeconds, 1.0e-9);
        assertTrue(sourceMetrics.rms > 0.1);
        assertTrue(referenceMetrics.peak > 0.1);
    }

    @Test
    public void rejectsMissingOrTooShortSourceAndReference() {
        expectFailure(null, FacodecAudioQualityGate.Role.SOURCE, "missing");
        expectFailure(new float[7999], FacodecAudioQualityGate.Role.SOURCE, "0.5 seconds");
        expectFailure(new float[15999], FacodecAudioQualityGate.Role.TARGET_REFERENCE, "1 second");
    }

    @Test
    public void rejectsSilenceAndNearSilence() {
        expectFailure(new float[16000], FacodecAudioQualityGate.Role.SOURCE, "nearly silent");
        float[] quiet = new float[16000];
        java.util.Arrays.fill(quiet, 0.001f);
        expectFailure(quiet, FacodecAudioQualityGate.Role.TARGET_REFERENCE, "nearly silent");
    }

    @Test
    public void rejectsNonFiniteSamples() {
        float[] samples = tone(16000, 0.2, 1.0);
        samples[100] = Float.NaN;
        expectFailure(samples, FacodecAudioQualityGate.Role.SOURCE, "non-finite");
    }

    @Test
    public void rejectsHeavilyClippedAudioButAllowsSmallPeakClipping() {
        float[] clipped = new float[16000];
        java.util.Arrays.fill(clipped, 1.0f);
        expectFailure(clipped, FacodecAudioQualityGate.Role.SOURCE, "heavily clipped");
        float[] clean = tone(16000, 0.2, 2.0);
        clean[10] = 1.0f;
        FacodecAudioQualityGate.Metrics metrics =
                FacodecAudioQualityGate.validate(clean, FacodecAudioQualityGate.Role.SOURCE);
        assertTrue(metrics.clippedRatio < 0.01);
    }

    @Test
    public void rejectsAudioLongerThanPipelineLimit() {
        expectFailure(new float[16000 * 60 + 1],
                FacodecAudioQualityGate.Role.SOURCE, "60-second");
    }

    private static float[] tone(int sampleRate, double amplitude, double seconds) {
        int count = (int) Math.round(sampleRate * seconds);
        float[] samples = new float[count];
        for (int i = 0; i < count; i++) {
            samples[i] = (float) (amplitude * Math.sin(2.0 * Math.PI * 220.0 * i / sampleRate));
        }
        return samples;
    }

    private static void expectFailure(float[] samples, FacodecAudioQualityGate.Role role,
                                      String messagePart) {
        try {
            FacodecAudioQualityGate.validate(samples, role);
            fail("Expected audio quality validation failure.");
        } catch (IllegalArgumentException expected) {
            assertTrue("Unexpected message: " + expected.getMessage(),
                    expected.getMessage().contains(messagePart));
        }
    }
}
