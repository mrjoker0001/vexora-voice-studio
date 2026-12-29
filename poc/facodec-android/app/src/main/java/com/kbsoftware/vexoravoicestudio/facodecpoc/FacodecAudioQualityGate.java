package com.kbsoftware.vexoravoicestudio.facodecpoc;

/** Local preflight checks for source and target-reference audio before expensive model inference. */
final class FacodecAudioQualityGate {
    static final int SAMPLE_RATE = 16000;
    static final int MAX_SECONDS = 60;
    private static final float SILENCE_THRESHOLD = 0.008f;
    private static final float MIN_PEAK = 0.02f;
    private static final double MIN_RMS = 0.003;
    private static final double MAX_SILENCE_RATIO = 0.98;
    private static final double MAX_CLIPPED_RATIO = 0.05;

    enum Role { SOURCE, TARGET_REFERENCE }

    static final class Metrics {
        final double durationSeconds;
        final double rms;
        final double peak;
        final double silenceRatio;
        final double clippedRatio;

        Metrics(double durationSeconds, double rms, double peak,
                double silenceRatio, double clippedRatio) {
            this.durationSeconds = durationSeconds;
            this.rms = rms;
            this.peak = peak;
            this.silenceRatio = silenceRatio;
            this.clippedRatio = clippedRatio;
        }

        String summary() {
            return String.format(java.util.Locale.ROOT,
                    "%.2f s, RMS %.4f, peak %.3f, silence %.1f%%, clipped %.1f%%",
                    durationSeconds, rms, peak, silenceRatio * 100.0, clippedRatio * 100.0);
        }
    }

    private FacodecAudioQualityGate() {}

    static Metrics validate(float[] samples, Role role) {
        if (samples == null) throw new IllegalArgumentException("Audio is missing.");
        if (role == null) throw new IllegalArgumentException("Audio role is missing.");
        int minimumSamples = role == Role.TARGET_REFERENCE ? SAMPLE_RATE : SAMPLE_RATE / 2;
        if (samples.length < minimumSamples) {
            throw new IllegalArgumentException(role == Role.TARGET_REFERENCE
                    ? "Target voice reference must be at least 1 second long."
                    : "Source speech must be at least 0.5 seconds long.");
        }
        if (samples.length > SAMPLE_RATE * MAX_SECONDS) {
            throw new IllegalArgumentException("Audio exceeds the 60-second conversion limit.");
        }

        double sumSquares = 0.0;
        double peak = 0.0;
        long silent = 0;
        long clipped = 0;
        for (float sample : samples) {
            if (!Float.isFinite(sample)) {
                throw new IllegalArgumentException("Audio contains non-finite samples.");
            }
            double magnitude = Math.abs((double) sample);
            sumSquares += (double) sample * sample;
            peak = Math.max(peak, magnitude);
            if (magnitude < SILENCE_THRESHOLD) silent++;
            if (magnitude >= 0.999) clipped++;
        }
        double rms = Math.sqrt(sumSquares / samples.length);
        double silenceRatio = (double) silent / samples.length;
        double clippedRatio = (double) clipped / samples.length;
        if (peak < MIN_PEAK || rms < MIN_RMS || silenceRatio > MAX_SILENCE_RATIO) {
            throw new IllegalArgumentException(role == Role.TARGET_REFERENCE
                    ? "Target voice reference is nearly silent. Choose a clear speech recording."
                    : "Source recording is nearly silent. Record the speech again.");
        }
        if (clippedRatio > MAX_CLIPPED_RATIO) {
            throw new IllegalArgumentException(role == Role.TARGET_REFERENCE
                    ? "Target reference is heavily clipped. Choose a cleaner recording."
                    : "Source recording is heavily clipped. Record at a lower microphone level.");
        }
        return new Metrics((double) samples.length / SAMPLE_RATE, rms, peak,
                silenceRatio, clippedRatio);
    }
}
