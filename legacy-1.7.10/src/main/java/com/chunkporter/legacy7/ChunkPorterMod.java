package com.chunkporter.legacy7;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;

/**
 * Chunk Porter — 1.7.10 loader entry. T35 ships the mod entry plus the registry
 * snapshot adapter wiring ({@link RegistrySnapshotAdapter}); the capture coremod
 * (S21PacketChunkData ASM hook) and the import/world-creation flow are T36
 * deliverables, mirroring how T33 (engine + build chain) preceded T34 (capture +
 * import) on 1.12.2.
 */
@Mod(modid = ChunkPorterMod.MODID,
        name = "Chunk Porter",
        version = ChunkPorterMod.VERSION,
        acceptedMinecraftVersions = "[1.7.10]")
public final class ChunkPorterMod {

    public static final String MODID = "chunkporter";
    public static final String VERSION = "1.0.0-alpha.1";

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        // wiring proof for the T35 build chain; the export/import managers hook
        // in from T36 on top of this entry and the RegistrySnapshotAdapter tables
    }
}
