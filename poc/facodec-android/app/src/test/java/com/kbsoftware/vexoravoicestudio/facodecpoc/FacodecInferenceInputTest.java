package com.kbsoftware.vexoravoicestudio.facodecpoc;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public final class FacodecInferenceInputTest {
    @Test
    public void acceptsAudibleInputAtMinimumDuration() {
        float[] audio = new float[1600];
        for (int i = 0; i < audio.length; i++) {
            audio[i] = (float) (0.1 * Math.sin(2.0 * Math.PI * 220.0 * i / 16000.0));
        }
        FacodecInferencePipeline.validateAudio(audio, "source");
        assertEquals(1600, audio.length);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsDigitalSilence() {
        FacodecInferencePipeline.validateAudio(new float[1600], "source");
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsInputLongerThanSixtySeconds() {
        float[] audio = new float[FacodecInferencePipeline.MAX_AUDIO_SAMPLES + 1];
        audio[0] = 0.1f;
        FacodecInferencePipeline.validateAudio(audio, "source");
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNonFiniteSamples() {
        float[] audio = new float[1600];
        audio[0] = Float.NaN;
        FacodecInferencePipeline.validateAudio(audio, "source");
    }
}
