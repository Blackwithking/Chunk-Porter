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
import org.apache.logging.log4j.LogManager;
import net.minecraft.client.Minecraft;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TranslationTextComponent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.forgespi.language.IModInfo;
import org.apache.logging.log4j.Logger;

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

    private static final Logger LOGGER = LogManager.getLogger();

    @Override
    public void execute(CommandLine command) {
        List<String> args = command.args();
        if (args.isEmpty()) {
            feedback("commands.chunkporter.info.need_file");
            return;
        }
        if (args.size() > 1) {
            feedback("commands.chunkporter.info.one_file", args.size());
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        Path file;
        try {
            file = resolveFile(minecraft, args.get(0));
        } catch (IllegalArgumentException e) {
            // InvalidPathException is an IllegalArgumentException too.
            feedback("commands.chunkporter.info.invalid_file", e.getMessage());
            return;
        }
        if (!Files.isRegularFile(file)) {
            feedback("commands.chunkporter.info.file_not_found", file);
            return;
        }

        CportContainer container;
        try {
            container = CportReader.read(file);
        } catch (CportFormatException e) {
            feedback("commands.chunkporter.info.not_valid", file, e.getMessage());
            return;
        } catch (IOException e) {
            feedback("commands.chunkporter.info.read_failed", file, e.getMessage());
            return;
        }

        CportHeader header = container.header();
        feedback("commands.chunkporter.info.header", file);
        for (CportSummary.Line line : CportSummary.lines(header, container.chunkCount())) {
            feedback("commands.chunkporter.info.field", line.label(), line.value());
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
                warning("commands.chunkporter.info.fingerprint_mismatch",
                        CportSummary.shortFingerprint(fileFingerprint),
                        CportSummary.shortFingerprint(current));
                break;
            case UNKNOWN:
                feedback("commands.chunkporter.info.fingerprint_skipped");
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
    private static void feedback(String key, Object... args) {
        ChatFeedback.line(key, args);
        LOGGER.info(new TranslationTextComponent(key, args).getString());
    }

    /** One yellow chat line, echoed to the log at warn level. */
    private static void warning(String key, Object... args) {
        ChatFeedback.warning(key, args);
        LOGGER.warn(new TranslationTextComponent(key, args).getString());
    }
}
