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
    private static final String[] MODEL_FILES = PinnedFacodecModelIntegrity.FILES;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView status;
    private Button inspectButton;
    private Button sourceButton;
    private Button referenceButton;
    private Button convertButton;
    private Button exportButton;
    private Uri sourceUri;
    private Uri referenceUri;
    private volatile File convertedWavFile;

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
        note.setText("Offline FACodec feasibility lab. Use a clean source recording (at least 0.5 s) and a clear target-voice reference (at least 1 s; 5–15 s of speech is preferable). Avoid silence, music, heavy background noise and clipping. Audio stays on this device; nothing is automatically downloaded or uploaded.");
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

        sourceButton = new Button(this);
        sourceButton.setText("Choose source voice WAV");
        sourceButton.setOnClickListener(v -> chooseAudio(PICK_SOURCE));
        root.addView(sourceButton);

        referenceButton = new Button(this);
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
        if (savedInstanceState != null) {
            String savedSource = savedInstanceState.getString("selected_source_uri");
            String savedReference = savedInstanceState.getString("selected_reference_uri");
            if (savedSource != null) sourceUri = Uri.parse(savedSource);
            if (savedReference != null) referenceUri = Uri.parse(savedReference);
            updateConversionAvailability();
        }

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
                cleanupTemporaryWavs(modelDirectory);
                for (String modelName : MODEL_FILES) {
                    File destination = new File(modelDirectory, modelName);
                    File backup = new File(modelDirectory, modelName + ".bak");
                    if (!GraphImportTransaction.recoverInterruptedSwap(destination, backup)) {
                        throw new IllegalStateException("Could not recover interrupted model import: " + modelName);
                    }
                }
                OrtEnvironment env = FacodecOrtRuntime.createOfflineEnvironment();
                result = "Native ONNX Runtime loaded. Version: " + env.getVersion()
                        + "\nRuntime ready. Select a local FACodec graph.";
            } catch (Throwable error) {
                result = "Native runtime load failed: " + error.getClass().getSimpleName()
                        + ": " + String.valueOf(error.getMessage());
            }
            final String message = result;
            postUiIfAlive(() -> status.setText(message));
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == PICK_SOURCE) {
            sourceUri = retainPersistableReadAccess(uri, sourceUri);
            updateConversionAvailability();
            status.setText("Source audio selected. Choose a target voice reference.");
            return;
        }
        if (requestCode == PICK_REFERENCE) {
            referenceUri = retainPersistableReadAccess(uri, referenceUri);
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

    private Uri retainPersistableReadAccess(Uri selected, Uri previous) {
        if (previous != null && !previous.equals(selected)) {
            try {
                getContentResolver().releasePersistableUriPermission(
                        previous, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException ignored) {
                // A provider may not have issued a persistable grant for the old URI.
            }
        }
        try {
            getContentResolver().takePersistableUriPermission(
                    selected, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // Keep the current Activity's temporary picker grant if persistence is unsupported.
        }
        return selected;
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        if (sourceUri != null) outState.putString("selected_source_uri", sourceUri.toString());
        if (referenceUri != null) outState.putString("selected_reference_uri", referenceUri.toString());
        super.onSaveInstanceState(outState);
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
        final Uri selectedSource = sourceUri;
        final Uri selectedReference = referenceUri;
        convertButton.setEnabled(false);
        sourceButton.setEnabled(false);
        referenceButton.setEnabled(false);
        exportButton.setEnabled(false);
        status.setText("Reading WAV files, resampling to 16 kHz and running FACodec...");
        worker.execute(() -> {
            try {
                ConversionArtifact artifact = createConversionArtifact(
                        getContentResolver(), new File(getFilesDir(), "facodec"),
                        selectedSource, selectedReference);
                File previousArtifact = convertedWavFile;
                convertedWavFile = artifact.wavFile;
                if (previousArtifact != null && !previousArtifact.equals(artifact.wavFile)) {
                    previousArtifact.delete();
                }
                postUiIfAlive(() -> {
                    status.setText(artifact.report);
                    exportButton.setEnabled(true);
                    sourceButton.setEnabled(true);
                    referenceButton.setEnabled(true);
                    convertButton.setEnabled(true);
                });
            } catch (Throwable error) {
                postUiIfAlive(() -> {
                    status.setText("CONVERSION FAILED\n" + error.getClass().getSimpleName()
                            + ": " + String.valueOf(error.getMessage()));
                    sourceButton.setEnabled(true);
                    referenceButton.setEnabled(true);
                    convertButton.setEnabled(true);
                    File current = convertedWavFile;
                    exportButton.setEnabled(current != null && current.isFile());
                });
            }
        });
    }

    private static ConversionArtifact createConversionArtifact(
            android.content.ContentResolver resolver, File modelDirectory,
            Uri sourceUri, Uri referenceUri) throws Exception {
        FacodecWavAudio.Audio source;
        FacodecWavAudio.Audio reference;
        try (InputStream in = resolver.openInputStream(sourceUri)) {
            if (in == null) throw new IllegalStateException("Could not open source WAV.");
            source = FacodecWavAudio.read(in);
        }
        try (InputStream in = resolver.openInputStream(referenceUri)) {
            if (in == null) throw new IllegalStateException("Could not open reference WAV.");
            reference = FacodecWavAudio.read(in);
        }
        final int sourceRate = source.sourceRate;
        final int sourceChannels = source.sourceChannels;
        final int referenceRate = reference.sourceRate;
        final int referenceChannels = reference.sourceChannels;
        // Reject unusable audio before loading four large ONNX sessions.
        final FacodecAudioQualityGate.Metrics sourceQuality = FacodecAudioQualityGate.validate(
                source.samples16k, FacodecAudioQualityGate.Role.SOURCE);
        final FacodecAudioQualityGate.Metrics referenceQuality = FacodecAudioQualityGate.validate(
                reference.samples16k, FacodecAudioQualityGate.Role.TARGET_REFERENCE);
        final FacodecInferencePipeline.Conversion result;
        try (FacodecInferencePipeline pipeline = new FacodecInferencePipeline(modelDirectory)) {
            result = pipeline.convert(source.samples16k, reference.samples16k);
        }
        source = null;
        reference = null;
        File wavFile = File.createTempFile("vexora-facodec-", ".wav", modelDirectory);
        boolean complete = false;
        try (FileOutputStream output = new FileOutputStream(wavFile)) {
            FacodecWavAudio.writePcm16Mono(output, result.waveform, 16000);
            output.getFD().sync();
            complete = true;
        } finally {
            if (!complete) wavFile.delete();
        }
        String report = "CONVERSION: COMPLETE (lab POC)\n"
                + "Source: " + sourceRate + " Hz, " + sourceChannels + " channel(s)\n"
                + "Reference: " + referenceRate + " Hz, " + referenceChannels + " channel(s)\n"
                + "Source quality: " + sourceQuality.summary() + "\n"
                + "Reference quality: " + referenceQuality.summary() + "\n"
                + "Source frames: " + result.sourceFrames + "\n"
                + "Reference frames: " + result.referenceFrames + "\n"
                + "Output samples: " + result.waveform.length + "\n"
                + "Output: mono PCM16 WAV at 16 kHz\n"
                + "Synthetic model test only; Urdu speech quality and naturalness are not validated.";
        return new ConversionArtifact(wavFile, report);
    }

    private static final class ConversionArtifact {
        final File wavFile;
        final String report;
        ConversionArtifact(File wavFile, String report) {
            this.wavFile = wavFile;
            this.report = report;
        }
    }

    private void saveConvertedWav(Uri destination) {
        final File sourceFile = convertedWavFile;
        if (sourceFile == null || !sourceFile.isFile() || destination == null) return;
        exportButton.setEnabled(false);
        worker.execute(() -> {
            String report;
            try (InputStream input = new java.io.FileInputStream(sourceFile);
                 OutputStream output = getContentResolver().openOutputStream(destination, "w")) {
                if (output == null) throw new IllegalStateException("Could not open output document.");
                byte[] buffer = new byte[32 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                output.flush();
                report = "Converted WAV saved successfully.";
            } catch (Throwable error) {
                report = "WAV export failed: " + error.getClass().getSimpleName()
                        + ": " + String.valueOf(error.getMessage());
            }
            final String message = report;
            postUiIfAlive(() -> {
                status.setText(message);
                exportButton.setEnabled(convertedWavFile != null && convertedWavFile.isFile());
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
            PinnedFacodecModelIntegrity.verify(staged, role);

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
                    // Re-check the exact pinned bytes after the private-storage copy,
                    // not only the temporary document-picker staging file.
                    try {
                        PinnedFacodecModelIntegrity.verify(partial, role);
                    } catch (Exception integrityError) {
                        partial.delete();
                        throw new IllegalStateException(
                                "Imported graph failed its final size/SHA-256 verification.",
                                integrityError);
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
        postUiIfAlive(() -> {
            status.setText(message);
            inspectButton.setEnabled(true);
            updateConversionAvailability();
        });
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

    private static void cleanupTemporaryWavs(File directory) {
        File[] files = directory.listFiles((dir, name) ->
                name.startsWith("vexora-facodec-") && name.endsWith(".wav"));
        if (files == null) return;
        // A recreated Activity may share an export in progress with its predecessor.
        // Only remove abandoned artifacts older than 24 hours.
        long staleBefore = System.currentTimeMillis() - 24L * 60L * 60L * 1000L;
        for (File file : files) {
            if (file.isFile() && file.lastModified() < staleBefore) {
                file.delete();
            }
        }
    }

    /** Ignore worker callbacks after this Activity instance has been destroyed. */
    private void postUiIfAlive(Runnable action) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) action.run();
        });
    }

    @Override
    protected void onDestroy() {
        // Queue cleanup after active conversion/export so export keeps a stable source file.
        try {
            worker.execute(() -> {
                File artifact = convertedWavFile;
                convertedWavFile = null;
                if (artifact != null && artifact.isFile()) artifact.delete();
            });
            worker.shutdown();
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            worker.shutdown();
        }
        super.onDestroy();
    }
}
