package com.chunkporter.legacy7;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.List;

import com.chunkporter.core.command.CommandLine;
import com.chunkporter.core.command.CommandParser;
import com.chunkporter.core.command.ParseResult;
import com.chunkporter.core.command.UsageText;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.geometry.RangeSpec;
import com.chunkporter.core.geometry.RangeSpecs;
import com.chunkporter.core.world.ReturnTarget;
import com.chunkporter.core.world.SourceMark;
import com.chunkporter.legacy7.capture.CaptureHook;
import com.chunkporter.legacy7.export.LegacyExportManager;
import com.chunkporter.legacy7.imports.LegacyImportManager;
import com.chunkporter.legacy7.world.LegacyWorldCreator;

import net.minecraftforge.client.ClientCommandHandler;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;

import net.minecraft.client.Minecraft;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;

import org.apache.logging.log4j.Logger;

/**
 * Chunk Porter — 1.7.10 target (T36): capture coremod + import write-back on top
 * of the T35 adapter. Client commands run through {@code ClientCommandHandler}
 * ({@code ChunkPorterCommand}); the capture layer is wired by the coremod
 * transformer ({@code docs/porting-notes.md} §14).
 */
@Mod(modid = ChunkPorterMod.MODID,
        name = "Chunk Porter",
        version = ChunkPorterMod.VERSION,
        acceptedMinecraftVersions = "[1.7.10]")
public final class ChunkPorterMod {

    public static final String MODID = "chunkporter";
    public static final String VERSION = "1.0.0-alpha.1";

    /** Set by preInit; used by the command for error logging. */
    public static Logger LOG;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        LOG = event.getModLog();
        LOG.info("Chunk Porter (1.7.10) loaded: capture coremod + import glue (T36)");
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        ClientCommandHandler.instance.registerCommand(new ChunkPorterCommand());
        CaptureHook.setEnabled(true);
        LOG.info("Chunk Porter (1.7.10) capture enabled (coremod transformer hooks)");
    }

    /** Command entry (called by {@code ChunkPorterCommand.processCommand}). */
    public static void handleCommand(String message) throws Exception {
        ParseResult parsed = CommandParser.parse(message);
        if (parsed instanceof ParseResult.Error) {
            ParseResult.Error error = (ParseResult.Error) parsed;
            feedback(EnumChatFormatting.YELLOW + "[Chunk Porter] "
                    + UsageText.message(error.messageKey(), error.detail()));
            return;
        }
        CommandLine command = ((ParseResult.Success) parsed).command();
        switch (command.subcommand()) {
            case EXPORT:
                handleExport(command);
                break;
            case IMPORT:
                handleImport(command);
                break;
            default:
                feedback(EnumChatFormatting.YELLOW
                        + "[Chunk Porter] unsupported subcommand on this version: "
                        + command.subcommand().token());
        }
    }

    private static void handleExport(CommandLine command) throws Exception {
        if (!command.args().isEmpty()) {
            feedback(EnumChatFormatting.YELLOW
                    + "[Chunk Porter] usage: /chunkporter export --radius <r> | --rect <x1> <z1> <x2> <z2> [--name <n>]");
            return;
        }
        boolean hasRadius = command.hasFlag("radius");
        boolean hasRect = command.hasFlag("rect");
        if (hasRadius == hasRect) {
            feedback(EnumChatFormatting.YELLOW
                    + "[Chunk Porter] usage: /chunkporter export --radius <r> | --rect <x1> <z1> <x2> <z2> [--name <n>]");
            return;
        }
        RangeSpec range;
        try {
            if (hasRadius) {
                int radius = Integer.parseInt(command.flagValues("radius").get(0));
                net.minecraft.entity.player.EntityPlayer player =
                        Minecraft.getMinecraft().thePlayer;
                if (player == null) {
                    feedback(EnumChatFormatting.RED + "[Chunk Porter] join a world first");
                    return;
                }
                int centerX = net.minecraft.util.MathHelper.floor_double(player.posX) >> 4;
                int centerZ = net.minecraft.util.MathHelper.floor_double(player.posZ) >> 4;
                range = RangeSpecs.radius(centerX, centerZ, radius);
            } else {
                List<String> corners = command.flagValues("rect");
                range = RangeSpecs.rect(
                        Integer.parseInt(corners.get(0)), Integer.parseInt(corners.get(1)),
                        Integer.parseInt(corners.get(2)), Integer.parseInt(corners.get(3)));
            }
        } catch (IllegalArgumentException e) {
            feedback(EnumChatFormatting.RED + "[Chunk Porter] invalid range: " + e.getMessage());
            return;
        }
        List<String> names = command.flagValues("name");
        String name = names.isEmpty() ? null : names.get(0);
        Path exports = chunkPorterDir().resolve("exports");
        LocalDateTime now = LocalDateTime.now();
        String file = name != null ? name
                : "cport-minecraft_overworld-" + now.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
                        + ".cport";
        net.minecraft.client.multiplayer.ServerData serverData =
                Minecraft.getMinecraft().getCurrentServerData();
        LegacyExportManager.Result result = LegacyExportManager.export(range,
                exports.resolve(file),
                serverData != null ? serverData.serverIP : "singleplayer",
                now);
        feedback(EnumChatFormatting.GREEN + "[Chunk Porter] exported " + result.chunks
                + " chunk(s) -> " + result.file + " (" + result.bytes + " bytes)");
    }

    private static void handleImport(CommandLine command) throws Exception {
        List<String> args = command.args();
        if (args.isEmpty()) {
            feedback(EnumChatFormatting.YELLOW
                    + "[Chunk Porter] usage: /chunkporter import <file> [--name <n>]");
            return;
        }
        Path file = chunkPorterDir().resolve("exports").resolve(args.get(0));
        if (!java.nio.file.Files.isRegularFile(file)) {
            file = Paths.get(args.get(0));
        }
        List<String> names = command.flagValues("name");
        net.minecraft.client.multiplayer.ServerData serverData =
                Minecraft.getMinecraft().getCurrentServerData();
        String serverIp = serverData != null ? serverData.serverIP : "singleplayer";
        SourceMark source = SourceMark.server(serverIp, serverIp,
                System.currentTimeMillis());
        // spawn at the range center surface; y is refined by the game on load
        LegacyWorldCreator.CreatedWorld world = LegacyWorldCreator.create(
                new java.io.File(Minecraft.getMinecraft().mcDataDir, "saves").toPath(),
                source, 0, 0, 0, 64, 0, LocalDateTime.now(),
                names.isEmpty() ? null : names.get(0));
        LegacyImportManager.Result result = LegacyImportManager.importCport(file,
                world.worldDir);
        feedback(EnumChatFormatting.GREEN + "[Chunk Porter] imported " + result.chunks
                + " chunk(s) into world '" + world.name
                + "'. Reopen this instance and select the world to play.");
    }

    private static Path chunkPorterDir() {
        return new java.io.File(Minecraft.getMinecraft().mcDataDir, "chunkporter").toPath();
    }

    /** Prints one chat feedback line on the client. */
    public static void feedback(String text) {
        Minecraft.getMinecraft().ingameGUI.getChatGUI().printChatMessage(
                new ChatComponentText(text));
    }
}
