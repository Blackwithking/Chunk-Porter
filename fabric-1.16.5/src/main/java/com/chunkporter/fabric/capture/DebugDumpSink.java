package com.chunkporter.fabric.capture;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPOutputStream;

import com.chunkporter.core.capture.CaptureSink;
import com.chunkporter.core.capture.CaptureSource;
import com.chunkporter.core.capture.CapturedChunk;
import com.chunkporter.core.capture.ChunkBaseline;
import com.chunkporter.core.capture.ChunkDelta;
import com.chunkporter.core.capture.InMemoryCaptureStore;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;
import com.chunkporter.core.nbt.NbtWriter;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Debug {@link CaptureSink} that keeps every captured chunk on disk as one gzip NBT
 * document per chunk column.
 *
 * <p>Layout: {@code <gameDir>/chunkporter/debug/<source>/<dimension>/<x>_<z>.nbt.gz}.
 * Each file holds the current baseline (raw section bytes, heightmaps, block
 * entities, registry-snapshot hash and sizes) plus the delta log recorded since that
 * baseline, in arrival order (see {@code docs/porting-notes.md} for the payload
 * schema of each delta kind). When a newer full chunk packet replaces the baseline
 * the delta log restarts, so the file always describes one coherent generation of the
 * chunk.</p>
 *
 * <p>Writing is synchronous on the client network thread (the capture call site), one
 * small file per event, with a temp file + rename so a reader never sees a partial
 * document. Only the debug sink does this; the persistent cache added later is a
 * different sink behind the same seam.</p>
 */
public final class DebugDumpSink implements CaptureSink {

    /** Bumped when the debug document layout changes. */
    public static final int FORMAT_VERSION = 1;

    private static final String ROOT_NAME = "ChunkPorterCapture";
    private static final int MAX_SEGMENT = 48;

    private static final Logger LOGGER = LogManager.getLogger();

    private final Path root;
    private final InMemoryCaptureStore store = new InMemoryCaptureStore();
    private final Object writeLock = new Object();
    private final Set<String> reportedFailures = ConcurrentHashMap.newKeySet();
    private final AtomicLong writes = new AtomicLong();

    public DebugDumpSink(Path root) {
        this.root = root;
    }

    @Override
    public void onBaseline(CaptureSource source, ChunkBaseline baseline) {
        store.onBaseline(source, baseline);
        flush(source, baseline.x(), baseline.z());
    }

    @Override
    public void onDelta(CaptureSource source, int x, int z, ChunkDelta delta) {
        store.onDelta(source, x, z, delta);
        flush(source, x, z);
    }

    @Override
    public void onChunkUnloaded(CaptureSource source, int x, int z) {
        store.onChunkUnloaded(source, x, z);
    }

    /** Number of chunk documents successfully written since this sink was created. */
    public long writes() {
        return writes.get();
    }

    /** Directory that holds every bucket written by this sink. */
    public Path root() {
        return root;
    }

    private void flush(CaptureSource source, int x, int z) {
        CapturedChunk chunk = store.get(source, x, z);
        if (chunk == null) {
            return;
        }
        Path file = fileFor(source, x, z);
        NbtCompound document = document(source, chunk);
        synchronized (writeLock) {
            Path temp = file.resolveSibling(file.getFileName().toString() + ".tmp");
            try {
                Files.createDirectories(file.getParent());
                try (OutputStream raw = Files.newOutputStream(temp,
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
                     GZIPOutputStream gzip = new GZIPOutputStream(raw, 8192)) {
                    NbtWriter.writeRoot(gzip, ROOT_NAME, document);
                }
                try {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                }
                writes.incrementAndGet();
            } catch (IOException | CportFormatException | RuntimeException e) {
                String key = source + "/" + x + "," + z;
                if (reportedFailures.add(key)) {
                    LOGGER.error("[chunkporter] could not write debug capture " + file, e);
                }
            }
        }
    }

    private Path fileFor(CaptureSource source, int x, int z) {
        return root.resolve(segment(source.sourceId()))
                .resolve(segment(source.dimensionId()))
                .resolve(x + "_" + z + ".nbt.gz");
    }

    private static NbtCompound document(CaptureSource source, CapturedChunk chunk) {
        NbtCompound document = new NbtCompound();
        document.put("FormatVersion", new NbtInt(FORMAT_VERSION));
        document.put("DumpKind", new NbtString("chunkporter-capture-debug"));
        document.put("Source", new NbtString(source.sourceId()));
        document.put("Dimension", new NbtString(source.dimensionId()));
        document.put("CapturedAt", new NbtLong(System.currentTimeMillis()));
        // Baseline + ordered delta log without the per-chunk registry snapshot: the
        // debug document carries the snapshot hash and its sizes instead.
        for (Map.Entry<String, NbtTag> entry : chunk.toNbt(false).entries()) {
            document.put(entry.getKey(), entry.getValue());
        }
        return document;
    }

    /**
     * Turns an arbitrary source id or dimension id into one filesystem path segment
     * that is legal on Windows (colons, slashes and control characters replaced) and
     * bounded in length. A colliding truncation gets a hash suffix so two long names
     * with the same prefix never share a bucket.
     */
    static String segment(String value) {
        StringBuilder sanitized = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean safe = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-';
            sanitized.append(safe ? c : '_');
        }
        String cleaned = sanitized.toString();
        if (cleaned.isEmpty()) {
            cleaned = "unknown";
        }
        if (cleaned.length() > MAX_SEGMENT) {
            cleaned = cleaned.substring(0, MAX_SEGMENT) + "-" + Integer.toHexString(value.hashCode());
        }
        if (cleaned.equals(".") || cleaned.equals("..")) {
            cleaned = "unknown";
        }
        return cleaned;
    }
}
