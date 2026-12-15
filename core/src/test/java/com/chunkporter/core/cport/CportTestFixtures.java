package com.chunkporter.core.cport;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.GZIPOutputStream;

import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtDouble;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtIntArray;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLongArray;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtWriter;

/**
 * Shared builders for the cport tests: a canonical 1.18-style chunk, a 3-chunk
 * sample container, and a wire-level mirror of the writer output that corruption
 * tests can corrupt without going through the writer.
 */
final class CportTestFixtures {

    static final String SOURCE_MC = "1.20.1";
    static final String SOURCE_LOADER = "forge-47.3.0";
    static final String DIM = "minecraft:overworld";

    private CportTestFixtures() {
    }

    static String fingerprint(String... modidAtVersionPairs) {
        return ModFingerprint.of(Arrays.asList(modidAtVersionPairs));
    }

    static CportHeader radiusHeader() throws CportFormatException {
        return CportHeader.radius(SOURCE_MC, SOURCE_LOADER,
                fingerprint("chunkporter@1.0.0-alpha.1", "jei@15.2.0.27"),
                DIM, 10, -5, 8, CportHeader.COORD_MODE_ORIGINAL);
    }

    static CportContainer sampleContainer() throws CportFormatException {
        CportContainer container = new CportContainer(radiusHeader());
        container.add(new ChunkEntry(10, -5, canonicalChunk(10, -5)));
        container.add(new ChunkEntry(11, -5, canonicalChunk(11, -5)));
        container.add(new ChunkEntry(10, -4, canonicalChunk(10, -4)));
        return container;
    }

    /**
     * Canonical 1.18-style chunk data (see docs/cport-format.md §7): several
     * section shapes, a block entity, an entity, heightmaps, both tick lists and
     * structure references.
     */
    static NbtCompound canonicalChunk(int cx, int cz) {
        NbtCompound chunk = new NbtCompound();
        chunk.put("DataVersion", new NbtInt(2975));
        chunk.put("Status", new NbtString("minecraft:full"));

        NbtList sections = new NbtList();
        sections.add(section((byte) 0, true));
        sections.add(section((byte) 1, false));
        sections.add(section((byte) -1, true));
        chunk.put("sections", sections);

        chunk.put("block_entities", blockEntities(cx, cz));
        chunk.put("Entities", entities(cx, cz));
        chunk.put("Heightmaps", heightmaps());
        chunk.put("block_ticks", ticks("minecraft:water"));
        chunk.put("fluid_ticks", ticks("minecraft:lava"));
        chunk.put("structures", structures());
        return chunk;
    }

    /**
     * A section: with {@code withData} the block palette has 3 entries (one with
     * properties) plus packed data and the biome palette has 2 entries plus packed
     * data; otherwise both palettes are single-entry without data arrays.
     */
    private static NbtCompound section(byte y, boolean withData) {
        NbtCompound section = new NbtCompound();
        section.put("Y", new NbtByte(y));

        NbtCompound states = new NbtCompound();
        NbtList blockPalette = new NbtList();
        blockPalette.add(block("minecraft:air", null, null));
        if (withData) {
            blockPalette.add(block("minecraft:stone", null, null));
            blockPalette.add(block("minecraft:water", "level", "0"));
            states.put("data", new NbtLongArray(new long[] {
                    0x0000000000000000L, 0x0000000000000001L, 0x0000000200000000L,
                    -1L, Long.MAX_VALUE, Long.MIN_VALUE, 0x0F0F0F0F0F0F0F0FL}));
        }
        states.put("palette", blockPalette);
        section.put("block_states", states);

        NbtCompound biomes = new NbtCompound();
        NbtList biomePalette = new NbtList();
        biomePalette.add(new NbtString("minecraft:plains"));
        if (withData) {
            biomePalette.add(new NbtString("minecraft:forest"));
            biomes.put("data", new NbtLongArray(new long[] {0L, 1L, -1L}));
        }
        biomes.put("palette", biomePalette);
        section.put("biomes", biomes);
        return section;
    }

    private static NbtCompound block(String name, String propertyKey, String propertyValue) {
        NbtCompound block = new NbtCompound();
        block.put("Name", new NbtString(name));
        if (propertyKey != null) {
            NbtCompound properties = new NbtCompound();
            properties.put(propertyKey, new NbtString(propertyValue));
            block.put("Properties", properties);
        }
        return block;
    }

