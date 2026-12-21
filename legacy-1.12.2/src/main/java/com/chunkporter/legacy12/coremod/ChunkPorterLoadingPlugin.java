package com.chunkporter.legacy12.coremod;

import java.util.Map;

import net.minecraftforge.fml.relauncher.IFMLLoadingPlugin;

/**
 * Chunk Porter coremod for 1.12.2 (T34 capture layer). 1.12.2 Forge has no Mixin
 * support and no chunk-packet events, so the capture hooks are injected by an ASM
 * transformer ({@link ChunkCaptureTransformer}) registered here.
 *
 * <p>The transformer only matches the client packet handler
 * {@code NetHandlerPlayClient} and injects a call to
 * {@code com.chunkporter.legacy12.capture.CaptureHook} — it never changes packet
 * behavior: the injected call reads the already-parsed packet object and returns
 * immediately.</p>
 */
@IFMLLoadingPlugin.MCVersion("1.12.2")
@IFMLLoadingPlugin.Name("ChunkPorterCore")
public class ChunkPorterLoadingPlugin implements IFMLLoadingPlugin {

    @Override
    public String[] getASMTransformerClass() {
        return new String[] { "com.chunkporter.legacy12.coremod.ChunkCaptureTransformer" };
    }

    @Override
    public String getModContainerClass() {
        return null;
    }

    @Override
    public String getSetupClass() {
        return null;
    }

    @Override
    public void injectData(Map<String, Object> data) {
    }

    @Override
    public String getAccessTransformerClass() {
        return null;
    }
}
