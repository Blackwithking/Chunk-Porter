package com.chunkporter.core.anvil;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

import com.chunkporter.core.capture.CapturedChunk;
import com.chunkporter.core.capture.ChunkBaseline;
import com.chunkporter.core.capture.ChunkDelta;
import com.chunkporter.core.capture.RegistrySnapshot;
import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtLongArray;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;

/**
 * Loads the real 1.20.1 debug capture documents stored under
 * {@code core/src/test/resources/golden/} and rebuilds the {@link CapturedChunk} the
 * capture layer recorded.
 *
 * <p>The debug dump deliberately omits the shared {@link RegistrySnapshot} (it stores
 * only its hash and sizes, see {@code docs/porting-notes.md} §5). The fixture
 * therefore synthesizes a dense snapshot of the recorded size whose names are
 * {@code minecraft:state_<id>} / {@code minecraft:biome_<id>}: every numeric id in
 * the raw bytes and deltas resolves, so the parser's resolution path is exercised
 * against real id ranges (24135 block states, 64 biomes) without a live registry.
 * State id 1 carries a property so the Properties path is covered too.</p>
 */
final class GoldenDumpFixture {

    /** Delta dump: 6 deltas (chunk_biomes, section_blocks_update, block_entity_data). */
    static final String DELTA_DUMP = "/golden/delta-1_0.nbt.gz";

    /** One baseline block entity (a sign); no deltas. */
    static final String BLOCK_ENTITY_DUMP = "/golden/block-entity-0_0.nbt.gz";

    /** Plain chunk with neither deltas nor block entities. */
    static final String PLAIN_DUMP = "/golden/plain--4_-1.nbt.gz";

    private GoldenDumpFixture() {
    }

    static CapturedChunk load(String resource) throws IOException {
        NbtCompound document;
        InputStream raw = GoldenDumpFixture.class.getResourceAsStream(resource);
        if (raw == null) {
            throw new IOException("missing golden resource " + resource);
        }
        try (InputStream in = raw; GZIPInputStream gzip = new GZIPInputStream(in)) {
            NbtReader.Root root = NbtReader.readRoot(gzip);
            document = root.compound();
        } catch (com.chunkporter.core.cport.CportFormatException e) {
            throw new IOException("golden dump " + resource + " is not valid NBT: "
                    + e.getMessage(), e);
        }

        NbtCompound baselineNbt = requireCompound(document, "Baseline");
        NbtList entityNbt = requireList(baselineNbt, "BlockEntities");
        List<NbtCompound> blockEntities = new ArrayList<NbtCompound>(entityNbt.size());
        for (NbtTag tag : entityNbt) {
            blockEntities.add((NbtCompound) tag);
        }
        int blockStates = requireInt(baselineNbt, "SnapshotBlockStates");
        int biomes = requireInt(baselineNbt, "SnapshotBiomes");

        ChunkBaseline baseline = new ChunkBaseline(
                requireInt(baselineNbt, "X"),
                requireInt(baselineNbt, "Z"),
                requireLong(baselineNbt, "ReceivedAt"),
                ((NbtByteArray) baselineNbt.get("RawSections")).value(),
                requireCompound(baselineNbt, "Heightmaps"),
                blockEntities,
                synthesizedSnapshot(blockStates, biomes),
                requireLong(baselineNbt, "Generation"));

        CapturedChunk chunk = new CapturedChunk(baseline);
        NbtList deltas = requireList(document, "Deltas");
        for (NbtTag tag : deltas) {
            chunk.appendDelta(ChunkDelta.fromNbt((NbtCompound) tag));
        }
        return chunk;
    }

    private static RegistrySnapshot synthesizedSnapshot(int blockStateCount, int biomeCount) {
        String[] names = new String[blockStateCount];
        NbtCompound[] properties = new NbtCompound[blockStateCount];
        for (int i = 0; i < blockStateCount; i++) {
            names[i] = "minecraft:state_" + i;
        }
        properties[1] = new NbtCompound().put("axis", new NbtString("x"));
        String[] biomeNames = new String[biomeCount];
        for (int i = 0; i < biomeCount; i++) {
            biomeNames[i] = "minecraft:biome_" + i;
        }
        return RegistrySnapshot.of(names, properties, biomeNames);
    }

    // ------------------------------------------------------------ canonical lookups

    static NbtCompound section(NbtCompound data, int sectionY) {
        NbtList sections = data.getList("sections");
        for (NbtTag tag : sections) {
            NbtCompound section = (NbtCompound) tag;
            if (((com.chunkporter.core.nbt.NbtByte) section.get("Y")).value() == (byte) sectionY) {
                return section;
            }
        }
        throw new AssertionError("no section with Y=" + sectionY);
    }

    /** Resolves the canonical block-state name at a world position. */
    static String blockStateName(NbtCompound data, int worldX, int worldY, int worldZ) {
        NbtCompound blockStates = section(data, worldY >> 4).getCompound("block_states");
        NbtList palette = blockStates.getList("palette");
        int paletteSize = palette.size();
        int bits = paletteSize <= 1 ? 0 : Math.max(4,
                32 - Integer.numberOfLeadingZeros(paletteSize - 1));
        int index;
        if (bits == 0) {
            index = 0;
        } else {
            long[] longs = ((NbtLongArray) blockStates.get("data")).value();
            int cell = (((worldY & 15) << 8) | ((worldZ & 15) << 4) | (worldX & 15));
            int perLong = 64 / bits;
            index = (int) ((longs[cell / perLong] >>> ((cell % perLong) * bits))
                    & ((1L << bits) - 1L));
        }
        return ((NbtCompound) palette.get(index)).getString("Name");
    }

    /** Canonical {@code biomes} compound of a section. */
    static NbtCompound biomes(NbtCompound data, int sectionY) {
        return section(data, sectionY).getCompound("biomes");
    }

    /** Expected long count for {@code entries} cells at {@code bits} bits per entry. */
    static int expectedLongs(int entries, int bits) {
        int perLong = 64 / bits;
        return (entries + perLong - 1) / perLong;
    }

    static int canonicalBits(int paletteSize, int minBits) {
        return paletteSize <= 1 ? 0 : Math.max(minBits,
                32 - Integer.numberOfLeadingZeros(paletteSize - 1));
    }

    private static NbtCompound requireCompound(NbtCompound compound, String key) {
        NbtCompound value = compound.getCompound(key);
        if (value == null) {
            throw new IllegalStateException("golden dump: " + key + " is not a compound");
        }
        return value;
    }

    private static NbtList requireList(NbtCompound compound, String key) {
        NbtList value = compound.getList(key);
        if (value == null) {
            throw new IllegalStateException("golden dump: " + key + " is not a list");
        }
        return value;
    }

    private static int requireInt(NbtCompound compound, String key) {
        NbtTag tag = compound.get(key);
        if (!(tag instanceof NbtInt)) {
            throw new IllegalStateException("golden dump: " + key + " is not an int");
        }
        return ((NbtInt) tag).value();
    }

    private static long requireLong(NbtCompound compound, String key) {
        NbtTag tag = compound.get(key);
        if (!(tag instanceof NbtLong)) {
            throw new IllegalStateException("golden dump: " + key + " is not a long");
        }
        return ((NbtLong) tag).value();
    }
}
