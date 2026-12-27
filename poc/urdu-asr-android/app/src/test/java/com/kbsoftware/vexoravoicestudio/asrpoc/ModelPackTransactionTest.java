package com.kbsoftware.vexoravoicestudio.asrpoc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertThrows;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ModelPackTransactionTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void restoresBackupAfterInterruptedSwap() throws Exception {
        File root = temporary.newFolder();
        File backup = new File(root, "backup");
        File target = new File(root, "target");
        backup.mkdir();
        write(new File(backup, "model.bin"), "previous-good");

        ModelPackTransaction.recoverInterruptedSwap(target, backup);

        assertTrue(target.isDirectory());
        assertFalse(backup.exists());
        assertEquals("previous-good", read(new File(target, "model.bin")));
    }

    @Test
    public void removesStaleBackupWhenNewTargetAlreadyExists() throws Exception {
        File root = temporary.newFolder();
        File target = new File(root, "target");
        File backup = new File(root, "backup");
        target.mkdir();
        backup.mkdir();
        write(new File(target, "model.bin"), "new-good");
        write(new File(backup, "model.bin"), "old-good");

        ModelPackTransaction.recoverInterruptedSwap(target, backup);

        assertEquals("new-good", read(new File(target, "model.bin")));
        assertFalse(backup.exists());
    }

    @Test
    public void activatesVerifiedStagingAndRemovesBackup() throws Exception {
        File root = temporary.newFolder();
        File staging = new File(root, "staging");
        File target = new File(root, "target");
        File backup = new File(root, "backup");
        staging.mkdir();
        target.mkdir();
        write(new File(staging, "model.bin"), "new-good");
        write(new File(target, "model.bin"), "old-good");

        ModelPackTransaction.activate(staging, target, backup);

        assertEquals("new-good", read(new File(target, "model.bin")));
        assertFalse(staging.exists());
        assertFalse(backup.exists());
    }

    @Test
    public void rollsBackWhenStagingCannotBeActivated() throws Exception {
        File root = temporary.newFolder();
        File staging = new File(root, "missing-staging");
        File target = new File(root, "target");
        File backup = new File(root, "backup");
        target.mkdir();
        write(new File(target, "model.bin"), "previous-good");

        assertThrows(IOException.class,
                () -> ModelPackTransaction.activate(staging, target, backup));

        assertTrue(target.isDirectory());
        assertFalse(backup.exists());
        assertEquals("previous-good", read(new File(target, "model.bin")));
    }

    private static void write(File file, String value) throws IOException {
        Files.write(file.toPath(), value.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
