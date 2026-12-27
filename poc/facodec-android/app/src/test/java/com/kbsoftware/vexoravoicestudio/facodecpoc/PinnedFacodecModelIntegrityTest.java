package com.kbsoftware.vexoravoicestudio.facodecpoc;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

import org.junit.Test;

public class PinnedFacodecModelIntegrityTest {
    private File fixture(byte[] bytes) throws Exception {
        File file = File.createTempFile("facodec-integrity-", ".bin");
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(bytes);
        }
        file.deleteOnExit();
        return file;
    }

    @Test
    public void acceptsExactSizeAndSha256() throws Exception {
        File file = fixture("abc".getBytes(StandardCharsets.UTF_8));
        assertTrue(PinnedFacodecModelIntegrity.matches(file, 3L,
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"));
    }

    @Test
    public void rejectsChangedBytesEvenWhenSizeMatches() throws Exception {
        File file = fixture("abd".getBytes(StandardCharsets.UTF_8));
        assertFalse(PinnedFacodecModelIntegrity.matches(file, 3L,
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"));
    }

    @Test
    public void rejectsWrongSizeAndMalformedHash() throws Exception {
        File file = fixture("abc".getBytes(StandardCharsets.UTF_8));
        assertFalse(PinnedFacodecModelIntegrity.matches(file, 4L,
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"));
        assertFalse(PinnedFacodecModelIntegrity.matches(file, 3L, "not-a-sha256"));
    }

    @Test
    public void rejectsMissingFileAndWrongPinnedRole() throws Exception {
        File missing = new File(System.getProperty("java.io.tmpdir"), "missing-facodec-model.onnx");
        assertFalse(PinnedFacodecModelIntegrity.matches(missing, 1L,
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"));
        File file = fixture("abc".getBytes(StandardCharsets.UTF_8));
        try {
            PinnedFacodecModelIntegrity.verify(file, 0);
            fail("Expected pinned model mismatch");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("SHA-256 mismatch"));
        }
    }

    @Test
    public void rejectsUnknownGraphRole() throws Exception {
        try {
            PinnedFacodecModelIntegrity.verify(fixture(new byte[]{1}), 4);
            fail("Expected unknown role rejection");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("Unknown"));
        }
    }
}
