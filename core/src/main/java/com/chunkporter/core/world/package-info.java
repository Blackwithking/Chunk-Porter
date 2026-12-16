/**
 * World-creation rules of the import flow, kept free of Minecraft.
 *
 * <p>Two concerns live here:</p>
 *
 * <ul>
 *   <li>{@link com.chunkporter.core.world.WorldNaming} - the D21 name rule
 *       ({@code chunk_porter <source> <x>,<z> <yyyyMMdd-HHmm>}), Windows-safe
 *       sanitisation, {@code --name} overrides and clash suffixes.</li>
 *   <li>{@link com.chunkporter.core.world.SourceMark} - the D20 return mark
 *       captured before the source session closes (server name+address, or the
 *       source save-directory name).</li>
 * </ul>
 *
 * <p>Both are pure Java 8 values so their rules are unit-tested without a
 * running client. The Forge module owns everything that touches vanilla
 * (creating the level storage access, loading the world through
 * {@code WorldLoader}/{@code WorldStem} and persisting the mark).</p>
 */
package com.chunkporter.core.world;