    private static NbtList blockEntities(int cx, int cz) {
        NbtCompound chest = new NbtCompound();
        chest.put("id", new NbtString("minecraft:chest"));
        chest.put("x", new NbtInt(cx * 16 + 5));
        chest.put("y", new NbtInt(64));
        chest.put("z", new NbtInt(cz * 16 + 7));
        NbtList items = new NbtList();
        NbtCompound apple = new NbtCompound();
        apple.put("Slot", new NbtByte((byte) 0));
        apple.put("id", new NbtString("minecraft:apple"));
        apple.put("Count", new NbtByte((byte) 3));
        items.add(apple);
        chest.put("Items", items);

        NbtList list = new NbtList();
        list.add(chest);
        return list;
    }

    private static NbtList entities(int cx, int cz) {
        NbtCompound pig = new NbtCompound();
        pig.put("id", new NbtString("minecraft:pig"));
        NbtList pos = new NbtList();
        pos.add(new NbtDouble(cx * 16 + 0.5));
        pos.add(new NbtDouble(64.0));
        pos.add(new NbtDouble(cz * 16 + 0.5));
        pig.put("Pos", pos);

        NbtList list = new NbtList();
        list.add(pig);
        return list;
    }

    private static NbtCompound heightmaps() {
        NbtCompound maps = new NbtCompound();
        maps.put("MOTION_BLOCKING", new NbtLongArray(new long[] {-1L, 0x0102030405060708L, Long.MAX_VALUE}));
        maps.put("WORLD_SURFACE", new NbtLongArray(new long[] {42L, -42L, 7L}));
        return maps;
    }

    private static NbtList ticks(String id) {
        NbtCompound tick = new NbtCompound();
        tick.put("x", new NbtInt(5));
        tick.put("y", new NbtInt(64));
        tick.put("z", new NbtInt(7));
        tick.put("id", new NbtString(id));
        tick.put("delay", new NbtInt(4));
        tick.put("priority", new NbtInt(1));

        NbtList list = new NbtList();
        list.add(tick);
        return list;
    }

    private static NbtCompound structures() {
        NbtCompound structures = new NbtCompound();
        structures.put("starts", new NbtCompound());
        NbtCompound references = new NbtCompound();
        references.put("minecraft:village", new NbtIntArray(new int[] {1, 2, 3, -4}));
        structures.put("References", references);
        return structures;
    }

    /**
     * Wire-level mirror of what CportWriter emits, built independently so the
     * corruption tests can corrupt the wire format without going through the writer.
     */
    static NbtCompound validRoot() throws CportFormatException {
        CportContainer sample = sampleContainer();
        CportHeader h = sample.header();

        NbtCompound root = new NbtCompound();
        root.put("FormatVersion", new NbtInt(CportHeader.FORMAT_VERSION));
        root.put("SourceMC", new NbtString(h.sourceMC()));
        root.put("SourceLoader", new NbtString(h.sourceLoader()));
        root.put("ModFingerprint", new NbtString(h.modFingerprint()));
        root.put("Dim", new NbtString(h.dim()));
        root.put("RangeMode", new NbtString(h.rangeMode()));
        root.put("CenterX", new NbtInt(h.centerX()));
        root.put("CenterZ", new NbtInt(h.centerZ()));
        root.put("Radius", new NbtInt(h.radius()));
        root.put("CoordMode", new NbtString(h.coordMode()));

        NbtList chunks = new NbtList();
        for (ChunkEntry entry : sample.chunks()) {
            NbtCompound chunkTag = new NbtCompound();
            chunkTag.put("X", new NbtInt(entry.x()));
            chunkTag.put("Z", new NbtInt(entry.z()));
            chunkTag.put("Data", entry.data());
            chunks.add(chunkTag);
        }
        root.put("Chunks", chunks);
        return root;
    }

    /** Writes a hand-built root the way the writer would (gzip + one named root). */
    static void writeRaw(Path file, String rootName, NbtCompound root)
            throws IOException, CportFormatException {
        try (OutputStream out = Files.newOutputStream(file);
             GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            NbtWriter.writeRoot(gzip, rootName, root);
        }
    }
}
