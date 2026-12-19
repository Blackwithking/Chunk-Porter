package com.chunkporter.qa;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;

/**
 * Test-only QA harness for the Chunk Porter automated export/import regression.
 *
 * <p>This mod is <b>never shipped</b> with Chunk Porter and is a separate jar
 * ({@code forge-qa-harness}). It is completely inert unless one of these system
 * properties is set on the JVM command line:</p>
 *
 * <ul>
 *   <li>{@code -Dchunkporter.qa.script=<path>} - client-side script to run;</li>
 *   <li>{@code -Dchunkporter.qa.server=<path>} - dedicated-server script to run;</li>
 *   <li>{@code -Dchunkporter.qa.out=<path>} - machine-readable summary file.</li>
 * </ul>
 *
 * <p>Without them no event handler is registered and the mod performs no work. The
 * scripts drive the same command path a player uses (Forge's client command
 * dispatcher on the client, {@code performPrefixedCommand} on the server) and log
 * one {@code PASS}/{@code FAIL} line per assertion so the result can be checked by
 * a shell script.</p>
 */
@Mod(QaHarness.MOD_ID)
public final class QaHarness {

    public static final String MOD_ID = "chunkporterqa";

    private static final Logger LOGGER = LogUtils.getLogger();

    public QaHarness() {
        boolean client = FMLEnvironment.dist.isClient();
        boolean dedicated = FMLEnvironment.dist.isDedicatedServer();
        if (client && System.getProperty("chunkporter.qa.script") != null) {
            MinecraftForge.EVENT_BUS.register(ClientRunner.class);
            LOGGER.info("[chunkporterqa] client harness armed");
        }
        if (dedicated && System.getProperty("chunkporter.qa.server") != null) {
            MinecraftForge.EVENT_BUS.register(ServerRunner.class);
            LOGGER.info("[chunkporterqa] dedicated-server harness armed");
        }
        if ((!client || System.getProperty("chunkporter.qa.script") == null)
                && (!dedicated || System.getProperty("chunkporter.qa.server") == null)) {
            LOGGER.info("[chunkporterqa] loaded inert (no qa script property)");
        }
        // Keep ModLoadingContext referenced so the mod is a normal FML mod.
        ModLoadingContext.get();
    }
}
