package com.kbsoftware.vexoravoicestudio.facodecpoc;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Local-only diagnostic writer for deterministic FACodec tensor parity captures.
 * Binary payloads are little-endian and accompanied by JSONL shape/dtype metadata.
 * Captures may contain personal audio; callers must use synthetic fixtures or
 * consented material and must not upload snapshots without explicit permission.
 */
final class FacodecTensorSnapshotWriter implements FacodecInferencePipeline.TensorObserver {
    private static final int MAX_ELEMENTS = 10_000_000;
    private static final int BUFFER_BYTES = 8192;
    private final File directory;
    private final File manifest;

    FacodecTensorSnapshotWriter(File directory) throws IOException {
        if (directory == null) throw new IllegalArgumentException("Snapshot directory is required.");
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException("Could not create tensor snapshot directory.");
        }
        if (!directory.isDirectory()) throw new IOException("Snapshot path is not a directory.");
        this.directory = directory;
        this.manifest = new File(directory, "manifest.jsonl");
    }

    @Override public void onTensor(String name, String dtype, long[] shape, float[] values) {
        try {
            writeFloat(name, dtype, shape, values);
        } catch (IOException error) {
            throw new IllegalStateException("Could not write FACodec float tensor snapshot: " + name, error);
        }
    }

    @Override public void onLongTensor(String name, String dtype, long[] shape, long[] values) {
        try {
            writeLong(name, dtype, shape, values);
        } catch (IOException error) {
            throw new IllegalStateException("Could not write FACodec INT64 tensor snapshot: " + name, error);
        }
    }

    private void writeFloat(String name, String dtype, long[] shape, float[] values) throws IOException {
        validate(name, "FLOAT", dtype, shape, values == null ? -1 : values.length);
        File output = new File(directory, name + ".f32le");
        writeAtomically(output, values.length, 4, (buffer, start, count) -> {
            for (int i = 0; i < count; i++) {
                float value = values[start + i];
                if (!Float.isFinite(value)) throw new IOException("Non-finite value in " + name);
                buffer.putFloat(value);
            }
        });
        appendManifest(name, dtype, shape, output.getName(), values.length);
    }

    private void writeLong(String name, String dtype, long[] shape, long[] values) throws IOException {
        validate(name, "INT64", dtype, shape, values == null ? -1 : values.length);
        File output = new File(directory, name + ".i64le");
        writeAtomically(output, values.length, 8, (buffer, start, count) -> {
            for (int i = 0; i < count; i++) buffer.putLong(values[start + i]);
        });
        appendManifest(name, dtype, shape, output.getName(), values.length);
    }

    private interface BufferFiller {
        void fill(ByteBuffer buffer, int start, int count) throws IOException;
    }

    private void writeAtomically(File destination, int elements, int bytesPerElement,
                                 BufferFiller filler) throws IOException {
        if (destination.exists()) throw new IOException("Refusing to overwrite existing tensor snapshot.");
        File partial = new File(directory, destination.getName() + ".part");
        if (partial.exists() && !partial.delete()) throw new IOException("Could not clear stale partial snapshot.");
        ByteBuffer buffer = ByteBuffer.allocate(BUFFER_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        boolean complete = false;
        try (FileOutputStream output = new FileOutputStream(partial)) {
            int offset = 0;
            int perChunk = BUFFER_BYTES / bytesPerElement;
            while (offset < elements) {
                int count = Math.min(perChunk, elements - offset);
                buffer.clear();
                filler.fill(buffer, offset, count);
                output.write(buffer.array(), 0, buffer.position());
                offset += count;
            }
            output.getFD().sync();
            complete = true;
        } finally {
            if (!complete) partial.delete();
        }
        if (!partial.renameTo(destination)) {
            partial.delete();
            throw new IOException("Could not atomically activate tensor snapshot.");
        }
    }

    private void appendManifest(String name, String dtype, long[] shape,
                                String filename, int elements) throws IOException {
        StringBuilder line = new StringBuilder();
        line.append("{\"name\":\"").append(name).append("\",\"dtype\":\"")
                .append(dtype).append("\",\"shape\":[");
        for (int i = 0; i < shape.length; i++) {
            if (i > 0) line.append(',');
            line.append(shape[i]);
        }
        line.append("],\"elements\":").append(elements)
                .append(",\"file\":\"").append(filename).append("\"}\n");
        try (FileOutputStream output = new FileOutputStream(manifest, true)) {
            output.write(line.toString().getBytes(StandardCharsets.UTF_8));
            output.getFD().sync();
        }
    }

    private static void validate(String name, String expectedDtype, String dtype,
                                 long[] shape, int elements) {
        if (name == null || !name.matches("[a-z0-9_]{1,80}")) {
            throw new IllegalArgumentException("Unsafe tensor snapshot name.");
        }
        if (!expectedDtype.equals(dtype)) throw new IllegalArgumentException("Unexpected tensor dtype.");
        if (elements < 1 || elements > MAX_ELEMENTS
                || FacodecInferencePipeline.checkedElementCount(shape) != elements) {
            throw new IllegalArgumentException("Tensor snapshot shape or element count is invalid.");
        }
    }
}
