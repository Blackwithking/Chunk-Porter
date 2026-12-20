package com.chunkporter.forge.command;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import com.chunkporter.core.command.CommandLine;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.cport.CportReader;
import com.chunkporter.core.cport.CportSummary;
import com.chunkporter.core.cport.ModFingerprint;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.forgespi.language.IModInfo;
import org.slf4j.Logger;

/**
 * {@code /chunkporter info <file>}: resolves a {@code .cport} file, validates it
 * with {@link CportReader} and prints every header field, one chat line each.
 *
 * <p>{@code <file>} may be an absolute path or a name relative to
 * {@code <gameDir>/chunkporter/exports/}, the directory export writes to. The
 * actual chunk count is reported alongside the declared range, because a range
 * can legally contain fewer entries than its area.</p>
 *
 * <p>The file's {@code ModFingerprint} is compared with the running instance's
 * fingerprint (the same {@code modid@version} list export hashes). A mismatch is a
 * <b>yellow, non-blocking</b> warning naming both short hashes: an import is still
 * allowed, and Minecraft's own missing-registry errors remain the backstop. If the
 * current fingerprint cannot be computed the check is reported as skipped, not as
 * a mismatch.</p>
 *
 * <p>A corrupt file surfaces as one chat line carrying the
 * {@link CportFormatException} message - never a stack trace in chat - and a
 * missing file names the resolved path that was tried.</p>
 */
final class InfoExecutor implements SubcommandExecutor {

    private static final Logger LOGGER = LogUtils.getLogger();

    @Override
    public void execute(CommandLine command) {
        List<String> args = command.args();
        if (args.isEmpty()) {
            feedback("[Chunk Porter] info needs a .cport file:"
                    + " /chunkporter info <file>");
            return;
        }
        if (args.size() > 1) {
            feedback("[Chunk Porter] info takes exactly one .cport file, got "
                    + args.size() + " arguments.");
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        Path file;
        try {
            file = resolveFile(minecraft, args.get(0));
        } catch (IllegalArgumentException e) {
            // InvalidPathException is an IllegalArgumentException too.
            feedback("[Chunk Porter] " + e.getMessage());
            return;
        }
        if (!Files.isRegularFile(file)) {
            feedback("[Chunk Porter] .cport file not found: " + file);
            return;
        }

        CportContainer container;
        try {
            container = CportReader.read(file);
        } catch (CportFormatException e) {
            feedback("[Chunk Porter] not a valid .cport file: " + file + " - " + e.getMessage());
            return;
        } catch (IOException e) {
            feedback("[Chunk Porter] could not read " + file + ": " + e.getMessage());
            return;
        }

        CportHeader header = container.header();
        feedback("[Chunk Porter] info " + file);
        for (CportSummary.Line line : CportSummary.lines(header, container.chunkCount())) {
            feedback("[Chunk Porter]   " + line.label() + ": " + line.value());
        }
        reportFingerprint(header.modFingerprint());
    }

    /**
     * Prints the yellow mismatch warning (or the skipped note) without ever refusing
     * the command: the container was read successfully, so info has done its job.
     */
    private void reportFingerprint(String fileFingerprint) {
        String current = null;
        try {
            current = currentFingerprint();
        } catch (RuntimeException e) {
            LOGGER.warn("[chunkporter] could not compute the current mod fingerprint: {}", e.toString());
        }

        switch (CportSummary.fingerprintVerdict(fileFingerprint, current)) {
            case MISMATCH:
                warning("[Chunk Porter] warning: mod fingerprint differs - file "
                        + CportSummary.shortFingerprint(fileFingerprint)
                        + ", this instance " + CportSummary.shortFingerprint(current)
                        + "; the import may miss mods (unknown registry entries are"
                        + " reported when importing).");
                break;
            case UNKNOWN:
                feedback("[Chunk Porter] note: this instance's mod fingerprint is"
                        + " unavailable, so the fingerprint check was skipped.");
                break;
            default:
                break;
        }
    }

    /** The running instance's fingerprint, from the same mod list export hashes. */
    private static String currentFingerprint() {
        List<String> pairs = new ArrayList<String>();
        for (IModInfo info : ModList.get().getMods()) {
            pairs.add(info.getModId() + "@" + info.getVersion());
        }
        return ModFingerprint.of(pairs);
    }

    /**
     * An absolute path is used as given; anything else is resolved under
     * {@code <gameDir>/chunkporter/exports/}.
     */
    private static Path resolveFile(Minecraft minecraft, String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException("info file name must not be blank");
        }
        Path path;
        try {
            path = Paths.get(raw);
        } catch (InvalidPathException e) {
            throw new IllegalArgumentException("invalid file path '" + raw + "': " + e.getReason());
        }
        if (path.isAbsolute()) {
            return path.normalize();
        }
        return minecraft.gameDirectory.toPath()
                .resolve("chunkporter")
                .resolve("exports")
                .resolve(path)
                .normalize();
    }

    /** One chat line, echoed to the log so the command leaves evidence there too. */
    private static void feedback(String line) {
        ChatFeedback.line(line);
        LOGGER.info(line);
    }

    /** One yellow chat line, echoed to the log at warn level. */
    private static void warning(String line) {
        ChatFeedback.warning(line);
        LOGGER.warn(line);
    }
}
