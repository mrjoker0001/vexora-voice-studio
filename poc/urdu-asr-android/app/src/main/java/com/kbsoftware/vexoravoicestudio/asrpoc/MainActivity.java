package com.kbsoftware.vexoravoicestudio.asrpoc;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.os.Debug;
import android.os.PowerManager;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.k2fsa.sherpa.onnx.OnlineRecognizer;

import java.io.InputStream;
import java.io.File;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Isolated dependency, JNI, model-import and file-to-transcript POC.
 * Production app remains untouched; no audio is sent to a server.
 */
public final class MainActivity extends Activity {
    private static final int REQUEST_WAV = 4102;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView status;
    private Button downloadButton;
    private Button transcribeButton;
    private volatile boolean modelReady = false;
    private boolean nativeReady = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String nativeStatus;
        try {
            Class.forName(OnlineRecognizer.class.getName(), true,
                    OnlineRecognizer.class.getClassLoader());
            nativeReady = true;
            nativeStatus = "JNI native library load: SUCCESS";
        } catch (Throwable error) {
            nativeStatus = "JNI native library load: FAILED\n"
                    + error.getClass().getSimpleName() + ": " + error.getMessage();
        }

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(32, 40, 32, 32);

        TextView heading = new TextView(this);
        heading.setText("VEXORA Urdu ASR Android POC");
        heading.setTextSize(21);
        layout.addView(heading);

        status = new TextView(this);
        status.setTextSize(15);
        status.setPadding(0, 24, 0, 24);
        status.setText(nativeStatus + "\n\n"
                + "Model: Indic-Lekhan 640 ms INT8 (Urdu joiner)\n"
                + "Revision: d13a34654cf84f5db266d3e36737f9f22e1183f4\n"
                + "Inference: waiting for verified model\n"
                + "Audio upload: none");
        layout.addView(status);

        downloadButton = new Button(this);
        downloadButton.setText("Download verified model (Wi-Fi only)");
        downloadButton.setOnClickListener(view -> beginModelDownload());
        layout.addView(downloadButton);

        transcribeButton = new Button(this);
        transcribeButton.setText("Select WAV & transcribe offline");
        transcribeButton.setEnabled(false);
        transcribeButton.setOnClickListener(view -> chooseWav());
        layout.addView(transcribeButton);

        TextView privacy = new TextView(this);
        privacy.setPadding(0, 18, 0, 0);
        privacy.setTextSize(13);
        privacy.setText("The five model files are downloaded only after you tap the "
                + "button, saved in this app's private storage, and checked against "
                + "their exact byte sizes and SHA-256 fingerprints. Mobile data is "
                + "not used. Select a local mono PCM16 WAV file for offline Urdu "
                + "transcription. No microphone audio or transcript is uploaded.");
        layout.addView(privacy);

