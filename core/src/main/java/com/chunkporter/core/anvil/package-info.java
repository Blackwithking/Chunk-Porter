/**
 * 1.20.1 chunk-packet → canonical chunk NBT parser.
 *
 * <p>This package is pure Java 8 with no Minecraft dependency. It turns the raw
 * {@code ClientboundLevelChunkPacketData} section bytes plus the ordered delta log
 * recorded by the capture layer into the canonical 1.18-style chunk {@code Data}
 * compound defined by {@code docs/cport-format.md} §7:</p>
 *
 * <ul>
 *   <li>{@link com.chunkporter.core.anvil.WireReader} — big-endian/VarInt reader over
 *       the payload, failing with {@code CportFormatException} on truncation,</li>
 *   <li>{@link com.chunkporter.core.anvil.PalettedContainerCodec} — one 1.20.1
 *       paletted container (bits, palette, packed longs),</li>
 *   <li>{@link com.chunkporter.core.anvil.ChunkSectionCodec} — one section (block
 *       count, block states, biomes),</li>
 *   <li>{@link com.chunkporter.core.anvil.DeltaReplayer} — applies the recorded
 *       block/biome/block-entity deltas,</li>
 *   <li>{@link com.chunkporter.core.anvil.ChunkCanonicalizer} — resolves ids through
 *       the {@code RegistrySnapshot} and emits canonical NBT,</li>
 *   <li>{@link com.chunkporter.core.anvil.CanonicalChunkParser} — the public
 *       {@code toCanonical(CapturedChunk)} entry point,</li>
 *   <li>{@link com.chunkporter.core.anvil.LegacySectionCodec} — the 1.14–1.17 Anvil
 *       section adapter ({@code Level}/{@code Sections} → canonical), including the
 *       era-specific block-state packing and biome layouts.</li>
 * </ul>
 *
 * <p>See {@code docs/anvil-parsing.md} for the wire layout, the section-height rule,
 * the re-pack strategy and the known verification gap.</p>
 */
package com.chunkporter.core.anvil;
