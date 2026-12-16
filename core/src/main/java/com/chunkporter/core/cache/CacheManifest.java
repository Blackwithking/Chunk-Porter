package com.chunkporter.core.cache;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code <root>/manifest.json}: encoded bucket name to
 * {@code {sourceId, dimensionId, lastWriteMillis}}.
 *
 * <p>The manifest is a convenience index — the encoded directory names alone already
 * identify every bucket — so it is written atomically (temp file + move) and loaded
 * defensively: a corrupt or truncated manifest never takes the cache down, the
 * caller just falls back to decoding directory names. The JSON here is intentionally
 * minimal (one flat object of objects; string or integer values only), parsed by the
 * small strict reader below rather than a third-party dependency, which core forbids.</p>
 */
public final class CacheManifest {

    private final Path file;

    /** Guarded by the manifest's own monitor: single-writer discipline is enough. */
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<String, Entry>();

    /** One bucket's metadata. Value object. */
    public static final class Entry {

        private final String sourceId;
        private final String dimensionId;
        private final long lastWriteMillis;

        public Entry(String sourceId, String dimensionId, long lastWriteMillis) {
            this.sourceId = sourceId;
            this.dimensionId = dimensionId;
            this.lastWriteMillis = lastWriteMillis;
        }

        public String sourceId() {
            return sourceId;
        }

        public String dimensionId() {
            return dimensionId;
        }

