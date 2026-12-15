package com.chunkporter.core.capture;

/**
 * The kind of an incremental update recorded after a {@link ChunkBaseline}.
 *
 * <p>The wire name is what {@link ChunkDelta#toNbt()} stores, so it is part of the
 * capture format contract and must not change without a format version bump.</p>
 */
public enum DeltaKind {

    /** {@code ClientboundBlockUpdatePacket}: one block position changed. */
    BLOCK_UPDATE("block_update"),

    /** {@code ClientboundSectionBlocksUpdatePacket}: a batch of positions in one section. */
    SECTION_BLOCKS_UPDATE("section_blocks_update"),

    /** {@code ClientboundBlockEntityDataPacket}: block-entity payload update. */
    BLOCK_ENTITY_DATA("block_entity_data"),

    /** {@code ClientboundChunksBiomesPacket}: {@code /fillbiome} style biome replacement. */
    CHUNK_BIOMES("chunk_biomes");

    private final String wireName;

    DeltaKind(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }

    /**
     * Resolves a wire name back to its enum constant.
     *
     * @throws IllegalArgumentException when the name is unknown
     */
    public static DeltaKind byWireName(String wireName) {
        for (DeltaKind kind : values()) {
            if (kind.wireName.equals(wireName)) {
                return kind;
            }
        }
        throw new IllegalArgumentException("unknown DeltaKind '" + wireName + "'");
    }
}
