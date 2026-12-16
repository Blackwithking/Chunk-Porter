package com.chunkporter.core.transfer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * SHA-256 helper shared by the sender (announce a hash), the assembler
 * (verify the assembled file) and the tests. Hexadecimal is always lowercase,
 * 64 characters, as used on the wire.
 */
public final class TransferHash {

    /** The digest used by the transfer protocol. */
    public static final String ALGORITHM = "SHA-256";

    /** Length of a lowercase SHA-256 digest in hexadecimal characters. */
    public static final int HEX_LENGTH = 64;

    private TransferHash() {
    }

    /** SHA-256 of a file, lower-case hexadecimal. */
    public static String hex(Path file) throws IOException {
        MessageDigest digest = newDigest();
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        return toHex(digest.digest());
    }

    /** SHA-256 of a byte array, lower-case hexadecimal. */
    public static String hex(byte[] bytes) {
        MessageDigest digest = newDigest();
        digest.update(bytes);
        return toHex(digest.digest());
    }

    /** Whether {@code value} is exactly 64 hexadecimal characters. */
    public static boolean isHexDigest(String value) {
        if (value == null || value.length() != HEX_LENGTH) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (Character.digit(value.charAt(i), 16) < 0) {
                return false;
            }
        }
        return true;
    }

    /** Lower-case hexadecimal for a raw digest. */
    public static String toHex(byte[] digest) {
        char[] out = new char[digest.length * 2];
        final char[] digits = "0123456789abcdef".toCharArray();
        for (int i = 0; i < digest.length; i++) {
            int value = digest[i] & 0xff;
            out[i * 2] = digits[value >>> 4];
            out[i * 2 + 1] = digits[value & 0x0f];
        }
        return new String(out);
    }

    private static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance(ALGORITHM);
        } catch (NoSuchAlgorithmException e) {
            // Every Java 8+ runtime is required to ship SHA-256.
            throw new IllegalStateException(ALGORITHM + " is unavailable", e);
        }
    }
}
