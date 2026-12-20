/**
 * Legacy numeric-id adapter for the 1.12 era (T33). Lifts Anvil chunks stored with
 * numeric block ids ({@code Blocks}/{@code Data}/{@code Add}), numeric biomes and
 * pre-flattening item NBT into the canonical 1.18-style chunk format and back.
 * All Minecraft-facing registry resolution is injected by the caller; this package
 * contains no {@code net.minecraft} imports and stays Java-8 compatible.
 */
package com.chunkporter.core.legacyid;