        public long lastWriteMillis() {
            return lastWriteMillis;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Entry)) {
                return false;
            }
            Entry other = (Entry) o;
            return lastWriteMillis == other.lastWriteMillis
                    && sourceId.equals(other.sourceId)
                    && dimensionId.equals(other.dimensionId);
        }

        @Override
        public int hashCode() {
            return 31 * (31 * sourceId.hashCode() + dimensionId.hashCode())
                    + (int) (lastWriteMillis ^ (lastWriteMillis >>> 32));
        }

        @Override
        public String toString() {
            return "Entry(" + sourceId + ", " + dimensionId + ", " + lastWriteMillis + ")";
        }
    }

    /** Raised when the manifest text is not the manifest JSON shape. */
    public static final class MalformedManifestException extends IOException {

        private static final long serialVersionUID = 1L;

        MalformedManifestException(String message) {
            super(message);
        }
    }

    public CacheManifest(Path root) {
        this.file = root.resolve("manifest.json");
    }

    /** The manifest file's path ({@code <root>/manifest.json}). */
    public Path file() {
        return file;
    }

    /** Inserts or updates one bucket's metadata. */
    public synchronized void record(String encodedName, String sourceId,
                                     String dimensionId, long lastWriteMillis) {
        entries.put(encodedName, new Entry(sourceId, dimensionId, lastWriteMillis));
    }

    /** Drops one bucket's metadata if present. */
    public synchronized void remove(String encodedName) {
        entries.remove(encodedName);
    }

    /** Drops all metadata (the caller deletes the file itself when clearing). */
    public synchronized void clear() {
        entries.clear();
    }

    /** Snapshot copy of encoded name to entry, in insertion order. */
    public synchronized Map<String, Entry> entries() {
        return Collections.unmodifiableMap(new LinkedHashMap<String, Entry>(entries));
    }

    /**
     * Loads the manifest if it exists.
     *
     * @throws IOException when the file is unreadable or malformed; entries are
     *                     left empty in that case so the caller can fall back
     */
    public synchronized void load() throws IOException {
        entries.clear();
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(file);
        } catch (NoSuchFileException e) {
            return; // no manifest yet: not an error
        }
        parse(new String(bytes, StandardCharsets.UTF_8));
    }

    /** Atomically rewrites the manifest file from the in-memory entries. */
    public synchronized void save() throws IOException {
        Path temp = file.resolveSibling(file.getFileName().toString() + ".tmp");
        Files.createDirectories(file.getParent());
        try {
            write(temp);
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException cleanupError) {
                e.addSuppressed(cleanupError);
            }
            throw e;
        }
    }

    // ------------------------------------------------------------------ JSON out

    private void write(Path target) throws IOException {
        StringBuilder json = new StringBuilder(128 + entries.size() * 96);
        json.append('{');
        boolean first = true;
        for (Map.Entry<String, Entry> entry : entries.entrySet()) {
            if (!first) {
                json.append(',');
            }
            first = false;
            writeString(json, entry.getKey());
            json.append(":{\"sourceId\":");
            writeString(json, entry.getValue().sourceId());
            json.append(",\"dimensionId\":");
            writeString(json, entry.getValue().dimensionId());
            json.append(",\"lastWriteMillis\":").append(entry.getValue().lastWriteMillis());
            json.append('}');
        }
        json.append('}');
        Files.write(target, json.toString().getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE);
    }

    private static void writeString(StringBuilder json, String value) {
        json.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    json.append("\\\"");
                    break;
                case '\\':
                    json.append("\\\\");
                    break;
                default:
                    if (Character.isISOControl(c)) {
                        json.append(String.format("\\u%04x", (int) c));
                    } else {
                        json.append(c);
                    }
            }
        }
        json.append('"');
    }

    // ------------------------------------------------------------------- JSON in

    private void parse(String text) throws IOException {
        Reader reader = new Reader(text);
        entries.clear();
        reader.skipWhitespace();
        reader.expect('{');
        reader.skipWhitespace();
        if (reader.peek() == '}') {
            reader.next();
        } else {
            while (true) {
                String encodedName = reader.readString();
                reader.skipWhitespace();
                reader.expect(':');
                reader.skipWhitespace();
                reader.expect('{');
                String sourceId = reader.readKey("sourceId");
                String dimensionId = reader.readKey("dimensionId");
                long lastWriteMillis = reader.readNumberKey("lastWriteMillis");
                reader.skipWhitespace();
                reader.expect('}');
                Entry previous = entries.put(encodedName,
                        new Entry(sourceId, dimensionId, lastWriteMillis));
                if (previous != null) {
                    throw new MalformedManifestException("duplicate bucket key: " + encodedName);
                }
                reader.skipWhitespace();
                if (reader.peek() == ',') {
                    reader.next();
                    reader.skipWhitespace();
                    continue;
                }
                reader.expect('}');
                break;
            }
        }
        reader.skipWhitespace();
        if (!reader.atEnd()) {
            throw new MalformedManifestException("trailing content after the manifest object");
        }
    }

    /** Strict cursor over the manifest's minimal JSON shape. */
    private static final class Reader {

        private final String text;
        private int at;

        Reader(String text) {
            this.text = text;
        }

        void skipWhitespace() {
            while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
                at++;
            }
        }

        char peek() throws MalformedManifestException {
            if (at >= text.length()) {
                throw new MalformedManifestException("manifest ended unexpectedly");
            }
            return text.charAt(at);
        }

        char next() throws MalformedManifestException {
            char c = peek();
            at++;
            return c;
        }

        boolean atEnd() {
            return at >= text.length();
        }

        void expect(char c) throws MalformedManifestException {
            if (next() != c) {
                throw new MalformedManifestException("expected '" + c + "' at index " + (at - 1));
            }
        }

        String readString() throws MalformedManifestException {
            expect('"');
            StringBuilder out = new StringBuilder();
            while (true) {
                char c = next();
                if (c == '"') {
                    return out.toString();
                }
                if (c == '\\') {
                    char escape = next();
                    switch (escape) {
                        case '"':
                            out.append('"');
                            break;
                        case '\\':
                            out.append('\\');
                            break;
                        case '/':
                            out.append('/');
                            break;
                        case 'b':
                            out.append('\b');
                            break;
                        case 'f':
                            out.append('\f');
                            break;
                        case 'n':
                            out.append('\n');
                            break;
                        case 'r':
                            out.append('\r');
                            break;
                        case 't':
                            out.append('\t');
                            break;
                        case 'u':
                            if (at + 4 > text.length()) {
                                throw new MalformedManifestException("truncated unicode escape");
                            }
                            try {
                                out.append((char) Integer.parseInt(text.substring(at, at + 4), 16));
                            } catch (NumberFormatException e) {
                                throw new MalformedManifestException("malformed unicode escape");
                            }
                            at += 4;
                            break;
                        default:
                            throw new MalformedManifestException("unknown escape '\\" + escape + "'");
                    }
                } else if (Character.isISOControl(c)) {
                    throw new MalformedManifestException("unescaped control character in string");
                } else {
                    out.append(c);
                }
            }
        }

        String readKey(String key) throws MalformedManifestException {
            skipOptionalMemberSeparator();
            String read = readString();
            if (!key.equals(read)) {
                throw new MalformedManifestException("expected key \"" + key + "\", found \"" + read + "\"");
            }
            skipWhitespace();
            expect(':');
            skipWhitespace();
            return readString();
        }

        long readNumberKey(String key) throws MalformedManifestException {
            skipOptionalMemberSeparator();
            String read = readString();
            if (!key.equals(read)) {
                throw new MalformedManifestException("expected key \"" + key + "\", found \"" + read + "\"");
            }
            skipWhitespace();
            expect(':');
            skipWhitespace();
            int start = at;
            if (peek() == '-') {
                at++;
            }
            if (at >= text.length() || !isDigit(text.charAt(at))) {
                throw new MalformedManifestException("expected a number at index " + start);
            }
            while (at < text.length() && isDigit(text.charAt(at))) {
                at++;
            }
            return Long.parseLong(text.substring(start, at));
        }

        /** Members after the first are preceded by ','; the first member is not. */
        private void skipOptionalMemberSeparator() throws MalformedManifestException {
            skipWhitespace();
            if (peek() == ',') {
                next();
                skipWhitespace();
            }
        }

        private static boolean isDigit(char c) {
            return c >= '0' && c <= '9';
        }
    }
}