        setContentView(layout);
        verifyExistingModel();
    }

    private void verifyExistingModel() {
        status.setText(status.getText() + "\n\nChecking any previously installed model…");
        worker.execute(() -> {
            try {
                boolean valid = IndicLekhanModelInstaller.verifyInstalled(getApplicationContext());
                modelReady = valid;
                runOnUiThread(() -> {
                    transcribeButton.setEnabled(valid && nativeReady);
                    if (valid) {
                        status.setText(status.getText() + "\nVerified model already installed.");
                        downloadButton.setText("Re-download verified model");
                    } else {
                        status.setText(status.getText() + "\nNo verified model installed yet.");
                    }
                });
            } catch (Exception error) {
                runOnUiThread(() -> status.setText("Model verification failed: "
                        + error.getMessage()));
            }
        });
    }

    private void beginModelDownload() {
        if (!isOnWifi()) {
            status.setText("Wi-Fi connection required. No download was started. "
                    + "Connect to Wi-Fi and try again.");
            return;
        }

        downloadButton.setEnabled(false);
        transcribeButton.setEnabled(false);
        modelReady = false;
        status.setText("Preparing secure model download…");
        worker.execute(() -> {
            try {
                File installed = IndicLekhanModelInstaller.install(
                        getApplicationContext(),
                        message -> runOnUiThread(() -> status.setText(message)));
                boolean valid = IndicLekhanModelInstaller.verifyInstalled(
                        getApplicationContext());
                modelReady = valid;
                runOnUiThread(() -> {
                    status.setText(valid
                            ? "MODEL PACK VERIFIED AND INSTALLED\n"
                                + installed.getAbsolutePath()
                                + "\n\nAll five files passed exact size and SHA-256 checks."
                            : "Installed model failed its final integrity check.");
                    downloadButton.setText("Re-download verified model");
                    downloadButton.setEnabled(true);
                    transcribeButton.setEnabled(valid && nativeReady);
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    status.setText("MODEL DOWNLOAD / VERIFICATION FAILED\n"
                            + error.getClass().getSimpleName() + ": "
                            + error.getMessage()
                            + "\n\nNo unverified model pack was activated.");
                    downloadButton.setEnabled(true);
                });
            }
        });
    }

    private void chooseWav() {
        if (!nativeReady) {
            status.setText("Native audio runtime is unavailable on this device. Transcription is disabled.");
            return;
        }
        if (!modelReady) {
            status.setText("Install and verify the Urdu model first.");
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("audio/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[] {"audio/wav", "audio/x-wav", "audio/vnd.wave"});
        startActivityForResult(intent, REQUEST_WAV);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_WAV || resultCode != RESULT_OK
                || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        transcribeButton.setEnabled(false);
        downloadButton.setEnabled(false);
        status.setText("Preparing offline Urdu recognizer…");
        worker.execute(() -> transcribeSelectedFile(uri));
    }

    private void transcribeSelectedFile(Uri uri) {
        OnlineRecognizer recognizer = null;
        try {
            if (!IndicLekhanModelInstaller.verifyInstalled(getApplicationContext())) {
                throw new IllegalStateException("Model pack is missing or failed integrity checks");
            }
            File modelDirectory =
                    IndicLekhanModelInstaller.getInstalledDirectory(getApplicationContext());
            int pssBeforeInitKb = getProcessPssKb();
            String thermalBeforeInit = getThermalStatusLabel();
            long initStartedAt = System.nanoTime();
            recognizer = WavPcm16Transcriber.createRecognizer(modelDirectory.getAbsolutePath());
            long recognizerInitMs = (System.nanoTime() - initStartedAt) / 1_000_000L;
            int pssAfterInitKb = getProcessPssKb();
            String thermalAfterInit = getThermalStatusLabel();
            OnlineRecognizer activeRecognizer = recognizer;
            final WavPcm16Transcriber.TranscriptionResult result;
            try (InputStream input = getContentResolver().openInputStream(uri)) {
                if (input == null) throw new IllegalStateException("Cannot open selected audio file");
                result = WavPcm16Transcriber.transcribeDetailed(input, activeRecognizer);
            }
            String transcript = result.transcript == null ? "" : result.transcript;
            int pssAfterInferenceKb = getProcessPssKb();
            String thermalStatus = getThermalStatusLabel();
            String report = String.format(Locale.US,
                    "\n\nAudio: %.2f sec\nRecognizer init: %d ms"
                            + "\nProcessing: %d ms\nReal-time factor: %.3f"
                            + "\nProcess PSS before init: %s"
                            + "\nProcess PSS after init: %s"
                            + "\nProcess PSS after inference: %s"
                            + "\nThermal before init: %s"\n                            + "\nThermal after init: %s"\n                            + "\nThermal after inference: %s"
                            + "\n(RTF below 1.0 means faster than playback)",
                    result.audioDurationMs / 1000.0, recognizerInitMs,
                    result.processingDurationMs, result.realTimeFactor,
                    formatKb(pssBeforeInitKb), formatKb(pssAfterInitKb),
                    formatKb(pssAfterInferenceKb), thermalBeforeInit,
                    thermalAfterInit, thermalStatus);
            runOnUiThread(() -> status.setText(
                    (transcript.trim().isEmpty()
                            ? "Transcription completed, but no words were recognized."
                            : "OFFLINE URDU TRANSCRIPT\n\n" + transcript)
                            + report
                            + "\n\nReview the text; this is ASR, not voice conversion."));
        } catch (Exception error) {
            runOnUiThread(() -> status.setText("TRANSCRIPTION FAILED\n"
                    + error.getClass().getSimpleName() + ": " + error.getMessage()));
        } finally {
            if (recognizer != null) recognizer.release();
            runOnUiThread(() -> {
                transcribeButton.setEnabled(modelReady && nativeReady);
                downloadButton.setEnabled(true);
            });
        }
    }

    private int getProcessPssKb() {
        try {
            Debug.MemoryInfo memoryInfo = new Debug.MemoryInfo();
            Debug.getMemoryInfo(memoryInfo);
            return memoryInfo.getTotalPss();
        } catch (RuntimeException error) {
            return -1;
        }
    }

    private static String formatKb(int value) {
        return value < 0 ? "unavailable" : String.format(Locale.US, "%,d KB", value);
    }

    private String getThermalStatusLabel() {
        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        if (powerManager == null) return "unavailable";
        switch (powerManager.getCurrentThermalStatus()) {
            case PowerManager.THERMAL_STATUS_NONE: return "none";
            case PowerManager.THERMAL_STATUS_LIGHT: return "light";
            case PowerManager.THERMAL_STATUS_MODERATE: return "moderate";
            case PowerManager.THERMAL_STATUS_SEVERE: return "severe";
            case PowerManager.THERMAL_STATUS_CRITICAL: return "critical";
            case PowerManager.THERMAL_STATUS_EMERGENCY: return "emergency";
            case PowerManager.THERMAL_STATUS_SHUTDOWN: return "shutdown";
            default: return "unknown";
        }
    }

    private boolean isOnWifi() {
        ConnectivityManager manager =
                (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) return false;
        Network active = manager.getActiveNetwork();
        if (active == null) return false;
        NetworkCapabilities capabilities = manager.getNetworkCapabilities(active);
        return capabilities != null
                && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }
}
