package com.kbsoftware.vexoravoicestudio.asrpoc;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * Explicit, app-private, integrity-checked model pack installer.
 * Downloads only model weights from a pinned HTTPS snapshot; it never uploads audio.
 */
public final class IndicLekhanModelInstaller {
    private static final String REPOSITORY =
            "https://huggingface.co/Henil1/indic-lekhan/resolve/"
                    + "d13a34654cf84f5db266d3e36737f9f22e1183f4/";

    private static final Asset[] ASSETS = new Asset[] {
            new Asset("640ms/encoder.int8.onnx", 26600262L,
                    "ff41c9251933ae3623b014ce42b502b9ade32d7646330286bdf3992d6aee85b9"),
            new Asset("640ms/decoder.int8.onnx", 1052689L,
                    "ffd6830adb9da04c91dfea514a8a5b546ee55dd3b0d61e82cb61ed1966db4100"),
            new Asset("640ms/joiner-ur.int8.onnx", 781479L,
                    "efa060b0ab8e8bdef184584445931b39d6f8a22b20d3796950a18dd655da9711"),
            new Asset("640ms/tokens.txt", 20578L,
                    "7b954984d94ed30f54a41e1f24e397f97c81d77bf0436f1102b05fe2d5605c67"),
            new Asset("bpe.model", 266347L,
                    "d5eed0cf4ddfbd8afa7a435b6c9e575df6810efdd6569b17b62f0920803a540b")
    };

    public interface ProgressListener {
        void onProgress(String message);
    }

    private static final class Asset {
        final String path;
        final long size;
        final String sha256;

        Asset(String path, long size, String sha256) {
            this.path = path;
            this.size = size;
            this.sha256 = sha256;
        }
    }

    private IndicLekhanModelInstaller() {}

    public static File install(Context context, ProgressListener listener) throws IOException {
        File root = new File(context.getFilesDir(), "asr-models");
        if (!root.exists() && !root.mkdirs()) {
            throw new IOException("Cannot create private model directory");
        }

        File staging = new File(root, "indic-lekhan-staging");
        File target = new File(root, "indic-lekhan-640ms");
        File backup = new File(root, "indic-lekhan-backup");
        deleteRecursively(staging);
        deleteRecursively(backup);
        if (!staging.mkdirs()) {
            throw new IOException("Cannot create staging directory");
        }

        try {
            for (int i = 0; i < ASSETS.length; i++) {
                Asset asset = ASSETS[i];
                notify(listener, "Downloading " + (i + 1) + "/" + ASSETS.length
                        + ": " + asset.path);
                File output = new File(staging, asset.path);
                File parent = output.getParentFile();
                if (parent == null || (!parent.exists() && !parent.mkdirs())) {
                    throw new IOException("Cannot create model asset folder");
                }
                downloadAndVerify(asset, output);
            }

            // Swap complete verified directory into place; preserve old pack if swap fails.
            boolean hadTarget = target.exists();
            if (hadTarget && !target.renameTo(backup)) {
                throw new IOException("Cannot safely replace the previous model pack");
            }
            if (!staging.renameTo(target)) {
                if (hadTarget) {
                    backup.renameTo(target);
                }
                throw new IOException("Cannot activate verified model pack");
            }
            deleteRecursively(backup);
            notify(listener, "All 5 model files verified and installed privately.");
            return target;
        } catch (IOException | RuntimeException error) {
            deleteRecursively(staging);
            throw error;
        }
    }

    public static File getInstalledDirectory(Context context) {
        return new File(new File(context.getFilesDir(), "asr-models"), "indic-lekhan-640ms");
    }

    public static boolean verifyInstalled(Context context) throws IOException {
        File root = getInstalledDirectory(context);
        for (Asset asset : ASSETS) {
            File file = new File(root, asset.path);
            if (!file.isFile() || file.length() != asset.size) {
                return false;
            }
            if (!asset.sha256.equals(hashFile(file))) {
                return false;
            }
        }
        return true;
    }

    private static String hashFile(File file) throws IOException {
        MessageDigest digest = newSha256();
        try (BufferedInputStream input = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) {
                digest.update(buffer, 0, count);
            }
        }
        return toHex(digest.digest());
    }

    private static void downloadAndVerify(Asset asset, File destination) throws IOException {
        String encodedPath = asset.path.replace(" ", "%20");
        URL url = new URL(REPOSITORY + encodedPath + "?download=true");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(60000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "VEXORA-Voice-Studio-ASR-POC/1.0");
        File temporary = new File(destination.getParentFile(), destination.getName() + ".part");
        MessageDigest digest = newSha256();
        long total = 0L;

        try {
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                throw new IOException("Model server returned HTTP " + status);
            }
            try (BufferedInputStream input = new BufferedInputStream(connection.getInputStream());
                 BufferedOutputStream output = new BufferedOutputStream(
                         new FileOutputStream(temporary))) {
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > asset.size) {
                        throw new IOException("Model asset is larger than its pinned size: "
                                + asset.path);
                    }
                    digest.update(buffer, 0, count);
                    output.write(buffer, 0, count);
                }
                output.flush();
            }
            String actualHash = toHex(digest.digest());
            if (total != asset.size) {
                throw new IOException("Model asset size mismatch: " + asset.path);
            }
            if (!asset.sha256.equals(actualHash)) {
                throw new IOException("Model asset SHA-256 mismatch: " + asset.path);
            }
            if (!temporary.renameTo(destination)) {
                throw new IOException("Cannot finalize model asset: " + asset.path);
            }
        } finally {
            connection.disconnect();
            if (temporary.exists()) {
                //noinspection ResultOfMethodCallIgnored
                temporary.delete();
            }
        }
    }

    private static MessageDigest newSha256() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IOException("SHA-256 is unavailable", error);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            result.append(String.format(Locale.US, "%02x", value & 0xff));
        }
        return result.toString();
    }

    private static void notify(ProgressListener listener, String message) {
        if (listener != null) {
            listener.onProgress(message);
        }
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
