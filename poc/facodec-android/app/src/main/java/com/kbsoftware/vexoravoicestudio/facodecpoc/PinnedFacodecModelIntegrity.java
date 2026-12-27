package com.kbsoftware.vexoravoicestudio.facodecpoc;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/** Exact byte-level allowlist for the four pinned FACodec Q8 graphs. */
final class PinnedFacodecModelIntegrity {
    static final String[] FILES = {
            "facodec_encoder_q8.onnx",
            "facodec_timbre_q8.onnx",
            "facodec_quantize_q8.onnx",
            "facodec_decoder_q8.onnx"
    };
    static final long[] SIZES = {4979562L, 12659511L, 13061686L, 38604746L};
    static final String[] SHA256 = {
            "db6c42b9d5e0ad10353ba5a193d7794ba6dfe039c958571ede56c1eb2777a658",
            "7102d36a9621de25a52a46c9b3ec1e7c731429d7140d7de22de8e57d0dcef73f",
            "0db5c5243d08285f4609e623df202936a4bfab04bf1b338ba275b6e49132f8b2",
            "75316291882b9d14653ffc6da4c3f85ad724fe8a71f40f8096b039cdd09bda69"
    };

    private PinnedFacodecModelIntegrity() {}

    static void verify(File file, int role) throws IOException, NoSuchAlgorithmException {
        if (role < 0 || role >= FILES.length) throw new IllegalArgumentException("Unknown FACodec graph role.");
        if (file == null || !file.isFile() || !matches(file, SIZES[role], SHA256[role])) {
            throw new IOException("Pinned FACodec graph size or SHA-256 mismatch: " + FILES[role]);
        }
    }

    static boolean matches(File file, long expectedSize, String expectedSha256)
            throws IOException, NoSuchAlgorithmException {
        if (file == null || !file.isFile() || expectedSize < 0
                || file.length() != expectedSize || expectedSha256 == null
                || !expectedSha256.matches("[0-9a-f]{64}")) return false;
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[1024 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte value : digest.digest()) hex.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return expectedSha256.equals(hex.toString());
    }
}
