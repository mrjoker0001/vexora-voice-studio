package com.kbsoftware.vexoravoicestudio.facodecpoc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class GraphImportTransactionTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    private static void write(File file, String value) throws Exception {
        Files.write(file.toPath(), value.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void replacesExistingGraphAndRemovesBackup() throws Exception {
        File dir = temporary.newFolder();
        File target = new File(dir, "graph.onnx");
        File partial = new File(dir, "graph.onnx.part");
        File backup = new File(dir, "graph.onnx.bak");
        write(target, "old graph");
        write(partial, "new graph");

        assertTrue(GraphImportTransaction.activate(partial, target, backup));
        assertEquals("new graph", read(target));
        assertFalse(partial.exists());
        assertFalse(backup.exists());
    }

    @Test
    public void restoresBackupAfterInterruptedSwap() throws Exception {
        File dir = temporary.newFolder();
        File target = new File(dir, "graph.onnx");
        File backup = new File(dir, "graph.onnx.bak");
        write(backup, "previous graph");

        assertTrue(GraphImportTransaction.recoverInterruptedSwap(target, backup));
        assertEquals("previous graph", read(target));
        assertFalse(backup.exists());
    }

    @Test
    public void removesStaleBackupWhenNewDestinationExists() throws Exception {
        File dir = temporary.newFolder();
        File target = new File(dir, "graph.onnx");
        File backup = new File(dir, "graph.onnx.bak");
        write(target, "new graph");
        write(backup, "old graph");

        assertTrue(GraphImportTransaction.recoverInterruptedSwap(target, backup));
        assertEquals("new graph", read(target));
        assertFalse(backup.exists());
    }

    @Test
    public void activatesFirstGraphWithoutBackup() throws Exception {
        File dir = temporary.newFolder();
        File target = new File(dir, "graph.onnx");
        File partial = new File(dir, "graph.onnx.part");
        File backup = new File(dir, "graph.onnx.bak");
        write(partial, "first graph");

        assertTrue(GraphImportTransaction.activate(partial, target, backup));
        assertEquals("first graph", read(target));
        assertFalse(backup.exists());
    }
}
