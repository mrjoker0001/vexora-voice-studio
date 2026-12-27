package com.kbsoftware.vexoravoicestudio.facodecpoc;

import ai.onnxruntime.NodeInfo;
import ai.onnxruntime.OnnxJavaType;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int PICK_MODEL = 41;
    private static final long MAX_MODEL_BYTES = 160L * 1024L * 1024L;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView status;
    private Button inspectButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 24, 24, 24);

        TextView heading = new TextView(this);
        heading.setText("VEXORA · FACodec Runtime Lab");
        heading.setTextSize(22);
        root.addView(heading);

        TextView note = new TextView(this);
        note.setText("Offline graph inspection only. Select one FACodec ONNX file at a time. No model is downloaded and no audio is processed in this stage.");
        note.setTextSize(15);
        root.addView(note);

        inspectButton = new Button(this);
        inspectButton.setText("Select ONNX graph & inspect");
        inspectButton.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, PICK_MODEL);
        });
        root.addView(inspectButton);

        status = new TextView(this);
        status.setTextSize(13);
        status.setText("Checking ONNX Runtime...");
        root.addView(status);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);

        worker.execute(() -> {
            String result;
            try {
                OrtEnvironment env = OrtEnvironment.getEnvironment();
                result = "Native ONNX Runtime loaded. Version: " + env.getVersion()
                        + "\nRuntime ready. Choose an ONNX graph to inspect.";
            } catch (Throwable error) {
                result = "Native runtime load failed: " + error.getClass().getSimpleName()
                        + ": " + String.valueOf(error.getMessage());
            }
            final String message = result;
            runOnUiThread(() -> status.setText(message));
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_MODEL || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        inspectButton.setEnabled(false);
        status.setText("Copying selected graph to temporary app storage...");
        worker.execute(() -> inspectGraph(uri));
    }

    private void inspectGraph(Uri uri) {
        File staged = null;
        String report;
        try {
            staged = File.createTempFile("facodec-graph-", ".onnx", getCacheDir());
            long total = 0;
            try (InputStream input = getContentResolver().openInputStream(uri);
                 FileOutputStream output = new FileOutputStream(staged)) {
                if (input == null) throw new IllegalStateException("Could not open selected document");
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > MAX_MODEL_BYTES) throw new IllegalArgumentException("Graph exceeds 160 MiB safety limit");
                    output.write(buffer, 0, count);
                }
                output.getFD().sync();
            }
            if (staged.length() < 1024) throw new IllegalArgumentException("Selected file is too small to be an ONNX graph");

            OrtEnvironment env = OrtEnvironment.getEnvironment();
            try (OrtSession.SessionOptions options = new OrtSession.SessionOptions();
                 OrtSession session = env.createSession(staged.getAbsolutePath(), options)) {
                StringBuilder text = new StringBuilder();
                text.append("GRAPH LOAD: PASS\n");
                text.append("Runtime: ").append(env.getVersion()).append("\n");
                text.append("File bytes: ").append(staged.length()).append("\n\nINPUTS\n");
                appendNodes(text, session.getInputInfo());
                text.append("\nOUTPUTS\n");
                appendNodes(text, session.getOutputInfo());
                report = text.toString();
            }
        } catch (Throwable error) {
            report = "GRAPH LOAD: FAILED\n" + error.getClass().getSimpleName()
                    + ": " + String.valueOf(error.getMessage());
        } finally {
            if (staged != null && staged.exists()) staged.delete();
        }
        final String message = report;
        runOnUiThread(() -> {
            status.setText(message);
            inspectButton.setEnabled(true);
        });
    }

    private static void appendNodes(StringBuilder text, Map<String, NodeInfo> nodes) {
        for (Map.Entry<String, NodeInfo> entry : nodes.entrySet()) {
            NodeInfo node = entry.getValue();
            text.append(node.getName()).append(": ");
            if (node.getInfo() instanceof TensorInfo) {
                TensorInfo tensor = (TensorInfo) node.getInfo();
                text.append(tensor.type).append(" shape=");
                text.append(java.util.Arrays.toString(tensor.getShape()));
            } else {
                text.append(node.getInfo().getClass().getSimpleName());
            }
            text.append("\n");
        }
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }
}
