package com.kbsoftware.vexoravoicestudio.facodecpoc;

/** Pure-Java FACodec V2 source prosody feature: first 20 HTK log-mel bins at 16 kHz. */
final class FacodecProsodyMel {
    static final int SAMPLE_RATE = 16000;
    static final int HOP = 200;
    static final int FFT_SIZE = 1024;
    static final int WINDOW_SIZE = 800;
    static final int MEL_BINS = 80;
    private static final int OUTPUT_BINS = 20;
    private static final int PAD = (FFT_SIZE - HOP) / 2;
    private static final float[][] FILTERBANK = buildFilterbank();

    private FacodecProsodyMel() {}

    /** Returns [20][frames], matching upstream _compute_prosody_mel after batch removal. */
    static float[][] compute(float[] audio) {
        if (audio == null || audio.length < 2) {
            throw new IllegalArgumentException("Audio must contain at least two samples.");
        }
        float[] padded = reflectPad(audio, PAD);
        int frames = 1 + (padded.length - WINDOW_SIZE) / HOP;
        float[][] result = new float[OUTPUT_BINS][frames];
        float[] window = hann(WINDOW_SIZE);
        for (int frameIndex = 0; frameIndex < frames; frameIndex++) {
            double[] real = new double[FFT_SIZE];
            double[] imag = new double[FFT_SIZE];
            int offset = frameIndex * HOP;
            for (int i = 0; i < WINDOW_SIZE; i++) {
                real[i] = (double) padded[offset + i] * window[i];
            }
            fft(real, imag);
            double[] magnitudes = new double[FFT_SIZE / 2 + 1];
            for (int k = 0; k < magnitudes.length; k++) {
                magnitudes[k] = Math.hypot(real[k], imag[k]);
            }
            for (int mel = 0; mel < OUTPUT_BINS; mel++) {
                double sum = 0.0;
                for (int bin = 0; bin < magnitudes.length; bin++) {
                    sum += FILTERBANK[mel][bin] * magnitudes[bin];
                }
                result[mel][frameIndex] = (float) Math.log(Math.max(sum, 1.0e-5));
            }
        }
        return result;
    }

    private static float[] reflectPad(float[] input, int pad) {
        float[] output = new float[input.length + 2 * pad];
        System.arraycopy(input, 0, output, pad, input.length);
        int period = 2 * (input.length - 1);
        for (int i = 0; i < pad; i++) {
            int index = Math.floorMod(-pad + i, period);
            int reflected = index < input.length ? index : period - index;
            output[i] = input[reflected];
            int rightIndex = input.length + i;
            index = Math.floorMod(input.length + i, period);
            reflected = index < input.length ? index : period - index;
            output[pad + input.length + i] = input[reflected];
        }
        return output;
    }

    private static float[] hann(int length) {
        float[] result = new float[length];
        for (int i = 0; i < length; i++) {
            result[i] = (float) (0.5 - 0.5 * Math.cos(2.0 * Math.PI * i / (length - 1)));
        }
        return result;
    }

    private static float[][] buildFilterbank() {
        float[][] filters = new float[MEL_BINS][FFT_SIZE / 2 + 1];
        double melMin = hzToMel(0.0);
        double melMax = hzToMel(8000.0);
        int[] bins = new int[MEL_BINS + 2];
        for (int i = 0; i < bins.length; i++) {
            double mel = melMin + (melMax - melMin) * i / (MEL_BINS + 1);
            double hz = melToHz(mel);
            bins[i] = (int) Math.floor((FFT_SIZE + 1) * hz / SAMPLE_RATE);
        }
        for (int m = 1; m <= MEL_BINS; m++) {
            int left = bins[m - 1], center = bins[m], right = bins[m + 1];
            for (int k = left; k < center; k++) {
                if (center != left) filters[m - 1][k] = (float) (k - left) / (center - left);
            }
            for (int k = center; k < right; k++) {
                if (right != center) filters[m - 1][k] = (float) (right - k) / (right - center);
            }
            double norm = 2.0 / (melToHz(hzToMel(0.0) + 0) + 1); // overwritten below
            double lowMel = melMin + (melMax - melMin) * (m - 1) / (MEL_BINS + 1);
            double highMel = melMin + (melMax - melMin) * (m + 1) / (MEL_BINS + 1);
            norm = 2.0 / (melToHz(highMel) - melToHz(lowMel));
            for (int k = 0; k < filters[m - 1].length; k++) filters[m - 1][k] *= (float) norm;
        }
        float[][] first = new float[OUTPUT_BINS][FFT_SIZE / 2 + 1];
        for (int i = 0; i < OUTPUT_BINS; i++) System.arraycopy(filters[i], 0, first[i], 0, first[i].length);
        return first;
    }

    private static double hzToMel(double hz) {
        return 2595.0 * Math.log10(1.0 + hz / 700.0);
    }

    private static double melToHz(double mel) {
        return 700.0 * (Math.pow(10.0, mel / 2595.0) - 1.0);
    }

    private static void fft(double[] real, double[] imag) {
        int n = real.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >>> 1;
            for (; (j & bit) != 0; bit >>>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double temp = real[i]; real[i] = real[j]; real[j] = temp;
                temp = imag[i]; imag[i] = imag[j]; imag[j] = temp;
            }
        }
        for (int length = 2; length <= n; length <<= 1) {
            double angle = -2.0 * Math.PI / length;
            double stepReal = Math.cos(angle), stepImag = Math.sin(angle);
            for (int start = 0; start < n; start += length) {
                double wr = 1.0, wi = 0.0;
                int half = length >>> 1;
                for (int j = 0; j < half; j++) {
                    int even = start + j, odd = even + half;
                    double tr = wr * real[odd] - wi * imag[odd];
                    double ti = wr * imag[odd] + wi * real[odd];
                    real[odd] = real[even] - tr;
                    imag[odd] = imag[even] - ti;
                    real[even] += tr;
                    imag[even] += ti;
                    double nextWr = wr * stepReal - wi * stepImag;
                    wi = wr * stepImag + wi * stepReal;
                    wr = nextWr;
                }
            }
        }
    }
}
