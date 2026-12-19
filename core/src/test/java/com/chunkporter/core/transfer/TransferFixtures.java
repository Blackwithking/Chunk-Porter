package com.chunkporter.core.transfer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/** Shared builders and QA evidence helpers for the transfer tests. */
final class TransferFixtures {

    private TransferFixtures() {
    }

    /** HEADER + DATA frames (<= 32 KiB each) + END for {@code payload}. */
    static List<TransferFrame> frames(String fileName, byte[] payload)
            throws TransferException {
        String hash = TransferHash.hex(payload);
        int totalFrames = (payload.length + TransferFrame.MAX_DATA_BYTES - 1)
                / TransferFrame.MAX_DATA_BYTES;
        List<TransferFrame> frames = new ArrayList<TransferFrame>(totalFrames + 2);
        frames.add(TransferFrame.header(fileName, totalFrames, payload.length, hash));
        int offset = 0;
        for (int index = 0; index < totalFrames; index++) {
            int length = Math.min(TransferFrame.MAX_DATA_BYTES, payload.length - offset);
            byte[] chunk = new byte[length];
            System.arraycopy(payload, offset, chunk, 0, length);
            frames.add(TransferFrame.data(index, chunk));
            offset += length;
        }
        frames.add(TransferFrame.end(totalFrames, hash));
        return frames;
    }

    /** Writes {@code text} to {@code <workspace>/qa/<todo>/<fileName>}. */
    static Path writeEvidence(String todo, String fileName, String text) throws IOException {
        Path dir = qaDirectory(todo);
        Files.createDirectories(dir);
        Path file = dir.resolve(fileName);
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private static Path qaDirectory(String todo) {
        Path dir = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (dir != null && !Files.isRegularFile(dir.resolve("settings.gradle"))) {
            dir = dir.getParent();
        }
        if (dir == null) {
            throw new IllegalStateException("workspace root (settings.gradle) not found"
                    + " from " + System.getProperty("user.dir"));
        }
        return dir.resolve("qa").resolve(todo);
    }
}
