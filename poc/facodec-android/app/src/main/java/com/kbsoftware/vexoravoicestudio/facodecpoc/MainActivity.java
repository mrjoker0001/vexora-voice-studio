package com.kbsoftware.vexoravoicestudio.facodecpoc;

import ai.onnxruntime.NodeInfo;
import ai.onnxruntime.OnnxJavaType;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int PICK_MODEL = 41;
    private static final long MAX_MODEL_BYTES = 160L * 1024L * 1024L;
    private static final String[] GRAPH_ROLES = {
            "Encoder", "Timbre extractor", "Prosody quantizer", "Waveform decoder"
    };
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
        note.setText("Offline graph inspection and adapter-contract validation. Choose the graph role after selecting a local ONNX file. No model is downloaded and no audio is processed.");
        note.setTextSize(15);
        root.addView(note);

        inspectButton = new Button(this);
        inspectButton.setText("Select ONNX graph & validate");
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
                        + "\nRuntime ready. Select a local FACodec graph.";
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
        new AlertDialog.Builder(this)
                .setTitle("Which FACodec graph is this?")
                .setItems(GRAPH_ROLES, (dialog, which) -> {
                    inspectButton.setEnabled(false);
                    status.setText("Loading graph and checking its adapter contract...");
                    worker.execute(() -> inspectGraph(uri, which));
                })
                .setOnCancelListener(dialog -> status.setText("Graph inspection cancelled."))
                .show();
    }

    private void inspectGraph(Uri uri, int role) {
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
                text.append("Graph role: ").append(GRAPH_ROLES[role]).append("\n");
                text.append("Runtime: ").append(env.getVersion()).append("\n");
                text.append("File bytes: ").append(staged.length()).append("\n\nINPUTS\n");
                appendNodes(text, session.getInputInfo());
                text.append("\nOUTPUTS\n");
                appendNodes(text, session.getOutputInfo());
                String contractError = validateContract(role, session.getInputInfo(), session.getOutputInfo());
                text.append("\nADAPTER CONTRACT: ").append(contractError == null ? "PASS" : "FAIL").append("\n");
                if (contractError != null) text.append(contractError).append("\n");
                text.append("Note: output node names are reported but not hard-coded; only documented output tensor types and shapes are checked.");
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

    private static String validateContract(int role, Map<String, NodeInfo> inputs,
                                           Map<String, NodeInfo> outputs) {
        String[] expectedNames;
        OnnxJavaType[] expectedTypes;
        long[][] expectedShapes;
        OnnxJavaType outputType = OnnxJavaType.FLOAT;
        long[] outputShape;
        switch (role) {
            case 0:
                expectedNames = new String[]{"wav"};
                expectedTypes = new OnnxJavaType[]{OnnxJavaType.FLOAT};
                expectedShapes = new long[][]{{1, 1, -1}};
                outputShape = new long[]{1, 256, -1};
                break;
            case 1:
                expectedNames = new String[]{"enc_feats"};
                expectedTypes = new OnnxJavaType[]{OnnxJavaType.FLOAT};
                expectedShapes = new long[][]{{1, 256, -1}};
                outputShape = new long[]{1, 256};
                break;
            case 2:
                expectedNames = new String[]{"enc_feats", "mel_20"};
                expectedTypes = new OnnxJavaType[]{OnnxJavaType.FLOAT, OnnxJavaType.FLOAT};
                expectedShapes = new long[][]{{1, 256, -1}, {1, 20, -1}};
                outputType = OnnxJavaType.INT64;
                outputShape = new long[]{6, 1, -1};
                break;
            case 3:
                expectedNames = new String[]{"vq_ids", "spk_embs"};
                expectedTypes = new OnnxJavaType[]{OnnxJavaType.INT64, OnnxJavaType.FLOAT};
                expectedShapes = new long[][]{{6, 1, -1}, {1, 256}};
                outputShape = new long[]{1, 1, -1};
                break;
            default:
                return "Unknown graph role.";
        }
        if (inputs.size() != expectedNames.length) return "Expected " + expectedNames.length + " input(s), found " + inputs.size();
        for (int i = 0; i < expectedNames.length; i++) {
            NodeInfo node = inputs.get(expectedNames[i]);
            if (node == null) return "Missing expected input: " + expectedNames[i];
            if (!(node.getInfo() instanceof TensorInfo)) return "Input is not a tensor: " + expectedNames[i];
            TensorInfo tensor = (TensorInfo) node.getInfo();
            String issue = checkTensor(expectedNames[i], tensor, expectedTypes[i], expectedShapes[i]);
            if (issue != null) return issue;
        }
        if (outputs.size() != 1) return "Expected one output tensor, found " + outputs.size();
        NodeInfo output = outputs.values().iterator().next();
        if (!(output.getInfo() instanceof TensorInfo)) return "Output is not a tensor.";
        return checkTensor("output", (TensorInfo) output.getInfo(), outputType, outputShape);
    }

    private static String checkTensor(String name, TensorInfo tensor,
                                      OnnxJavaType expectedType, long[] expectedShape) {
        if (tensor.type != expectedType) return name + " type mismatch: expected " + expectedType + ", got " + tensor.type;
        long[] actual = tensor.getShape();
        if (actual.length != expectedShape.length) {
            return name + " rank mismatch: expected " + expectedShape.length + ", got " + actual.length;
        }
        for (int i = 0; i < expectedShape.length; i++) {
            if (expectedShape[i] >= 0 && actual[i] >= 0 && actual[i] != expectedShape[i]) {
                return name + " dimension " + i + " mismatch: expected " + expectedShape[i] + ", got " + actual[i];
            }
        }
        return null;
    }

    private static void appendNodes(StringBuilder text, Map<String, NodeInfo> nodes) {
        for (Map.Entry<String, NodeInfo> entry : nodes.entrySet()) {
            NodeInfo node = entry.getValue();
            text.append(entry.getKey()).append(": ");
            if (node.getInfo() instanceof TensorInfo) {
                TensorInfo tensor = (TensorInfo) node.getInfo();
                text.append(tensor.type).append(" shape=");
                text.append(Arrays.toString(tensor.getShape()));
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
