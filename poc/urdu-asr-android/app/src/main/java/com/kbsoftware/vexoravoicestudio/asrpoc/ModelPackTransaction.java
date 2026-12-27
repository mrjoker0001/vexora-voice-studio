package com.kbsoftware.vexoravoicestudio.asrpoc;

import java.io.File;
import java.io.IOException;

/** Crash-recoverable directory swap for verified on-device model packs. */
final class ModelPackTransaction {
    private ModelPackTransaction() {}

    static void recoverInterruptedSwap(File target, File backup) throws IOException {
        if (!target.exists() && backup.exists()) {
            if (!backup.renameTo(target)) {
                throw new IOException("Cannot restore the previous verified model pack");
            }
        } else if (target.exists() && backup.exists()) {
            // A target beside a backup means activation completed before cleanup.
            deleteRecursively(backup);
        }
    }

    static void activate(File staging, File target, File backup) throws IOException {
        if (backup.exists()) {
            throw new IOException("A model-pack backup must be recovered before activation");
        }

        boolean hadTarget = target.exists();
        if (hadTarget && !target.renameTo(backup)) {
            throw new IOException("Cannot safely preserve the previous model pack");
        }

        if (!staging.renameTo(target)) {
            if (hadTarget && !backup.renameTo(target)) {
                throw new IOException("Activation failed and previous model pack "
                        + "could not be restored; backup retained at " + backup.getAbsolutePath());
            }
            throw new IOException("Cannot activate verified model pack");
        }

        // If cleanup is interrupted, recoverInterruptedSwap recognizes the completed target.
        deleteRecursively(backup);
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteRecursively(child);
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
