package com.chunkporter.forge.command;

import com.chunkporter.core.command.CommandLine;
import com.chunkporter.core.world.WorldNaming;
import com.chunkporter.forge.config.ImportConfig;
import com.chunkporter.forge.world.RegionWriterImpl;
import com.chunkporter.forge.world.RelightWaiter;
import com.chunkporter.forge.world.WorldCreator;
import com.chunkporter.forge.world.WorldGenerator;
import com.mojang.logging.LogUtils;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import org.slf4j.Logger;

/**
 * {@code /chunkporter import <file> [--at <x> <z> | --to-origin] [--name <name>]}
 * for the "create a new world" path (T12).
 *
 * <p>{@code --into-current} belongs to T14 and answers with an explicit stub.
 * The {@code .cport} is read and written into the created save by
 * {@link RegionWriterImpl} (T13); the pre-join hook waits for the target light
 * engine through {@link RelightWaiter} and fails the import explicitly if the
 * imported chunks do not reach {@code isLightOn = true} in time.</p>
 */
final class ImportExecutor implements SubcommandExecutor {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Guards against a second import while the first is still creating/loading. */
    private static boolean running;

    @Override
    public void execute(CommandLine command) {
        if (command.hasFlag("into-current")) {
            ChatFeedback.line("[Chunk Porter] --into-current is not available yet"
                    + " - implemented in T14.");
            return;
        }
        if (running) {
            ChatFeedback.line("[Chunk Porter] an import is already in progress.");
            return;
        }
        List<String> args = command.args();
        if (args.isEmpty()) {
            ChatFeedback.line("[Chunk Porter] import needs a .cport file:"
                    + " /chunkporter import <file> [--at <x> <z> | --to-origin] [--name <name>]");
            return;
        }
        if (args.size() > 1) {
            ChatFeedback.line("[Chunk Porter] import takes exactly one .cport file, got "
                    + args.size() + " arguments.");
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getSingleplayerServer() == null && minecraft.getCurrentServer() == null) {
            ChatFeedback.line("[Chunk Porter] import needs a source session:"
                    + " join a world or a server first.");
            return;
        }

        Path file;
        try {
            file = resolveFile(minecraft, args.get(0));
        } catch (IllegalArgumentException e) {
            ChatFeedback.line("[Chunk Porter] " + e.getMessage());
            return;
        }
        if (!Files.isRegularFile(file)) {
            ChatFeedback.line("[Chunk Porter] .cport file not found: " + file);
            return;
        }

        String nameOverride = null;
        if (command.hasFlag("name")) {
            nameOverride = command.flagValues("name").get(0);
            try {
                nameOverride = WorldNaming.override(nameOverride);
            } catch (IllegalArgumentException e) {
                ChatFeedback.line("[Chunk Porter] " + e.getMessage());
                return;
            }
        }

        int centerX = 0;
        int centerZ = 0;
        if (command.hasFlag("at")) {
            List<String> at = command.flagValues("at");
            centerX = Integer.parseInt(at.get(0));
            centerZ = Integer.parseInt(at.get(1));
        }
        boolean toOrigin = command.hasFlag("to-origin");
        WorldGenerator generator = ImportConfig.generator();

        ChatFeedback.line("[Chunk Porter] creating a new " + generator.label()
                + " world from " + file.getFileName() + " ...");
        running = true;
        try {
            RegionWriterImpl writer = new RegionWriterImpl();
            Runnable relight = writer.relightHook(minecraft, RelightWaiter.DEFAULT_TIMEOUT_MILLIS);
            new WorldCreator(minecraft, writer).importToNewWorld(
                    file, nameOverride, centerX, centerZ, generator, toOrigin, relight);
        } catch (Exception e) {
            LOGGER.error("Chunk Porter import failed for {}", file, e);
            ChatFeedback.line("[Chunk Porter] import failed: " + e.getMessage());
            if (minecraft.level == null) {
                minecraft.setScreen(new TitleScreen());
            }
        } finally {
            running = false;
        }
    }

    private static Path resolveFile(Minecraft minecraft, String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException("import file name must not be blank");
        }
        Path path = minecraft.gameDirectory.toPath()
                .resolve("chunkporter")
                .resolve("exports")
                .resolve(raw)
                .normalize();
        return path;
    }
}
