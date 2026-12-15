package com.chunkporter.core.cport;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Computes the {@code ModFingerprint} header value: the lowercase-hex SHA-256 over
 * the UTF-8 bytes of the sorted {@code modid@version} lines joined by {@code "\n"}.
 *
 * <pre>fingerprint = lowerHex(SHA-256(UTF-8(join("\n", sort(modid@version lines)))))</pre>
 *
 * <p>Sorting makes the fingerprint independent of the input order of the mod list.
 * Duplicates are preserved (they produce duplicate lines and a different hash) —
 * callers deduplicate the mod list before hashing. An empty mod list hashes the
 * empty string, which is a legal fingerprint for a vanilla export.</p>
 */
public final class ModFingerprint {

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private ModFingerprint() {
    }

    /**
     * Computes the fingerprint of a mod list. Each entry must be a non-empty
     * {@code "modid@version"} string.
     *
     * @throws IllegalArgumentException if an entry is empty
     * @throws NullPointerException if the list or an entry is null
     */
    public static String of(List<String> modidAtVersionPairs) {
        Objects.requireNonNull(modidAtVersionPairs, "modidAtVersionPairs");
        List<String> sorted = new ArrayList<String>(modidAtVersionPairs.size());
        for (String pair : modidAtVersionPairs) {
            Objects.requireNonNull(pair, "modidAtVersionPairs element");
            if (pair.isEmpty()) {
                throw new IllegalArgumentException("modidAtVersionPairs entries must be non-empty 'modid@version' strings");
            }
            sorted.add(pair);
        }
        Collections.sort(sorted);

        StringBuilder joined = new StringBuilder();
        for (int i = 0; i < sorted.size(); i++) {
            if (i > 0) {
                joined.append('\n');
            }
            joined.append(sorted.get(i));
        }

        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is mandated for every Java platform; unreachable in practice.
            throw new IllegalStateException("SHA-256 is not available in this JVM", e);
        }
        return toLowerHex(digest.digest(joined.toString().getBytes(StandardCharsets.UTF_8)));
    }

    private static String toLowerHex(byte[] hash) {
        char[] out = new char[hash.length * 2];
        for (int i = 0; i < hash.length; i++) {
            out[i * 2] = HEX[(hash[i] >> 4) & 0xF];
            out[i * 2 + 1] = HEX[hash[i] & 0xF];
        }
        return new String(out);
    }
}
