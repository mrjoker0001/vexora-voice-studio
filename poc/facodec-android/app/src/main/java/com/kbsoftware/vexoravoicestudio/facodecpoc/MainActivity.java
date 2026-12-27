package com.kbsoftware.vexoravoicestudio.facodecpoc;

import ai.onnxruntime.NodeInfo;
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
import java.io.OutputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.security.MessageDigest;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int PICK_MODEL = 41;
    private static final int PICK_SOURCE = 42;
    private static final int PICK_REFERENCE = 43;
    private static final int CREATE_OUTPUT = 44;
    private static final long MAX_MODEL_BYTES = 160L * 1024L * 1024L;
    private static final String[] GRAPH_ROLES = {
            "Encoder", "Timbre extractor", "Prosody quantizer", "Waveform decoder"
    };
    private static final String[] MODEL_FILES = {
            "facodec_encoder_q8.onnx",
            "facodec_timbre_q8.onnx",
            "facodec_quantize_q8.onnx",
            "facodec_decoder_q8.onnx"
    };
    // Exact pinned FACodec Q8 model artifacts; graph shape alone is not an integrity check.
    private static final long[] MODEL_SIZES = {
            4979562L, 12659511L, 13061686L, 38604746L
    };
    private static final String[] MODEL_SHA256 = {
            "db6c42b9d5e0ad10353ba5a193d7794ba6dfe039c958571ede56c1eb2777a658",
            "7102d36a9621de25a52a46c9b3ec1e7c731429d7140d7de22de8e57d0dcef73f",
            "0db5c5243d08285f4609e623df202936a4bfab04bf1b338ba275b6e49132f8b2",
            "75316291882b9d14653ffc6da4c3f85ad724fe8a71f40f8096b039cdd09bda69"
    };
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView status;
    private Button inspectButton;
    private Button convertButton;
    private Button exportButton;
    private Uri sourceUri;
    private Uri referenceUri;
    private byte[] convertedWav;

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
        note.setText("Offline graph inspection and a manual source/reference WAV conversion lab. Select local model files and audio; nothing is automatically downloaded or uploaded.");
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

        Button sourceButton = new Button(this);
        sourceButton.setText("Choose source voice WAV");
        sourceButton.setOnClickListener(v -> chooseAudio(PICK_SOURCE));
        root.addView(sourceButton);

        Button referenceButton = new Button(this);
        referenceButton.setText("Choose target voice reference WAV");
        referenceButton.setOnClickListener(v -> chooseAudio(PICK_REFERENCE));
        root.addView(referenceButton);

        convertButton = new Button(this);
        convertButton.setText("Convert source to reference voice");
        convertButton.setEnabled(false);
        convertButton.setOnClickListener(v -> confirmAudioRights());
        root.addView(convertButton);

        exportButton = new Button(this);
        exportButton.setText("Save converted WAV");
        exportButton.setEnabled(false);
        exportButton.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("audio/wav");
            intent.putExtra(Intent.EXTRA_TITLE, "vexora-converted.wav");
            startActivityForResult(intent, CREATE_OUTPUT);
        });
        root.addView(exportButton);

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
                File modelDirectory = new File(getFilesDir(), "facodec");
                if (modelDirectory == null) {
                    throw new IllegalStateException("FACodec app storage is unavailable");
                }
                if (!modelDirectory.isDirectory() && !modelDirectory.mkdirs()) {
                    throw new IllegalStateException("Could not prepare FACodec app storage");
                }
                for (String modelName : MODEL_FILES) {
                        File destination = new File(modelDirectory, modelName);
                        File backup = new File(modelDirectory, modelName + ".bak");
                    if (!GraphImportTransaction.recoverInterruptedSwap(destination, backup)) {
                        throw new IllegalStateException("Could not recover interrupted model import: " + modelName);
                    }
                }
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
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == PICK_SOURCE) {
            sourceUri = uri;
            updateConversionAvailability();
            status.setText("Source audio selected. Choose a target voice reference.");
            return;
        }
        if (requestCode == PICK_REFERENCE) {
            referenceUri = uri;
            updateConversionAvailability();
            status.setText("Target reference selected. Ready for offline conversion.");
            return;
        }
        if (requestCode == CREATE_OUTPUT) {
            saveConvertedWav(uri);
            return;
        }
        if (requestCode != PICK_MODEL) return;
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

    private void chooseAudio(int requestCode) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("audio/wav");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/wav", "audio/x-wav", "audio/wave"});
        startActivityForResult(intent, requestCode);
    }

    private void updateConversionAvailability() {
        File modelDirectory = new File(getFilesDir(), "facodec");
        boolean modelsReady = modelDirectory != null;
        if (modelsReady) {
            for (String name : MODEL_FILES) {
                File graph = new File(modelDirectory, name);
                if (!graph.isFile() || graph.length() < 1024) {
                    modelsReady = false;
                    break;
                }
            }
        }
        convertButton.setEnabled(sourceUri != null && referenceUri != null && modelsReady);
    }

    private void confirmAudioRights() {
        if (sourceUri == null || referenceUri == null) return;
        new AlertDialog.Builder(this)
                .setTitle("Confirm audio rights")
                .setMessage("Before conversion, confirm that you own or have explicit permission to use both the source recording and the target voice reference, including any intended sharing of the generated audio. Do not use this tool to impersonate someone or mislead listeners.")
                .setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss())
                .setPositiveButton("I have permission", (dialog, which) -> runConversion())
                .show();
    }

    private void runConversion() {
        if (sourceUri == null || referenceUri == null) return;
        convertButton.setEnabled(false);
        exportButton.setEnabled(false);
        status.setText("Reading WAV files, resampling to 16 kHz and running FACodec...");
        worker.execute(() -> {
            try {
                File modelDirectory = new File(getFilesDir(), "facodec");
                if (modelDirectory == null) throw new IllegalStateException("App model directory unavailable.");
                FacodecWavAudio.Audio source;
                FacodecWavAudio.Audio reference;
                try (InputStream in = getContentResolver().openInputStream(sourceUri)) {
                    source = FacodecWavAudio.read(in);
                }
                try (InputStream in = getContentResolver().openInputStream(referenceUri)) {
                    reference = FacodecWavAudio.read(in);
                }
                try (FacodecInferencePipeline pipeline = new FacodecInferencePipeline(modelDirectory)) {
                    FacodecInferencePipeline.Conversion result =
                            pipeline.convert(source.samples16k, reference.samples16k);
                    convertedWav = FacodecWavAudio.encodePcm16Mono(result.waveform, 16000);
                    String report = "CONVERSION: COMPLETE (lab POC)\n"
                            + "Source: " + source.sourceRate + " Hz, " + source.sourceChannels + " channel(s)\n"
                            + "Reference: " + reference.sourceRate + " Hz, " + reference.sourceChannels + " channel(s)\n"
                            + "Source frames: " + result.sourceFrames + "\n"
                            + "Reference frames: " + result.referenceFrames + "\n"
                            + "Output samples: " + result.waveform.length + "\n"
                            + "Output: mono PCM16 WAV at 16 kHz\n"
                            + "Synthetic model test only; Urdu speech quality and naturalness are not validated.";
                    runOnUiThread(() -> {
                        status.setText(report);
                        exportButton.setEnabled(true);
                        convertButton.setEnabled(true);
                    });
                }
            } catch (Throwable error) {
                runOnUiThread(() -> {
                    status.setText("CONVERSION FAILED\n" + error.getClass().getSimpleName()
                            + ": " + String.valueOf(error.getMessage()));
                    convertButton.setEnabled(true);
                });
            }
        });
    }

    private void saveConvertedWav(Uri destination) {
        if (convertedWav == null || destination == null) return;
        exportButton.setEnabled(false);
        worker.execute(() -> {
            String report;
            try (OutputStream output = getContentResolver().openOutputStream(destination, "w")) {
                if (output == null) throw new IllegalStateException("Could not open output document.");
                output.write(convertedWav);
                output.flush();
                report = "Converted WAV saved successfully.";
            } catch (Throwable error) {
                report = "WAV export failed: " + error.getClass().getSimpleName()
                        + ": " + String.valueOf(error.getMessage());
            }
            final String message = report;
            runOnUiThread(() -> {
                status.setText(message);
                exportButton.setEnabled(convertedWav != null);
            });
        });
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
            if (staged.length() != MODEL_SIZES[role]
                    || !sha256(staged).equals(MODEL_SHA256[role])) {
                throw new IllegalArgumentException("This is not the exact pinned FACodec Q8 graph for the selected role. The file was rejected before import.");
            }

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
                if (contractError == null) {
                    File modelDirectory = new File(getFilesDir(), "facodec");
                    if (modelDirectory == null) throw new IllegalStateException("App model directory unavailable.");
                    if (!modelDirectory.exists() && !modelDirectory.mkdirs()) {
                        throw new IllegalStateException("Could not create private FACodec model directory.");
                    }
                    File destination = new File(modelDirectory, MODEL_FILES[role]);
                    File partial = new File(modelDirectory, MODEL_FILES[role] + ".part");
                    try (InputStream input = new java.io.FileInputStream(staged);
                         FileOutputStream output = new FileOutputStream(partial)) {
                        byte[] buffer = new byte[64 * 1024];
                        int count;
                        while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                        output.getFD().sync();
                    }
                    if (partial.length() != staged.length()) {
                        partial.delete();
                        throw new IllegalStateException("Imported graph size verification failed.");
                    }
                    File backup = new File(modelDirectory, MODEL_FILES[role] + ".bak");
                    if (!GraphImportTransaction.activate(partial, destination, backup)) {
                        partial.delete();
                        throw new IllegalStateException("Could not safely activate the imported graph; the previous graph was preserved where possible.");
                    }
                    text.append("\nIMPORTED: ").append(destination.getName())
                            .append("\nStored in private app storage.\n");
                }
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
            updateConversionAvailability();
        });
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte value : digest.digest()) hex.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
        return hex.toString();
    }

    private static String validateContract(int role, Map<String, NodeInfo> inputs,
                                           Map<String, NodeInfo> outputs) {
        Map<String, FacodecGraphContract.NodeDescriptor> inputDescriptors =
                describeNodes(inputs);
        Map<String, FacodecGraphContract.NodeDescriptor> outputDescriptors =
                describeNodes(outputs);
        return FacodecGraphContract.validate(role, inputDescriptors, outputDescriptors);
    }

    private static Map<String, FacodecGraphContract.NodeDescriptor> describeNodes(
            Map<String, NodeInfo> nodes) {
        Map<String, FacodecGraphContract.NodeDescriptor> described = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, NodeInfo> entry : nodes.entrySet()) {
            NodeInfo node = entry.getValue();
            if (node.getInfo() instanceof TensorInfo) {
                TensorInfo tensor = (TensorInfo) node.getInfo();
                described.put(entry.getKey(), new FacodecGraphContract.NodeDescriptor(
                        entry.getKey(), tensor.type.name(), tensor.getShape(), true));
            } else {
                described.put(entry.getKey(), new FacodecGraphContract.NodeDescriptor(
                        entry.getKey(), node.getInfo().getClass().getSimpleName(),
                        new long[0], false));
            }
        }
        return described;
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
