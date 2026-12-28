package com.kbsoftware.vexoravoicestudio.facodecpoc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class FacodecTensorSnapshotWriterTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void writesFloatAndInt64SnapshotsAsLittleEndianWithMetadata() throws Exception {
        File directory = temporary.newFolder("tensors");
        FacodecTensorSnapshotWriter writer = new FacodecTensorSnapshotWriter(directory);
        writer.onTensor("source_mel_aligned", "FLOAT", new long[]{1, 2, 2},
                new float[]{1.25f, -2.5f, 3.0f, 4.5f});
        writer.onLongTensor("source_vq_ids", "INT64", new long[]{2, 1, 2},
                new long[]{1L, 256L, 65536L, 4294967296L});

        byte[] floatBytes = Files.readAllBytes(new File(directory, "source_mel_aligned.f32le").toPath());
        assertEquals(16, floatBytes.length);
        ByteBuffer floats = ByteBuffer.wrap(floatBytes).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(1.25f, floats.getFloat(), 0.0f);
        assertEquals(-2.5f, floats.getFloat(), 0.0f);
        assertEquals(3.0f, floats.getFloat(), 0.0f);
        assertEquals(4.5f, floats.getFloat(), 0.0f);

        byte[] longBytes = Files.readAllBytes(new File(directory, "source_vq_ids.i64le").toPath());
        assertEquals(32, longBytes.length);
        ByteBuffer longs = ByteBuffer.wrap(longBytes).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(1L, longs.getLong());
        assertEquals(256L, longs.getLong());
        assertEquals(65536L, longs.getLong());
        assertEquals(4294967296L, longs.getLong());

        String manifest = new String(Files.readAllBytes(new File(directory, "manifest.jsonl").toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(manifest.contains("\"name\":\"source_mel_aligned\""));
        assertTrue(manifest.contains("\"shape\":[1,2,2]"));
        assertTrue(manifest.contains("\"dtype\":\"INT64\""));
        assertFalse(new File(directory, "source_mel_aligned.f32le.part").exists());
    }

    @Test
    public void refusesOverwriteAndMalformedShape() throws Exception {
        File directory = temporary.newFolder("guard");
        FacodecTensorSnapshotWriter writer = new FacodecTensorSnapshotWriter(directory);
        writer.onTensor("source_waveform_16k", "FLOAT", new long[]{2}, new float[]{0.1f, 0.2f});
        try {
            writer.onTensor("source_waveform_16k", "FLOAT", new long[]{2}, new float[]{0.3f, 0.4f});
            fail("Existing snapshot must not be overwritten.");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("Could not write"));
        }
        try {
            writer.onTensor("bad_name", "FLOAT", new long[]{2}, new float[]{0.1f});
            fail("Shape/value mismatch must be rejected.");
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
    }

    @Test
    public void rejectsNonFiniteFloatSnapshotValues() throws Exception {
        File directory = temporary.newFolder("finite");
        FacodecTensorSnapshotWriter writer = new FacodecTensorSnapshotWriter(directory);
        try {
            writer.onTensor("source_encoder_features", "FLOAT",
                    new long[]{2}, new float[]{0.1f, Float.NaN});
            fail("Non-finite tensor values must be rejected.");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("Could not write"));
        }
        assertFalse(new File(directory, "source_encoder_features.f32le").exists());
    }
}
