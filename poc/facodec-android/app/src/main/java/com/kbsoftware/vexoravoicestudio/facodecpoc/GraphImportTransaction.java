package com.kbsoftware.vexoravoicestudio.facodecpoc;

import java.io.File;

/** Same-directory rename transaction for replacing one imported ONNX graph. */
final class GraphImportTransaction {
    private GraphImportTransaction() {}

    /**
     * Restores the previous graph after an interrupted replacement, or removes
     * a stale backup when the new destination is already present.
     */
    static boolean recoverInterruptedSwap(File destination, File backup) {
        if (destination.exists()) {
            return !backup.exists() || backup.delete();
        }
        return !backup.exists() || backup.renameTo(destination);
    }

    /**
     * Activates a fully written and validated partial file while preserving the
     * previous graph if the final rename fails.
     */
    static boolean activate(File partial, File destination, File backup) {
        if (partial == null || destination == null || backup == null
                || !partial.isFile() || partial.length() < 1
                || !partial.getParentFile().equals(destination.getParentFile())
                || !partial.getParentFile().equals(backup.getParentFile())) {
            return false;
        }
        if (!recoverInterruptedSwap(destination, backup)) return false;

        boolean movedOld = false;
        if (destination.exists()) {
            if (!destination.renameTo(backup)) return false;
            movedOld = true;
        }
        if (!partial.renameTo(destination)) {
            if (movedOld && !backup.renameTo(destination)) return false;
            return false;
        }
        if (movedOld && backup.exists() && !backup.delete()) {
            // The new graph is active; a stale backup is safe to clean later.
            return true;
        }
        return true;
    }
}
