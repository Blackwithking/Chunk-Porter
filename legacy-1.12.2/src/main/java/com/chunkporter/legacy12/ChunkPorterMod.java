package com.chunkporter.legacy12;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.Mod.EventHandler;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;

import org.apache.logging.log4j.Logger;

/**
 * Chunk Porter — 1.12.2 numeric-id era target (T33).
 *
 * <p>This entry point owns the loader glue: registry snapshot adapters (see
 * {@link RegistrySnapshotAdapter}) over Forge's controlled block/item/biome
 * registries. The chunk-packet capture layer and the import writer are layered on
 * top of this skeleton in T34 (hook target: {@code SPacketChunkData}, documented in
 * {@code docs/era-1.12.md}).</p>
 */
@Mod(modid = "chunkporter",
     name = "Chunk Porter",
     version = "1.0.0-alpha.1",
     acceptedMinecraftVersions = "[1.12,1.13)",
     dependencies = "after:forge")
public class ChunkPorterMod {

    private static Logger log;

    @EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        log = event.getModLog();
        log.info("Chunk Porter (1.12.2) adapter skeleton loaded");
        log.info("Registry snapshot expanded: {} block states, {} items",
                RegistrySnapshotAdapter.blockStateCount(),
                RegistrySnapshotAdapter.itemCount());
    }

    @EventHandler
    public void init(FMLInitializationEvent event) {
        // capture + import wiring arrives with T34
    }
}
