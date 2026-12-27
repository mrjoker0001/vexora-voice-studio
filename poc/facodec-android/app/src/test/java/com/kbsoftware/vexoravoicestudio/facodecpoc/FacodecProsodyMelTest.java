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
    public void matchesUpstreamNumpyReferenceAcrossLongerDurations() {
        assertReferenceSamples(4000, new int[][]{
                {0, 0}, {0, 7}, {3, 10}, {7, 5}, {12, 10}, {19, 20}
        }, new float[]{
                -1.3841565f, -7.5193076f, -6.6370010f,
                -0.3828940f, -6.0188599f, -3.9533348f
        });
        assertReferenceSamples(16000, new int[][]{
                {0, 0}, {0, 27}, {3, 40}, {7, 20}, {12, 40}, {19, 80}
        }, new float[]{
                -1.3841565f, -7.5189900f, -6.6325474f,
                -0.3830200f, -6.0143228f, -2.9106827f
        });
        assertReferenceSamples(32000, new int[][]{
                {0, 0}, {0, 53}, {3, 80}, {7, 40}, {12, 80}, {19, 160}
        }, new float[]{
                -1.3841565f, -7.5153713f, -6.6376886f,
                -0.3830217f, -6.0246134f, -2.9106827f
        });
    }

    private static void assertReferenceSamples(int samples, int[][] coordinates, float[] expected) {
        float[][] mel = FacodecProsodyMel.compute(syntheticSpeechLikeSignal(samples));
        assertEquals(20, mel.length);
        assertEquals(expected.length, coordinates.length);
        for (int i = 0; i < expected.length; i++) {
            assertNear(expected[i], mel[coordinates[i][0]][coordinates[i][1]], 0.02f);
        }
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

    @Test
    public void comparesEveryMelValueAgainstPinnedNumpyReference() throws Exception {
        java.io.InputStream stream = getClass().getResourceAsStream(
                "/facodec_mel_numpy_reference_1600.csv");
        assertTrue("Missing pinned NumPy Mel fixture.", stream != null);
        float[][] expected = new float[20][];
        try (java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8))) {
            for (int band = 0; band < 20; band++) {
                String line = reader.readLine();
                assertTrue("Missing Mel reference band " + band, line != null);
                String[] values = line.split(",");
                assertEquals(9, values.length);
                expected[band] = new float[values.length];
                for (int frame = 0; frame < values.length; frame++) {
                    expected[band][frame] = Float.parseFloat(values[frame]);
                }
            }
            assertTrue("Unexpected extra fixture rows.", reader.readLine() == null);
        }
        float[][] actual = FacodecProsodyMel.compute(syntheticSpeechLikeSignal(1600));
        double squaredError = 0.0;
        double maxAbs = 0.0;
        int count = 0;
        for (int band = 0; band < 20; band++) {
            assertEquals(9, actual[band].length);
            for (int frame = 0; frame < 9; frame++) {
                double error = Math.abs(actual[band][frame] - expected[band][frame]);
                maxAbs = Math.max(maxAbs, error);
                squaredError += error * error;
                count++;
            }
        }
        double rms = Math.sqrt(squaredError / count);
        assertTrue("Full Mel tensor max absolute error too high: " + maxAbs, maxAbs <= 0.02);
        assertTrue("Full Mel tensor RMS error too high: " + rms, rms <= 0.005);
    }

}
