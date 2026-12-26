package com.kbsoftware.vexoravoicestudio.asrpoc;

import android.app.Activity;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.k2fsa.sherpa.onnx.OnlineModelConfig;
import com.k2fsa.sherpa.onnx.OnlineRecognizer;
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Isolated dependency, JNI and verified model-download POC.
 * No ASR inference is run yet; production app remains untouched.
 */
public final class MainActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView status;
    private Button downloadButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        OnlineTransducerModelConfig transducer = new OnlineTransducerModelConfig();
        transducer.setEncoder("models/encoder.onnx");
        transducer.setDecoder("models/decoder.onnx");
        transducer.setJoiner("models/joiner.onnx");

        OnlineModelConfig model = new OnlineModelConfig();
        model.setTransducer(transducer);
        model.setTokens("models/tokens.txt");
        model.setModelType("zipformer");

        OnlineRecognizerConfig recognizerConfig = new OnlineRecognizerConfig();
        recognizerConfig.setModelConfig(model);

        String nativeStatus;
        try {
            Class.forName(OnlineRecognizer.class.getName(), true,
                    OnlineRecognizer.class.getClassLoader());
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
                + "Inference: NOT RUN\n"
                + "Audio upload: none");
        layout.addView(status);

        downloadButton = new Button(this);
        downloadButton.setText("Download verified model (Wi-Fi only)");
        downloadButton.setOnClickListener(view -> beginModelDownload());
        layout.addView(downloadButton);

        TextView privacy = new TextView(this);
        privacy.setPadding(0, 18, 0, 0);
        privacy.setTextSize(13);
        privacy.setText("The five model files are downloaded only after you tap the "
                + "button, saved in this app's private storage, and checked against "
                + "their exact byte sizes and SHA-256 fingerprints. Mobile data is "
                + "not used. No microphone audio or transcript is uploaded.");
        layout.addView(privacy);

        setContentView(layout);
    }

    private void beginModelDownload() {
        if (!isOnWifi()) {
            status.setText("Wi-Fi connection required. No download was started. "
                    + "Connect to Wi-Fi and try again.");
            return;
        }

        downloadButton.setEnabled(false);
        status.setText("Preparing secure model download…");
        worker.execute(() -> {
            try {
                File installed = IndicLekhanModelInstaller.install(
                        getApplicationContext(),
                        message -> runOnUiThread(() -> status.setText(message)));
                runOnUiThread(() -> {
                    status.setText("MODEL PACK VERIFIED AND INSTALLED\n"
                            + installed.getAbsolutePath()
                            + "\n\nAll five files passed exact size and SHA-256 checks. "
                            + "ONNX inference has NOT been run yet.");
                    downloadButton.setText("Model verified");
                    downloadButton.setEnabled(true);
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
