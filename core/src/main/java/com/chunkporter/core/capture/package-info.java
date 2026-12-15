/**
 * Recording model for the client-side chunk capture layer.
 *
 * <p>This package is pure Java 8 and has no Minecraft dependency. It defines the
 * values the Forge mixins record from vanilla chunk packets ({@link
 * com.chunkporter.core.capture.CaptureSource}, {@link
 * com.chunkporter.core.capture.RegistrySnapshot}, {@link
 * com.chunkporter.core.capture.ChunkBaseline}, {@link
 * com.chunkporter.core.capture.ChunkDelta}, {@link
 * com.chunkporter.core.capture.CapturedChunk}) and the {@link
 * com.chunkporter.core.capture.CaptureSink} seam the persistent cache (T5) and the
 * packet parser (T7) build on.</p>
 *
 * <p>The model persists with the existing {@code com.chunkporter.core.nbt} classes:
 * every value object has {@code toNbt()}/{@code fromNbt(...)} and raw packet bytes are
 * carried as {@code TAG_Byte_Array}. Numeric block-state and biome ids are always
 * paired with the {@link com.chunkporter.core.capture.RegistrySnapshot} taken at
 * receive time, so recorded data stays decodable after a restart.</p>
 */
package com.chunkporter.core.capture;
