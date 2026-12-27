package com.kbsoftware.vexoravoicestudio.facodecpoc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class FacodecProsodyMelTest {
    @Test
    public void matchesPinnedUpstreamNumpyReferenceSamples() {
        float[] audio = syntheticSpeechLikeSignal(1600);
        float[][] mel = FacodecProsodyMel.compute(audio);
        assertEquals(20, mel.length);
        assertEquals(9, mel[0].length);
        assertNear(-1.3841563f, mel[0][0], 0.02f);
        assertNear(-8.1101999f, mel[0][4], 0.02f);
        assertNear(-1.4829004f, mel[0][8], 0.02f);
        assertNear(-7.0322733f, mel[1][2], 0.02f);
        assertNear(-6.5367970f, mel[3][5], 0.02f);
        assertNear(-1.2542481f, mel[5][1], 0.02f);
        assertNear(0.0324417f, mel[9][7], 0.02f);
        assertNear(-7.8569159f, mel[15][3], 0.02f);
        assertNear(-2.9454212f, mel[19][8], 0.02f);
    }

    @Test
    public void supportsMultipleDurationsWithExpectedFrameCounts() {
        int[] lengths = {1600, 4000, 16000, 32000};
        for (int length : lengths) {
            float[][] mel = FacodecProsodyMel.compute(syntheticSpeechLikeSignal(length));
            int expectedFrames = 1 + (length + 24) / FacodecProsodyMel.HOP;
            assertEquals(20, mel.length);
            assertEquals(expectedFrames, mel[0].length);
            for (float[] band : mel) {
                assertEquals(expectedFrames, band.length);
                for (float value : band) assertTrue(Float.isFinite(value));
            }
        }
    }

    @Test
    public void silenceUsesLogFloorAndProducesFiniteValues() {
        float[][] mel = FacodecProsodyMel.compute(new float[1600]);
        for (float[] band : mel) {
            for (float value : band) {
                assertTrue(Float.isFinite(value));
                assertNear((float) Math.log(1.0e-5), value, 1.0e-5f);
            }
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsEmptyAudio() {
        FacodecProsodyMel.compute(new float[0]);
    }

    private static float[] syntheticSpeechLikeSignal(int samples) {
        float[] audio = new float[samples];
        for (int i = 0; i < samples; i++) {
            double time = i / 16000.0;
            audio[i] = (float) (0.22 * Math.sin(2.0 * Math.PI * 220.0 * time)
                    + 0.07 * Math.sin(2.0 * Math.PI * 713.0 * time));
        }
        return audio;
    }

    private static void assertNear(float expected, float actual, float tolerance) {
        assertTrue("Expected " + expected + " but was " + actual,
                Math.abs(expected - actual) <= tolerance);
    }
}
